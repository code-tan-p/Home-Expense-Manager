package com.homeexpense.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.homeexpense.SqliteIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** On a host with no disk and no Neon database, every page says the records can be lost. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"home-expense.hosted=true", "DATABASE_URL="})
class HostedNoticeTest extends SqliteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theOverviewWarnsThatRecordsCanBeLost() throws Exception {
        mockMvc.perform(get("/backup")).andExpect(status().isOk())
                .andExpect(content().string(containsString("not being saved outside this server")));
    }

    @Test
    void anUnknownPageUsesPlainWording() throws Exception {
        mockMvc.perform(get("/no-such-page")).andExpect(content().string(not(containsString("Whitelabel"))));
    }
}
