package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.community.CommunityAdminService;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class CommunityAdminController {

    private final CommunityAdminService communityAdminService;

    public CommunityAdminController(CommunityAdminService communityAdminService) {
        this.communityAdminService = communityAdminService;
    }

    @PostMapping("/manage/community/delete")
    public String delete(@RequestParam(required = false) Long commentId, RedirectAttributes redirectAttributes) {
        String error;
        try {
            error = communityAdminService.delete(commentId);
        } catch (DataAccessException ex) {
            error = "暂时删不掉这条评论";
        }
        if (error != null) {
            redirectAttributes.addFlashAttribute("communityError", error);
        } else {
            redirectAttributes.addFlashAttribute("communityNotice", "评论已删除");
        }
        return "redirect:/manage/community";
    }
}
