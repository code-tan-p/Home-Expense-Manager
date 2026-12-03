package com.homeexpense.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.homeexpense.household.AccountStore;
import com.homeexpense.service.BackupService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The installed program: one household on one computer, no sign-in. It runs on its own data folder. Household 1 is
 * registered at start so the nightly backup covers it, the screens open without signing in, and a backup file is
 * written for it.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DesktopModeTest {

    private static final Path DATA_DIR = tempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("home-expense.data-dir", DATA_DIR::toString);
        registry.add(DesktopApp.SWITCH, () -> "true");
        registry.add("home-expense.fixed-household", () -> "1");
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("home-expense-desktop-test-").resolve("data");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccountStore accounts;
    @Autowired
    private BackupService backups;

    @Test
    void householdOneIsRegisteredTheScreensOpenWithoutSigningInAndTheNightlyBackupRuns() throws Exception {
        assertThat(accounts.householdIds()).containsExactly(1L);

        mockMvc.perform(get("/overview")).andExpect(status().isOk()).andExpect(content().string(containsString("Overview")))
                .andExpect(content().string(not(containsString("Create your free account"))));
        mockMvc.perform(post("/staff").param("name", "Desktop Maid").param("typeId", "1").param("start", "2026-03-01")
                        .param("pay", "MONTHLY_SALARY").param("rate", "3000").param("days", "MONDAY"))
                .andExpect(flash().attribute("ok", containsString("was added")));
        mockMvc.perform(get("/staff/list")).andExpect(content().string(containsString("Desktop Maid")));

        backups.automaticBackup();
        try (var files = Files.list(DATA_DIR.resolve("backups").resolve("1"))) {
            assertThat(files.map(f -> f.getFileName().toString())).anyMatch(n -> n.matches("home-expense-\\d{4}-\\d{2}-\\d{2}\\.db"));
        }
    }

    @Test
    void anotherCopyAlreadyRunningIsRecognisedAndAnEmptyPortIsNot() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/actuator/health", exchange -> {
            byte[] body = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        int running = server.getAddress().getPort();
        try {
            assertThat(DesktopApp.alreadyRunning(running)).isTrue();
        } finally {
            server.stop(0);
        }
        assertThat(DesktopApp.alreadyRunning(running)).as("nothing is listening any more").isFalse();
        assertThat(DesktopApp.address(8080)).isEqualTo("http://127.0.0.1:8080/");
    }
}
