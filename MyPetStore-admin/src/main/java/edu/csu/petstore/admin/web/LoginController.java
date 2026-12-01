package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.account.AdminPrincipal;
import edu.csu.petstore.admin.config.DatabaseProbe;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LoginController {

    public static final String LOGIN_ERROR = "LOGIN_ERROR";
    public static final String LOGIN_NOTICE = "LOGIN_NOTICE";
    public static final String LOGIN_USERNAME = "LOGIN_USERNAME";

    private final ObjectProvider<DatabaseProbe> databaseProbe;

    @Value("${mypetstore.database-name}")
    private String databaseName;

    public LoginController(ObjectProvider<DatabaseProbe> databaseProbe) {
        this.databaseProbe = databaseProbe;
    }

    @GetMapping("/login")
    public String login(HttpServletRequest request, Model model) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AdminPrincipal) {
            return "redirect:/";
        }
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(LOGIN_ERROR) != null) {
            model.addAttribute("error", session.getAttribute(LOGIN_ERROR));
            Object username = session.getAttribute(LOGIN_USERNAME);
            model.addAttribute("username", username == null ? "" : username);
            session.removeAttribute(LOGIN_ERROR);
            session.removeAttribute(LOGIN_USERNAME);
        } else {
            model.addAttribute("username", "");
            if (session != null && session.getAttribute(LOGIN_NOTICE) != null) {
                model.addAttribute("notice", session.getAttribute(LOGIN_NOTICE));
                session.removeAttribute(LOGIN_NOTICE);
            }
        }
        model.addAttribute("databaseName", databaseName);
        model.addAttribute("port", request.getLocalPort());
        DatabaseProbe probe = databaseProbe.getIfAvailable();
        model.addAttribute("connected", probe != null && probe.isConnected());
        return "login";
    }
}
