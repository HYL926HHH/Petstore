package edu.csu.petstore.admin.security;

import edu.csu.petstore.admin.account.AdminAccountService;
import edu.csu.petstore.admin.account.AdminPrincipal;
import edu.csu.petstore.admin.web.LoginController;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class AdminStatusFilter extends OncePerRequestFilter {

    private final AdminAccountService adminAccountService;

    public AdminStatusFilter(AdminAccountService adminAccountService) {
        this.adminAccountService = adminAccountService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AdminPrincipal principal)) {
            filterChain.doFilter(request, response);
            return;
        }
        boolean stillActive;
        try {
            stillActive = adminAccountService.isEnabledAdmin(principal.id());
        } catch (RuntimeException ex) {
            stillActive = false;
        }
        if (stillActive) {
            filterChain.doFilter(request, response);
            return;
        }
        SecurityContextHolder.clearContext();
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        if (request.getRequestURI().endsWith("/login")) {
            filterChain.doFilter(request, response);
            return;
        }
        HttpSession fresh = request.getSession(true);
        fresh.setAttribute(LoginController.LOGIN_ERROR, "请重新登录");
        response.sendRedirect(request.getContextPath() + "/login");
    }
}
