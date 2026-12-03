import java.nio.file.Files;
import java.nio.file.Path;

import org.flywaydb.core.Flyway;

/**
 * Builds an empty household database with the computer program's own Flyway, from the same migration files. The phone
 * app copies the schema history (with Flyway's checksums) out of this file, so a database made on the phone looks
 * exactly like one made on the computer.
 *
 * <p>Usage: {@code java -cp <classpath> MakeSchema.java <migration folder> <output .db>}
 */
public class MakeSchema {
    public static void main(String[] args) throws Exception {
        Path migrations = Path.of(args[0]).toAbsolutePath();
        Path out = Path.of(args[1]).toAbsolutePath();
        Files.deleteIfExists(out);
        Flyway.configure()
                .dataSource("jdbc:sqlite:" + out + "?foreign_keys=true", null, null)
                .locations("filesystem:" + migrations)
                .load()
                .migrate();
        System.out.println("Schema written to " + out);
    }
}
