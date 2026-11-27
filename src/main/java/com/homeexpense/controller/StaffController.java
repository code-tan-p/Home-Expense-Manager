package com.homeexpense.controller;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.homeexpense.dto.NewPayRate;
import com.homeexpense.dto.NewScheduleEntry;
import com.homeexpense.dto.NewWorker;
import com.homeexpense.model.PayRate;
import com.homeexpense.model.PaymentModel;
import com.homeexpense.model.Task;
import com.homeexpense.model.Worker;
import com.homeexpense.service.CatalogService;
import com.homeexpense.service.PayService;
import com.homeexpense.service.ScheduleService;
import com.homeexpense.service.WorkerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** The "Staff" screen: see everyone, add a worker with pay and weekdays in one form. */
@Controller
public class StaffController {

    static final String DEFAULT_TASK = "Daily work";

    /** The pay choices offered in the form, with plain-language names. */
    public enum PayChoice {
        MONTHLY_SALARY("Monthly salary", "per month", PaymentModel.MONTHLY_SALARY),
        PER_DAY("Per day worked", "per day", PaymentModel.PER_DAY),
        HOURLY("Per hour", "per hour", PaymentModel.HOURLY),
        PER_UNIT("Per litre (milk)", "per litre", PaymentModel.PER_UNIT),
        PER_TASK("Per task done", "per task", PaymentModel.PER_TASK);

        private final String label;
        private final String unit;
        private final PaymentModel model;

        PayChoice(String label, String unit, PaymentModel model) {
            this.label = label;
            this.unit = unit;
            this.model = model;
        }

        public String getLabel() {
            return label;
        }

        public String getUnit() {
            return unit;
        }
    }

    /** {@code warnings}: money still open for the worker, shown before they are marked as no longer working. */
    public record StaffRow(Worker worker, boolean active, String payText, java.util.Set<DayOfWeek> days, boolean monthly,
                           List<String> warnings) {
    }

    private final WorkerService workerService;
    private final PayService payService;
    private final ScheduleService scheduleService;
    private final CatalogService catalogService;
    private final com.homeexpense.service.SettlementService settlementService;
    private final com.homeexpense.service.FirstMonthCheckService firstMonth;
    private final Clock clock;

    public StaffController(WorkerService workerService, PayService payService, ScheduleService scheduleService,
                           CatalogService catalogService, com.homeexpense.service.SettlementService settlementService,
                           com.homeexpense.service.FirstMonthCheckService firstMonth, Clock clock) {
        this.firstMonth = firstMonth;
        this.settlementService = settlementService;
        this.workerService = workerService;
        this.payService = payService;
        this.scheduleService = scheduleService;
        this.catalogService = catalogService;
        this.clock = clock;
    }

    @GetMapping("/staff")
    public String staff(Model model) {
        LocalDate today = LocalDate.now(clock);
        List<StaffRow> rows = new ArrayList<>();
        for (Worker worker : workerService.listAllWorkers()) {
            boolean active = workerService.isActiveToday(worker.getId());
            rows.add(new StaffRow(worker, active, payText(worker, today),
                    currentDays(worker.getId(), today),
                    payService.primaryModelOn(worker.getId(), today).filter(m -> m == PaymentModel.MONTHLY_SALARY).isPresent(),
                    active ? settlementService.deactivationWarnings(worker.getId()) : List.of()));
        }
        model.addAttribute("page", "staff");
        model.addAttribute("rows", rows);
        model.addAttribute("types", workerService.listWorkerTypes());
        model.addAttribute("choices", PayChoice.values());
        model.addAttribute("days", DayOfWeek.values());
        model.addAttribute("today", today);
        model.addAttribute("firstMonths", firstMonth.findAll());
        return "staff";
    }

