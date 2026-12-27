package com.mypetstore.community;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.auth.UserAuthSecurityConfig;
import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.cart.CartService;
import com.mypetstore.catalog.CatalogImageResolver;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@WebMvcTest(CommunityController.class)
@Import({CommunityService.class, CatalogImageResolver.class, UserAuthSecurityConfig.class,
        UserAuthService.class, CartService.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class, CommunityMapper.class})
class CommunityPageMvcTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private CommunityMapper comments;

    @Test
    void anonymousVisitorsCanReadCommentsAndAreAskedToLoginBeforePosting() throws Exception {
        when(comments.selectAll()).thenReturn(List.of(
                new CommunityCommentRow(8L, null, 8L, 1L, "林同学", "<今晚遛狗>", LocalDateTime.of(2026, 12, 27, 21, 8)),
                new CommunityCommentRow(9L, 8L, 8L, 2L, "周同学", "一起去公园", LocalDateTime.of(2026, 12, 27, 21, 16))));

        mvc.perform(get("/community"))
                .andExpect(status().isOk())
                .andExpect(xpath("//nav[@aria-label='主导航']//a[@href='/community']").string("社区"))
                .andExpect(xpath("//main//a[@href='/login?returnTo=/community']").string("登录后发表评论"))
                .andExpect(xpath("//article[@id='comment-8']//p[@class='community-content']").string("<今晚遛狗>"))
                .andExpect(xpath("//li[@id='comment-9']//em").string("林同学"))
                .andExpect(xpath("//form[@action='/community/comments']").doesNotExist())
                .andExpect(content().string(containsString("&lt;今晚遛狗&gt;")));
    }

    @Test
    void emptyBoardShowsTheComposerHint() throws Exception {
        when(comments.selectAll()).thenReturn(List.of());

        mvc.perform(get("/community"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@class='empty-state']").string("还没有评论，来发表第一条吧。"));
    }

    @Test
    void databaseFailureReturnsSafeErrorAndRetryLink() throws Exception {
        when(comments.selectAll()).thenThrow(new DataAccessResourceFailureException("sensitive-jdbc-address"));

        mvc.perform(get("/community"))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//a[@href='/community']").exists())
                .andExpect(content().string(containsString("社区暂时无法访问")))
                .andExpect(content().string(not(containsString("sensitive-jdbc-address"))));
    }
}
