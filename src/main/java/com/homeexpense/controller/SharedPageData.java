package com.homeexpense.controller;

import com.homeexpense.household.HouseholdUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Facts every page needs, such as who is signed in (for the greeting and the "Sign out" button). */
@ControllerAdvice
public class SharedPageData {

    private final boolean recordsAtRisk;

    /**
     * On a host with no disk of its own (HOME_EXPENSE_HOSTED=true) the records survive a restart only when a Neon
     * database is connected (DATABASE_URL). Without it, every page warns.
     */
    public SharedPageData(@Value("${home-expense.hosted:false}") boolean hosted, @Value("${DATABASE_URL:}") String databaseUrl) {
        this.recordsAtRisk = hosted && (databaseUrl == null || databaseUrl.isBlank());
    }

    @ModelAttribute("recordsAtRisk")
    public boolean recordsAtRisk() {
        return recordsAtRisk;
    }

    @ModelAttribute("signedInName")
    public String signedInName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof HouseholdUser user ? user.getDisplayName() : null;
    }
}
