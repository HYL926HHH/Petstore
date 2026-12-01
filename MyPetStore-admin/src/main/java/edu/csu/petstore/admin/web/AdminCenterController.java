package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.account.AdminCenterService;
import edu.csu.petstore.admin.account.AdminPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AdminCenterController {

    private final AdminCenterService adminCenterService;

    public AdminCenterController(AdminCenterService adminCenterService) {
        this.adminCenterService = adminCenterService;
    }

    @PostMapping("/manage/profile")
    public String save(@RequestParam(required = false) String displayName,
                       @RequestParam(required = false) String email,
                       @RequestParam(required = false) String phone,
                       RedirectAttributes redirectAttributes) {
        AdminPrincipal principal = currentAdmin();
        if (principal == null) {
            return "redirect:/login";
        }
        String error = adminCenterService.save(principal.id(), displayName, email, phone);
        if (error != null) {
            redirectAttributes.addFlashAttribute("profileError", error);
        } else {
            refreshName(principal, displayName == null ? "" : displayName.trim());
            redirectAttributes.addFlashAttribute("profileNotice", "个人资料已保存");
        }
        return "redirect:/manage/profile";
    }

    private static AdminPrincipal currentAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AdminPrincipal principal) {
            return principal;
        }
        return null;
    }

    private static void refreshName(AdminPrincipal principal, String displayName) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        AdminPrincipal updated = new AdminPrincipal(principal.id(), principal.username(), displayName, principal.avatar());
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                updated, authentication.getCredentials(), authentication.getAuthorities()));
    }
}