    /** One transaction: if the pay or schedule is rejected, the worker is not created either. */
    @PostMapping("/staff")
    @org.springframework.transaction.annotation.Transactional
    public String add(@RequestParam String name, @RequestParam Long typeId, @RequestParam LocalDate start,
                      @RequestParam(required = false) String phone, @RequestParam PayChoice pay, @RequestParam String rate,
                      @RequestParam(required = false) List<DayOfWeek> days, RedirectAttributes flash) {
        // Reject anything wrong before anything is saved.
        name = InputRules.requireName(name);
        phone = InputRules.optionalPhone(phone);
        rate = InputRules.requireRupees(rate, "the pay amount");
        InputRules.requireDate(start, LocalDate.now(clock));
        // Only a monthly salary is tied to weekdays. Everyone else can come on any day, so they are listed every day
        // and only the days they really came are marked.
        if (pay != PayChoice.MONTHLY_SALARY) {
            days = java.util.Arrays.asList(DayOfWeek.values());
        } else if (days == null || days.isEmpty()) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "Tick at least one weekday, otherwise this person will never show up on the Today screen.");
        }
        boolean milkman = workerService.listWorkerTypes().stream()
                .anyMatch(t -> t.getId().equals(typeId) && t.getName().toLowerCase().contains("milk"));
        if (milkman && pay != PayChoice.PER_UNIT) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "A milkman is paid by the litre. Choose 'Per litre (milk)' and enter the price of one litre.");
        }
        var created = workerService.createWorker(new NewWorker(name, typeId, phone, null, start));
        Worker worker = created.worker();
        payService.setPrimaryModel(worker.getId(), pay.model, start);
        String unit = pay.model == PaymentModel.PER_UNIT ? "litre" : null;
        payService.addRate(new NewPayRate(worker.getId(), pay.model.rateType(), null, null, unit, rate, start, null));
        if (days != null && !days.isEmpty()) {
            Long taskId = defaultTask().getId();
            List<NewScheduleEntry> entries = days.stream().map(day -> NewScheduleEntry.task(day, taskId)).toList();
            // The weekdays apply from the first of the starting month, so a monthly salary for someone who starts
            // partway through the month is prorated over that whole month's working days (REQUIREMENTS.md section 9).
            // Only the days from the start date are expected and paid; earlier days are outside the employment.
            scheduleService.addScheduleVersion(worker.getId(), start.withDayOfMonth(1), entries, null);
        }
        flash.addFlashAttribute("ok", name + " was added.");
        if (!created.warnings().isEmpty()) {
            flash.addFlashAttribute("error", "Another worker already has this name. Check this is not a duplicate. "
                    + "Two people with one name are easy to mix up.");
        }
        return "redirect:/staff";
    }

    /** The last working day defaults to today but can be an earlier date. */
    @PostMapping("/staff/{id}/stop")
    public String stop(@PathVariable Long id, @RequestParam(required = false) LocalDate last, RedirectAttributes flash) {
        LocalDate lastDay = last == null ? LocalDate.now(clock) : InputRules.requireDate(last, LocalDate.now(clock));
        workerService.deactivate(id, lastDay, null);
        List<String> open = settlementService.deactivationWarnings(id);
        flash.addFlashAttribute("ok", workerService.getWorker(id).getName() + " is marked as no longer working here."
                + (open.isEmpty() ? "" : " Still open: " + String.join(" ", open)));
        return "redirect:/staff";
    }

    /** A job that is not in the list, for example "Night guard". The built-in jobs stay as they are. */
    @PostMapping("/staff/jobs")
    public String addJob(@RequestParam String name, RedirectAttributes flash) {
        var type = workerService.addWorkerType(InputRules.limited(name, 50, "the job name"));
        flash.addFlashAttribute("ok", "\"" + type.getName() + "\" was added to the list of jobs.");
        return "redirect:/staff";
    }

    @PostMapping("/staff/{id}/restart")
    public String restart(@PathVariable Long id, RedirectAttributes flash) {
        workerService.reactivate(id, LocalDate.now(clock));
        flash.addFlashAttribute("ok", workerService.getWorker(id).getName() + " is marked as working again.");
        return "redirect:/staff";
    }

    /** A raise (or cut): a new rate from a date. Earlier months keep the old rate. */
    @PostMapping("/staff/{id}/pay")
    public String changePay(@PathVariable Long id, @RequestParam String rate, @RequestParam LocalDate from,
                            RedirectAttributes flash) {
        InputRules.requireDate(from, LocalDate.now(clock));
        rate = InputRules.requireRupees(rate, "the new pay amount");
        PaymentModel model = payService.primaryModelOn(id, from)
                .orElseThrow(() -> new com.homeexpense.exception.BusinessRuleException("No pay is set for that date."));
        String unit = model == PaymentModel.PER_UNIT ? "litre" : null;
        payService.addRate(new NewPayRate(id, model.rateType(), null, null, unit, rate, from, null));
        flash.addFlashAttribute("ok", "New pay saved from " + from + ".");
        return "redirect:/staff";
    }

    /** New weekdays from a date. Days already recorded are never changed. */
    @PostMapping("/staff/{id}/days")
    public String changeDays(@PathVariable Long id, @RequestParam LocalDate from,
                             @RequestParam(required = false) List<DayOfWeek> days, RedirectAttributes flash) {
        InputRules.requireDate(from, LocalDate.now(clock));
        if (days == null || days.isEmpty()) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "Tick at least one weekday. To stop someone working, use 'No longer working'.");
        }
        Long taskId = defaultTask().getId();
        List<NewScheduleEntry> entries = days.stream().map(day -> NewScheduleEntry.task(day, taskId)).toList();
        scheduleService.addScheduleVersion(id, from, entries, null);
        flash.addFlashAttribute("ok", "New weekdays saved from " + from + ".");
        return "redirect:/staff";
    }

    /** The weekdays the worker is expected on, read from the schedule for the next seven days. */
    private java.util.Set<DayOfWeek> currentDays(Long workerId, LocalDate today) {
        java.util.Set<DayOfWeek> days = java.util.EnumSet.noneOf(DayOfWeek.class);
        for (int i = 0; i < 7; i++) {
            LocalDate date = today.plusDays(i);
            if (!scheduleService.entriesOn(workerId, date).isEmpty()) {
                days.add(date.getDayOfWeek());
            }
        }
        return days;
    }

    private Task defaultTask() {
        return catalogService.activeTasks().stream()
                .filter(task -> DEFAULT_TASK.equalsIgnoreCase(task.getName()))
                .findFirst()
                .orElseGet(() -> catalogService.addTask(DEFAULT_TASK));
    }

    private String payText(Worker worker, LocalDate today) {
        return payService.primaryModelOn(worker.getId(), today)
                .flatMap(model -> payService.primaryRateFor(worker.getId(), today, null, null))
                .map(resolved -> describe(resolved.rate()))
                .orElse("No pay set yet");
    }

    private static String describe(PayRate rate) {
        String per = switch (rate.getRateType()) {
            case MONTHLY_SALARY -> "a month";
            case PER_DAY -> "a day";
            case HOURLY -> "an hour";
            case PER_UNIT -> "per litre (pay depends on litres delivered)";
            case PER_TASK -> "per task";
            default -> rate.getRateType().name().toLowerCase().replace('_', ' ');
        };
        return com.homeexpense.money.Money.format(rate.getAmountPaise()) + " " + per;
    }
}
