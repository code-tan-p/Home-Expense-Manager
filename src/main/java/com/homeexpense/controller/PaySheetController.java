package com.homeexpense.controller;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.homeexpense.dto.WorkDetails;
import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.AbsenceReason;
import com.homeexpense.model.PaymentModel;
import com.homeexpense.model.ScheduleEntry;
import com.homeexpense.model.WorkOutcome;
import com.homeexpense.model.WorkRecord;
import com.homeexpense.service.DailyWorkService;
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

/**
 * The Pay sheet of one worker: a spreadsheet-style record of the month. One row for each day, one column for each
 * task. A cell is blank (not recorded), ticked (done) or crossed (not done).
 *
 * <p>Ticks and crosses are ordinary attendance records, the same as on the Today screen. A cross means "did not come":
 * unpaid, flagged for the household, and nothing is deducted unless the household approves it later. A change to a
 * cell that already has a record is a correction, so the earlier record stays in the history. No money is worked out
 * here; the month's money is on the Monthly Pay page.
 */
@Controller
public class PaySheetController {

    static final String NO_TASK = "Work";
    private static final String SHEET_REASON = "Changed on the Pay sheet";

    /** One task column. {@code id} is 0 for work that has no task. */
    public record Column(long id, String name) {
    }

    /**
     * One cell. {@code state}: NONE, DONE, ABSENT, PART, LEAVE or HOLIDAY. {@code value}: what the drop-down shows, NONE,
     * ABSENT or DONE:n (done n times that day). {@code expected}: the task is on the
     * worker's schedule that day. {@code times}: how many times a day it is expected. {@code editable}: the cell can be
     * changed here, and {@code key} names it in the form.
     */
    public record Cell(String key, String state, String value, boolean expected, int times, boolean editable, String text) {
    }

    /** One day of the sheet. {@code cells} has one entry per column, in column order. */
    public record SheetDay(LocalDate date, String status, String statusClass, List<Cell> cells, String note,
                           boolean future) {
    }

    private final DailyWorkService dailyWork;
    private final WorkerService workers;
    private final ScheduleService schedules;
    private final PayService pay;
    private final Clock clock;

    public PaySheetController(DailyWorkService dailyWork, WorkerService workers, ScheduleService schedules,
                              PayService pay, Clock clock) {
        this.dailyWork = dailyWork;
        this.workers = workers;
        this.schedules = schedules;
        this.pay = pay;
        this.clock = clock;
    }

