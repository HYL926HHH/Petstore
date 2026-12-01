package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.account.AdminAccountService;
import edu.csu.petstore.admin.config.DatabaseProbe;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AccountPageController {

    private final AdminAccountService adminAccountService;
    private final ObjectProvider<DatabaseProbe> databaseProbe;

    @Value("${mypetstore.database-name}")
    private String databaseName;

    public AccountPageController(AdminAccountService adminAccountService,
                                 ObjectProvider<DatabaseProbe> databaseProbe) {
        this.adminAccountService = adminAccountService;
        this.databaseProbe = databaseProbe;
    }

    @GetMapping("/register")
    public String registerForm(HttpServletRequest request, Model model) {
        model.addAttribute("username", "");
        model.addAttribute("displayName", "");
        model.addAttribute("avatar", "person");
        addConnectionFacts(request, model);
        return "register";
    }

    @PostMapping("/register")
    public String register(@RequestParam(required = false) String username,
                           @RequestParam(required = false) String displayName,
                           @RequestParam(required = false) String password,
                           @RequestParam(required = false) String confirm,
                           @RequestParam(required = false) String avatar,
                           HttpServletRequest request,
                           Model model,
                           HttpSession session) {
        String error = adminAccountService.register(username, displayName, password, confirm, avatar);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("username", username == null ? "" : username);
            model.addAttribute("displayName", displayName == null ? "" : displayName);
            model.addAttribute("avatar", avatar == null ? "person" : avatar);
            addConnectionFacts(request, model);
            return "register";
        }
        session.setAttribute(LoginController.LOGIN_NOTICE, "注册成功，请登录");
        return "redirect:/login";
    }

    @GetMapping("/forgot-password")
    public String forgotForm(Model model) {
        model.addAttribute("username", "");
        return "forgot";
    }

    @PostMapping("/forgot-password")
    public String forgot(@RequestParam(required = false) String username,
                         @RequestParam(required = false) String password,
                         @RequestParam(required = false) String confirm,
                         Model model,
                         HttpSession session) {
        String error = adminAccountService.resetPassword(username, password, confirm);
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("username", username == null ? "" : username);
            return "forgot";
        }
        session.setAttribute(LoginController.LOGIN_NOTICE, "密码已更新，请登录");
        return "redirect:/login";
    }

    private void addConnectionFacts(HttpServletRequest request, Model model) {
        model.addAttribute("databaseName", databaseName);
        model.addAttribute("port", request.getLocalPort());
        DatabaseProbe probe = databaseProbe.getIfAvailable();
        model.addAttribute("connected", probe != null && probe.isConnected());
    }
}
