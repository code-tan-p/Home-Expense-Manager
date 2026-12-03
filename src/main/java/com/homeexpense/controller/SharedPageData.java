package com.homeexpense.controller;

import com.homeexpense.household.HouseholdUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Facts every page needs, such as who is signed in (for the greeting and the "Sign out" button). */
@ControllerAdvice
public class SharedPageData {

    /**
     * Makes sure the session exists before a page starts to draw. The form protection token is kept in the session, and a
     * long page can already be on its way to the browser when its first form asks for the token.
     */
    @ModelAttribute
    public void ensureSession(HttpServletRequest request) {
        request.getSession();
    }

    @ModelAttribute("signedInName")
    public String signedInName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof HouseholdUser user ? user.getDisplayName() : null;
    }
}
