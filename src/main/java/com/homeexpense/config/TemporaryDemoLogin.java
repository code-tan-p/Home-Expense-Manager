package com.homeexpense.config;

import java.io.IOException;
import java.util.UUID;

import com.homeexpense.controller.SessionSignIn;
import com.homeexpense.household.AccountStore;
import com.homeexpense.service.AccountService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * TEMPORARY, to be removed: typing {@code xxx} as the email and {@code yyy} as the password on the sign-in page opens a
 * demo account. To remove it: delete this file, the {@code demoLogin} lines in SecurityConfig, the property
 * {@code home-expense.demo-login}, and set the email box in login.html back to {@code type="email"}.
 *
 * <p>It is a real account (Demo, demo@demo.local) with its own household, created the first time and then reused. Its
 * real password is random and never shown, so the only way in is these two words. The form token is still checked, and
 * it can be switched off with {@code home-expense.demo-login=false}.
 */
final class TemporaryDemoLogin extends OncePerRequestFilter {

    static final String USER = "xxx";
    static final String PASSWORD = "yyy";
    static final String EMAIL = "demo@demo.local";

    private final AccountService accounts;
    private final AccountStore store;
    private final SessionSignIn sessions;

    TemporaryDemoLogin(AccountService accounts, AccountStore store, SessionSignIn sessions) {
        this.accounts = accounts;
        this.store = store;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean login = "POST".equals(request.getMethod()) && (request.getContextPath() + "/login").equals(request.getRequestURI());
        if (login && USER.equals(request.getParameter("username")) && PASSWORD.equals(request.getParameter("password"))) {
            var demo = store.findByEmail(EMAIL).orElseGet(() -> {
                String random = UUID.randomUUID() + "-Demo-1!";
                return accounts.signUp("Demo", EMAIL, random, random);
            });
            sessions.signIn(request, response, demo);
            response.sendRedirect(request.getContextPath() + "/overview");
            return;
        }
        chain.doFilter(request, response);
    }
}
