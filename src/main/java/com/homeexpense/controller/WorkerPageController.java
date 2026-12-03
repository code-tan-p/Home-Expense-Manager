package com.homeexpense.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.PayRate;
import com.homeexpense.model.Worker;
import com.homeexpense.service.PayService;
import com.homeexpense.service.RoutineService;
import com.homeexpense.service.WorkerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * One page for one worker: their details, a small calendar for choosing the day, and their work for that day with a
 * tick box under each timing (Cook: Morning, Evening). Work is added on a page of its own and edited on this page.
 */
@Controller
public class WorkerPageController {

    private final WorkerService workers;
    private final PayService pay;
    private final RoutineService routine;
    private final Clock clock;

    public WorkerPageController(WorkerService workers, PayService pay, RoutineService routine, Clock clock) {
        this.workers = workers;
        this.pay = pay;
        this.routine = routine;
        this.clock = clock;
    }

    @GetMapping("/staff/{id}")
    public String page(@PathVariable Long id, @RequestParam(required = false) LocalDate date,
                       @RequestParam(required = false) YearMonth month, @RequestParam(defaultValue = "") String edit,
                       @RequestParam(required = false) String from, @RequestParam(name = "m", required = false) Integer reportM,
                       @RequestParam(name = "y", required = false) Integer reportY, jakarta.servlet.http.HttpSession session, Model model) {
        if (from != null) {
            session.setAttribute("staffTab", "today".equals(from) ? "today" : "staff");
        }
        boolean fromToday = "today".equals(session.getAttribute("staffTab"));
        LocalDate today = LocalDate.now(clock);
        LocalDate shown = date == null ? today : InputRules.requireDate(date, today.plusYears(1));
        YearMonth shownMonth = month == null ? YearMonth.from(shown) : month;
        Worker worker = workers.getWorker(id);

        // the small calendar: Monday-first weeks, null for the empty cells
        List<List<LocalDate>> weeks = new ArrayList<>();
        List<LocalDate> week = new ArrayList<>();
        for (int i = 1; i < shownMonth.atDay(1).getDayOfWeek().getValue(); i++) {
            week.add(null);
        }
        for (int d = 1; d <= shownMonth.lengthOfMonth(); d++) {
            week.add(shownMonth.atDay(d));
            if (week.size() == 7) {
                weeks.add(week);
                week = new ArrayList<>();
            }
        }
        if (!week.isEmpty()) {
            while (week.size() < 7) {
                week.add(null);
            }
            weeks.add(week);
        }

        model.addAttribute("page", fromToday ? "today" : "staff");
        model.addAttribute("fromToday", fromToday);
        model.addAttribute("worker", worker);
        model.addAttribute("active", workers.isActiveToday(id));
        model.addAttribute("payText", payText(worker, today));
        model.addAttribute("started", workers.employmentHistory(id).stream().map(e -> e.getStartDate())
                .min(java.util.Comparator.naturalOrder()).orElse(null));
        model.addAttribute("beforeStart", model.getAttribute("started") != null && shown.isBefore((LocalDate) model.getAttribute("started")));
        model.addAttribute("date", shown);
        model.addAttribute("today", today);
        model.addAttribute("future", shown.isAfter(today));
        // the tasks as they are now, whatever weekday it is
        model.addAttribute("rows", routine.currentTasks(id));
        model.addAttribute("weekdays", java.time.DayOfWeek.values());
        model.addAttribute("weeks", weeks);
        model.addAttribute("month", shownMonth);
        model.addAttribute("previous", shownMonth.minusMonths(1));
        model.addAttribute("next", shownMonth.plusMonths(1));
        model.addAttribute("saved", routine.savedDays(id, shownMonth.atDay(1), shownMonth.atEndOfMonth()));
        model.addAttribute("editing", !edit.isBlank());
        return "worker-page";
    }