    @GetMapping("/pay/sheet/{workerId}")
    public String sheet(@PathVariable Long workerId, @RequestParam(required = false) YearMonth month, Model model) {
        LocalDate today = LocalDate.now(clock);
        YearMonth shown = month == null ? YearMonth.from(today) : InputRules.requireMonth(month, today);
        var worker = workers.getWorker(workerId);
        // Only the records that count now. Corrected and undone ones stay on the attendance page.
        List<WorkRecord> records = dailyWork.history(workerId, shown.atDay(1), shown.atEndOfMonth()).stream()
                .filter(WorkRecord::isCurrent).toList();

        // What is expected each day: task id to times a day.
        Map<LocalDate, Map<Long, Integer>> expected = new HashMap<>();
        Map<Long, String> names = new LinkedHashMap<>();
        for (int d = 1; d <= shown.lengthOfMonth(); d++) {
            LocalDate date = shown.atDay(d);
            Map<Long, Integer> day = new HashMap<>();
            for (ScheduleEntry entry : schedules.entriesOn(workerId, date)) {
                if (entry.getTask() != null) {
                    day.merge(entry.getTask().getId(), entry.getTimesPerDay(), Integer::sum);
                    names.putIfAbsent(entry.getTask().getId(), entry.getTask().getName());
                }
            }
            expected.put(date, day);
        }
        boolean hasNoTask = false;
        for (WorkRecord record : records) {
            if (record.getTask() != null) {
                names.putIfAbsent(record.getTask().getId(), record.getTask().getName());
            } else if (record.getOutcome() != WorkOutcome.NOT_DONE) {
                hasNoTask = true;
            }
        }
        List<Column> columns = new ArrayList<>();
        names.entrySet().stream().sorted((a, b) -> a.getValue().compareToIgnoreCase(b.getValue()))
                .forEach(e -> columns.add(new Column(e.getKey(), e.getValue())));
        if (hasNoTask) {
            columns.add(new Column(0, NO_TASK));
        }

        // Hourly and per-litre workers need hours or litres for every entry, so they are entered on the Today screen.
        PaymentModel primary = pay.primaryModelOn(workerId, shown.atEndOfMonth())
                .or(() -> pay.primaryModelOn(workerId, shown.atDay(1))).orElse(null);
        boolean canEdit = primary != PaymentModel.HOURLY && primary != PaymentModel.PER_UNIT;

        Map<LocalDate, List<WorkRecord>> byDay = new LinkedHashMap<>();
        for (WorkRecord record : records) {
            byDay.computeIfAbsent(record.getWorkDate(), d -> new ArrayList<>()).add(record);
        }

        List<SheetDay> days = new ArrayList<>();
        int came = 0;
        long[] doneCount = new long[columns.size()];
        long[] litres = new long[columns.size()];
        long[] minutes = new long[columns.size()];
        for (int d = 1; d <= shown.lengthOfMonth(); d++) {
            LocalDate date = shown.atDay(d);
            List<WorkRecord> day = byDay.getOrDefault(date, List.of());
            boolean future = date.isAfter(today);
            boolean employed = workers.isEmployedOn(workerId, date);
            List<Cell> cells = new ArrayList<>();
            for (int c = 0; c < columns.size(); c++) {
                Column column = columns.get(c);
                List<WorkRecord> mine = day.stream().filter(r -> taskId(r) == column.id()).toList();
                Integer times = expected.get(date).get(column.id());
                String state = state(mine);
                for (WorkRecord record : mine) {
                    if (record.getOutcome() != WorkOutcome.NOT_DONE) {
                        doneCount[c] += record.getOutcome() == WorkOutcome.COMPLETED ? record.getTimesDone() : 1;
                        litres[c] += record.getActualQuantityMilli() == null ? 0 : record.getActualQuantityMilli();
                        minutes[c] += record.getActualMinutes() == null ? 0 : record.getActualMinutes();
                    }
                }
                boolean editable = canEdit && column.id() != 0 && employed && !future
                        && (state.equals("NONE") || state.equals("DONE") || state.equals("ABSENT"))
                        && (times != null || !state.equals("ABSENT"));
                cells.add(new Cell(date + "_" + column.id(), state, token(state, mine), times != null,
                        times == null ? 1 : times, editable, text(state, mine)));
            }
            String[] status = status(day);
            if ("came".equals(status[1]) || "part".equals(status[1])) {
                came++;
            }
            String note = day.stream().map(WorkRecord::getNote).filter(n -> n != null && !n.isBlank())
                    .reduce((a, b) -> a + "; " + b).orElse(null);
            days.add(new SheetDay(date, status[0], status[1], cells, note, future));
        }
        List<String> totals = new ArrayList<>();
        for (int c = 0; c < columns.size(); c++) {
            List<String> parts = new ArrayList<>();
            parts.add(doneCount[c] + (doneCount[c] == 1 ? " time" : " times"));
            if (litres[c] > 0) {
                parts.add(litresText(litres[c]));
            }
            if (minutes[c] > 0) {
                parts.add(hoursText(minutes[c]));
            }
            totals.add(String.join(", ", parts));
        }

        model.addAttribute("page", "staff");
        model.addAttribute("worker", worker);
        model.addAttribute("month", shown);
        model.addAttribute("previous", shown.minusMonths(1));
        model.addAttribute("next", shown.plusMonths(1));
        model.addAttribute("columns", columns);
        model.addAttribute("days", days);
        model.addAttribute("totals", totals);
        model.addAttribute("daysCame", came);
        model.addAttribute("canEdit", canEdit);
        model.addAttribute("anyEditable", days.stream().flatMap(day -> day.cells().stream()).anyMatch(Cell::editable));
        return "pay-sheet";
    }

