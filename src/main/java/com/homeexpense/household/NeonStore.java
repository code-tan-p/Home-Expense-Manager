package com.homeexpense.household;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps a copy of the database files in a Neon (Postgres) database, for hosts whose disk is wiped on every
 * restart. Switched on only when {@code DATABASE_URL} is set. The files are copied back to disk before the
 * application opens them ({@link #restoreAll(Path)}, called from main), copied to Neon every few seconds
 * while they change, and once more when the program stops.
 */
@Component
public class NeonStore {

    private static final Logger log = LoggerFactory.getLogger(NeonStore.class);
    private static final String TABLE = "CREATE TABLE IF NOT EXISTS db_snapshot ("
            + "name TEXT PRIMARY KEY, data BYTEA NOT NULL, updated_at TIMESTAMPTZ NOT NULL DEFAULT now())";

    private final Path dataDir;
    private final String url;
    private final Map<String, Integer> lastSent = new HashMap<>();

    public NeonStore(@Value("${home-expense.data-dir}") Path dataDir, @Value("${DATABASE_URL:}") String url) {
        this.dataDir = dataDir;
        this.url = url == null ? "" : url.strip();
    }

    public boolean enabled() {
        return !url.isEmpty();
    }

    /** Called before Spring starts: puts every saved file back on disk. */
    public static void restoreAll(Path dataDir) {
        String url = System.getenv("DATABASE_URL");
        if (url == null || url.isBlank()) {
            return;
        }
        try (Connection c = connect(url.strip()); Statement s = c.createStatement()) {
            s.execute(TABLE);
            int count = 0;
            try (ResultSet r = s.executeQuery("SELECT name, data FROM db_snapshot")) {
                while (r.next()) {
                    Path file = target(dataDir, r.getString(1));
                    Files.createDirectories(file.getParent());
                    Files.write(file, r.getBytes(2));
                    count++;
                }
            }
            log.info("Restored {} database file(s) from Neon", count);
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("Could not restore the records from Neon: " + e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 30_000)
    public synchronized void sync() {
        if (!enabled()) {
            return;
        }
        try (Connection c = connect(url)) {
            Set<String> present = new HashSet<>();
            for (Path file : localFiles()) {
                String name = dataDir.relativize(file).toString().replace('\\', '/');
                present.add(name);
                byte[] data = copyOf(file);
                int hash = Arrays.hashCode(data);
                Integer before = lastSent.get(name);
                if (before != null && before == hash) {
                    continue;
                }
                try (PreparedStatement p = c.prepareStatement("INSERT INTO db_snapshot (name, data, updated_at) VALUES (?,?,now()) "
                        + "ON CONFLICT (name) DO UPDATE SET data = EXCLUDED.data, updated_at = now()")) {
                    p.setString(1, name);
                    p.setBytes(2, data);
                    p.executeUpdate();
                }
                lastSent.put(name, hash);
            }
            for (String gone : new HashSet<>(lastSent.keySet())) {
                if (!present.contains(gone)) {
                    try (PreparedStatement p = c.prepareStatement("DELETE FROM db_snapshot WHERE name = ?")) {
                        p.setString(1, gone);
                        p.executeUpdate();
                    }
                    lastSent.remove(gone);
                }
            }
        } catch (SQLException | IOException e) {
            log.warn("Could not copy the records to Neon this time ({}). Will try again.", e.getMessage());
        }
    }

    @PreDestroy
    void finalSync() {
        sync();
    }

    private List<Path> localFiles() throws IOException {
        List<Path> files = new ArrayList<>();
        Path accounts = dataDir.resolve("accounts.db");
        if (Files.exists(accounts)) {
            files.add(accounts);
        }
        Path households = dataDir.resolve("households");
        if (Files.isDirectory(households)) {
            try (Stream<Path> list = Files.list(households)) {
                list.filter(p -> p.getFileName().toString().matches("\\d+\\.db")).forEach(files::add);
            }
        }
        return files;
    }

    /** A consistent copy of one SQLite file (VACUUM INTO folds in the write-ahead log), read into memory. */
    private byte[] copyOf(Path file) throws IOException, SQLException {
        Path copy = Files.createTempFile("neon-copy", ".db");
        Files.delete(copy);
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement s = c.createStatement()) {
            s.execute("PRAGMA busy_timeout = 5000");
            s.execute("VACUUM INTO '" + copy.toAbsolutePath().toString().replace("'", "''") + "'");
            return Files.readAllBytes(copy);
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    private static Path target(Path dataDir, String name) {
        Path file = dataDir.resolve(name).normalize();
        if (!file.startsWith(dataDir.normalize())) {
            throw new IllegalStateException("Unexpected file name in Neon: " + name);
        }
        return file;
    }

    /** Accepts Neon's {@code postgresql://user:password@host/db?sslmode=require} or a ready {@code jdbc:} URL. */
    static Connection connect(String url) throws SQLException {
        if (url.startsWith("jdbc:")) {
            return DriverManager.getConnection(url);
        }
        URI uri = URI.create(url);
        Properties props = new Properties();
        if (uri.getRawUserInfo() != null) {
            String[] parts = uri.getRawUserInfo().split(":", 2);
            props.setProperty("user", URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
            if (parts.length > 1) {
                props.setProperty("password", URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        String query = uri.getRawQuery() == null ? "sslmode=require" : uri.getRawQuery();
        int port = uri.getPort() == -1 ? 5432 : uri.getPort();
        return DriverManager.getConnection("jdbc:postgresql://" + uri.getHost() + ":" + port + uri.getPath() + "?" + query, props);
    }
}
