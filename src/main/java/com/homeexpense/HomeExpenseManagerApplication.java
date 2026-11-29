package com.homeexpense;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class HomeExpenseManagerApplication {

    public static void main(String[] args) {
        // With DATABASE_URL set (Neon), saved database files are put back on disk before anything opens them.
        String dir = System.getenv("HOME_EXPENSE_DATA_DIR");
        com.homeexpense.household.NeonStore.restoreAll(java.nio.file.Path.of(
                dir != null && !dir.isBlank() ? dir : System.getProperty("user.home") + "/.home-expense-manager"));
        SpringApplication.run(HomeExpenseManagerApplication.class, args);
    }
}
