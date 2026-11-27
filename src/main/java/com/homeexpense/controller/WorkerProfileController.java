package com.homeexpense.controller;

import java.time.Clock;
import java.time.YearMonth;

import java.time.LocalDate;

import java.util.List;

import com.homeexpense.dto.NewPayRate;
import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.AbsenceReason;
import com.homeexpense.model.AuditEvent;
import com.homeexpense.model.PayArrangement;
import com.homeexpense.model.PayRate;
import com.homeexpense.model.PaymentModel;
import com.homeexpense.model.RateType;
import com.homeexpense.service.AuditService;
import com.homeexpense.service.EarningsGuard;
import com.homeexpense.service.CalendarService;
import com.homeexpense.service.DailyWorkService;
import com.homeexpense.service.PayService;
import com.homeexpense.service.WorkerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * One worker's profile: contact details that can be edited, employment history, pay history (with the way of paying,
 * typing-mistake fixes and extra-work pay) and the full change history.
 */
@Controller
public class WorkerProfileController {

    /** Extra-work pay offered on the profile. Extra tasks need a task list, which the screens do not have yet. */
    static final List<RateType> EXTRA_TYPES = List.of(RateType.EXTRA_DAY, RateType.EXTRA_HOUR);

    /** A pay amount with what it is for, and whether a typing mistake in it can still be fixed. */
    public record RateRow(PayRate rate, String forText, boolean extra, boolean canFix, boolean canEnd) {
    }

    public record ArrangementRow(PayArrangement arrangement, String text) {
    }

    public record HistoryRow(AuditEvent event, String text) {
    }

    private final WorkerService workers;
    private final PayService payService;
    private final CalendarService calendar;
    private final Clock clock;
    private final DailyWorkService dailyWork;
    private final AuditService audit;
    private final EarningsGuard earningsGuard;

    public WorkerProfileController(WorkerService workers, PayService payService, CalendarService calendar, Clock clock,
                                   DailyWorkService dailyWork, AuditService audit, EarningsGuard earningsGuard) {
        this.audit = audit;
        this.earningsGuard = earningsGuard;
        this.dailyWork = dailyWork;
        this.calendar = calendar;
        this.clock = clock;
        this.workers = workers;
        this.payService = payService;
    }

    @GetMapping("/staff/{id}/profile")
    public String profile(@PathVariable Long id, Model model) {
        model.addAttribute("page", "staff");
        var worker = workers.getWorker(id);
        YearMonth month = YearMonth.now(clock);
        model.addAttribute("worker", worker);
        model.addAttribute("month", month);
        model.addAttribute("cal", calendar.month(worker, month));
        model.addAttribute("employment", workers.employmentHistory(id).reversed());
        LocalDate today = LocalDate.now(clock);
        model.addAttribute("rates", payService.rateHistory(id).reversed().stream()
                .map(rate -> new RateRow(rate, forText(rate.getRateType()), rate.getRateType().isAdditional(),
                        !earningsGuard.isRateUsedByEarnings(rate.getId()),
                        rate.getRateType().isAdditional() && (rate.getEffectiveTo() == null || rate.getEffectiveTo().isAfter(today))))
                .toList());
        model.addAttribute("arrangements", payService.arrangementHistory(id).reversed().stream()
                .map(a -> new ArrangementRow(a, modelText(a.getPrimaryModel()))).toList());
        boolean monthly = payService.primaryModelOn(id, today).filter(m -> m == PaymentModel.MONTHLY_SALARY).isPresent();
        model.addAttribute("extraAllowed", monthly && workers.isActiveToday(id));
        model.addAttribute("extraTypes", EXTRA_TYPES);
        model.addAttribute("history", audit.historyForWorker(id).reversed().stream()
                .filter(HistoryText::worthShowing).limit(200)
                .map(e -> new HistoryRow(e, HistoryText.describe(e))).toList());
        model.addAttribute("today", today);
        model.addAttribute("zone", clock.getZone());
        return "worker-profile";
    }

    /** Fixes a pay amount typed wrongly. Allowed only while no closed or worked-out pay uses it. */
    @PostMapping("/staff/{id}/rate/{rateId}/fix")
    public String fixRate(@PathVariable Long id, @PathVariable Long rateId, @RequestParam String amount, @RequestParam String reason,
                          RedirectAttributes flash) {
        PayRate rate = rateOf(id, rateId);
        String cleaned = InputRules.requireRupees(amount, "the right amount");
        String why = InputRules.limited(reason, 200, "the reason");
        if (why.isEmpty()) {
            throw new BusinessRuleException("Say why the amount was wrong.");
        }
        payService.correctRateAmount(rate.getId(), cleaned, why);
        flash.addFlashAttribute("ok", "Pay amount fixed. The old amount is kept in the change history.");
        return "redirect:/staff/" + id + "/profile";
    }

