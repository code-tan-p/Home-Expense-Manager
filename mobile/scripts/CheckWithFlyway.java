import java.nio.file.Path;

import org.flywaydb.core.Flyway;

/**
 * Opens a database file the way the computer program does (Flyway with validation) and fails if Flyway would refuse
 * it. Used to check that a backup made on the phone can be restored on the computer.
 *
 * <p>Usage: {@code java -cp <classpath> CheckWithFlyway.java <migration folder> <file .db>}
 */
public class CheckWithFlyway {
    public static void main(String[] args) {
        Path migrations = Path.of(args[0]).toAbsolutePath();
        Path file = Path.of(args[1]).toAbsolutePath();
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:sqlite:" + file + "?foreign_keys=true", null, null)
                .locations("filesystem:" + migrations)
                .load();
        flyway.validate();
        var result = flyway.migrate();
        System.out.println("Flyway accepted the file; migrations run now: " + result.migrationsExecuted);
    }
}
