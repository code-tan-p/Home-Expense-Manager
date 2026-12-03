package com.homeexpense.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.EmploymentPeriod;
import com.homeexpense.model.RoutineCheck;
import com.homeexpense.model.RoutineSlot;
import com.homeexpense.model.Task;
import com.homeexpense.model.Worker;
import com.homeexpense.repository.RoutineCheckRepository;
import com.homeexpense.repository.RoutineSlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A worker's routine: the tasks they do and the timings each one happens at (Morning, Evening, ...), with a tick per
 * timing per day. It is a record only and is never used to work out pay. A timing that is taken away gets an end date,
 * so earlier days still show it; one that was never ticked is simply removed.
 */
@Service
@Transactional
public class RoutineService {

    static final String ENTITY = "ROUTINE";
    static final int MAX_TIMINGS = 12;

    /** A timing on a day. {@code done} is null when nothing was saved for that day yet; {@code holiday} for a day off. */
    public record SlotView(RoutineSlot slot, Boolean done, boolean holiday) {
        public SlotView(RoutineSlot slot, Boolean done) {
            this(slot, done, false);
        }
    }

    /** True when every timing of every task that day is a holiday. */
    public static boolean holidayDay(List<TaskRow> rows) {
        return !rows.isEmpty() && rows.stream().allMatch(r -> r.slots().stream().allMatch(SlotView::holiday));
    }

    /** One task of the worker with its timings. */
    public record TaskRow(Task task, List<SlotView> slots) {
    }

    private final RoutineSlotRepository slots;
    private final RoutineCheckRepository checks;
    private final WorkerService workers;
    private final CatalogService catalog;
    private final AuditService audit;
    private final Clock clock;

    public RoutineService(RoutineSlotRepository slots, RoutineCheckRepository checks, WorkerService workers,
                          CatalogService catalog, AuditService audit, Clock clock) {
        this.slots = slots;
        this.checks = checks;
        this.workers = workers;
        this.catalog = catalog;
        this.audit = audit;
        this.clock = clock;
    }