    /** Pay for extra work agreed with a salaried worker: a day-off day, or extra hours. */
    @PostMapping("/staff/{id}/extra")
    public String addExtra(@PathVariable Long id, @RequestParam RateType type, @RequestParam String amount,
                           @RequestParam LocalDate from, RedirectAttributes flash) {
        if (!EXTRA_TYPES.contains(type)) {
            throw new BusinessRuleException("Choose pay for a day off or pay per extra hour.");
        }
        InputRules.requireDate(from, LocalDate.now(clock));
        String cleaned = InputRules.requireRupees(amount, "the amount");
        payService.addRate(new NewPayRate(id, type, null, null, null, cleaned, from, null));
        flash.addFlashAttribute("ok", "Extra-work pay saved from " + from + ".");
        return "redirect:/staff/" + id + "/profile";
    }

    /** Ends an extra-work pay agreement. The main pay is changed on the Staff page instead. */
    @PostMapping("/staff/{id}/rate/{rateId}/end")
    public String endRate(@PathVariable Long id, @PathVariable Long rateId, @RequestParam LocalDate last, RedirectAttributes flash) {
        PayRate rate = rateOf(id, rateId);
        if (!rate.getRateType().isAdditional()) {
            throw new BusinessRuleException("The main pay cannot be ended here. Use Change pay on the Staff page.");
        }
        InputRules.requireDate(last, LocalDate.now(clock));
        payService.endRate(rate.getId(), last);
        flash.addFlashAttribute("ok", "Extra-work pay ends after " + last + ".");
        return "redirect:/staff/" + id + "/profile";
    }

    private PayRate rateOf(Long workerId, Long rateId) {
        return payService.rateHistory(workerId).stream().filter(r -> r.getId().equals(rateId)).findFirst()
                .orElseThrow(() -> new BusinessRuleException("That pay amount was not found for this worker."));
    }

    static String forText(RateType type) {
        return switch (type) {
            case MONTHLY_SALARY -> "per month";
            case PER_DAY -> "per day worked";
            case HOURLY -> "per hour";
            case PER_UNIT -> "per litre";
            case PER_TASK -> "per task";
            case PER_SHIFT -> "per shift";
            case EXTRA_DAY -> "for a day worked on a day off";
            case EXTRA_HOUR -> "per extra hour";
            case EXTRA_TASK -> "per extra task";
        };
    }

    static String modelText(PaymentModel model) {
        return switch (model) {
            case MONTHLY_SALARY -> "Monthly salary";
            case PER_DAY -> "Per day worked";
            case HOURLY -> "Per hour";
            case PER_UNIT -> "Per litre (milk)";
            case PER_TASK -> "Per task done";
            case PER_SHIFT -> "Per shift";
        };
    }

    @PostMapping("/staff/{id}/details")
    public String update(@PathVariable Long id, @RequestParam String name, @RequestParam(defaultValue = "") String phone,
                         @RequestParam(defaultValue = "") String notes, RedirectAttributes flash) {
        workers.updateDetails(id, InputRules.requireName(name), InputRules.optionalPhone(phone),
                InputRules.limited(notes, 500, "the notes"));
        flash.addFlashAttribute("ok", "Details saved.");
        return "redirect:/staff/" + id + "/profile";
    }

    /**
     * A holiday or leave for this worker only, for one day or a run of days (up to 31). It is recorded day by day, so
     * it shows on the calendar and in the pay exactly like a holiday marked on the Today screen. Days that are this
     * worker's regular days off are skipped, and days already recorded are left as they are.
     */
    @PostMapping("/staff/{id}/holiday")
    public String holiday(@PathVariable Long id, @RequestParam LocalDate from, @RequestParam(required = false) LocalDate to,
                          @RequestParam AbsenceReason kind, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        LocalDate last = to == null ? from : to;
        InputRules.requireDate(from, today);
        InputRules.requireDate(last, today);
        if (last.isBefore(from)) {
            throw new BusinessRuleException("The last day is before the first day.");
        }
        if (kind == AbsenceReason.UNAUTHORIZED_ABSENCE) {
            throw new BusinessRuleException("Choose Holiday or Leave. For a day they did not come, use the Today screen.");
        }
        if (from.plusDays(30).isBefore(last)) {
            throw new BusinessRuleException("Please add at most 31 days at a time.");
        }
        int recorded = 0;
        for (LocalDate day = from; !day.isAfter(last); day = day.plusDays(1)) {
            if (!workers.isEmployedOn(id, day)) {
                continue;
            }
            recorded += dailyWork.markWholeDay(id, day, kind, null).records().size();
        }
        flash.addFlashAttribute("ok", recorded == 0
                ? "Nothing was added: those days are regular days off or already recorded."
                : recorded + (recorded == 1 ? " day" : " days") + " saved as "
                        + (kind == AbsenceReason.HOUSEHOLD_HOLIDAY ? "holiday" : "leave") + ".");
        return "redirect:/staff/" + id + "/profile";
    }
}
