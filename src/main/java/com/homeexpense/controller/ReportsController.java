package com.homeexpense.controller;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.Worker;
import com.homeexpense.model.finance.Payment;
import com.homeexpense.repository.PaymentRepository;
import com.homeexpense.repository.PaymentVoidRepository;
import com.homeexpense.service.CalendarService;
import com.homeexpense.dto.FinanceDtos;
import com.homeexpense.service.EarningsService;
import com.homeexpense.service.SettlementService;
import com.homeexpense.service.WorkerService;
import com.homeexpense.money.Money;
import com.homeexpense.export.PdfReport;
import com.homeexpense.export.XlsxWriter;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Reports for a month, as a page to print and as spreadsheet files (CSV), plus a printable salary slip. */
@Controller
public class ReportsController {

    /** One worker's month. */
    public record SalaryRow(Worker worker, CalendarService.Summary summary, long earnedPaise, long paidPaise, boolean closed,
                            String problem) {
        public long stillToPayPaise() {
            return earnedPaise - paidPaise;
        }
    }

    private final WorkerService workers;
    private final CalendarService calendar;
    private final EarningsService earnings;
    private final PaymentRepository payments;
    private final PaymentVoidRepository voids;
    private final Clock clock;
    private final SettlementService settlements;

    public ReportsController(WorkerService workers, CalendarService calendar, EarningsService earnings,
                             PaymentRepository payments, PaymentVoidRepository voids, Clock clock,
                             SettlementService settlements) {
        this.settlements = settlements;
        this.workers = workers;
        this.calendar = calendar;
        this.earnings = earnings;
        this.payments = payments;
        this.voids = voids;
        this.clock = clock;
    }

    @GetMapping("/reports")
    public String reports(@RequestParam(required = false) YearMonth month, Model model) {
        YearMonth shown = month(month);
        List<SalaryRow> rows = rows(shown);
        model.addAttribute("page", "reports");
        model.addAttribute("month", shown);
        model.addAttribute("previous", shown.minusMonths(1));
        model.addAttribute("next", shown.plusMonths(1));
        model.addAttribute("rows", rows);
        model.addAttribute("jobs", rows.stream().map(r -> r.worker().getWorkerType().getName()).distinct().sorted().toList());
        model.addAttribute("totalEarned", rows.stream().mapToLong(SalaryRow::earnedPaise).sum());
        model.addAttribute("totalPaid", rows.stream().mapToLong(SalaryRow::paidPaise).sum());
        model.addAttribute("payments", paymentsBetween(shown.atDay(1), shown.atEndOfMonth()));
        List<AdvanceRow> advances = advanceRows();
        model.addAttribute("advances", advances);
        model.addAttribute("advanceBalance", advances.stream().mapToLong(a -> a.balance().balancePaise()).sum());
        return "reports";
    }

    /** An advance with the worker it was given to. */
    public record AdvanceRow(Worker worker, FinanceDtos.AdvanceBalance balance) {
    }

    private List<AdvanceRow> advanceRows() {
        List<AdvanceRow> rows = new ArrayList<>();
        for (Worker worker : workers.listAllWorkers()) {
            for (FinanceDtos.AdvanceBalance balance : settlements.advances(worker.getId())) {
                rows.add(new AdvanceRow(worker, balance));
            }
        }
        return rows;
    }

    @GetMapping("/reports/advances.csv")
    public ResponseEntity<byte[]> advancesCsv() {
        StringBuilder csv = new StringBuilder("Worker,Given on,Amount (Rs),Taken back (Rs),Still to take back (Rs),Note\r\n");
        for (AdvanceRow r : advanceRows()) {
            var a = r.balance().advance();
            csv.append(cell(r.worker().getName())).append(',').append(a.getGivenOn()).append(',').append(Money.plain(a.getAmountPaise()))
                    .append(',').append(Money.plain(r.balance().recoveredPaise())).append(',').append(Money.plain(r.balance().balancePaise()))
                    .append(',').append(cell(a.getNote())).append("\r\n");
        }
        return csv("advances.csv", csv);
    }