    /** The worker's tasks and timings that apply on a date, each with its saved tick (or null). */
    @Transactional(readOnly = true)
    public List<TaskRow> tasksOn(Long workerId, LocalDate date) {
        List<RoutineSlot> onDate = slots.findByWorkerIdOrderByIdAsc(workerId).stream().filter(s -> s.appliesOn(date)).toList();
        Map<Long, Boolean> saved = new HashMap<>();
        java.util.Set<Long> off = new java.util.HashSet<>();
        if (!onDate.isEmpty()) {
            checks.findBySlotIdInAndWorkDate(onDate.stream().map(RoutineSlot::getId).toList(), date)
                    .forEach(c -> {
                        saved.put(c.getSlot().getId(), c.isDone());
                        if (c.isHoliday()) {
                            off.add(c.getSlot().getId());
                        }
                    });
        }
        Map<Long, List<SlotView>> byTask = new LinkedHashMap<>();
        Map<Long, Task> tasks = new HashMap<>();
        onDate.stream().sorted(Comparator.comparingInt(RoutineSlot::getSortOrder).thenComparing(RoutineSlot::getId)).forEach(s -> {
            tasks.put(s.getTask().getId(), s.getTask());
            byTask.computeIfAbsent(s.getTask().getId(), k -> new ArrayList<>()).add(new SlotView(s, saved.get(s.getId()), off.contains(s.getId())));
        });
        return byTask.entrySet().stream()
                .map(e -> new TaskRow(tasks.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparing(row -> row.task().getName().toLowerCase()))
                .toList();
    }

    /** After a worker's start date changes, the timings that began on the old start date begin on the new one. */
    public void moveStart(Long workerId, LocalDate oldStart, LocalDate newStart) {
        for (RoutineSlot slot : slots.findByWorkerIdOrderByIdAsc(workerId)) {
            if (slot.getFromDate().equals(oldStart)) {
                slot.moveFrom(newStart);
                slots.save(slot);
            }
        }
    }

    /** Days of the month that have anything saved, for the small calendar. */
    @Transactional(readOnly = true)
    public Set<LocalDate> savedDays(Long workerId, LocalDate from, LocalDate to) {
        return Set.copyOf(checks.datesWithChecks(workerId, from, to));
    }

    /**
     * Saves each timing of a day as one of: "came", "missed", "holiday" or "" (not saved, any saved mark is cleared).
     * A day still to come can only be given a holiday.
     */
    public int saveDay(Long workerId, LocalDate date, Map<Long, String> states) {
        Worker worker = workers.getWorker(workerId);
        if (date == null) {
            throw new BusinessRuleException("Choose a date.");
        }
        boolean future = date.isAfter(LocalDate.now(clock));
        if (!workers.isEmployedOn(workerId, date) && !(future && workers.isActiveToday(workerId))) {
            throw new BusinessRuleException(worker.getName() + " was not working here on " + date + ".");
        }
        List<RoutineSlot> onDate = slots.findByWorkerIdOrderByIdAsc(workerId).stream().filter(s -> s.appliesOn(date)).toList();
        if (onDate.isEmpty()) {
            throw new BusinessRuleException("No work is set up for " + worker.getName() + " on that day. Use Add work first.");
        }
        int changed = 0;
        for (RoutineSlot slot : onDate) {
            String state = states.getOrDefault(slot.getId(), "");
            if (!state.isEmpty() && !state.equals("came") && !state.equals("missed") && !state.equals("holiday")) {
                state = "";
            }
            if (future && (state.equals("came") || state.equals("missed"))) {
                throw new BusinessRuleException(date + " is still to come. Only a holiday can be marked ahead.");
            }
            RoutineCheck existing = checks.findBySlotIdAndWorkDate(slot.getId(), date).orElse(null);
            String before = existing == null ? "" : existing.isHoliday() ? "holiday" : existing.isDone() ? "came" : "missed";
            if (before.equals(state)) {
                continue;
            }
            if (state.isEmpty()) {
                checks.delete(existing);
            } else {
                RoutineCheck check = existing != null ? existing : new RoutineCheck(slot, date, false, clock.instant());
                if (state.equals("holiday")) {
                    check.setHoliday(clock.instant());
                } else {
                    check.set(state.equals("came"), clock.instant());
                }
                checks.save(check);
            }
            changed++;
            audit.record(workerId, ENTITY, slot.getId(), "CHECK", date + " " + slot.getTask().getName() + " "
                    + slot.getName() + ": " + (state.isEmpty() ? "cleared" : state));
        }
        return changed;
    }

    /** Gives the worker a new task with its timings. A task the worker already has is edited, not added again. */
    public Task addWork(Long workerId, String taskName, List<String> timings) {
        return addWork(workerId, taskName, timings, null);
    }

    /** As above, done only on the given weekdays (null or all seven: every day). */
    public Task addWork(Long workerId, String taskName, List<String> timings, java.util.Collection<java.time.DayOfWeek> days) {
        Worker worker = workers.getWorker(workerId);
        String name = WorkerService.requireText(taskName, "Enter the name of the work, for example Cook.", 100);
        List<String> clean = cleanTimings(timings);
        if (clean.isEmpty()) {
            throw new BusinessRuleException("Add at least one timing, for example Morning.");
        }
        Task task = catalog.findOrAddTask(name);
        if (slots.findByWorkerIdOrderByIdAsc(workerId).stream().anyMatch(s -> s.isActive() && s.getTask().getId().equals(task.getId()))) {
            throw new BusinessRuleException(worker.getName() + " already has " + task.getName()
                    + ". Change its timings with Edit tasks.");
        }
        LocalDate from = startOf(workerId);
        int order = 0;
        for (String timing : clean) {
            RoutineSlot fresh = new RoutineSlot(worker, task, timing, order++, from, clock.instant());
            fresh.setDays(daysText(days));
            RoutineSlot slot = slots.save(fresh);
            audit.record(workerId, ENTITY, slot.getId(), "ADD", task.getName() + ": " + timing
                    + (slot.getDays() == null ? "" : " on " + slot.getDays()));
        }
        return task;
    }

    public void addTiming(Long workerId, Long taskId, String timing) {
        Worker worker = workers.getWorker(workerId);
        List<RoutineSlot> mine = activeFor(workerId, taskId);
        if (mine.isEmpty()) {
            throw new BusinessRuleException("That work is not set up for " + worker.getName() + ".");
        }
        String name = cleanTiming(timing);
        requireFree(mine, name, null);
        int order = mine.stream().mapToInt(RoutineSlot::getSortOrder).max().orElse(0) + 1;
        if (mine.size() >= MAX_TIMINGS) {
            throw new BusinessRuleException("A task can have at most " + MAX_TIMINGS + " timings.");
        }
        RoutineSlot fresh = new RoutineSlot(worker, mine.getFirst().getTask(), name, order, startOf(workerId), clock.instant());
        fresh.setDays(mine.getFirst().getDays());
        RoutineSlot slot = slots.save(fresh);
        audit.record(workerId, ENTITY, slot.getId(), "ADD", slot.getTask().getName() + ": " + name);
    }

    public void renameTiming(Long workerId, Long slotId, String timing) {
        RoutineSlot slot = ownSlot(workerId, slotId);
        String name = cleanTiming(timing);
        requireFree(activeFor(workerId, slot.getTask().getId()), name, slot.getId());
        String before = slot.getName();
        slot.rename(name);
        slots.save(slot);
        audit.record(workerId, ENTITY, slotId, "RENAME", slot.getTask().getName() + ": " + before + " -> " + name);
    }

    public void deleteTiming(Long workerId, Long slotId) {
        RoutineSlot slot = ownSlot(workerId, slotId);
        if (activeFor(workerId, slot.getTask().getId()).size() <= 1) {
            throw new BusinessRuleException("This is the only timing of " + slot.getTask().getName()
                    + ". Delete the whole task instead.");
        }
        end(slot);
    }

    /** New weekdays for a task: every one of its timings. */
    public void setTaskDays(Long workerId, Long taskId, java.util.Collection<java.time.DayOfWeek> days) {
        List<RoutineSlot> mine = activeFor(workerId, taskId);
        if (mine.isEmpty()) {
            throw new BusinessRuleException("That work is not set up for this person.");
        }
        String text = daysText(days);
        for (RoutineSlot slot : mine) {
            slot.setDays(text);
            slots.save(slot);
        }
        audit.record(workerId, ENTITY, mine.getFirst().getId(), "DAYS",
                mine.getFirst().getTask().getName() + ": " + (text == null ? "every day" : text));
    }

    /** The tasks a worker has now, whatever the weekday, for the worker page. */
    @Transactional(readOnly = true)
    public List<TaskRow> currentTasks(Long workerId) {
        Map<Long, List<SlotView>> byTask = new LinkedHashMap<>();
        Map<Long, Task> tasks = new HashMap<>();
        slots.findByWorkerIdOrderByIdAsc(workerId).stream().filter(RoutineSlot::isActive)
                .sorted(Comparator.comparingInt(RoutineSlot::getSortOrder).thenComparing(RoutineSlot::getId)).forEach(s -> {
                    tasks.put(s.getTask().getId(), s.getTask());
                    byTask.computeIfAbsent(s.getTask().getId(), k -> new ArrayList<>()).add(new SlotView(s, null));
                });
        return byTask.entrySet().stream()
                .map(e -> new TaskRow(tasks.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparing(row -> row.task().getName().toLowerCase()))
                .toList();
    }

    /** "MONDAY,TUESDAY" for some days; null for every day. At least one day is needed. */
    private static String daysText(java.util.Collection<java.time.DayOfWeek> days) {
        if (days == null) {
            return null;
        }
        if (days.isEmpty()) {
            throw new BusinessRuleException("Tick at least one day the work is done on.");
        }
        java.util.Set<java.time.DayOfWeek> set = java.util.EnumSet.copyOf(days);
        if (set.size() == 7) {
            return null;
        }
        return set.stream().map(Enum::name).collect(java.util.stream.Collectors.joining(","));
    }

    public void deleteTask(Long workerId, Long taskId) {
        List<RoutineSlot> mine = activeFor(workerId, taskId);
        if (mine.isEmpty()) {
            throw new BusinessRuleException("That work is not set up for this person.");
        }
        mine.forEach(this::end);
    }

    // ---------------------------------------------------------------- helpers

    private void end(RoutineSlot slot) {
        LocalDate today = LocalDate.now(clock);
        String what = slot.getTask().getName() + ": " + slot.getName();
        if (checks.existsBySlotId(slot.getId())) {
            LocalDate last = today.minusDays(1);
            slot.endOn(last.isBefore(slot.getFromDate()) ? slot.getFromDate() : last);
            slots.save(slot);
            audit.record(slot.getWorker().getId(), ENTITY, slot.getId(), "END", what);
        } else {
            audit.record(slot.getWorker().getId(), ENTITY, slot.getId(), "REMOVE", what);
            slots.delete(slot);
        }
    }

    private List<RoutineSlot> activeFor(Long workerId, Long taskId) {
        return slots.findByWorkerIdOrderByIdAsc(workerId).stream()
                .filter(s -> s.isActive() && s.getTask().getId().equals(taskId)).toList();
    }

    private RoutineSlot ownSlot(Long workerId, Long slotId) {
        RoutineSlot slot = slots.findById(slotId).orElseThrow(() -> new BusinessRuleException("That timing was not found."));
        if (!slot.getWorker().getId().equals(workerId) || !slot.isActive()) {
            throw new BusinessRuleException("That timing was not found.");
        }
        return slot;
    }

    private static void requireFree(List<RoutineSlot> mine, String name, Long except) {
        if (mine.stream().anyMatch(s -> !s.getId().equals(except) && s.getName().equalsIgnoreCase(name))) {
            throw new BusinessRuleException("There is already a timing called '" + name + "'.");
        }
    }

    private static String cleanTiming(String timing) {
        return WorkerService.requireText(timing, "Type a timing, for example Morning.", 40);
    }

    private static List<String> cleanTimings(List<String> timings) {
        List<String> clean = new ArrayList<>();
        if (timings != null) {
            for (String timing : timings) {
                if (timing == null || timing.isBlank()) {
                    continue;
                }
                String name = cleanTiming(timing);
                if (clean.stream().noneMatch(name::equalsIgnoreCase)) {
                    clean.add(name);
                }
            }
        }
        if (clean.size() > MAX_TIMINGS) {
            throw new BusinessRuleException("A task can have at most " + MAX_TIMINGS + " timings.");
        }
        return clean;
    }

    /** New timings count from the day the worker first started, so earlier days can be filled in too. */
    private LocalDate startOf(Long workerId) {
        return workers.employmentHistory(workerId).stream().map(EmploymentPeriod::getStartDate)
                .min(Comparator.naturalOrder()).orElse(LocalDate.now(clock));
    }
}
