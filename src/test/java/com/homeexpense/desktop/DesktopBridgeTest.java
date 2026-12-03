package com.homeexpense.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;

/** The name suggested when the window asks where to save a download: the program's own, in plain characters. */
class DesktopBridgeTest {

    private static final URI SALARY = URI.create("http://127.0.0.1:8080/reports/salary.xlsx?month=2026-10");

    @Test
    void usesTheNameTheProgramSuggested() {
        assertThat(DesktopBridge.fileName("attachment; filename=\"salary-2026-10.xlsx\"", SALARY)).isEqualTo("salary-2026-10.xlsx");
        assertThat(DesktopBridge.fileName("attachment; filename*=UTF-8''salary%20%E2%82%B9.pdf", SALARY)).isEqualTo("salary ₹.pdf");
    }

    @Test
    void fallsBackToTheAddressAndNeverAllowsFolders() {
        assertThat(DesktopBridge.fileName("", SALARY)).isEqualTo("salary.xlsx");
        assertThat(DesktopBridge.fileName(null, URI.create("http://127.0.0.1:8080/backup/download"))).isEqualTo("download");
        assertThat(DesktopBridge.fileName("attachment; filename=\"../../etc/passwd\"", SALARY)).doesNotContain("/").doesNotContain("\\");
        assertThat(DesktopBridge.fileName("attachment; filename=\"\"", SALARY)).isEqualTo("salary.xlsx");
    }
}
