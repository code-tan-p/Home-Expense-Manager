package com.homeexpense.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.homeexpense.model.RoutineCheck;
import com.homeexpense.model.RoutineSlot;
import com.homeexpense.model.Worker;
import com.homeexpense.repository.RoutineCheckRepository;
import com.homeexpense.repository.RoutineSlotRepository;
import com.homeexpense.service.WorkerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** The Overview page: one card per worker, opening to show this month's shifts for each task. */
@Controller
public class DashboardController {

    /** Shifts came out of the shifts that have passed so far this month for one task. */
    /** {@code total}: shifts that were due (holidays left out). {@code holiday}: shifts given off. */
    public record TaskCount(String task, int came, int total, List<SlotCount> slots, int holiday) {
        public int missed() {
            return total - came;
        }

        /** Share of shifts came, 0 to 100, for the bar. */
        public int percent() {
            return total == 0 ? 0 : Math.round(came * 100f / total);
        }
    }

    /** One timing of a task (Morning, Evening...): shifts came out of shifts so far. */
    public record SlotCount(String name, int came, int total, int holiday) {
        public int missed() {
            return total - came;
        }
    }

    /**
     * One worker. {@code dayNote}: a short message for the picked day when there are no ticks to show (not started yet,
     * nothing recorded); otherwise null and {@code dayRows} holds the saved ticks, shown read-only.
     */
    public record WorkerCard(Worker worker, List<TaskCount> tasks, String dayNote,
                             List<com.homeexpense.service.RoutineService.TaskRow> dayRows, String monthNote, String startedNote) {
    }

    private final WorkerService workers;
    private final RoutineSlotRepository slots;
    private final RoutineCheckRepository checks;
    private final Clock clock;
    private final com.homeexpense.service.RoutineService routine;

    public DashboardController(WorkerService workers, RoutineSlotRepository slots, RoutineCheckRepository checks, Clock clock,
                               com.homeexpense.service.RoutineService routine) {
        this.routine = routine;
        this.workers = workers;
        this.slots = slots;
        this.checks = checks;
        this.clock = clock;
    }

