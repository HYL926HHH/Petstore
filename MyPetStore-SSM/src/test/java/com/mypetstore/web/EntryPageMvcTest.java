package com.mypetstore.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.auth.UserAuthSecurityConfig;
import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.cart.CartService;
import com.mypetstore.catalog.CatalogImageResolver;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@WebMvcTest(EntryController.class)
@Import({UserAuthSecurityConfig.class, UserAuthService.class, CartService.class, CatalogImageResolver.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class})
class EntryPageMvcTest {
    @Autowired
    private MockMvc mvc;

    @Test
    void openingTheAppAsksForUserOrAdminBeforeLogin() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@role='dialog']//*[@id='role-title']").string("请选择身份"))
                .andExpect(xpath("//a[@href='/login']").string("我是用户"))
                .andExpect(xpath("//a[@href='/admin/login']").string("我是管理员"));
    }
}
