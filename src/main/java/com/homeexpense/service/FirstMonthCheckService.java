package com.homeexpense.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.homeexpense.dto.NewScheduleEntry;
import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.AppSetting;
import com.homeexpense.model.EmploymentPeriod;
import com.homeexpense.model.PaymentModel;
import com.homeexpense.model.ScheduleEntry;
import com.homeexpense.model.WorkSchedule;
import com.homeexpense.model.Worker;
import com.homeexpense.model.earnings.EarningLine;
import com.homeexpense.model.earnings.EarningLineType;
import com.homeexpense.model.earnings.EarningRun;
import com.homeexpense.money.Fraction;
import com.homeexpense.money.Money;
import com.homeexpense.repository.AppSettingRepository;
import com.homeexpense.repository.EarningLineRepository;
import com.homeexpense.repository.EarningRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds monthly-salary workers whose first, partial month was worked out over too few working days.
 *
 * <p>Until the fix of 27 November 2026, the Staff page started a new worker's weekdays on their first working day
 * instead of on the first of that month. A monthly salary is shared over the month's scheduled working days
 * (REQUIREMENTS.md section 9), so someone who started on the 30th was counted as working the whole month and earned the
 * full salary. Nothing is changed automatically: the household chooses for each worker to fix the weekdays (while
 * the month is not closed), take the difference off a later month (after it is settled), or keep it as it is (for
 * example when a full month was agreed). Every choice is saved and written to the change history.
 */
@Service
@Transactional
public class FirstMonthCheckService {

    static final String SETTING_PREFIX = "first-month-checked:";

    /** What can be done now. */
    public enum State {
        /** The month is not closed: the weekdays can be set from the first of the month. */
        FIXABLE,
        /** The month's days are closed but the month is not settled: reopen the days first. */
        REOPEN_FIRST,
        /** The month is settled: take the difference off a later month, reopen it, or keep it. */
        SETTLED
    }

    /**
     * One worker's first month. {@code recordedPaise} and {@code correctPaise} are known only once the month's days
     * are closed; before that the pay is worked out again whenever it is looked at.
     */
    public record Item(Worker worker, LocalDate start, YearMonth month, State state, Long recordedPaise, Long correctPaise,
                       Set<DayOfWeek> weekdays, int missingDays) {

        public Long differencePaise() {
            return recordedPaise == null || correctPaise == null ? null : recordedPaise - correctPaise;
        }
    }

    private final WorkerService workerService;
    private final PayService payService;
    private final ScheduleService scheduleService;
    private final EarningRunRepository runRepository;
    private final EarningLineRepository lineRepository;
    private final FinanceLedger ledger;
    private final SettlementService settlementService;
    private final AppSettingRepository settings;
    private final AuditService auditService;

    public FirstMonthCheckService(WorkerService workerService, PayService payService, ScheduleService scheduleService,
                                  EarningRunRepository runRepository, EarningLineRepository lineRepository, FinanceLedger ledger,
                                  SettlementService settlementService, AppSettingRepository settings, AuditService auditService) {
        this.workerService = workerService;
        this.payService = payService;
        this.scheduleService = scheduleService;
        this.runRepository = runRepository;
        this.lineRepository = lineRepository;
        this.ledger = ledger;
        this.settlementService = settlementService;
        this.settings = settings;
        this.auditService = auditService;
    }

    /** Every first month that still needs a decision, oldest start first. */
    @Transactional(readOnly = true)
    public List<Item> findAll() {
        List<Item> items = new ArrayList<>();
        for (Worker worker : workerService.listAllWorkers()) {
            List<EmploymentPeriod> periods = workerService.employmentHistory(worker.getId());
            for (EmploymentPeriod period : periods) {
                check(worker, period, periods).ifPresent(items::add);
            }
        }
        items.sort((a, b) -> a.start().compareTo(b.start()));
        return items;
    }

