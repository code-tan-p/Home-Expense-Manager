package com.homeexpense.desktop;

import java.util.List;

import com.homeexpense.household.AccountStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * In the installed program there is one household and no sign-in, so that household (number 1) is registered when
 * the program starts. Without this the nightly automatic backup, which goes through the registered households, would
 * never run. Records from the older one-household version are adopted as household 1 by {@code LegacyMigration}
 * before this runs, so nothing is lost.
 */
@Component
@ConditionalOnProperty(name = DesktopApp.SWITCH, havingValue = "true")
public class DesktopHousehold implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DesktopHousehold.class);

    private final AccountStore accounts;

    public DesktopHousehold(AccountStore accounts) {
        this.accounts = accounts;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Long> ids = accounts.householdIds();
        if (ids.contains(1L)) {
            return;
        }
        if (!ids.isEmpty()) {
            throw new IllegalStateException("This data folder already holds other households (" + ids + ") but not number 1, "
                    + "so it cannot be used by the installed program. Use a different data folder.");
        }
        accounts.ensureHousehold(1L);
        log.info("Household 1 registered for the installed program.");
    }
}
