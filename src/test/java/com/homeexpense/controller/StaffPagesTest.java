package com.homeexpense.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import com.homeexpense.SqliteIntegrationTest;
import com.homeexpense.service.DailyWorkService;
import com.homeexpense.service.WorkerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Staff opens on two big cards; viewing, adding and the Pay sheet are separate pages. */
@AutoConfigureMockMvc
class StaffPagesTest extends SqliteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WorkerService workerService;
    @Autowired
    private DailyWorkService dailyWork;
    @Autowired
    private com.homeexpense.service.ScheduleService scheduleService;
    @Autowired
    private com.homeexpense.service.CatalogService catalogService;

    @Test
    void staffOpensOnTwoCardsAndEachLeadsToItsOwnPage() throws Exception {
        mockMvc.perform(get("/staff")).andExpect(status().isOk())
                .andExpect(content().string(containsString("View staff")))
                .andExpect(content().string(containsString("Add staff")))
                .andExpect(content().string(containsString("/staff/list")))
                .andExpect(content().string(containsString("/staff/add")))
                .andExpect(content().string(not(containsString("Add a worker"))));
        mockMvc.perform(get("/staff/add")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Add a worker")));
        mockMvc.perform(get("/staff/list")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Add a worker"))));
    }

    @Test
    void addingAWorkerReturnsToTheListWithAPayButtonOnTheCard() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Sheet Cook").param("typeId", "2").param("start", "2026-03-01")
                        .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("days", "MONDAY", "TUESDAY"))
                .andExpect(redirectedUrl("/staff/list"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Sheet Cook")).findFirst().orElseThrow().getId();
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Sheet Cook")))
                .andExpect(content().string(containsString("/pay/sheet/" + id)));
    }

    @Test
    void thePaySheetShowsEachDayAndTheTaskDone() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Sheet Milkman").param("typeId", "3").param("start", "2026-04-01")
                .param("pay", "PER_UNIT").param("rate", "70"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Sheet Milkman")).findFirst().orElseThrow().getId();
        LocalDate day = LocalDate.of(2026, 4, 6);
        Long entry = dailyWork.dayView(day).workers().stream().filter(w -> w.worker().getId().equals(id)).findFirst().orElseThrow()
                .expected().getFirst().entry().getId();
        mockMvc.perform(post("/work/done").param("date", day.toString()).param("workerId", id.toString())
                .param("entryId", entry.toString()).param("quantity", "2"));

        mockMvc.perform(get("/pay/sheet/" + id).param("month", "2026-04")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Pay sheet")))
                .andExpect(content().string(containsString("Mon 6 Apr")))
                .andExpect(content().string(containsString("Tue 7 Apr")))
                .andExpect(content().string(containsString("Daily work")))
                .andExpect(content().string(containsString("✓ 2 L")))
                .andExpect(content().string(containsString("Came")))
                .andExpect(content().string(containsString("Month total")))
                .andExpect(content().string(containsString("1 time, 2 L")));
        mockMvc.perform(get("/pay/sheet/" + id).param("month", "2026-05")).andExpect(status().isOk())
                .andExpect(content().string(containsString("0 times")));
    }

    @Test
    void theJobCanBeChangedFromEditDetailsAndTheThemeSwitchIsAtTheTopRight() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Job Changer").param("typeId", "1").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("days", "MONDAY"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Job Changer")).findFirst().orElseThrow().getId();
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Edit details")))
                .andExpect(content().string(not(containsString("Change pay or last day"))))
                .andExpect(content().string(containsString("theme-top")));
        mockMvc.perform(post("/staff/" + id + "/job").param("typeId", "2"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("is now a")))
                .andExpect(redirectedUrl("/staff/list"));
        org.assertj.core.api.Assertions.assertThat(workerService.getWorker(id).getWorkerType().getId()).isEqualTo(2L);
        // a milkman is only paid by the litre, so a salaried worker cannot become one
        Long milk = workerService.listWorkerTypes().stream().filter(t -> t.getName().toLowerCase().contains("milk")).findFirst().orElseThrow().getId();
        mockMvc.perform(post("/staff/" + id + "/job").header("Referer", "http://localhost/staff/list").param("typeId", milk.toString()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("paid by the litre")));
        org.assertj.core.api.Assertions.assertThat(workerService.getWorker(id).getWorkerType().getId()).isEqualTo(2L);
    }

    @Test
    void tasksAndTimesPerDayAreSavedFromTheTable() throws Exception {
        mockMvc.perform(get("/staff/add")).andExpect(content().string(containsString("Cook")))
                .andExpect(content().string(containsString("Dishes")))
                .andExpect(content().string(containsString("Dusting")))
                .andExpect(content().string(containsString("Add your own task")))
                .andExpect(content().string(containsString("More detailed task selection")))
                .andExpect(content().string(containsString("data-detail-dialog")))
                .andExpect(content().string(containsString("data-remove-task")))
                .andExpect(content().string(containsString("data-grid-error")))
                .andExpect(content().string(containsString("10×")))
                .andExpect(content().string(containsString("Set all:")))
                .andExpect(content().string(not(containsString("data-set-column"))));
        mockMvc.perform(post("/staff").param("name", "Grid Cook").param("typeId", "2").param("start", "2026-03-01")
                        .param("pay", "MONTHLY_SALARY").param("rate", "4000")
                        .param("taskNames", "Cook", "Dishes", "Watering plants")
                        .param("times_MONDAY_0", "1").param("times_MONDAY_1", "2").param("times_MONDAY_2", "1")
                        .param("times_TUESDAY_0", "1").param("times_TUESDAY_1", "").param("times_TUESDAY_2", ""))
                .andExpect(redirectedUrl("/staff/list"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Grid Cook")).findFirst().orElseThrow().getId();
        var monday = scheduleService.entriesOn(id, LocalDate.of(2026, 4, 6));
        org.assertj.core.api.Assertions.assertThat(monday).hasSize(3);
        org.assertj.core.api.Assertions.assertThat(monday.stream().map(com.homeexpense.model.ScheduleEntry::getTimesPerDay).sorted().toList())
                .containsExactly(1, 1, 2);
        org.assertj.core.api.Assertions.assertThat(scheduleService.entriesOn(id, LocalDate.of(2026, 4, 7))).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(scheduleService.entriesOn(id, LocalDate.of(2026, 4, 8))).isEmpty();
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Watering plants")))
                .andExpect(content().string(containsString("Save tasks and days")));
        // nothing chosen at all is refused
        mockMvc.perform(post("/staff").header("Referer", "http://localhost/staff/add").param("name", "Grid Nobody").param("typeId", "2")
                        .param("start", "2026-03-01").param("pay", "MONTHLY_SALARY").param("rate", "4000")
                        .param("taskNames", "Cook").param("times_MONDAY_0", ""))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("at least one task")));
    }

    @Test
    void tickingAndCrossingOnThePaySheetRecordsAndCorrectsWork() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Tick Cook").param("typeId", "2").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Cook")
                .param("times_MONDAY_0", "1").param("times_TUESDAY_0", "1"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Tick Cook")).findFirst().orElseThrow().getId();
        Long cook = catalogService.activeTasks().stream().filter(t -> t.getName().equals("Cook")).findFirst().orElseThrow().getId();
        LocalDate monday = LocalDate.of(2026, 4, 6);
        String cell = "c_" + monday + "_" + cook;

        mockMvc.perform(get("/pay/sheet/" + id).param("month", "2026-04")).andExpect(content().string(containsString("Tick all tasks as per frequency")))
                .andExpect(content().string(containsString("✗ Not done")));

        // tick
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("1 change saved")))
                .andExpect(redirectedUrl("/pay/sheet/" + id + "?month=2026-04"));
        var current = dailyWork.history(id, monday, monday).stream().filter(com.homeexpense.model.WorkRecord::isCurrent).toList();
        org.assertj.core.api.Assertions.assertThat(current).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(current.getFirst().getOutcome()).isEqualTo(com.homeexpense.model.WorkOutcome.COMPLETED);
        // the same value again changes nothing
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("Nothing was changed")));
        // cross: a correction, so the tick stays in the history
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "ABSENT"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("1 change saved")));
        org.assertj.core.api.Assertions.assertThat(dailyWork.history(id, monday, monday)).hasSize(2);
        var crossed = dailyWork.history(id, monday, monday).stream().filter(com.homeexpense.model.WorkRecord::isCurrent).findFirst().orElseThrow();
        org.assertj.core.api.Assertions.assertThat(crossed.getOutcome()).isEqualTo(com.homeexpense.model.WorkOutcome.NOT_DONE);
        org.assertj.core.api.Assertions.assertThat(crossed.getAbsenceReason()).isEqualTo(com.homeexpense.model.AbsenceReason.UNAUTHORIZED_ABSENCE);
        // blank again: the record is voided, never deleted
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "NONE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("1 change saved")));
        org.assertj.core.api.Assertions.assertThat(dailyWork.history(id, monday, monday).stream().filter(com.homeexpense.model.WorkRecord::isCurrent)).isEmpty();
        // a task that is not scheduled that day can be ticked (extra work) but not crossed
        String wednesday = "c_" + LocalDate.of(2026, 4, 8) + "_" + cook;
        mockMvc.perform(post("/pay/sheet/" + id).header("Referer", "http://localhost/pay/sheet/" + id).param("month", "2026-04").param(wednesday, "ABSENT"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("not on the schedule")));
        // a day in another month is refused
        mockMvc.perform(post("/pay/sheet/" + id).header("Referer", "http://localhost/pay/sheet/" + id).param("month", "2026-05").param(cell, "DONE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("outside")));
    }

    @Test
    void theDefaultTasksAreOfferedToAMaidOnly() throws Exception {
        // Dusting exists in the household's task list because someone else uses it
        mockMvc.perform(post("/staff").param("name", "Dust Cook").param("typeId", "2").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Dusting").param("times_MONDAY_0", "1"));
        mockMvc.perform(post("/staff").param("name", "Maid Mia").param("typeId", "1").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Cook").param("times_MONDAY_0", "1"));
        mockMvc.perform(post("/staff").param("name", "Driver Dave").param("typeId", "4").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Errand").param("times_MONDAY_0", "1"));
        String page = mockMvc.perform(get("/staff/list")).andReturn().getResponse().getContentAsString();
        String maid = card(page, "maid mia");
        String driver = card(page, "driver dave");
        org.assertj.core.api.Assertions.assertThat(maid).contains("Dusting").contains("Dishes").contains("Clean");
        // a driver starts with no tasks of the Maid's list, only the ones chosen for them
        org.assertj.core.api.Assertions.assertThat(driver).contains("Errand").doesNotContain("Dusting").doesNotContain("Dishes");
        // the tasks-by-days table, with its "All days" row
        org.assertj.core.api.Assertions.assertThat(driver).contains("task-table").contains("Set all:").contains("times_MONDAY_0")
                .contains("data-task-check").contains("data-detail-dialog").contains("data-remove-task");
    }

    private static String card(String page, String lowerName) {
        int start = page.indexOf("data-name=\"" + lowerName + "\"");
        org.assertj.core.api.Assertions.assertThat(start).isGreaterThan(0);
        int next = page.indexOf("person-card", start + 1);
        return page.substring(start, next < 0 ? page.length() : next);
    }

    @Test
    void thePaySheetRecordsHowManyTimesATaskWasDone() throws Exception {
        mockMvc.perform(post("/staff").param("name", "Times Cook").param("typeId", "2").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Dishes")
                .param("times_MONDAY_0", "2"));
        Long id = workerService.listAllWorkers().stream().filter(w -> w.getName().equals("Times Cook")).findFirst().orElseThrow().getId();
        Long dishes = catalogService.activeTasks().stream().filter(t -> t.getName().equals("Dishes")).findFirst().orElseThrow().getId();
        LocalDate monday = LocalDate.of(2026, 4, 6);
        String cell = "c_" + monday + "_" + dishes;
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE:2"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("1 change saved")));
        var now = dailyWork.history(id, monday, monday).stream().filter(com.homeexpense.model.WorkRecord::isCurrent).toList();
        org.assertj.core.api.Assertions.assertThat(now).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(now.getFirst().getTimesDone()).isEqualTo(2);
        mockMvc.perform(get("/pay/sheet/" + id).param("month", "2026-04")).andExpect(content().string(containsString("2 times")));
        // the same again: nothing changes; a different number is a correction
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE:2"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("Nothing was changed")));
        mockMvc.perform(post("/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE:1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("ok", containsString("1 change saved")));
        org.assertj.core.api.Assertions.assertThat(dailyWork.history(id, monday, monday)).hasSize(2);
        mockMvc.perform(post("/pay/sheet/" + id).header("Referer", "http://localhost/pay/sheet/" + id).param("month", "2026-04").param(cell, "DONE:99"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute("error", containsString("between 1 and 20")));
    }
}