    @PostMapping("/staff/{id}/routine/save")
    public String save(@PathVariable Long id, @RequestParam LocalDate date, @RequestParam(required = false) String returnTo,
                       @RequestParam java.util.Map<String, String> form, RedirectAttributes flash) {
        java.util.Map<Long, String> states = new java.util.HashMap<>();
        form.forEach((key, value) -> {
            if (key.matches("s\\d+")) {
                states.put(Long.valueOf(key.substring(1)), value);
            }
        });
        int changed = routine.saveDay(id, date, states);
        flash.addFlashAttribute("ok", changed == 0 ? "Nothing was changed." : "Saved for " + date + ".");
        if ("today".equals(returnTo)) {
            return "redirect:/?date=" + date + "&open=" + id;
        }
        return back(id, date);
    }

    /** Removes someone from the lists: their employment ends. Everything already saved is kept. */
    @PostMapping("/staff/{id}/remove")
    public String remove(@PathVariable Long id, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        LocalDate started = workers.employmentHistory(id).stream().map(e -> e.getStartDate())
                .max(java.util.Comparator.naturalOrder()).orElse(today);
        LocalDate lastDay = started.isBefore(today) ? today.minusDays(1) : today;
        workers.deactivate(id, lastDay, null);
        flash.addFlashAttribute("ok", workers.getWorker(id).getName() + " was removed.");
        return "redirect:/staff/list";
    }

    /** Edits the details of a worker: name, type of worker, phone, pay (as typed) and start date. */
    @PostMapping("/staff/{id}/edit")
    public String edit(@PathVariable Long id, @RequestParam String name, @RequestParam String jobName,
                       @RequestParam(required = false) String phone, @RequestParam(required = false) String payNote,
                       @RequestParam LocalDate start, RedirectAttributes flash) {
        name = InputRules.requireName(name);
        phone = InputRules.optionalPhone(phone);
        String job = InputRules.limited(jobName.trim(), 50, "the type of worker");
        String note = payNote == null || payNote.isBlank() ? null : InputRules.limited(payNote.trim(), 100, "the pay");
        InputRules.requireDate(start, LocalDate.now(clock));
        workers.updateDetails(id, name, phone, note);
        Long typeId = workers.listWorkerTypes().stream().filter(t -> t.getName().equalsIgnoreCase(job))
                .findFirst().orElseGet(() -> workers.addWorkerType(job)).getId();
        workers.changeJob(id, typeId);
        LocalDate oldStart = workers.employmentHistory(id).stream().map(e -> e.getStartDate())
                .min(java.util.Comparator.naturalOrder()).orElse(start);
        if (!oldStart.equals(start)) {
            workers.changeStartDate(id, start);
            routine.moveStart(id, oldStart, start);
        }
        flash.addFlashAttribute("ok", "Details saved.");
        return "redirect:/staff/" + id;
    }

    /** The month as a grid: days down the side, tasks across the top with their timings below, a tick or cross in each cell. */
    private record Attendance(List<String> groups, List<Integer> spans, List<String> subHeads, List<List<String>> rows) {
    }

