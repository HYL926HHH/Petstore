package com.mypetstore.community;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.auth.CustomerStateRow;
import com.mypetstore.auth.LoginCredentialsRow;
import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@MockitoBean(types = {CatalogProductMapper.class, CategoryMapper.class, CartMapper.class,
        PlatformTransactionManager.class})
class CommunityWriteMvcTest {
    private static final long USER_ID = 41;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private CommunityMapper comments;

    @Test
    void anonymousCommentRedirectsToLoginAndReturnsToCommunity() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(post("/community/comments").with(csrf())
                        .param("content", "想问问猫粮"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"))
                .andReturn().getRequest().getSession(false);
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("community-fixture")).thenReturn(new LoginCredentialsRow(
                USER_ID, passwordEncoder.encode(password), "CUSTOMER", "ENABLED"));
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "community-fixture").param("password", password))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/community"));
        verifyNoInteractions(comments);
    }

    @Test
    void signedInCustomerCanPostAComment() throws Exception {
        enableTestCustomer();
        when(comments.lastInsertId()).thenReturn(18L);

        mvc.perform(post("/community/comments").with(authentication(customer())).with(csrf())
                        .param("content", "  今晚带狗去公园  "))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/community#comment-18"));
        verify(comments).insertComment(USER_ID, null, null, "今晚带狗去公园");
        verify(comments).assignThread(18L);
    }

    @Test
    void signedInCustomerCanReplyToAnotherUser() throws Exception {
        enableTestCustomer();
        when(comments.selectById(8L)).thenReturn(new CommunityCommentRow(
                8L, null, 8L, 2L, "周同学", "求推荐牵引绳", LocalDateTime.of(2026, 12, 27, 20, 0)));
        when(comments.lastInsertId()).thenReturn(19L);

        mvc.perform(post("/community/replies").with(authentication(customer())).with(csrf())
                        .param("parentId", "8").param("content", "可以看看店里的短款"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/community#comment-19"));
        verify(comments).insertComment(USER_ID, 8L, 8L, "可以看看店里的短款");
    }

    @Test
    void blankCommentIsRejectedWithoutWriting() throws Exception {
        enableTestCustomer();

        mvc.perform(post("/community/comments").with(authentication(customer())).with(csrf())
                        .param("content", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//main/h1").string("评论未发表"));
        verify(comments, never()).insertComment(eq(USER_ID), isNull(), isNull(), any());
    }

    @Test
    void signedInCustomerSeesTheComposer() throws Exception {
        enableTestCustomer();
        when(comments.selectAll()).thenReturn(List.of());

        mvc.perform(get("/community").with(authentication(customer())))
                .andExpect(status().isOk())
                .andExpect(xpath("//form[@action='/community/comments']//textarea[@name='content']").exists())
                .andExpect(xpath("//form[@action='/community/comments']//input[@name='_csrf']").exists());
    }

    private static UsernamePasswordAuthenticationToken customer() {
        return UsernamePasswordAuthenticationToken.authenticated(new CustomerIdentity(USER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
    }

    private void enableTestCustomer() {
        when(accounts.selectCustomerState(USER_ID)).thenReturn(new CustomerStateRow(
                USER_ID, "社区验收", "CUSTOMER", "ENABLED"));
    }
}