    @GetMapping("/reports/salary.csv")
    public ResponseEntity<byte[]> salaryCsv(@RequestParam(required = false) YearMonth month) {
        YearMonth shown = month(month);
        StringBuilder csv = new StringBuilder("Worker,Job,From,To,Days came,Leave,Holiday,Did not come,Litres,Hours,Attendance %,Earned (Rs),Paid (Rs),Still to pay (Rs),Month closed\r\n");
        for (SalaryRow r : rows(shown)) {
            var s = r.summary();
            csv.append(cell(r.worker().getName())).append(',').append(cell(r.worker().getWorkerType().getName())).append(',')
                    .append(s.from() == null ? "" : s.from()).append(',').append(s.to() == null ? "" : s.to()).append(',')
                    .append(s.came()).append(',').append(s.leave()).append(',').append(s.holiday() + s.noDelivery()).append(',')
                    .append(s.absent()).append(',').append(s.getLitres()).append(',').append(s.getHours()).append(',')
                    .append(s.getAttendancePercent() == null ? "" : s.getAttendancePercent()).append(',')
                    .append(Money.plain(r.earnedPaise())).append(',').append(Money.plain(r.paidPaise())).append(',')
                    .append(Money.plain(r.stillToPayPaise())).append(',').append(r.closed() ? "yes" : "no").append("\r\n");
        }
        return csv("salary-" + shown + ".csv", csv);
    }

    @GetMapping("/reports/payments.csv")
    public ResponseEntity<byte[]> paymentsCsv(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        LocalDate start = from == null ? today.withDayOfMonth(1) : InputRules.requireDate(from, today);
        LocalDate end = to == null ? today : InputRules.requireDate(to, today);
        if (end.isBefore(start)) {
            throw new BusinessRuleException("The end date is before the start date.");
        }
        StringBuilder csv = new StringBuilder("Date,Worker,Amount (Rs),Method,Reference,Note\r\n");
        for (Payment p : paymentsBetween(start, end)) {
            csv.append(p.getPaidOn()).append(',').append(cell(p.getWorker().getName())).append(',').append(Money.plain(p.getAmountPaise()))
                    .append(',').append(p.getMethod()).append(',').append(cell(p.getReference())).append(',').append(cell(p.getNote()))
                    .append("\r\n");
        }
        return csv("payments-" + start + "-to-" + end + ".csv", csv);
    }

    @GetMapping("/reports/slip/{workerId}")
    public String slip(@PathVariable Long workerId, @RequestParam(required = false) YearMonth month, Model model) {
        YearMonth shown = month(month);
        Worker worker = workers.getWorker(workerId);
        var summary = calendar.summary(worker, shown);
        model.addAttribute("page", "reports");
        model.addAttribute("worker", worker);
        model.addAttribute("month", shown);
        model.addAttribute("summary", summary);
        model.addAttribute("earnings", earnings.preview(workerId, shown));
        model.addAttribute("paidPaise", paidInMonth(workerId, shown));
        return "slip";
    }

    // ----------------------------------------------------------------------------- Excel and PDF