    private Attendance attendance(Long id, YearMonth shown) {
        LocalDate today = LocalDate.now(clock);
        java.util.Map<String, java.util.Map<String, int[]>> columns = new java.util.LinkedHashMap<>();
        java.util.Map<LocalDate, java.util.Map<String, String>> days = new java.util.LinkedHashMap<>();
        for (LocalDate d = shown.atDay(1); !d.isAfter(shown.atEndOfMonth()) && !d.isAfter(today); d = d.plusDays(1)) {
            java.util.Map<String, String> cells = new java.util.HashMap<>();
            for (var row : routine.tasksOn(id, d)) {
                String task = row.task().getName();
                for (var slot : row.slots()) {
                    int[] c = columns.computeIfAbsent(task, k -> new java.util.LinkedHashMap<>())
                            .computeIfAbsent(slot.slot().getName(), k -> new int[3]);
                    String key = task + "|" + slot.slot().getName();
                    if (slot.holiday()) {
                        cells.put(key, "H");
                        c[2]++;
                    } else if (slot.done() == null) {
                        cells.put(key, "");
                    } else if (slot.done()) {
                        cells.put(key, "\u2713");
                        c[0]++;
                    } else {
                        cells.put(key, "\u2717");
                        c[1]++;
                    }
                }
            }
            days.put(d, cells);
        }
        List<String> groups = new ArrayList<>();
        List<Integer> spans = new ArrayList<>();
        List<String> subs = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        columns.forEach((task, slotMap) -> {
            groups.add(task);
            spans.add(slotMap.size());
            slotMap.keySet().forEach(name -> {
                subs.add(name);
                keys.add(task + "|" + name);
            });
        });
        List<List<String>> rows = new ArrayList<>();
        days.forEach((d, cells) -> {
            List<String> r = new ArrayList<>();
            r.add(d.getDayOfMonth() + " " + d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH));
            keys.forEach(k -> r.add(cells.getOrDefault(k, "")));
            rows.add(r);
        });
        List<String> came = new ArrayList<>(List.of("Came"));
        List<String> missed = new ArrayList<>(List.of("Missed"));
        List<String> holidays = new ArrayList<>(List.of("Holiday"));
        columns.forEach((task, slotMap) -> slotMap.values().forEach(c -> {
            came.add(String.valueOf(c[0]));
            missed.add(String.valueOf(c[1]));
            holidays.add(String.valueOf(c[2]));
        }));
        rows.add(came);
        rows.add(missed);
        rows.add(holidays);
        return new Attendance(groups, spans, subs, rows);
    }

    /** The shown month of one worker as an Excel sheet. */
    @GetMapping("/staff/{id}/attendance.xlsx")
    public org.springframework.http.ResponseEntity<byte[]> attendanceXlsx(@PathVariable Long id,
                                                                         @RequestParam(required = false) YearMonth month,
            @RequestParam(required = false) Integer y, @RequestParam(required = false) Integer m) {
        YearMonth shown = y != null && m != null ? YearMonth.of(y, m) : month == null ? YearMonth.from(LocalDate.now(clock)) : month;
        Worker worker = workers.getWorker(id);
        String empty = emptyReport(worker, shown);
        if (empty != null) {
            return backWith(id, empty, shown);
        }
        Attendance a = attendance(id, shown);
        List<String> header = new ArrayList<>();
        header.add("Date");
        for (int i = 0; i < a.groups().size(); i++) {
            header.add(a.groups().get(i));
            for (int k = 1; k < a.spans().get(i); k++) {
                header.add(null);
            }
        }
        List<String> subHeader = new ArrayList<>();
        subHeader.add("");
        subHeader.addAll(a.subHeads());
        List<List<Object>> rows = new ArrayList<>();
        a.rows().forEach(r -> rows.add(new ArrayList<Object>(r)));
        int[] widths = new int[header.size()];
        java.util.Arrays.fill(widths, 14);
        byte[] bytes = new com.homeexpense.export.XlsxWriter().groupedSheet(shown.toString(), header, subHeader, rows, widths).toBytes();
        return file(worker, shown, "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    /** The shown month of one worker as a PDF. */
    @GetMapping("/staff/{id}/attendance.pdf")
    public org.springframework.http.ResponseEntity<byte[]> attendancePdf(@PathVariable Long id,
                                                                        @RequestParam(required = false) YearMonth month,
            @RequestParam(required = false) Integer y, @RequestParam(required = false) Integer m) {
        YearMonth shown = y != null && m != null ? YearMonth.of(y, m) : month == null ? YearMonth.from(LocalDate.now(clock)) : month;
        Worker worker = workers.getWorker(id);
        String empty = emptyReport(worker, shown);
        if (empty != null) {
            return backWith(id, empty, shown);
        }
        Attendance a = attendance(id, shown);
        byte[] bytes = new com.homeexpense.export.PdfReport(worker.getName() + " - " + shown, a.subHeads().size() > 6)
                .line(worker.getWorkerType().getName() + " · " + shown.getMonth().getDisplayName(java.time.format.TextStyle.FULL,
                        java.util.Locale.ENGLISH) + " " + shown.getYear())
                .muted("\u2713 came    \u2717 missed    H holiday    blank = not saved")
                .grid(new com.homeexpense.export.PdfReport.Grid(a.groups(), a.spans(), a.subHeads(), a.rows()))
                .toBytes();
        return file(worker, shown, "pdf", "application/pdf", bytes);
    }

    /** Why there is nothing to download for that month, or null when there is something. */
    private String emptyReport(Worker worker, YearMonth month) {
        LocalDate today = LocalDate.now(clock);
        String name = month.getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + month.getYear();
        if (month.atDay(1).isAfter(today)) {
            return name + " has not come yet.";
        }
        LocalDate started = workers.employmentHistory(worker.getId()).stream().map(e -> e.getStartDate())
                .min(java.util.Comparator.naturalOrder()).orElse(null);
        if (started != null && started.isAfter(month.atEndOfMonth())) {
            return worker.getName() + " had not started working yet in " + name + ".";
        }
        boolean cameOnce = attendance(worker.getId(), month).rows().stream()
                .anyMatch(r -> r.stream().anyMatch("\u2713"::equals));
        return cameOnce ? null : worker.getName() + " did not work a single day in " + name + ".";
    }

    /** Back to the Reports page with a short note on that worker's card, instead of a file. */
    private static org.springframework.http.ResponseEntity<byte[]> backWith(Long id, String note, YearMonth month) {
        java.net.URI to = org.springframework.web.util.UriComponentsBuilder.fromPath("/staff-reports")
                .queryParam("reportNote", note).queryParam("rid", id).queryParam("m", month.getMonthValue())
                .queryParam("y", month.getYear()).fragment("r-" + id).encode().build().toUri();
        return org.springframework.http.ResponseEntity.status(org.springframework.http.HttpStatus.SEE_OTHER).location(to).build();
    }

    /** One person on the Reports page, working or removed. */
    public record ReportRow(Worker worker, boolean active, LocalDate started, LocalDate lastDay) {
    }

    /** Everyone, including removed staff: download any month, bring someone back. */
    @GetMapping("/staff-reports")
    public String reports(@RequestParam(required = false) String reportNote, @RequestParam(required = false) Long rid,
                          @RequestParam(required = false) Integer m, @RequestParam(required = false) Integer y, Model model) {
        LocalDate today = LocalDate.now(clock);
        List<ReportRow> rows = new ArrayList<>();
        for (Worker w : workers.listAllWorkers()) {
            var periods = workers.employmentHistory(w.getId());
            LocalDate started = periods.stream().map(e -> e.getStartDate()).min(java.util.Comparator.naturalOrder()).orElse(null);
            LocalDate lastDay = periods.isEmpty() ? null : periods.getLast().getEndDate();
            rows.add(new ReportRow(w, workers.isActiveToday(w.getId()), started, lastDay));
        }
        // working staff first, then removed staff
        rows.sort(java.util.Comparator.comparing((ReportRow r) -> !r.active()).thenComparing(r -> r.worker().getName().toLowerCase()));
        List<Integer> years = new ArrayList<>();
        for (int year = today.getYear(); year >= 2020; year--) {
            years.add(year);
        }
        model.addAttribute("page", "reports");
        model.addAttribute("rows", rows);
        model.addAttribute("reportYears", years);
        model.addAttribute("thisYear", today.getYear());
        model.addAttribute("thisMonth", today.getMonthValue());
        model.addAttribute("noteFor", rid);
        long activeCount = rows.stream().filter(ReportRow::active).count();
        model.addAttribute("activeCount", activeCount);
        model.addAttribute("removedCount", rows.size() - activeCount);
        // a note for a removed person: open the removed list so the note is seen
        model.addAttribute("noteForRemoved", rid != null && reportNote != null
                && rows.stream().anyMatch(r -> !r.active() && r.worker().getId().equals(rid)));
        model.addAttribute("note", reportNote);
        model.addAttribute("noteMonth", m);
        model.addAttribute("noteYear", y);
        return "staff-reports";
    }

    private static org.springframework.http.ResponseEntity<byte[]> file(Worker worker, YearMonth month, String ext, String type, byte[] bytes) {
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(type))
                .header("Content-Disposition", "attachment; filename=\"" + worker.getName().replaceAll("[^A-Za-z0-9]", "_")
                        + "-" + month + "." + ext + "\"")
                .body(bytes);
    }

    @GetMapping("/staff/{id}/work/new")
    public String newWork(@PathVariable Long id, Model model) {
        model.addAttribute("page", "staff");
        model.addAttribute("worker", workers.getWorker(id));
        model.addAttribute("weekdays", java.time.DayOfWeek.values());
        return "worker-work-new";
    }

    @PostMapping("/staff/{id}/work")
    public String addWork(@PathVariable Long id, @RequestParam String task,
                          @RequestParam(required = false) List<String> timing,
                          @RequestParam(required = false) List<java.time.DayOfWeek> days, RedirectAttributes flash) {
        var added = routine.addWork(id, task, timing, days == null ? List.of() : days);
        flash.addFlashAttribute("ok", added.getName() + " was added to " + workers.getWorker(id).getName() + ".");
        return "redirect:/staff/" + id;
    }

    @PostMapping("/staff/{id}/work/{taskId}/days")
    public String taskDays(@PathVariable Long id, @PathVariable Long taskId,
                           @RequestParam(required = false) List<java.time.DayOfWeek> days, RedirectAttributes flash) {
        routine.setTaskDays(id, taskId, days == null ? List.of() : days);
        flash.addFlashAttribute("ok", "Days saved.");
        return "redirect:/staff/" + id + "?edit=1";
    }

    @PostMapping("/staff/{id}/work/{taskId}/timing")
    public String addTiming(@PathVariable Long id, @PathVariable Long taskId, @RequestParam String name, RedirectAttributes flash) {
        routine.addTiming(id, taskId, name);
        flash.addFlashAttribute("ok", "Timing added.");
        return "redirect:/staff/" + id + "?edit=1";
    }

    @PostMapping("/staff/{id}/timing/{slotId}/rename")
    public String rename(@PathVariable Long id, @PathVariable Long slotId, @RequestParam String name, RedirectAttributes flash) {
        routine.renameTiming(id, slotId, name);
        flash.addFlashAttribute("ok", "Timing changed.");
        return "redirect:/staff/" + id + "?edit=1";
    }

    @PostMapping("/staff/{id}/timing/{slotId}/delete")
    public String deleteTiming(@PathVariable Long id, @PathVariable Long slotId, RedirectAttributes flash) {
        routine.deleteTiming(id, slotId);
        flash.addFlashAttribute("ok", "Timing deleted. Earlier days still show it.");
        return "redirect:/staff/" + id + "?edit=1";
    }

    @PostMapping("/staff/{id}/work/{taskId}/delete")
    public String deleteTask(@PathVariable Long id, @PathVariable Long taskId, RedirectAttributes flash) {
        routine.deleteTask(id, taskId);
        flash.addFlashAttribute("ok", "Work deleted. Earlier days still show it.");
        return "redirect:/staff/" + id + "?edit=1";
    }

    private static String back(Long id, LocalDate date) {
        if (date == null) {
            throw new BusinessRuleException("Choose a date.");
        }
        return "redirect:/staff/" + id + "?date=" + date;
    }

    private String payText(Worker worker, LocalDate today) {
        return pay.primaryModelOn(worker.getId(), today)
                .flatMap(model -> pay.primaryRateFor(worker.getId(), today, null, null))
                .map(resolved -> describe(resolved.rate()))
                .orElse("No pay set yet");
    }

    private static String describe(PayRate rate) {
        String per = switch (rate.getRateType()) {
            case MONTHLY_SALARY -> "a month";
            case PER_DAY -> "a day";
            case HOURLY -> "an hour";
            case PER_UNIT -> "per litre";
            case PER_TASK -> "per task";
            default -> rate.getRateType().name().toLowerCase().replace('_', ' ');
        };
        return com.homeexpense.money.Money.format(rate.getAmountPaise()) + " " + per;
    }
}
