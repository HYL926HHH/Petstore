package com.mypetstore.cart;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.auth.CustomerStateRow;
import com.mypetstore.auth.LoginCredentialsRow;
import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@MockitoBean(types = {CatalogProductMapper.class, CategoryMapper.class})
class CartAddMvcTest {
    private static final long USER_ID = 41;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private CartMapper carts;

    @Test
    void aValidAnonymousAddOnlyRemembersTheCanonicalProductGet() throws Exception {
        MockHttpSession session = guestWithCartReturnTarget();
        mvc.perform(post("/cart/items/add").session(session).with(csrf())
                        .param("productId", "00431").param("quantity", "7").param("returnTo", "/cart"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));
        assertLoginReturnsTo(session, "/product?id=431");
        verifyNoInteractions(carts);
    }

    @ParameterizedTest
    @MethodSource("invalidProductIds")
    void anInvalidAnonymousAddClearsTheEarlierCartReturnTarget(List<String> values) throws Exception {
        MockHttpSession session = guestWithCartReturnTarget();
        var add = post("/cart/items/add").session(session).with(csrf()).param("quantity", "1");
        if (!values.isEmpty()) {
            add.param("productId", values.toArray(String[]::new));
        }
        mvc.perform(add).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        assertLoginReturnsTo(session, "/main");
        verifyNoInteractions(carts);
    }

    private static Stream<List<String>> invalidProductIds() {
        return Stream.of(List.of(), List.of("431", "431"), List.of("+431"), List.of("-431"),
                List.of(" 431"), List.of("0"), List.of("9223372036854775808"));
    }

    @Test
    void theSecurityChainRejectsUndeclaredMethodAndPathPairs() throws Exception {
        var identity = UsernamePasswordAuthenticationToken.authenticated(new CustomerIdentity(USER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        mvc.perform(get("/cart/items/add").with(authentication(identity)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/cart").with(authentication(identity)).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(carts);
    }

    @Test
    void repeatedQuantityIsRejectedBeforeCartReads() throws Exception {
        when(accounts.selectCustomerState(USER_ID)).thenReturn(new CustomerStateRow(USER_ID, "加购验收",
                "CUSTOMER", "ENABLED"));
        var identity = UsernamePasswordAuthenticationToken.authenticated(new CustomerIdentity(USER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        mvc.perform(post("/cart/items/add").with(authentication(identity)).with(csrf())
                        .param("productId", "431").param("quantity", "2", "2"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(carts);
    }

    private MockHttpSession guestWithCartReturnTarget() throws Exception {
        return (MockHttpSession) mvc.perform(get("/cart"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"))
                .andReturn().getRequest().getSession(false);
    }

    private void assertLoginReturnsTo(MockHttpSession session, String expected) throws Exception {
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("add-fixture")).thenReturn(new LoginCredentialsRow(
                USER_ID, passwordEncoder.encode(password), "CUSTOMER", "ENABLED"));
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "add-fixture").param("password", password))
                .andExpect(status().isFound()).andExpect(redirectedUrl(expected));
    }
}
