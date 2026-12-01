package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.account.AdminPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class AdminViewAdvice {

    @ModelAttribute("adminName")
    public String adminName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AdminPrincipal principal) {
            String name = principal.displayName();
            return name == null || name.isBlank() ? principal.username() : name;
        }
        return "";
    }
}
