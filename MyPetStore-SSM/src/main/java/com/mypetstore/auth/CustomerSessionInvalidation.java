package com.mypetstore.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;

public class CustomerSessionInvalidation {
    private final LogoutHandler cleanup;

    CustomerSessionInvalidation(String sessionCookie) {
        this.cleanup = new CompositeLogoutHandler(
                new SecurityContextLogoutHandler(), new CookieClearingLogoutHandler(sessionCookie));
    }

    void clear(HttpServletRequest request, HttpServletResponse response) {
        cleanup.logout(request, response, SecurityContextHolder.getContext().getAuthentication());
    }

    public void clearAndRedirectToLogin(HttpServletRequest request, HttpServletResponse response) {
        clear(request, response);
        LoginReturnTargets.redirect(request, response, "/login");
    }
}
