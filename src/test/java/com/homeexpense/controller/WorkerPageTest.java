package com.homeexpense.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import com.homeexpense.SqliteIntegrationTest;
import com.homeexpense.service.RoutineService;
import com.homeexpense.service.WorkerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** The page of one worker: details, small calendar, work with timings and ticks, adding and editing work. */
@AutoConfigureMockMvc
class WorkerPageTest extends SqliteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WorkerService workerService;
    @Autowired
    private RoutineService routine;

    private Long worker(String name) throws Exception {
        mockMvc.perform(post("/staff").param("name", name).param("typeId", "1").param("start", "2026-03-01")
                .param("pay", "MONTHLY_SALARY").param("rate", "4000").param("taskNames", "Sweep").param("times_MONDAY_0", "1"));
        return workerService.listAllWorkers().stream().filter(w -> w.getName().equals(name)).findFirst().orElseThrow().getId();
    }

    @Test
    void thePageShowsDetailsCalendarAndAnAddWorkButton() throws Exception {
        Long id = worker("Page Maid");
        mockMvc.perform(get("/staff/" + id)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Page Maid")))
                .andExpect(content().string(containsString("₹4000.00 a month")))
                .andExpect(content().string(containsString("mini-cal-grid")))
                .andExpect(content().string(containsString("+ Add work")))
                .andExpect(content().string(containsString("Edit tasks")));
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("/staff/" + id + "\"")));
        mockMvc.perform(get("/staff/" + id + "/work/new")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Add timing"))).andExpect(content().string(containsString("Evening")));
    }

    @Test
    void addWorkThenTickAMorningAndLeaveTheEveningUnticked() throws Exception {
        Long id = worker("Cook Maid");
        mockMvc.perform(post("/staff/" + id + "/work").param("task", "Cook").param("timing", "Morning", "Evening"))
                .andExpect(flash().attribute("ok", containsString("Cook was added")))
                .andExpect(redirectedUrl("/staff/" + id));
        var rows = routine.tasksOn(id, LocalDate.of(2026, 4, 6));
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().slots()).extracting(s -> s.slot().getName()).containsExactly("Morning", "Evening");
        Long morning = rows.getFirst().slots().getFirst().slot().getId();

        mockMvc.perform(get("/staff/" + id).param("date", "2026-04-06")).andExpect(content().string(containsString("Morning")))
                .andExpect(content().string(containsString("Evening"))).andExpect(content().string(containsString("not saved")));
        mockMvc.perform(post("/staff/" + id + "/routine/save").param("date", "2026-04-06").param("done", morning.toString()))
                .andExpect(flash().attribute("ok", containsString("Saved")));
        var saved = routine.tasksOn(id, LocalDate.of(2026, 4, 6)).getFirst().slots();
        assertThat(saved.get(0).done()).isTrue();
        assertThat(saved.get(1).done()).isFalse();
        mockMvc.perform(get("/staff/" + id).param("date", "2026-04-06")).andExpect(content().string(containsString("not done")))
                .andExpect(content().string(containsString("has-saved")));
        // saving the same again changes nothing; a later change is kept as the new value
        mockMvc.perform(post("/staff/" + id + "/routine/save").param("date", "2026-04-06").param("done", morning.toString()))
                .andExpect(flash().attribute("ok", containsString("Nothing was changed")));
        // a day in the future cannot be saved
        mockMvc.perform(post("/staff/" + id + "/routine/save").header("Referer", "http://localhost/staff/" + id)
                        .param("date", "2999-01-01").param("done", morning.toString()))
                .andExpect(flash().attribute("error", containsString("still to come")));
        // adding the same task again is refused; a task needs a timing
        mockMvc.perform(post("/staff/" + id + "/work").header("Referer", "http://localhost/staff/" + id + "/work/new")
                        .param("task", "cook").param("timing", "Night"))
                .andExpect(flash().attribute("error", containsString("already has")));
        mockMvc.perform(post("/staff/" + id + "/work").header("Referer", "http://localhost/staff/" + id + "/work/new")
                        .param("task", "Dust"))
                .andExpect(flash().attribute("error", containsString("at least one timing")));
    }

    @Test
    void timingsCanBeChangedAddedAndDeletedAndOldDaysKeepWhatWasTicked() throws Exception {
        Long id = worker("Edit Maid");
        mockMvc.perform(post("/staff/" + id + "/work").param("task", "Iron").param("timing", "Morning", "Evening"));
        var row = routine.tasksOn(id, LocalDate.of(2026, 4, 6)).getFirst();
        Long taskId = row.task().getId();
        Long morning = row.slots().get(0).slot().getId();
        Long evening = row.slots().get(1).slot().getId();
        mockMvc.perform(post("/staff/" + id + "/routine/save").param("date", "2026-04-06").param("done", morning.toString(), evening.toString()));

        mockMvc.perform(post("/staff/" + id + "/timing/" + morning + "/rename").param("name", "Early"))
                .andExpect(flash().attribute("ok", containsString("changed")));
        mockMvc.perform(post("/staff/" + id + "/work/" + taskId + "/timing").param("name", "Night"))
                .andExpect(flash().attribute("ok", containsString("added")));
        mockMvc.perform(post("/staff/" + id + "/work/" + taskId + "/timing").header("Referer", "http://localhost/staff/" + id)
                        .param("name", "night")).andExpect(flash().attribute("error", containsString("already")));
        // deleting a timing that was ticked ends it, so the old day still shows it
        mockMvc.perform(post("/staff/" + id + "/timing/" + evening + "/delete")).andExpect(flash().attribute("ok", containsString("deleted")));
        assertThat(routine.tasksOn(id, LocalDate.of(2026, 4, 6)).getFirst().slots()).extracting(s -> s.slot().getName())
                .contains("Evening");
        assertThat(routine.tasksOn(id, LocalDate.now()).getFirst().slots()).extracting(s -> s.slot().getName())
                .containsExactly("Early", "Night");
        // another worker cannot change this timing
        Long other = worker("Other Maid");
        mockMvc.perform(post("/staff/" + other + "/timing/" + morning + "/rename").header("Referer", "http://localhost/staff/" + other)
                        .param("name", "Hacked")).andExpect(flash().attribute("error", containsString("not found")));
        // deleting the whole task
        mockMvc.perform(post("/staff/" + id + "/work/" + taskId + "/delete")).andExpect(flash().attribute("ok", containsString("deleted")));
        assertThat(routine.tasksOn(id, LocalDate.now())).isEmpty();
        assertThat(routine.tasksOn(id, LocalDate.of(2026, 4, 6))).hasSize(1);
    }
}
