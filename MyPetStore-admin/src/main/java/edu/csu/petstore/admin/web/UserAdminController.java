package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.user.UserAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @PostMapping("/manage/user/profile")
    public String save(@RequestParam(required = false) Long userId,
                       @RequestParam(required = false) String displayName,
                       @RequestParam(required = false) String email,
                       @RequestParam(required = false) String phone,
                       RedirectAttributes redirectAttributes) {
        String error = userAdminService.save(userId, displayName, email, phone);
        if (error != null) {
            redirectAttributes.addFlashAttribute("userError", error);
        } else {
            redirectAttributes.addFlashAttribute("userNotice", "资料已保存");
        }
        return "redirect:/manage/user";
    }

    @PostMapping("/manage/user/status")
    public String status(@RequestParam(required = false) Long userId,
                         @RequestParam(required = false) String status,
                         RedirectAttributes redirectAttributes) {
        String error = userAdminService.changeStatus(userId, status);
        if (error != null) {
            redirectAttributes.addFlashAttribute("userError", error);
        } else {
            redirectAttributes.addFlashAttribute("userNotice", "ENABLED".equals(status) ? "账号已启用" : "账号已停用");
        }
        return "redirect:/manage/user";
    }
}