    /**
     * Saves the cells that were changed. Each field is {@code c_DATE_TASKID} with NONE, DONE or ABSENT. The
     * browser only sends the cells that were changed, and each one is checked against what is recorded now.
     * A cell that cannot be saved (for example a closed month) is reported and the others are still saved.
     */
    @PostMapping("/pay/sheet/{workerId}")
    public String save(@PathVariable Long workerId, @RequestParam YearMonth month,
                       @RequestParam Map<String, String> fields, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        InputRules.requireMonth(month, today);
        int saved = 0;
        List<String> problems = new ArrayList<>();
        // Oldest day first, so the messages read in order.
        List<String> keys = fields.keySet().stream().filter(k -> k.startsWith("c_")).sorted().toList();
        for (String field : keys) {
            String[] parts = field.substring(2).split("_");
            LocalDate date;
            long taskId;
            try {
                date = LocalDate.parse(parts[0]);
                taskId = Long.parseLong(parts[1]);
            } catch (RuntimeException e) {
                throw new BusinessRuleException("Please check what you typed and try again.");
            }
            if (!YearMonth.from(date).equals(month)) {
                throw new BusinessRuleException("A day outside " + month + " cannot be saved on this sheet.");
            }
            InputRules.requireDate(date, today);
            String target = fields.get(field);
            try {
                if (applyCell(workerId, date, taskId, target)) {
                    saved++;
                }
            } catch (BusinessRuleException e) {
                problems.add(date + ": " + e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            flash.addFlashAttribute("error", (saved == 0 ? "" : saved + " saved. ") + problems.size()
                    + (problems.size() == 1 ? " change was not saved. " : " changes were not saved. ")
                    + String.join(" ", problems));
        } else {
            flash.addFlashAttribute("ok", saved == 0 ? "Nothing was changed."
                    : saved + (saved == 1 ? " change saved." : " changes saved."));
        }
        return "redirect:/pay/sheet/" + workerId + "?month=" + month;
    }

    /** Makes one cell match {@code target}. Returns whether anything changed. */
    private boolean applyCell(Long workerId, LocalDate date, long taskId, String requested) {
        // DONE:n is done n times that day. A plain DONE means once.
        String target = "DONE".equals(requested) ? "DONE:1" : requested;
        int times = 1;
        if (target != null && target.startsWith("DONE:")) {
            try {
                times = Integer.parseInt(target.substring(5));
            } catch (NumberFormatException e) {
                throw new BusinessRuleException("Choose how many times it was done, from 1 to 20.");
            }
            if (times < 1 || times > 20) {
                throw new BusinessRuleException("A task can be done between 1 and 20 times a day.");
            }
            target = "DONE:" + times;
        } else if (!"NONE".equals(target) && !"ABSENT".equals(target)) {
            throw new BusinessRuleException("Choose blank, done or not done.");
        }
        List<WorkRecord> mine = dailyWork.history(workerId, date, date).stream()
                .filter(WorkRecord::isCurrent).filter(r -> taskId(r) == taskId).toList();
        String state = state(mine);
        String now = token(state, mine);
        if (now.equals(target)) {
            return false;
        }
        if (!state.equals("NONE") && !state.equals("DONE") && !state.equals("ABSENT")) {
            throw new BusinessRuleException("This day is a part day, holiday or leave. Change it on the Attendance records page.");
        }
        if (target.equals("NONE")) {
            for (WorkRecord record : mine) {
                dailyWork.voidRecord(record.getId(), SHEET_REASON);
            }
            return true;
        }
        WorkDetails details = target.startsWith("DONE:") ? WorkDetails.completed().withTimes(times)
                : WorkDetails.notDone(AbsenceReason.UNAUTHORIZED_ABSENCE);
        if (!mine.isEmpty()) {
            dailyWork.correct(mine.getFirst().getId(), details, SHEET_REASON, false);
            return true;
        }
        Long entryId = schedules.entriesOn(workerId, date).stream()
                .filter(e -> e.getTask() != null && e.getTask().getId() == taskId)
                .map(ScheduleEntry::getId).findFirst().orElse(null);
        if (entryId != null) {
            dailyWork.recordScheduled(workerId, date, entryId, details);
            return true;
        }
        if (target.equals("ABSENT")) {
            throw new BusinessRuleException("That task is not on the schedule for this day, so it cannot be marked as not done.");
        }
        var result = dailyWork.recordUnscheduled(workerId, date, taskId, null, details, false);
        if (result.record() == null) {
            throw new BusinessRuleException(String.join(" ", result.warnings())
                    + " Record it on the Today screen if it really is extra work.");
        }
        return true;
    }

    /** What the cell's drop-down shows: NONE, ABSENT, DONE:n, or the state for cells that cannot be changed here. */
    private static String token(String state, List<WorkRecord> mine) {
        if (state.equals("DONE")) {
            int times = mine.stream().filter(r -> r.getOutcome() == WorkOutcome.COMPLETED)
                    .mapToInt(WorkRecord::getTimesDone).findFirst().orElse(1);
            return "DONE:" + times;
        }
        return state;
    }

    private static long taskId(WorkRecord record) {
        return record.getTask() == null ? 0 : record.getTask().getId();
    }

    /** NONE, DONE, PART, ABSENT, LEAVE or HOLIDAY for the records of one task on one day. */
    private static String state(List<WorkRecord> mine) {
        if (mine.isEmpty()) {
            return "NONE";
        }
        if (mine.stream().anyMatch(r -> r.getOutcome() == WorkOutcome.COMPLETED)) {
            return "DONE";
        }
        if (mine.stream().anyMatch(r -> r.getOutcome() == WorkOutcome.PARTIAL)) {
            return "PART";
        }
        AbsenceReason reason = mine.stream().map(WorkRecord::getAbsenceReason).filter(java.util.Objects::nonNull)
                .findFirst().orElse(AbsenceReason.UNAUTHORIZED_ABSENCE);
        return switch (reason) {
            case APPROVED_LEAVE -> "LEAVE";
            case HOUSEHOLD_HOLIDAY -> "HOLIDAY";
            default -> "ABSENT";
        };
    }

    /** What a cell that cannot be changed here says. */
    private static String text(String state, List<WorkRecord> mine) {
        return switch (state) {
            case "DONE" -> mine.stream().filter(r -> r.getOutcome() == WorkOutcome.COMPLETED).map(PaySheetController::mark)
                    .reduce((a, b) -> a + " + " + b).orElse("✓ done");
            case "PART" -> mine.stream().filter(r -> r.getOutcome() == WorkOutcome.PARTIAL).map(PaySheetController::mark)
                    .reduce((a, b) -> a + " + " + b).orElse("Part");
            case "ABSENT" -> "✗ not done";
            case "LEAVE" -> "Leave";
            case "HOLIDAY" -> "Holiday";
            default -> "";
        };
    }

    /** Text and style for the day: came, part day, leave, holiday, did not come, or nothing recorded. */
    private static String[] status(List<WorkRecord> day) {
        if (day.isEmpty()) {
            return new String[] {"", "none"};
        }
        boolean full = day.stream().anyMatch(r -> r.getOutcome() == WorkOutcome.COMPLETED);
        boolean part = day.stream().anyMatch(r -> r.getOutcome() == WorkOutcome.PARTIAL);
        if (full) {
            return new String[] {"Came", "came"};
        }
        if (part) {
            return new String[] {"Part day", "part"};
        }
        var reason = day.stream().map(WorkRecord::getAbsenceReason).filter(java.util.Objects::nonNull).findFirst();
        if (reason.isPresent()) {
            return switch (reason.get()) {
                case APPROVED_LEAVE -> new String[] {"Leave", "off"};
                case HOUSEHOLD_HOLIDAY -> new String[] {"Holiday", "off"};
                default -> new String[] {"Did not come", "absent"};
            };
        }
        return new String[] {"Did not come", "absent"};
    }

    /** What goes in a task's cell: litres or hours when they were recorded, otherwise a tick. */
    private static String mark(WorkRecord record) {
        String detail = record.getActualQuantityMilli() != null ? litresText(record.getActualQuantityMilli())
                : record.getActualMinutes() != null ? hoursText(record.getActualMinutes()) : null;
        if (record.getOutcome() == WorkOutcome.PARTIAL) {
            return detail == null ? "Part" : "Part, " + detail;
        }
        if (detail == null) {
            return record.getTimesDone() > 1 ? "✓ " + record.getTimesDone() + "×" : "✓ done";
        }
        return "✓ " + detail;
    }

    static String litresText(long milli) {
        return BigDecimal.valueOf(milli, 3).stripTrailingZeros().toPlainString() + " L";
    }

    static String hoursText(long minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString() + " h";
    }
}
