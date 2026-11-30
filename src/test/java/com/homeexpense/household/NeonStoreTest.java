package com.homeexpense.household;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Needs a throw-away Postgres database. Set NEON_TEST_URL, for example
 * {@code postgresql://postgres:pw@localhost:55432/neondb?sslmode=disable}. Skipped when it is not set.
 */
class NeonStoreTest {

    private static final String URL = System.getenv("NEON_TEST_URL");

    @Test
    void savedFilesComeBackAfterTheDiskIsWiped(@TempDir Path disk1, @TempDir Path disk2) throws Exception {
        assumeTrue(URL != null && !URL.isBlank(), "NEON_TEST_URL is not set");
        clean();
        write(disk1.resolve("accounts.db"), "first");
        NeonStore store = new NeonStore(disk1, URL);
        store.sync();

        NeonStore.restoreAll(disk2, URL);
        assertThat(Files.exists(disk2.resolve("accounts.db"))).isTrue();
        assertThat(read(disk2.resolve("accounts.db"))).isEqualTo("first");
    }

    @Test
    void anOlderInstanceCannotOverwriteWhatANewerOneSaved(@TempDir Path older, @TempDir Path newer) throws Exception {
        assumeTrue(URL != null && !URL.isBlank(), "NEON_TEST_URL is not set");
        clean();
        write(older.resolve("accounts.db"), "v1");
        NeonStore olderStore = new NeonStore(older, URL);
        olderStore.sync();

        NeonStore.forgetRestoredState();
        NeonStore.restoreAll(newer, URL);
        NeonStore newerStore = new NeonStore(newer, URL);
        write(newer.resolve("accounts.db"), "v2-from-new-instance");
        newerStore.sync();

        write(older.resolve("accounts.db"), "v1-changed-by-old-instance");
        olderStore.sync();

        Path check = Files.createTempDirectory("neon-check");
        NeonStore.forgetRestoredState();
        NeonStore.restoreAll(check, URL);
        assertThat(read(check.resolve("accounts.db"))).isEqualTo("v2-from-new-instance");
    }

    /** A real SQLite file so VACUUM INTO works; the single value is stored in a table. */
    private static void write(Path file, String value) throws Exception {
        Files.deleteIfExists(file);
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement s = c.createStatement()) {
            s.execute("CREATE TABLE t (v TEXT)");
            s.execute("INSERT INTO t VALUES ('" + value + "')");
        }
    }

    private static String read(Path file) throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement s = c.createStatement(); var r = s.executeQuery("SELECT v FROM t")) {
            r.next();
            return r.getString(1);
        }
    }

    private static void clean() throws Exception {
        NeonStore.forgetRestoredState();
        try (Connection c = NeonStore.connect(URL); Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS db_snapshot");
        }
    }
}
