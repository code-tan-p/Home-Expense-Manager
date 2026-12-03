package com.homeexpense;

import com.homeexpense.desktop.DesktopApp;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class HomeExpenseManagerApplication {

    public static void main(String[] args) {
        if (DesktopApp.requested()) {
            // The installed program: opens the browser, shows a small window, needs no sign-in.
            DesktopApp.run(args);
            return;
        }
        SpringApplication.run(HomeExpenseManagerApplication.class, args);
    }
}
