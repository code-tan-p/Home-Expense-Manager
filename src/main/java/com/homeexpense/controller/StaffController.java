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

    /** The tasks offered for every new worker. Each can be ticked per weekday, and more can be added. */
    static final List<String> DEFAULT_TASKS = List.of("Cook", "Clean", "Dishes", "Dusting");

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
                           List<String> warnings, TaskPlan tasks) {
    }

    /**
     * The tasks table of one worker. {@code columns}: the tasks. {@code plan}: {@code DAY|task} to times a day.
     * {@code tasks} and {@code days}: what is ticked in the simple view (a task is ticked when it is done on any day, a
     * day when anything is done on it). {@code defaults}: tasks that belong to the Maid job only and are shown or hidden
     * as the job changes on the Add staff page.
     */
    public record TaskPlan(List<String> columns, java.util.Map<String, Integer> plan, java.util.Set<String> tasks,
                           java.util.Set<String> days, java.util.Set<String> defaults, java.util.Map<String, Integer> times) {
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

    /** The Staff landing page: two big cards, one to look at the staff and one to add someone. */
    @GetMapping("/staff")
    public String home() {
        return "redirect:/staff/list";
    }

    /** Everyone who works (or worked) here, as cards. */
    @GetMapping("/staff/list")
    public String staff(jakarta.servlet.http.HttpSession session, Model model) {
        session.setAttribute("staffTab", "staff");
        LocalDate today = LocalDate.now(clock);
        List<StaffRow> rows = new ArrayList<>();
        for (Worker worker : workerService.listAllWorkers()) {
            boolean active = workerService.isActiveToday(worker.getId());
            if (!active) {
                continue;
            }
            java.util.Map<String, Integer> plan = currentPlan(worker.getId(), today);
            rows.add(new StaffRow(worker, active,
                    worker.getNotes() != null && !worker.getNotes().isBlank() ? worker.getNotes() : payText(worker, today),
                    currentDays(worker.getId(), today),
                    payService.primaryModelOn(worker.getId(), today).filter(m -> m == PaymentModel.MONTHLY_SALARY).isPresent(),
                    active ? settlementService.deactivationWarnings(worker.getId()) : List.of(),
                    taskPlan(plan, isMaid(worker), java.util.Set.of())));
        }
        model.addAttribute("page", "staff");
        model.addAttribute("rows", rows);
        model.addAttribute("types", workerService.listWorkerTypes());
        model.addAttribute("days", DayOfWeek.values());
        model.addAttribute("today", today);
        model.addAttribute("firstMonths", firstMonth.findAll());
        return "staff";
    }

    /** The page with the form for a new worker. */
    @GetMapping("/staff/add")
    public String addPage(Model model) {
        model.addAttribute("page", "staff");
        model.addAttribute("types", workerService.listWorkerTypes());
        model.addAttribute("choices", PayChoice.values());
        model.addAttribute("days", DayOfWeek.values());
        model.addAttribute("today", LocalDate.now(clock));
        // Nothing is ticked to start with. Only a Maid gets the default tasks, once a day Monday to Saturday; the page
        // does that when the job is chosen. Everyone else starts with no tasks and adds their own.
        model.addAttribute("tp", taskPlan(java.util.Map.of(), true, new java.util.LinkedHashSet<>(DEFAULT_TASKS)));
        return "staff-add";
    }

    /** One transaction: if the pay or schedule is rejected, the worker is not created either. */
    @PostMapping("/staff")
    @org.springframework.transaction.annotation.Transactional
    public String add(@RequestParam String name, @RequestParam(required = false) Long typeIdParam,
                      @RequestParam(required = false) String jobName, @RequestParam LocalDate start,
                      @RequestParam(required = false) String phone, @RequestParam(required = false) String payNote,
                      @RequestParam(required = false) List<DayOfWeek> days,
                      @RequestParam(required = false) List<String> taskNames,
                      @RequestParam java.util.Map<String, String> all, RedirectAttributes flash) {
        // The pay is a monthly amount.
        final PayChoice pay = PayChoice.MONTHLY_SALARY;
        // The type of worker is typed in; a new one is created the first time it is used.
        final String job = jobName == null || jobName.isBlank() ? "House help" : InputRules.limited(jobName.trim(), 50, "the type of worker");
        final Long typeId = typeIdParam != null ? typeIdParam
                : workerService.listWorkerTypes().stream().filter(t -> t.getName().equalsIgnoreCase(job))
                        .findFirst().orElseGet(() -> workerService.addWorkerType(job)).getId();
        // Reject anything wrong before anything is saved.
        name = InputRules.requireName(name);
        phone = InputRules.optionalPhone(phone);
        // What you pay is only a reminder, typed as you like (for example "5000 per month" or "50 per task").
        final String note = payNote == null || payNote.isBlank() ? null : InputRules.limited(payNote.trim(), 100, "the pay");
        InputRules.requireDate(start, LocalDate.now(clock));
        // Only a monthly salary is tied to weekdays. Everyone else can come on any day, so they are listed every day
        // and only the days they really came are marked.
        boolean grid = pay == PayChoice.MONTHLY_SALARY && taskNames != null;
        if (pay != PayChoice.MONTHLY_SALARY) {
            days = java.util.Arrays.asList(DayOfWeek.values());
        }
        // The days now belong to each task (Add work), not to the person.
        List<GridCell> cells = grid ? gridCells(taskNames, all) : List.of();
        var created = workerService.createWorker(new NewWorker(name, typeId, phone, note, start));
        Worker worker = created.worker();
        if (grid || (days != null && !days.isEmpty())) {
            List<NewScheduleEntry> entries = grid ? gridEntries(cells) : weekdayEntries(days);
            // The weekdays apply from the first of the starting month, so a monthly salary for someone who starts
            // partway through the month is prorated over that whole month's working days (CLAUDE.md section 9).
            // Only the days from the start date are expected and paid; earlier days are outside the employment.
            scheduleService.addScheduleVersion(worker.getId(), start.withDayOfMonth(1), entries, null);
        }
        flash.addFlashAttribute("ok", name + " was added.");
        if (!created.warnings().isEmpty()) {
            flash.addFlashAttribute("error", "Another worker already has this name. Check this is not a duplicate. "
                    + "Two people with one name are easy to mix up.");
        }
        return "redirect:/staff/list";
    }

    /** The last working day defaults to today but can be an earlier date. */
    @PostMapping("/staff/{id}/stop")
    public String stop(@PathVariable Long id, @RequestParam(required = false) LocalDate last, RedirectAttributes flash) {
        LocalDate lastDay = last == null ? LocalDate.now(clock) : InputRules.requireDate(last, LocalDate.now(clock));
        workerService.deactivate(id, lastDay, null);
        List<String> open = settlementService.deactivationWarnings(id);
        flash.addFlashAttribute("ok", workerService.getWorker(id).getName() + " is marked as no longer working here."
                + (open.isEmpty() ? "" : " Still open: " + String.join(" ", open)));
        return "redirect:/staff/list";
    }

    /** A different job for someone already added. A milkman is always paid by the litre, as when adding. */
    @PostMapping("/staff/{id}/job")
    public String changeJob(@PathVariable Long id, @RequestParam Long typeId, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        boolean milkman = workerService.listWorkerTypes().stream()
                .anyMatch(t -> t.getId().equals(typeId) && t.getName().toLowerCase().contains("milk"));
        boolean perLitre = payService.primaryModelOn(id, today).filter(m -> m == PaymentModel.PER_UNIT).isPresent();
        if (milkman && !perLitre) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "A milkman is paid by the litre, and this person is not paid that way. Their pay is not changed here.");
        }
        Worker worker = workerService.changeJob(id, typeId);
        flash.addFlashAttribute("ok", worker.getName() + " is now a " + worker.getWorkerType().getName() + ".");
        return "redirect:/staff/list";
    }

    /** A job that is not in the list, for example "Night guard". The built-in jobs stay as they are. */
    @PostMapping("/staff/jobs")
    public String addJob(@RequestParam String name, RedirectAttributes flash) {
        var type = workerService.addWorkerType(InputRules.limited(name, 50, "the job name"));
        flash.addFlashAttribute("ok", "\"" + type.getName() + "\" was added to the list of jobs.");
        return "redirect:/staff/add";
    }

    @PostMapping("/staff/{id}/restart")
    public String restart(@PathVariable Long id, @RequestParam(required = false) String returnTo, RedirectAttributes flash) {
        workerService.reactivate(id, LocalDate.now(clock));
        flash.addFlashAttribute("ok", workerService.getWorker(id).getName() + " is marked as working again.");
        return "reports".equals(returnTo) ? "redirect:/staff-reports" : "redirect:/staff/list";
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
        return "redirect:/staff/list";
    }

    /** New weekdays from a date. Days already recorded are never changed. */
    @PostMapping("/staff/{id}/days")
    public String changeDays(@PathVariable Long id, @RequestParam LocalDate from,
                             @RequestParam(required = false) List<DayOfWeek> days,
                             @RequestParam(required = false) List<String> taskNames,
                             @RequestParam java.util.Map<String, String> all, RedirectAttributes flash) {
        InputRules.requireDate(from, LocalDate.now(clock));
        List<NewScheduleEntry> entries;
        if (taskNames != null) {
            entries = gridEntries(gridCells(taskNames, all));
        } else if (days == null || days.isEmpty()) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "Choose at least one task on one day. To stop someone working, use 'No longer working'.");
        } else {
            entries = weekdayEntries(days);
        }
        scheduleService.addScheduleVersion(id, from, entries, null);
        flash.addFlashAttribute("ok", "New tasks and days saved from " + from + ".");
        return "redirect:/staff/list";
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

    /** One ticked cell of the tasks table: this task, on this weekday, this many times a day. */
    record GridCell(DayOfWeek day, String task, int times) {
    }

    /**
     * Reads the tasks table. The task names come in column order and each cell is a {@code times_DAY_column} field:
     * empty for "not that day", otherwise how many times a day (1 to 20).
     */
    static List<GridCell> gridCells(List<String> taskNames, java.util.Map<String, String> params) {
        List<GridCell> cells = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int column = 0; column < taskNames.size(); column++) {
            String task = taskNames.get(column) == null ? "" : taskNames.get(column).trim();
            if (task.isEmpty()) {
                continue;
            }
            task = InputRules.limited(task, 100, "the task name");
            if (!seen.add(task.toLowerCase())) {
                throw new com.homeexpense.exception.BusinessRuleException("The task '" + task + "' is listed twice.");
            }
            for (DayOfWeek day : DayOfWeek.values()) {
                String value = params.get("times_" + day.name() + "_" + column);
                if (value == null || value.isBlank()) {
                    continue;
                }
                int times;
                try {
                    times = Integer.parseInt(value.trim());
                } catch (NumberFormatException e) {
                    throw new com.homeexpense.exception.BusinessRuleException(
                            "How many times a day must be a whole number from 1 to 20.");
                }
                if (times < 1 || times > 20) {
                    throw new com.homeexpense.exception.BusinessRuleException(
                            "A task can be done between 1 and 20 times a day.");
                }
                cells.add(new GridCell(day, task, times));
            }
        }
        if (cells.isEmpty()) {
            throw new com.homeexpense.exception.BusinessRuleException(
                    "Choose at least one task on at least one day, otherwise this person will never show up on the Today screen.");
        }
        return cells;
    }

    private List<NewScheduleEntry> gridEntries(List<GridCell> cells) {
        java.util.Map<String, Long> ids = new java.util.HashMap<>();
        List<NewScheduleEntry> entries = new ArrayList<>();
        for (GridCell cell : cells) {
            Long taskId = ids.computeIfAbsent(cell.task().toLowerCase(), key -> catalogService.findOrAddTask(cell.task()).getId());
            entries.add(NewScheduleEntry.task(cell.day(), taskId, cell.times()));
        }
        return entries;
    }

    private List<NewScheduleEntry> weekdayEntries(List<DayOfWeek> days) {
        Long taskId = defaultTask().getId();
        return days.stream().map(day -> NewScheduleEntry.task(day, taskId)).toList();
    }

    /** What the worker is expected to do in a normal week: {@code DAY|task} to times a day, read from the next seven days. */
    private java.util.Map<String, Integer> currentPlan(Long workerId, LocalDate today) {
        java.util.Map<String, Integer> plan = new java.util.HashMap<>();
        for (int i = 0; i < 7; i++) {
            LocalDate date = today.plusDays(i);
            for (var entry : scheduleService.entriesOn(workerId, date)) {
                if (entry.getTask() != null) {
                    plan.put(date.getDayOfWeek().name() + "|" + entry.getTask().getName(), entry.getTimesPerDay());
                }
            }
        }
        return plan;
    }

    private static boolean isMaid(Worker worker) {
        return worker.getWorkerType().getName().toLowerCase().contains("maid");
    }

    private TaskPlan taskPlan(java.util.Map<String, Integer> plan, boolean withDefaults, java.util.Set<String> defaults) {
        java.util.Set<String> tasks = new java.util.HashSet<>();
        java.util.Set<String> days = new java.util.HashSet<>();
        java.util.Map<String, Integer> times = new java.util.HashMap<>();
        plan.forEach((key, value) -> {
            days.add(key.substring(0, key.indexOf('|')));
            String task = key.substring(key.indexOf('|') + 1);
            tasks.add(task);
            times.merge(task, value, Math::max);
        });
        return new TaskPlan(taskColumns(tasks, withDefaults), plan, tasks, days, defaults, times);
    }

    /**
     * The columns of the tasks table: the tasks already in the plan, the household's other tasks, and the default tasks
     * only when asked for (a Maid). Anyone else starts with no tasks.
     */
    private List<String> taskColumns(java.util.Set<String> inPlan, boolean withDefaults) {
        java.util.LinkedHashMap<String, String> names = new java.util.LinkedHashMap<>();
        if (withDefaults) {
            DEFAULT_TASKS.forEach(name -> names.put(name.toLowerCase(), name));
        }
        java.util.Set<String> defaultKeys = new java.util.HashSet<>();
        DEFAULT_TASKS.forEach(name -> defaultKeys.add(name.toLowerCase()));
        for (Task task : catalogService.activeTasks()) {
            String key = task.getName().toLowerCase();
            boolean used = inPlan.contains(task.getName());
            boolean hidden = DEFAULT_TASK.equalsIgnoreCase(task.getName()) || defaultKeys.contains(key);
            if (used || !hidden) {
                names.putIfAbsent(key, task.getName());
            }
        }
        inPlan.forEach(name -> names.putIfAbsent(name.toLowerCase(), name));
        return List.copyOf(names.values());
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