    private Optional<Item> check(Worker worker, EmploymentPeriod period, List<EmploymentPeriod> periods) {
        LocalDate start = period.getStartDate();
        if (start.getDayOfMonth() == 1) {
            return Optional.empty();
        }
        LocalDate monthStart = start.withDayOfMonth(1);
        Long workerId = worker.getId();
        boolean monthly = payService.primaryModelOn(workerId, start).filter(m -> m == PaymentModel.MONTHLY_SALARY).isPresent();
        if (!monthly || settings.existsById(key(workerId, start))) {
            return Optional.empty();
        }
        // Only the old pattern: weekdays starting exactly on the first working day, and none earlier in that month.
        WorkSchedule atStart = scheduleService.scheduleOn(workerId, start).orElse(null);
        if (atStart == null || !atStart.getEffectiveFrom().equals(start) || scheduleService.scheduleOn(workerId, monthStart).isPresent()) {
            return Optional.empty();
        }
        // Someone who also worked earlier in the same month had those days counted already.
        boolean earlierInMonth = periods.stream().anyMatch(p -> p != period && p.getStartDate().isBefore(start)
                && (p.getEndDate() == null || !p.getEndDate().isBefore(monthStart)));
        if (earlierInMonth) {
            return Optional.empty();
        }
        Set<DayOfWeek> weekdays = EnumSet.noneOf(DayOfWeek.class);
        for (ScheduleEntry entry : atStart.getEntries()) {
            weekdays.add(entry.getDayOfWeek());
        }
        int missing = 0;
        for (LocalDate day = monthStart; day.isBefore(start); day = day.plusDays(1)) {
            if (weekdays.contains(day.getDayOfWeek())) {
                missing++;
            }
        }
        if (missing == 0) {
            return Optional.empty();
        }
        YearMonth month = YearMonth.from(start);
        EarningRun run = runRepository.findActive(workerId, monthStart).filter(r -> !r.isDraft()).orElse(null);
        if (run == null) {
            return Optional.of(new Item(worker, start, month, State.FIXABLE, null, null, weekdays, missing));
        }
        long recorded = 0;
        long correct = 0;
        for (EarningLine line : lineRepository.findByRunIdOrderByLineNo(run.getId())) {
            if (line.getLineType() != EarningLineType.MONTHLY_SALARY || line.getAmountPaise() == null
                    || line.getScheduledDayUnits() == null || line.getExactPaise() == null) {
                continue;
            }
            int counted = line.getScheduledDayUnits();
            recorded += line.getAmountPaise();
            // The same paid days, shared over the whole month's working days. Rounded once per line, as the pay is.
            correct += Fraction.parse(line.getExactPaise()).multiply(counted).divide(Fraction.of(counted + missing)).roundHalfUp();
        }
        State state = ledger.isMonthSettled(workerId, monthStart) ? State.SETTLED : State.REOPEN_FIRST;
        return Optional.of(new Item(worker, start, month, state, recorded, correct, weekdays, missing));
    }

    private Item require(Long workerId, LocalDate start) {
        Worker worker = workerService.getWorker(workerId);
        List<EmploymentPeriod> periods = workerService.employmentHistory(workerId);
        return periods.stream().filter(p -> p.getStartDate().equals(start)).findFirst()
                .flatMap(p -> check(worker, p, periods))
                .orElseThrow(() -> new BusinessRuleException("There is nothing to check for " + worker.getName()
                        + "'s first month any more."));
    }

    /** Sets the same weekdays from the first of the starting month. Allowed only while that month is not closed. */
    public void fixWeekdays(Long workerId, LocalDate start) {
        Item item = require(workerId, start);
        if (item.state() != State.FIXABLE) {
            throw new BusinessRuleException(item.state() == State.SETTLED
                    ? item.month() + " is settled. Reopen it on the Month-end screen first, or take the difference off a later month."
                    : item.month() + "'s days are closed. Reopen the days on the Month-end screen first.");
        }
        WorkSchedule atStart = scheduleService.scheduleOn(workerId, start).orElseThrow();
        List<NewScheduleEntry> entries = atStart.getEntries().stream()
                .map(e -> new NewScheduleEntry(e.getDayOfWeek(), e.getTask() == null ? null : e.getTask().getId(),
                        e.getShift() == null ? null : e.getShift().getId(), e.getStartTime(), e.getEndTime(),
                        e.getDurationMinutes(), e.getExpectedQuantityMilli()))
                .toList();
        scheduleService.addScheduleVersion(workerId, item.month().atDay(1), entries,
                "Same weekdays from the first of the month, so the first month's salary is shared over all its working days");
    }

    /** After the month is settled: the difference is taken off a later month as a correction, with the user's reason. */
    public void takeOffLaterMonth(Long workerId, LocalDate start, YearMonth laterMonth, boolean owedByWorker, String reason) {
        Item item = require(workerId, start);
        if (item.state() != State.SETTLED) {
            throw new BusinessRuleException("This is only for a settled month. Fix the weekdays instead.");
        }
        Long difference = item.differencePaise();
        if (difference == null || difference <= 0) {
            throw new BusinessRuleException("There is no difference to take off.");
        }
        if (laterMonth == null || !laterMonth.isAfter(item.month())) {
            throw new BusinessRuleException("Choose a month after " + item.month() + ".");
        }
        settlementService.addCorrection(workerId, laterMonth, "-" + Money.toRupees(difference).toPlainString(), owedByWorker,
                reason);
        settings.save(new AppSetting(key(workerId, start), "corrected in " + laterMonth));
        auditService.record(workerId, "WORKER", workerId, "FIRST_MONTH_CORRECTED", "month=" + item.month() + "; difference="
                + Money.format(difference) + "; takenOffIn=" + laterMonth + "; reason=" + reason);
    }

    /** The household keeps the first month as it is (for example, a full month was agreed). */
    public void keepAsItIs(Long workerId, LocalDate start, String reason) {
        Item item = require(workerId, start);
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("Say why it stays as it is.");
        }
        settings.save(new AppSetting(key(workerId, start), "kept"));
        auditService.record(workerId, "WORKER", workerId, "FIRST_MONTH_KEPT", "month=" + item.month()
                + (item.differencePaise() == null ? "" : "; difference=" + Money.format(item.differencePaise()))
                + "; reason=" + reason.strip());
    }

    static String key(Long workerId, LocalDate start) {
        return SETTING_PREFIX + workerId + ":" + start;
    }
}
