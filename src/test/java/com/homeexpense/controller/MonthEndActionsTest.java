package com.homeexpense.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import com.homeexpense.model.PayRate;
import com.homeexpense.model.RateType;
import com.homeexpense.model.finance.FinancialAdjustment;
import com.homeexpense.repository.FinancialAdjustmentRepository;
import com.homeexpense.SqliteIntegrationTest;
import com.homeexpense.service.PayService;
import com.homeexpense.service.SettlementService;
import com.homeexpense.service.WorkerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The month-end decisions that used to have no screen: rounding chosen by the user, a deduction larger than the pay,
 * settling with explicit choices, reopening only the days, undoing a correction, extra-work pay, fixing a typed rate,
 * new jobs, open money before someone leaves, and the earlier versions of a corrected day.
 */
@AutoConfigureMockMvc
class MonthEndActionsTest extends SqliteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WorkerService workerService;
    @Autowired
    private PayService payService;
    @Autowired
    private SettlementService settlementService;
    @Autowired
    private FinancialAdjustmentRepository adjustments;
    @Autowired
    private com.homeexpense.service.EarningsService earningsService;

    /** ₹3000 a month, every weekday, from 30 August 2025: two days of August are ₹193.548… which records as ₹193.55. */
    private Long marchWorker(String name) throws Exception {
        mockMvc.perform(post("/staff").param("name", name).param("typeId", "1").param("start", "2025-08-30")
                .param("pay", "MONTHLY_SALARY").param("rate", "3000")
                .param("days", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals(name)).findFirst().orElseThrow().getId();
        mockMvc.perform(post("/work/all-present").param("date", "2025-08-30"));
        mockMvc.perform(post("/work/all-present").param("date", "2025-08-31"));
        return id;
    }

    @Test
    void aWorkerAddedPartwayThroughTheMonthIsPaidOnlyTheirShareOfIt() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Late Joiner").param("typeId", "1").param("start", "2025-10-30")
                .param("pay", "MONTHLY_SALARY").param("rate", "3100")
                .param("days", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Late Joiner")).findFirst().orElseThrow().getId();
        mockMvc.perform(post("/work/all-present").param("date", "2025-10-30"));
        mockMvc.perform(post("/work/all-present").param("date", "2025-10-31"));

        var preview = earningsService.preview(id, java.time.YearMonth.of(2025, 10));
        assertThat(preview.totalPaise()).as("3100 x 2 of 31 scheduled days").isEqualTo(20000L);
        assertThat(preview.blockers()).as("days before the start date are not asked for").isEmpty();
        mockMvc.perform(get("/").param("date", "2025-10-29")).andExpect(content().string(not(containsString("Late Joiner"))));
    }

    @Test
    void roundingIsOnlyWhatTheUserPicks() throws Exception {
        Long exact = marchWorker("Round Exact");
        mockMvc.perform(post("/pay/close").param("workerId", exact.toString()).param("month", "2025-08"))
                .andExpect(flash().attribute("ok", containsString("Still to pay: ₹193.55")));

        Long up = marchWorker("Round Up");
        mockMvc.perform(post("/pay/close").param("workerId", up.toString()).param("month", "2025-08").param("rounding", "UP"))
                .andExpect(flash().attribute("ok", containsString("Still to pay: ₹194.00")));
        mockMvc.perform(get("/settlement/" + up).param("month", "2025-08")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Rounding up to whole rupees")))
                .andExpect(content().string(containsString("₹194.00")));

        Long down = marchWorker("Round Down");
        mockMvc.perform(get("/pay").param("month", "2025-08"))
                .andExpect(content().string(containsString("Round to the nearest rupee")));
        mockMvc.perform(post("/pay/close").param("workerId", down.toString()).param("month", "2025-08").param("rounding", "DOWN"))
                .andExpect(flash().attribute("ok", containsString("Still to pay: ₹193.00")));
    }

    @Test
    void aDeductionLargerThanThePayWaitsForTheUsersDecision() throws Exception {
        Long id = marchWorker("Short Fall");
        mockMvc.perform(post("/settlement/" + id + "/correction").param("month", "2025-08").param("direction", "TAKE")
                .param("amount", "300").param("owed", "yes").param("reason", "broken vase"));

        // Closing does not decide for the user: the month stays open on the month-end screen.
        mockMvc.perform(post("/pay/close").param("workerId", id.toString()).param("month", "2025-08"))
                .andExpect(redirectedUrl("/settlement/" + id + "?month=2025-08"))
                .andExpect(flash().attribute("ok", containsString("One decision is still needed")));
        mockMvc.perform(get("/settlement/" + id).param("month", "2025-08")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Finish this month")))
                .andExpect(content().string(containsString("Deductions larger than the pay")))
                .andExpect(content().string(not(containsString("Settle the month"))));
        mockMvc.perform(get("/pay").param("month", "2025-08"))
                .andExpect(content().string(containsString("Days closed, one decision left")));

        // Settling before the decision is refused; the shortfall then becomes an advance (money the worker owes).
        mockMvc.perform(post("/settlement/" + id + "/settle").header("Referer", "http://localhost/settlement/" + id)
                        .param("month", "2025-08").param("expectedNetPaise", "0"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/settlement/" + id + "/shortfall").param("month", "2025-08").param("choice", "TO_ADVANCE")
                        .param("reason", "owes for the vase"))
                .andExpect(flash().attribute("ok", containsString("advance")));
        assertThat(settlementService.advances(id)).singleElement()
                .satisfies(a -> assertThat(a.balancePaise()).isEqualTo(10645));

        mockMvc.perform(get("/settlement/" + id).param("month", "2025-08"))
                .andExpect(content().string(containsString("Settle the month")));
        mockMvc.perform(post("/settlement/" + id + "/settle").param("month", "2025-08").param("expectedNetPaise", "0"))
                .andExpect(flash().attribute("ok", containsString("is settled")));
        mockMvc.perform(get("/settlement/" + id).param("month", "2025-08"))
                .andExpect(content().string(containsString("Settled")))
                .andExpect(content().string(containsString("Reopen this month")));
    }

    @Test
    void daysCanBeReopenedAndACorrectionUndoneBeforeClosingAgain() throws Exception {
        Long id = marchWorker("Undo Maid");
        mockMvc.perform(post("/settlement/" + id + "/correction").param("month", "2025-08").param("direction", "TAKE")
                .param("amount", "300").param("owed", "yes").param("reason", "typed the wrong worker"));
        mockMvc.perform(post("/pay/close").param("workerId", id.toString()).param("month", "2025-08"));

        // Rounding of an open month can be changed and set back to exact.
        mockMvc.perform(post("/settlement/" + id + "/rounding").param("month", "2025-08").param("mode", "NEAREST"))
                .andExpect(flash().attribute("ok", containsString("Rounding saved")));
        mockMvc.perform(post("/settlement/" + id + "/rounding").param("month", "2025-08").param("mode", "EXACT"))
                .andExpect(flash().attribute("ok", containsString("Rounding removed")));

        mockMvc.perform(post("/settlement/" + id + "/reopen-days").header("Referer", "http://localhost/settlement/" + id)
                        .param("month", "2025-08").param("reason", "wrong deduction"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/settlement/" + id + "/reopen-days").param("month", "2025-08").param("reason", "wrong deduction")
                        .param("sure", "yes"))
                .andExpect(flash().attribute("ok", containsString("open again")));
        mockMvc.perform(get("/settlement/" + id).param("month", "2025-08"))
                .andExpect(content().string(containsString("Replaced")))
                .andExpect(content().string(containsString("Undo this")));

        List<FinancialAdjustment> made = adjustments.findTargeting(id, LocalDate.of(2025, 8, 1));
        assertThat(made).hasSize(1);
        Long adjustmentId = made.getFirst().getId();
        mockMvc.perform(post("/settlement/" + id + "/undo-adjustment").param("month", "2025-08")
                        .param("adjustmentId", adjustmentId.toString()).param("reason", "not this worker"))
                .andExpect(flash().attribute("ok", containsString("Undone")));
        mockMvc.perform(post("/settlement/" + id + "/undo-adjustment").header("Referer", "http://localhost/settlement/" + id)
                        .param("month", "2025-08").param("adjustmentId", adjustmentId.toString()).param("reason", "again"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(get("/settlement/" + id).param("month", "2025-08"))
                .andExpect(content().string(containsString("Undone")));

        mockMvc.perform(post("/pay/close").param("workerId", id.toString()).param("month", "2025-08"))
                .andExpect(flash().attribute("ok", containsString("Still to pay: ₹193.55")));
    }

    @Test
    void anotherWorkersCorrectionCannotBeUndoneFromThisPage() throws Exception {
        Long owner = marchWorker("Owner Of Fix");
        Long other = marchWorker("Other Worker");
        mockMvc.perform(post("/settlement/" + owner + "/correction").param("month", "2025-08").param("direction", "ADD")
                .param("amount", "50").param("reason", "sweets"));
        Long adjustmentId = adjustments.findTargeting(owner, LocalDate.of(2025, 8, 1)).getFirst().getId();
        mockMvc.perform(post("/settlement/" + other + "/undo-adjustment").header("Referer", "http://localhost/settlement/" + other)
                        .param("month", "2025-08").param("adjustmentId", adjustmentId.toString()).param("reason", "x"))
                .andExpect(flash().attributeExists("error"));
        assertThat(adjustments.isReversed(adjustmentId)).isFalse();
    }

    @Test
    void profileOffersExtraWorkPayTypoFixesAndTheChangeHistory() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Extra Cook").param("typeId", "2").param("start", "2026-01-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "5000").param("days", "MONDAY", "TUESDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Extra Cook")).findFirst().orElseThrow().getId();

        mockMvc.perform(get("/staff/" + id + "/profile")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Pay for extra work")))
                .andExpect(content().string(containsString("Monthly salary")))
                .andExpect(content().string(containsString("Fix a typing mistake")))
                .andExpect(content().string(containsString("Change history")))
                .andExpect(content().string(containsString("Added as a worker")));

        PayRate salary = payService.rateHistory(id).getFirst();
        mockMvc.perform(post("/staff/" + id + "/rate/" + salary.getId() + "/fix").param("amount", "5100").param("reason", "typed 5000"))
                .andExpect(flash().attribute("ok", containsString("fixed")));
        mockMvc.perform(get("/staff/" + id + "/profile")).andExpect(content().string(containsString("₹5100.00")))
                .andExpect(content().string(containsString("Pay amount typing mistake fixed")));

        mockMvc.perform(post("/staff/" + id + "/extra").param("type", "EXTRA_DAY").param("amount", "400").param("from", "2026-02-01"))
                .andExpect(flash().attribute("ok", containsString("Extra-work pay saved")));
        mockMvc.perform(post("/staff/" + id + "/extra").header("Referer", "http://localhost/staff/" + id + "/profile")
                        .param("type", "MONTHLY_SALARY").param("amount", "400").param("from", "2026-02-01"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(get("/staff/" + id + "/profile"))
                .andExpect(content().string(containsString("for a day worked on a day off")));

        PayRate extra = payService.rateHistory(id).stream().filter(r -> r.getRateType() == RateType.EXTRA_DAY).findFirst().orElseThrow();
        mockMvc.perform(post("/staff/" + id + "/rate/" + salary.getId() + "/end").header("Referer", "http://localhost/staff/" + id + "/profile")
                        .param("last", "2026-03-31"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(post("/staff/" + id + "/rate/" + extra.getId() + "/end").param("last", "2026-03-31"))
                .andExpect(flash().attribute("ok", containsString("ends after 2026-03-31")));
        assertThat(payService.rateHistory(id).stream().filter(r -> r.getRateType() == RateType.EXTRA_DAY).findFirst().orElseThrow()
                .getEffectiveTo()).isEqualTo(LocalDate.of(2026, 3, 31));

        // A rate of another worker is not reachable through this worker's address.
        mockMvc.perform(post("/staff/" + (id + 999) + "/rate/" + salary.getId() + "/fix").header("Referer", "http://localhost/staff")
                        .param("amount", "1").param("reason", "x"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void jobsCanBeAddedAndOpenMoneyIsShownBeforeSomeoneLeaves() throws Exception {
        mockMvc.perform(post("/staff/jobs").param("name", "Night guard"))
                .andExpect(flash().attribute("ok", containsString("Night guard")));
        mockMvc.perform(post("/staff/jobs").header("Referer", "http://localhost/staff").param("name", "night guard"))
                .andExpect(flash().attributeExists("error"));
        mockMvc.perform(get("/staff/add")).andExpect(content().string(containsString("Night guard")));

        Long id = marchWorker("Leaving Maid");
        mockMvc.perform(post("/pay/close").param("workerId", id.toString()).param("month", "2025-08"));
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Money still open for")))
                .andExpect(content().string(containsString("₹193.55 unpaid")));
    }

    @Test
    void aCorrectedDayShowsItsEarlierVersionsAndPaymentsShowPlainMethodNames() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Chain Maid").param("typeId", "1").param("start", "2025-09-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "3000")
                .param("days", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Chain Maid")).findFirst().orElseThrow().getId();
        mockMvc.perform(post("/work/all-present").param("date", "2025-09-01"));
        Long recordId = com.homeexpense.controller.MonthEndActionsTest.currentRecord(mockMvc, id);
        mockMvc.perform(post("/attendance/" + id + "/correct").param("recordId", recordId.toString()).param("month", "2025-09")
                .param("outcome", "NOT_DONE").param("absence", "APPROVED_LEAVE").param("reason", "she was on leave"));
        mockMvc.perform(get("/attendance/" + id).param("month", "2025-09"))
                .andExpect(content().string(containsString("See the 1 earlier version")))
                .andExpect(content().string(containsString("<span> · Corrected: she was on leave</span>")));

        mockMvc.perform(post("/pay/payment").param("workerId", id.toString()).param("amount", "100").param("method", "BANK_TRANSFER")
                .param("month", "2025-09"));
        mockMvc.perform(get("/pay/history/" + id)).andExpect(content().string(containsString("Bank transfer")))
                .andExpect(content().string(not(containsString("BANK_TRANSFER</span>"))));
    }

    /** The id of the worker's only current record, read from the attendance page's correction form. */
    static Long currentRecord(MockMvc mockMvc, Long workerId) throws Exception {
        String page = mockMvc.perform(get("/attendance/" + workerId).param("month", "2025-09")).andReturn().getResponse().getContentAsString();
        String marker = "name=\"recordId\" value=\"";
        int at = page.indexOf(marker);
        assertThat(at).isPositive();
        return Long.valueOf(page.substring(at + marker.length(), page.indexOf('"', at + marker.length())));
    }
}