    @GetMapping("/overview")
    public String overview(@RequestParam(required = false) YearMonth month, @RequestParam(required = false) LocalDate date,
                           @RequestParam(defaultValue = "day") String view, @RequestParam(required = false) Integer year,
                           Model model) {
        LocalDate today = LocalDate.now(clock);
        LocalDate day = date == null ? today : date;
        YearMonth shown = month != null ? month : YearMonth.from(day);
        // counts are final at midnight: only days that have ended are counted, so today joins the totals tomorrow
        LocalDate yesterday = today.minusDays(1);
        LocalDate last = shown.atEndOfMonth().isAfter(yesterday) ? yesterday : shown.atEndOfMonth();
        MiniCalendar.addTo(model, shown, today, day);
        List<WorkerCard> cards = new ArrayList<>();
        List<WorkerCard> removedCards = new ArrayList<>();
        boolean byMonth = "month".equals(view);
        LocalDate periodFrom = byMonth ? shown.atDay(1) : day;
        LocalDate periodTo = byMonth ? shown.atEndOfMonth() : day;
        for (Worker worker : workers.listAllWorkers()) {
            Long id = worker.getId();
            boolean activeNow = workers.isActiveToday(id);
            // someone removed shows only for a day or month they were working here, and only in their own list
            if (!activeNow && workers.employmentHistory(id).stream().noneMatch(e -> !e.getStartDate().isAfter(periodTo)
                    && (e.getEndDate() == null || !e.getEndDate().isBefore(periodFrom)))) {
                continue;
            }
            LocalDate started = workers.employmentHistory(id).stream().map(e -> e.getStartDate())
                    .min(java.util.Comparator.naturalOrder()).orElse(shown.atDay(1));
            // Month view: not started yet this month, or started partway through it
            String monthNote = started.isAfter(shown.atEndOfMonth()) ? worker.getName() + " had not started working yet." : null;
            String startedNote = started.isAfter(shown.atDay(1)) && !started.isAfter(shown.atEndOfMonth())
                    ? "Started from " + started.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH))
                    : null;
            LocalDate from = started.isAfter(shown.atDay(1)) ? started : shown.atDay(1);
            List<RoutineSlot> workerSlots = slots.findByWorkerIdOrderByIdAsc(id);
            Map<String, Boolean> saved = new HashMap<>();
            java.util.Set<String> off = new java.util.HashSet<>();
            for (RoutineCheck c : checks.findForWorkerBetween(id, shown.atDay(1), last)) {
                saved.put(c.getSlot().getId() + "|" + c.getWorkDate(), c.isDone());
                if (c.isHoliday()) {
                    off.add(c.getSlot().getId() + "|" + c.getWorkDate());
                }
            }
            Map<String, Map<String, int[]>> perTask = new TreeMap<>();
            for (RoutineSlot slot : workerSlots) {
                if (slot.getToDate() == null || !slot.getToDate().isBefore(shown.atDay(1))) {
                    perTask.computeIfAbsent(slot.getTask().getName(), k -> new java.util.LinkedHashMap<>())
                            .computeIfAbsent(slot.getName(), k -> new int[3]);
                }
            }
            for (LocalDate d = from; !d.isAfter(last); d = d.plusDays(1)) {
                for (RoutineSlot slot : workerSlots) {
                    // every shift counts from the 1st of the month until the timing is removed
                    if (slot.getToDate() != null && d.isAfter(slot.getToDate())) {
                        continue;
                    }
                    if (!slot.worksOn(d.getDayOfWeek())) {
                        continue;
                    }
                    Boolean done = saved.get(slot.getId() + "|" + d);
                    int[] c = perTask.computeIfAbsent(slot.getTask().getName(), k -> new java.util.LinkedHashMap<>())
                            .computeIfAbsent(slot.getName(), k -> new int[3]);
                    // a holiday is neither came nor missed
                    if (off.contains(slot.getId() + "|" + d)) {
                        c[2]++;
                        continue;
                    }
                    c[1]++;
                    if (Boolean.TRUE.equals(done)) {
                        c[0]++;
                    }
                }
            }
            List<TaskCount> tasks = new ArrayList<>();
            perTask.forEach((task, bySlot) -> {
                List<SlotCount> slotCounts = new ArrayList<>();
                int came = 0;
                int total = 0;
                int holiday = 0;
                for (var e : bySlot.entrySet()) {
                    slotCounts.add(new SlotCount(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]));
                    came += e.getValue()[0];
                    total += e.getValue()[1];
                    holiday += e.getValue()[2];
                }
                tasks.add(new TaskCount(task, came, total, slotCounts, holiday));
            });
            if (monthNote != null) {
                tasks.clear();
            }
            WorkerCard base = dayCard(worker, tasks, day, today);
            (activeNow ? cards : removedCards).add(new WorkerCard(worker, tasks, base.dayNote(), base.dayRows(), monthNote, startedNote));
        }
        model.addAttribute("page", "overview");
        model.addAttribute("month", shown);
        model.addAttribute("previous", shown.minusMonths(1));
        model.addAttribute("next", shown.plusMonths(1));
        model.addAttribute("cards", cards);
        model.addAttribute("removedCards", removedCards);
        model.addAttribute("day", day);
        model.addAttribute("dayPicked", date != null);
        // Day or Month: which calendar is shown and what the cards show
        boolean monthView = "month".equals(view);
        int pickerYear = year != null ? year : shown.getYear();
        List<YearMonth> months = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            months.add(YearMonth.of(pickerYear, m));
        }
        model.addAttribute("monthView", monthView);
        model.addAttribute("pickerYear", pickerYear);
        model.addAttribute("pickerMonths", months);
        model.addAttribute("thisMonth", YearMonth.from(today));
        // the month still going: totals are final up to yesterday
        model.addAttribute("recordedTill", shown.equals(YearMonth.from(today))
                ? (today.getDayOfMonth() == 1 ? "Nothing recorded yet this month"
                   : "Recorded till " + yesterday.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.ENGLISH)))
                : null);
        return "overview";
    }

    /** What the picked day says for one worker: not started, still to come, nothing recorded, or the saved ticks. */
    private WorkerCard dayCard(Worker worker, List<TaskCount> tasks, LocalDate day, LocalDate today) {
        LocalDate started = workers.employmentHistory(worker.getId()).stream().map(e -> e.getStartDate())
                .min(java.util.Comparator.naturalOrder()).orElse(null);
        if (started != null && day.isBefore(started)) {
            return new WorkerCard(worker, tasks, worker.getName() + " had not started working yet.", List.of(), null, null);
        }
        var rowsOn = routine.tasksOn(worker.getId(), day);
        if (com.homeexpense.service.RoutineService.holidayDay(rowsOn)) {
            return new WorkerCard(worker, tasks, "Holiday — " + worker.getName() + (day.isAfter(today) ? " has" : " had") + " the day off.",
                    List.of(), null, null);
        }
        if (day.isAfter(today)) {
            return new WorkerCard(worker, tasks, "This day has not come yet.", List.of(), null, null);
        }
        var rows = routine.tasksOn(worker.getId(), day);
        boolean anySaved = rows.stream().anyMatch(r -> r.slots().stream().anyMatch(sv -> sv.done() != null));
        if (!anySaved) {
            return new WorkerCard(worker, tasks, "Work has not been recorded for this day.", List.of(), null, null);
        }
        return new WorkerCard(worker, tasks, null, rows, null, null);
    }
}
