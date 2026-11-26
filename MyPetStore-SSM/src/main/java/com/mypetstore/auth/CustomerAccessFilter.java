package com.mypetstore.auth;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import static org.springframework.http.HttpMethod.GET;

final class CustomerAccessFilter extends OncePerRequestFilter {
    static final String DISPLAY_NAME = CustomerAccessFilter.class.getName() + ".displayName";
    private final List<Rule> protectedRules;
    private final List<RequestMatcher> navigationPages = List.of("main", "category", "product", "cart").stream()
            .<RequestMatcher>map(page -> PathPatternRequestMatcher.withDefaults().matcher(GET, "/" + page)).toList();
    private final UserAuthService accounts;
    private final LoginResponses responses;
    private final LoginReturnTargets returnTargets;
    private final LogoutHandler clearIdentity;

    CustomerAccessFilter(List<Rule> protectedRules, UserAuthService accounts, LoginResponses responses,
                         LoginReturnTargets returnTargets, String sessionCookie) {
        this.protectedRules = protectedRules;
        this.accounts = accounts;
        this.responses = responses;
        this.returnTargets = returnTargets;
        this.clearIdentity = new CompositeLogoutHandler(
                new SecurityContextLogoutHandler(), new CookieClearingLogoutHandler(sessionCookie));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Rule rule = protectedRules.stream().filter(item -> item.matcher().matches(request)).findFirst().orElse(null);
        boolean navigation = navigationPages.stream().anyMatch(matcher -> matcher.matches(request));
        if (rule == null && !navigation) {
            chain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof CustomerIdentity customer)) {
            if (rule != null) {
                loginRequired(request, response);
                return;
            }
            chain.doFilter(request, response);
            return;
        }

        Optional<String> displayName;
        try {
            displayName = accounts.activeCustomerDisplayName(customer.userId());
        } catch (DataAccessException unavailable) {
            responses.accessUnavailable(request, response);
            return;
        }
        if (displayName.isEmpty()) {
            clearIdentity.logout(request, response, authentication);
            if (rule != null) {
                loginRequired(request, response);
                return;
            }
        } else {
            if (rule != null && !rule.route().permits(authentication)) {
                responses.handle(request, response, new AccessDeniedException("Insufficient authority"));
                return;
            }
            if (navigation) {
                request.setAttribute(DISPLAY_NAME, displayName.get());
            }
        }
        chain.doFilter(request, response);
    }

    private void loginRequired(HttpServletRequest request, HttpServletResponse response) {
        returnTargets.commence(request, response, new InsufficientAuthenticationException("Customer login required"));
    }

    record Rule(ProtectedCustomerRoute route, RequestMatcher matcher) {
        Rule(ProtectedCustomerRoute route) {
            this(route, route.matcher());
        }
    }
}