    /** The month as one Excel workbook: salary, payments of the month, and all advances. Amounts are numbers. */
    @GetMapping("/reports/salary.xlsx")
    public ResponseEntity<byte[]> salaryXlsx(@RequestParam(required = false) YearMonth month) {
        YearMonth shown = month(month);
        List<List<Object>> salary = new ArrayList<>();
        long earned = 0;
        long paid = 0;
        for (SalaryRow r : rows(shown)) {
            var s = r.summary();
            salary.add(java.util.Arrays.asList(r.worker().getName(), r.worker().getWorkerType().getName(),
                    s.from() == null ? null : s.from().toString(), s.to() == null ? null : s.to().toString(),
                    s.came(), s.leave(), s.holiday() + s.noDelivery(), s.absent(),
                    s.litresMilli() > 0 ? new java.math.BigDecimal(s.getLitres()) : null,
                    s.getAttendancePercent() == null ? null : s.getAttendancePercent(),
                    new XlsxWriter.Money(r.earnedPaise()), new XlsxWriter.Money(r.paidPaise()),
                    new XlsxWriter.Money(r.stillToPayPaise()), r.closed() ? "yes" : "no"));
            earned += r.earnedPaise();
            paid += r.paidPaise();
        }
        salary.add(java.util.Arrays.asList("Total", null, null, null, null, null, null, null, null, null,
                new XlsxWriter.Money(earned), new XlsxWriter.Money(paid), new XlsxWriter.Money(earned - paid), null));
        List<List<Object>> paymentRows = new ArrayList<>();
        for (Payment p : paymentsBetween(shown.atDay(1), shown.atEndOfMonth())) {
            paymentRows.add(java.util.Arrays.asList(p.getPaidOn().toString(), p.getWorker().getName(),
                    new XlsxWriter.Money(p.getAmountPaise()), p.getMethod().getLabel(), p.getReference(), p.getNote()));
        }
        List<List<Object>> advanceRows = new ArrayList<>();
        for (AdvanceRow r : advanceRows()) {
            var a = r.balance().advance();
            advanceRows.add(java.util.Arrays.asList(r.worker().getName(), a.getGivenOn().toString(), new XlsxWriter.Money(a.getAmountPaise()),
                    new XlsxWriter.Money(r.balance().recoveredPaise()), new XlsxWriter.Money(r.balance().balancePaise()), a.getNote()));
        }
        byte[] bytes = new XlsxWriter()
                .sheet("Salary " + shown, List.of("Worker", "Job", "From", "To", "Days came", "Leave", "Holiday", "Did not come",
                        "Litres", "Attendance %", "Earned (₹)", "Paid (₹)", "Still to pay (₹)", "Month closed"), salary,
                        22, 14, 12, 12, 10, 8, 9, 12, 9, 13, 13, 13, 15, 13)
                .sheet("Payments " + shown, List.of("Date", "Worker", "Amount (₹)", "How", "Reference", "Note"), paymentRows,
                        12, 22, 13, 14, 18, 30)
                .sheet("Advances", List.of("Worker", "Given on", "Amount (₹)", "Taken back (₹)", "Still to take back (₹)", "Note"),
                        advanceRows, 22, 12, 13, 15, 20, 30)
                .toBytes();
        return download("salary-" + shown + ".xlsx",
                MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"), bytes);
    }

    /** The month's salary report as a PDF, landscape, with totals. */
    @GetMapping("/reports/salary.pdf")
    public ResponseEntity<byte[]> salaryPdf(@RequestParam(required = false) YearMonth month) {
        YearMonth shown = month(month);
        List<List<String>> rows = new ArrayList<>();
        long earned = 0;
        long paid = 0;
        for (SalaryRow r : rows(shown)) {
            var s = r.summary();
            rows.add(List.of(r.worker().getName() + " (" + r.worker().getWorkerType().getName() + ")",
                    s.hasPeriod() ? s.from().getDayOfMonth() + " to " + s.to().getDayOfMonth() + " " + shown.getMonth().getDisplayName(
                            java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) : "-",
                    String.valueOf(s.came()), String.valueOf(s.leave()), String.valueOf(s.holiday() + s.noDelivery()),
                    String.valueOf(s.absent()), s.getAttendancePercent() == null ? "-" : s.getAttendancePercent() + "%",
                    s.litresMilli() > 0 ? s.getLitres() : "-", Money.format(r.earnedPaise()), Money.format(r.paidPaise()),
                    Money.format(r.stillToPayPaise()), r.closed() ? "Closed" : "Open"));
            earned += r.earnedPaise();
            paid += r.paidPaise();
        }
        String title = "Salary for " + monthName(shown);
        PdfReport report = new PdfReport(title, true)
                .muted("Home Expense Manager · made on " + LocalDate.now(clock));
        if (rows.isEmpty()) {
            report.line("Nobody was working in this month.");
        } else {
            report.table(new PdfReport.Table(List.of("Worker", "Counted", "Came", "Leave", "Holiday", "Absent", "Attendance", "Litres",
                    "Earned", "Paid", "To pay", "Month"), rows, java.util.Set.of(2, 3, 4, 5, 6, 7, 8, 9, 10),
                    new float[] {20, 11, 6, 6, 8, 7, 11, 7, 11, 10, 11, 7},
                    List.of("Total", "", "", "", "", "", "", "", Money.format(earned), Money.format(paid), Money.format(earned - paid), "")));
            report.muted("A month that is still open can change until it is closed on Monthly Pay.");
        }
        return download("salary-" + shown + ".pdf", MediaType.APPLICATION_PDF, report.toBytes());
    }

    /** One worker's salary slip for a month as a PDF: how the pay was worked out, what was paid, and the balance. */
    @GetMapping("/reports/slip/{workerId}/pdf")
    public ResponseEntity<byte[]> slipPdf(@PathVariable Long workerId, @RequestParam(required = false) YearMonth month) {
        YearMonth shown = month(month);
        Worker worker = workers.getWorker(workerId);
        var summary = calendar.summary(worker, shown);
        var preview = earnings.preview(workerId, shown);
        long paid = paidInMonth(workerId, shown);
        List<List<String>> lines = new ArrayList<>();
        for (var line : preview.lines()) {
            lines.add(List.of(line.date() == null ? "" : line.date().getDayOfMonth() + " " + shown.getMonth().getDisplayName(
                            java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH),
                    line.text(), line.amountPaise() == null ? "to be decided" : Money.format(line.amountPaise())));
        }
        PdfReport report = new PdfReport("Salary slip", false)
                .strong(worker.getName() + " · " + worker.getWorkerType().getName())
                .line(monthName(shown) + (summary.hasPeriod() ? " · counted from " + summary.from() + " to " + summary.to() : ""))
                .line("Came " + summary.came() + (summary.came() == 1 ? " day" : " days") + " · leave " + summary.leave()
                        + " · holiday " + (summary.holiday() + summary.noDelivery()) + " · did not come " + summary.absent()
                        + (summary.litresMilli() > 0 ? " · milk " + summary.getLitres() + " litres" : ""));
        if (!lines.isEmpty()) {
            report.table(new PdfReport.Table(List.of("Date", "How it was worked out", "Amount"), lines, java.util.Set.of(2),
                    new float[] {12, 70, 18}, List.of("", "Earned", Money.format(preview.totalPaise()))));
        }
        report.line("Earned " + Money.format(preview.totalPaise()))
                .line("Paid in " + monthName(shown) + " " + Money.format(paid))
                .strong("Balance " + Money.format(preview.totalPaise() - paid));
        if (!preview.finalized()) {
            report.muted("This month is not closed yet, so the amounts can still change.");
        }
        String safeName = worker.getName().replaceAll("[^A-Za-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return download("salary-slip-" + (safeName.isEmpty() ? "worker" : safeName) + "-" + shown + ".pdf", MediaType.APPLICATION_PDF,
                report.toBytes());
    }

    private static String monthName(YearMonth month) {
        return month.getMonth().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + month.getYear();
    }

    private static ResponseEntity<byte[]> download(String filename, MediaType type, byte[] bytes) {
        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(bytes.length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(bytes);
    }

    // ----------------------------------------------------------------------------- helpers

    private YearMonth month(YearMonth month) {
        LocalDate today = LocalDate.now(clock);
        return month == null ? YearMonth.from(today) : InputRules.requireMonth(month, today);
    }

    private List<SalaryRow> rows(YearMonth month) {
        List<SalaryRow> rows = new ArrayList<>();
        for (Worker worker : workers.listAllWorkers()) {
            var summary = calendar.summary(worker, month);
            if (summary.from() == null && !workers.isEmployedOn(worker.getId(), month.atEndOfMonth())
                    && !workers.isEmployedOn(worker.getId(), month.atDay(1))) {
                continue;
            }
            long paid = paidInMonth(worker.getId(), month);
            try {
                var preview = earnings.preview(worker.getId(), month);
                rows.add(new SalaryRow(worker, summary, preview.totalPaise(), paid, preview.finalized(), null));
            } catch (BusinessRuleException e) {
                rows.add(new SalaryRow(worker, summary, 0, paid, false, e.getMessage()));
            }
        }
        return rows;
    }

    private long paidInMonth(Long workerId, YearMonth month) {
        return paymentsBetween(month.atDay(1), month.atEndOfMonth()).stream()
                .filter(p -> p.getWorker().getId().equals(workerId)).mapToLong(Payment::getAmountPaise).sum();
    }

    private List<Payment> paymentsBetween(LocalDate from, LocalDate to) {
        List<Payment> found = new ArrayList<>();
        for (Worker worker : workers.listAllWorkers()) {
            for (Payment p : payments.findByWorkerIdOrderByPaidOnAscIdAsc(worker.getId())) {
                if (!p.getPaidOn().isBefore(from) && !p.getPaidOn().isAfter(to) && voids.findByPaymentId(p.getId()).isEmpty()) {
                    found.add(p);
                }
            }
        }
        found.sort((a, b) -> a.getPaidOn().compareTo(b.getPaidOn()) != 0 ? a.getPaidOn().compareTo(b.getPaidOn())
                : Long.compare(a.getId(), b.getId()));
        return found;
    }

    /** A CSV cell: quoted, and made safe so a spreadsheet never treats typed text as a formula. */
    static String cell(String text) {
        String value = text == null ? "" : text;
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static ResponseEntity<byte[]> csv(String filename, StringBuilder body) {
        byte[] bytes = ("﻿" + body).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(bytes);
    }
}
