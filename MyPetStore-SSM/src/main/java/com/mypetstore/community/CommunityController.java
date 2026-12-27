package com.mypetstore.community;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.view.RedirectView;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.web.DecimalFormInput;

import static com.mypetstore.community.CommunityRequestException.Reason.INVALID_INPUT;
import static com.mypetstore.community.CommunityRouteConfiguration.COMMENT_PATH;
import static com.mypetstore.community.CommunityRouteConfiguration.REPLY_PATH;

@Controller
public class CommunityController {
    private final CommunityService community;

    public CommunityController(CommunityService community) {
        this.community = community;
    }

    @GetMapping("/community")
    public String showCommunity(Model model) {
        model.addAttribute("threads", community.loadBoard());
        return "Community";
    }

    @PostMapping(COMMENT_PATH)
    public RedirectView postComment(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long id = community.postComment(customer.userId(), single(request, "content"));
        return seeOther("/community#comment-" + id);
    }

    @PostMapping(REPLY_PATH)
    public RedirectView reply(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long parentId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("parentId")).orElse(0);
        if (parentId == 0) {
            throw new CommunityRequestException(INVALID_INPUT, "回复对象有误，请刷新后重试。");
        }
        long id = community.reply(customer.userId(), parentId, single(request, "content"));
        return seeOther("/community#comment-" + id);
    }

    private static String single(HttpServletRequest request, String field) {
        String[] values = request.getParameterValues(field);
        if (values == null || values.length != 1) {
            throw new CommunityRequestException(INVALID_INPUT, "评论内容有误，请重新填写。");
        }
        return values[0];
    }

    private static RedirectView seeOther(String path) {
        RedirectView redirect = new RedirectView(path, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return redirect;
    }
}
