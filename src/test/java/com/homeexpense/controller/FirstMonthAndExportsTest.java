package com.homeexpense.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.homeexpense.SqliteIntegrationTest;
import com.homeexpense.dto.NewPayRate;
import com.homeexpense.dto.NewScheduleEntry;
import com.homeexpense.dto.NewWorker;
import com.homeexpense.model.PaymentModel;
import com.homeexpense.model.RateType;
import com.homeexpense.model.Task;
import com.homeexpense.repository.AuditEventRepository;
import com.homeexpense.repository.FinancialAdjustmentRepository;
import com.homeexpense.service.CatalogService;
import com.homeexpense.service.EarningsService;
import com.homeexpense.service.FirstMonthCheckService;
import com.homeexpense.service.PayService;
import com.homeexpense.service.ScheduleService;
import com.homeexpense.service.SettlementService;
import com.homeexpense.service.WorkerService;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The first-month check (workers saved by the old Staff page), money not yet placed against a month, the Excel and
 * PDF downloads, and the calendar's link to the worker's card on Today. Months used here (2025-04 to 2025-07) are used
 * by no other test, because all tests share one database.
 */
@AutoConfigureMockMvc
class FirstMonthAndExportsTest extends SqliteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WorkerService workerService;
    @Autowired
    private PayService payService;
    @Autowired
    private ScheduleService scheduleService;
    @Autowired
    private CatalogService catalogService;
    @Autowired
    private EarningsService earningsService;
    @Autowired
    private SettlementService settlementService;
    @Autowired
    private FirstMonthCheckService firstMonth;
    @Autowired
    private FinancialAdjustmentRepository adjustments;
    @Autowired
    private AuditEventRepository audit;

    /** A ₹3000 maid saved the way the old Staff page did: weekdays starting on her first working day. */
    private Long oldStyleWorker(String name, String start) {
        LocalDate first = LocalDate.parse(start);
        Long id = workerService.createWorker(new NewWorker(name, 1L, null, null, first)).worker().getId();
        payService.setPrimaryModel(id, PaymentModel.MONTHLY_SALARY, first);
        payService.addRate(new NewPayRate(id, RateType.MONTHLY_SALARY, null, null, null, "3000", first, null));
        Long task = catalogService.activeTasks().stream().filter(t -> t.getName().equalsIgnoreCase("Daily work")).findFirst()
                .map(Task::getId).orElseGet(() -> catalogService.addTask("Daily work").getId());
        List<NewScheduleEntry> every = Arrays.stream(DayOfWeek.values()).map(d -> NewScheduleEntry.task(d, task)).toList();
        scheduleService.addScheduleVersion(id, first, every, null);
        return id;
    }

    private void workedLastTwoDays(String month) throws Exception {
        YearMonth m = YearMonth.parse(month);
        mockMvc.perform(post("/work/all-present").param("date", m.atEndOfMonth().minusDays(1).toString()));
        mockMvc.perform(post("/work/all-present").param("date", m.atEndOfMonth().toString()));
    }

    @Test
    void anOpenFirstMonthIsFixedByStartingTheWeekdaysOnTheFirst() throws Exception {
        Long id = oldStyleWorker("Old Style Open", "2025-05-30");
        workedLastTwoDays("2025-05");
        assertThat(earningsService.preview(id, YearMonth.of(2025, 5)).totalPaise()).as("the old mistake").isEqualTo(300000L);

        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Check the first month's salary")))
                .andExpect(content().string(containsString("Old Style Open")))
                .andExpect(content().string(containsString("29 working days of May before the start were not counted")));
        mockMvc.perform(get("/overview")).andExpect(content().string(containsString("may have been paid as a full month")));

        mockMvc.perform(post("/staff/first-month/fix").param("workerId", id.toString()).param("start", "2025-05-30"))
                .andExpect(flash().attribute("ok", containsString("Weekdays now start on the first")));
        assertThat(earningsService.preview(id, YearMonth.of(2025, 5)).totalPaise()).as("3000 x 2 / 31").isEqualTo(19355L);
        assertThat(earningsService.preview(id, YearMonth.of(2025, 5)).blockers()).isEmpty();
        assertThat(firstMonth.findAll()).noneMatch(i -> i.worker().getId().equals(id));
        mockMvc.perform(post("/staff/first-month/fix").header("Referer", "http://localhost/staff")
                        .param("workerId", id.toString()).param("start", "2025-05-30"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void aClosedFirstMonthMustBeReopenedBeforeTheWeekdaysChange() throws Exception {
        Long id = oldStyleWorker("Old Style Closed", "2025-06-29");
        workedLastTwoDays("2025-06");
        long total = earningsService.calculate(id, YearMonth.of(2025, 6)).totalPaise();
        earningsService.finalizeMonth(id, YearMonth.of(2025, 6), total);

        FirstMonthCheckService.Item item = firstMonth.findAll().stream().filter(i -> i.worker().getId().equals(id)).findFirst().orElseThrow();
        assertThat(item.state()).isEqualTo(FirstMonthCheckService.State.REOPEN_FIRST);
        assertThat(item.recordedPaise()).isEqualTo(300000L);
        assertThat(item.correctPaise()).as("3000 x 2 / 30").isEqualTo(20000L);
        mockMvc.perform(post("/staff/first-month/fix").header("Referer", "http://localhost/staff")
                        .param("workerId", id.toString()).param("start", "2025-06-29"))
                .andExpect(flash().attribute("error", containsString("Reopen the days")));
    }

    @Test
    void aSettledFirstMonthCanBeCorrectedInALaterMonthOrKept() throws Exception {
        Long settled = oldStyleWorker("Old Style Settled", "2025-07-30");
        Long kept = oldStyleWorker("Old Style Kept", "2025-07-30");
        workedLastTwoDays("2025-07");
        mockMvc.perform(post("/pay/close").param("workerId", settled.toString()).param("month", "2025-07"));

        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("₹2806.45")));
        mockMvc.perform(post("/staff/first-month/correct").param("workerId", settled.toString()).param("start", "2025-07-30")
                        .param("laterMonth", "2025-08").param("reason", "first month counted as full"))
                .andExpect(flash().attribute("ok", containsString("taken off 2025-08")));
        assertThat(adjustments.findTargeting(settled, LocalDate.of(2025, 8, 1)))
                .anySatisfy(a -> assertThat(a.getAmountPaise()).isEqualTo(-280645L));
        assertThat(firstMonth.findAll()).noneMatch(i -> i.worker().getId().equals(settled));

        mockMvc.perform(post("/staff/first-month/keep").header("Referer", "http://localhost/staff").param("workerId", kept.toString())
                        .param("start", "2025-07-30").param("reason", " "))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/staff/first-month/keep").param("workerId", kept.toString()).param("start", "2025-07-30")
                        .param("reason", "a full month was agreed"))
                .andExpect(flash().attribute("ok", containsString("Kept as it is")));
        assertThat(firstMonth.findAll()).noneMatch(i -> i.worker().getId().equals(kept));
        assertThat(audit.findByWorkerIdOrderByIdAsc(kept)).anyMatch(e -> e.getAction().equals("FIRST_MONTH_KEPT"));
        mockMvc.perform(get("/staff/" + kept + "/profile")).andExpect(content().string(containsString("salary kept as it was")));
    }

    @Test
    void moneyNotYetPlacedWaitsForTheUsersChoice() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Unplaced Maid").param("typeId", "1").param("start", "2025-04-29")
                .param("pay", "MONTHLY_SALARY").param("rate", "3000")
                .param("days", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Unplaced Maid")).findFirst().orElseThrow().getId();
        workedLastTwoDays("2025-04");
        mockMvc.perform(post("/pay/payment").param("workerId", id.toString()).param("amount", "500").param("method", "UPI")
                .param("month", "2025-04"));
        // 3000 x 2 / 30 = 200.00 is placed when the month is closed; 300.00 is left for the user to decide.
        mockMvc.perform(post("/pay/close").param("workerId", id.toString()).param("month", "2025-04"))
                .andExpect(flash().attribute("ok", containsString("Fully paid")));
        mockMvc.perform(get("/pay/history/" + id)).andExpect(content().string(containsString("₹300.00 not placed yet")))
                .andExpect(content().string(containsString("Place it against a month")));
        Long paymentId = Long.valueOf(firstValue(mockMvc.perform(get("/pay/history/" + id)).andReturn().getResponse().getContentAsString(),
                "name=\"paymentId\" value=\""));

        mockMvc.perform(post("/pay/history/" + id + "/place").header("Referer", "http://localhost/pay/history/" + id)
                        .param("paymentId", paymentId.toString()).param("month", "2025-04"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/pay/history/" + id + "/to-advance").param("paymentId", paymentId.toString()).param("amount", "100")
                        .param("reason", "asked for it early"))
                .andExpect(flash().attribute("ok", containsString("advance")));
        assertThat(settlementService.advances(id)).anySatisfy(a -> assertThat(a.advance().getAmountPaise()).isEqualTo(10000L));
        mockMvc.perform(get("/pay/history/" + id)).andExpect(content().string(containsString("₹200.00 not placed yet")));

        // Another worker's address cannot touch this payment.
        mockMvc.perform(post("/pay/history/" + (id + 1000) + "/to-advance").header("Referer", "http://localhost/staff")
                        .param("paymentId", paymentId.toString()).param("reason", "x"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void excelAndPdfDownloadsHoldTheSameFiguresAsTheScreen() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Export <Maid> & Co").param("typeId", "1").param("start", "2025-04-29")
                .param("pay", "MONTHLY_SALARY").param("rate", "3000")
                .param("days", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Export <Maid> & Co")).findFirst().orElseThrow().getId();
        workedLastTwoDays("2025-04");

        byte[] xlsx = mockMvc.perform(get("/reports/salary.xlsx").param("month", "2025-04")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("spreadsheetml.sheet")))
                .andExpect(header().string("Content-Disposition", containsString("salary-2025-04.xlsx")))
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, String> parts = unzip(xlsx);
        assertThat(parts).containsKeys("[Content_Types].xml", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet1.xml",
                "xl/worksheets/sheet2.xml", "xl/worksheets/sheet3.xml");
        assertThat(parts.get("xl/worksheets/sheet1.xml")).contains("Export &lt;Maid&gt; &amp; Co").contains("<v>200.00</v>");
        assertThat(parts.get("xl/workbook.xml")).contains("Salary 2025-04").contains("Payments 2025-04").contains("Advances");

        byte[] pdf = mockMvc.perform(get("/reports/salary.pdf").param("month", "2025-04")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        String pdfText = text(pdf);
        assertThat(pdfText).contains("Salary for April 2025").contains("Export <Maid> & Co").contains("₹200.00");

        byte[] slip = mockMvc.perform(get("/reports/slip/" + id + "/pdf").param("month", "2025-04")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("salary-slip-Export-Maid-Co-2025-04.pdf")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(text(slip)).contains("Salary slip").contains("Balance ₹200.00").contains("not closed yet");

        mockMvc.perform(get("/reports").param("month", "2025-04")).andExpect(content().string(containsString("Download Excel")))
                .andExpect(content().string(containsString("Find a worker")));
    }

    @Test
    void theCalendarMarksTodayAndPointsAtTheWorkersCardOnToday() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Calendar Today").param("typeId", "1").param("start", "2025-04-01")
                .param("pay", "PER_DAY").param("rate", "300"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Calendar Today")).findFirst().orElseThrow().getId();
        mockMvc.perform(get("/calendar").param("workerId", id.toString())).andExpect(content().string(containsString("is-today")))
                .andExpect(content().string(containsString("#w-" + id)));
        mockMvc.perform(get("/calendar").param("workerId", id.toString()).param("month", "2025-04"))
                .andExpect(content().string(not(containsString("is-today"))));
        mockMvc.perform(get("/")).andExpect(content().string(containsString("id=\"w-" + id + "\"")))
                .andExpect(content().string(containsString("data-live")));
    }

    private static String firstValue(String page, String marker) {
        int at = page.indexOf(marker);
        assertThat(at).isPositive();
        return page.substring(at + marker.length(), page.indexOf('"', at + marker.length()));
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                parts.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return parts;
    }

    private static String text(byte[] pdf) throws Exception {
        try (PdfReader reader = new PdfReader(pdf)) {
            StringBuilder all = new StringBuilder();
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                all.append(extractor.getTextFromPage(page)).append('\n');
            }
            return all.toString();
        }
    }
}
