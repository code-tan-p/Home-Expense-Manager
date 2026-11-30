package com.homeexpense.household;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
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
 *
 * <p>Every row carries a revision number. A copy is written only if the row still has the revision this
 * program last read or wrote, so an older instance that is shutting down during a deploy can never overwrite
 * what the newer instance saved. A refused write is logged and retried from the current state of nothing:
 * the older instance simply stops writing that file.
 */
@Component
public class NeonStore {

    private static final Logger log = LoggerFactory.getLogger(NeonStore.class);
    private static final String TABLE = "CREATE TABLE IF NOT EXISTS db_snapshot ("
            + "name TEXT PRIMARY KEY, data BYTEA NOT NULL, updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), "
            + "rev BIGINT NOT NULL DEFAULT 1)";
    private static final String ADD_REV = "ALTER TABLE db_snapshot ADD COLUMN IF NOT EXISTS rev BIGINT NOT NULL DEFAULT 1";

    /** Revision and content hash of every row read at start-up, handed to the instance that syncs afterwards. */
    private static final Map<String, Long> RESTORED_REV = new HashMap<>();
    private static final Map<String, String> RESTORED_HASH = new HashMap<>();

    private final Path dataDir;
    private final String url;
    private final Map<String, Long> rev = new HashMap<>();
    private final Map<String, String> lastHash = new HashMap<>();
    private final Map<String, String> lastSignature = new HashMap<>();
    private final Set<String> refused = new HashSet<>();
    private boolean tableReady;

    public NeonStore(@Value("${home-expense.data-dir}") Path dataDir, @Value("${DATABASE_URL:}") String url) {
        this.dataDir = dataDir;
        this.url = url == null ? "" : url.strip();
        synchronized (RESTORED_REV) {
            rev.putAll(RESTORED_REV);
            lastHash.putAll(RESTORED_HASH);
        }
    }

    /** For tests: forget what an earlier restore in the same JVM read. */
    static void forgetRestoredState() {
        synchronized (RESTORED_REV) {
            RESTORED_REV.clear();
            RESTORED_HASH.clear();
        }
    }

    public boolean enabled() {
        return !url.isEmpty();
    }

    /** Called before Spring starts: puts every saved file back on disk. Refuses to start without the saved copy. */
    public static void restoreAll(Path dataDir) {
        restoreAll(dataDir, System.getenv("DATABASE_URL"));
    }

    static void restoreAll(Path dataDir, String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        SQLException last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                restoreOnce(dataDir, url.strip());
                return;
            } catch (SQLException | IOException e) {
                log.warn("Could not read the saved records from Neon (attempt {} of 5): {}", attempt, e.getMessage());
                if (e instanceof SQLException sql) {
                    last = sql;
                }
                try {
                    Thread.sleep(3000L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        // Starting with an empty disk would later overwrite the saved copy, so stop instead.
        throw new IllegalStateException("Could not restore the records from Neon. Check DATABASE_URL and that the "
                + "Neon project is running. The program did not start so the saved records are not overwritten.", last);
    }

    private static void restoreOnce(Path dataDir, String url) throws SQLException, IOException {
        try (Connection c = connect(url); Statement s = c.createStatement()) {
            s.execute(TABLE);
            s.execute(ADD_REV);
            int count = 0;
            try (ResultSet r = s.executeQuery("SELECT name, data, rev FROM db_snapshot")) {
                while (r.next()) {
                    String name = r.getString(1);
                    byte[] data = r.getBytes(2);
                    Path file = target(dataDir, name);
                    Files.createDirectories(file.getParent());
                    Files.write(file, data);
                    synchronized (RESTORED_REV) {
                        RESTORED_REV.put(name, r.getLong(3));
                        RESTORED_HASH.put(name, sha256(data));
                    }
                    count++;
                }
            }
            log.info("Restored {} database file(s) from Neon", count);
        }
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 30_000)
    public synchronized void sync() {
        if (!enabled()) {
            return;
        }
        try (Connection c = connect(url)) {
            if (!tableReady) {
                try (Statement s = c.createStatement()) {
                    s.execute(TABLE);
                    s.execute(ADD_REV);
                }
                tableReady = true;
            }
            Set<String> present = new HashSet<>();
            for (Path file : localFiles()) {
                String name = dataDir.relativize(file).toString().replace('\\', '/');
                present.add(name);
                if (refused.contains(name)) {
                    continue;
                }
                String signature = signature(file);
                if (signature.equals(lastSignature.get(name))) {
                    continue;
                }
                byte[] data = copyOf(file);
                String hash = sha256(data);
                if (!hash.equals(lastHash.get(name))) {
                    if (!write(c, name, data)) {
                        refused.add(name);
                        continue;
                    }
                    lastHash.put(name, hash);
                }
                lastSignature.put(name, signature);
            }
            for (String gone : new HashSet<>(lastHash.keySet())) {
                if (!present.contains(gone) && !refused.contains(gone)) {
                    try (PreparedStatement p = c.prepareStatement("DELETE FROM db_snapshot WHERE name = ? AND rev = ?")) {
                        p.setString(1, gone);
                        p.setLong(2, rev.getOrDefault(gone, 0L));
                        p.executeUpdate();
                    }
                    lastHash.remove(gone);
                    lastSignature.remove(gone);
                    rev.remove(gone);
                }
            }
        } catch (SQLException | IOException e) {
            log.warn("Could not copy the records to Neon this time ({}). Will try again.", e.getMessage());
        }
    }

    /** Writes only if the row still has the revision this program knows; false when another instance changed it. */
    private boolean write(Connection c, String name, byte[] data) throws SQLException {
        Long known = rev.get(name);
        long newRev;
        if (known == null) {
            try (PreparedStatement p = c.prepareStatement("INSERT INTO db_snapshot (name, data, updated_at, rev) "
                    + "VALUES (?,?,now(),1) ON CONFLICT (name) DO NOTHING RETURNING rev")) {
                p.setString(1, name);
                p.setBytes(2, data);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) {
                        return refuse(name);
                    }
                    newRev = r.getLong(1);
                }
            }
        } else {
            try (PreparedStatement p = c.prepareStatement("UPDATE db_snapshot SET data = ?, updated_at = now(), rev = rev + 1 "
                    + "WHERE name = ? AND rev = ? RETURNING rev")) {
                p.setBytes(1, data);
                p.setString(2, name);
                p.setLong(3, known);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) {
                        return refuse(name);
                    }
                    newRev = r.getLong(1);
                }
            }
        }
        rev.put(name, newRev);
        return true;
    }

    private boolean refuse(String name) {
        log.warn("Neon holds a newer copy of {} written by another instance, so this instance stops saving it.", name);
        return false;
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

    /** Cheap change check: size and modification time of the file and its write-ahead log. */
    private static String signature(Path file) throws IOException {
        Path wal = file.resolveSibling(file.getFileName() + "-wal");
        return stamp(file) + "|" + stamp(wal);
    }

    private static String stamp(Path file) throws IOException {
        return Files.exists(file) ? Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis() : "-";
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

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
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
