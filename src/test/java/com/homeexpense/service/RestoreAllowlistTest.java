package com.homeexpense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;

import com.homeexpense.exception.BusinessRuleException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** A restored backup may hold the triggers this program's migrations create, and nothing else. */
class RestoreAllowlistTest {

    private static SQLiteDataSource migrated(Path file, String target) {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + file.toAbsolutePath());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target(target).load().migrate();
        return source;
    }

    @Test
    void theProgramKnowsItsOwnTriggers() {
        assertThat(BackupService.knownTriggersAndViews()).contains("trg_audit_event_no_update", "trg_expense_no_delete");
    }

    @Test
    void aRealBackupAtTheCurrentVersionIsAccepted(@TempDir Path dir) {
        Path file = dir.resolve("current.db");
        migrated(file, "latest");
        BackupService.validate(file);
    }

    @Test
    void anOlderBackupWithFewerTriggersIsAccepted(@TempDir Path dir) {
        Path file = dir.resolve("old.db");
        migrated(file, "8");
        BackupService.validate(file);
    }

    @Test
    void aFileWithAnExtraTriggerIsRefused(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("evil-trigger.db");
        SQLiteDataSource source = migrated(file, "latest");
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TRIGGER evil AFTER INSERT ON worker BEGIN SELECT 1; END");
        }
        assertThatThrownBy(() -> BackupService.validate(file)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("did not create");
    }

    @Test
    void aFileWithAnExtraViewIsRefused(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("evil-view.db");
        SQLiteDataSource source = migrated(file, "latest");
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE VIEW sneaky AS SELECT * FROM worker");
        }
        assertThatThrownBy(() -> BackupService.validate(file)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("did not create");
    }
}
