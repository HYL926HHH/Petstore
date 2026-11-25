package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.account.AdminPrincipal;
import edu.csu.petstore.admin.config.DatabaseProbe;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {

    private final ObjectProvider<DatabaseProbe> databaseProbe;

    @Value("${mypetstore.database-name}")
    private String databaseName;

    public HomeController(ObjectProvider<DatabaseProbe> databaseProbe) {
        this.databaseProbe = databaseProbe;
    }

    @GetMapping("/")
    public String home(HttpServletRequest request, Model model) {
        model.addAttribute("databaseName", databaseName);
        model.addAttribute("port", request.getLocalPort());
        model.addAttribute("adminName", currentAdminName());
        DatabaseProbe probe = databaseProbe.getIfAvailable();
        model.addAttribute("connected", probe != null && probe.isConnected());
        return "home";
    }

    private static String currentAdminName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AdminPrincipal principal) {
            return principal.displayName();
        }
        return "";
    }
}
