package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.auth.CustomerStateRow;
import com.mypetstore.auth.LoginCredentialsRow;
import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@MockitoBean(types = {CatalogProductMapper.class, CategoryMapper.class})
class CartReadMvcTest {
    private static final long CUSTOMER_ID = 41L;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private CartMapper carts;

    @Test
    void guestCartReturnsToTheProtectedGetAfterLogin() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(get("/cart"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"))
                .andReturn().getRequest().getSession(false);
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("cart-fixture")).thenReturn(new LoginCredentialsRow(
                CUSTOMER_ID, passwordEncoder.encode(password), "CUSTOMER", "ENABLED"));

        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "cart-fixture").param("password", password))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/cart"));
        verifyNoInteractions(carts);
    }

    @Test
    void guestBadgeShowsZeroAndLinksToTheCart() throws Exception {
        mvc.perform(get("/main"))
                .andExpect(status().isOk())
                .andExpect(xpath("//a[@href='/cart']//*[@data-cart-count]").string("0"));
        verifyNoInteractions(carts);
    }

    @Test
    void anEmptyCartOffersAPathToBrowseAndShowsZeroTotals() throws Exception {
        mvc.perform(get("/cart").with(customer("ENABLED")))
                .andExpect(status().isOk())
                .andExpect(xpath("//main//a[@href='/category']").string("去选购"))
                .andExpect(xpath("//*[@data-cart-count]").string("0"))
                .andExpect(xpath("//*[@data-cart-valid-total]").string("¥0.00"))
                .andExpect(xpath("//*[@data-cart-payable]").string("¥0.00"))
                .andExpect(xpath("//*[@data-cart-eligibility='EMPTY']").string("购物车为空，无法结算"))
                .andExpect(xpath("//main//a[@href='/checkout']").doesNotExist())
                .andExpect(xpath("//main//form").nodeCount(0));
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void cartUsesPrincipalAndDisplaysUnavailableRowsWithoutChargingTheirSubtotals() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(List.of(
                new CartItemRow(11, 51, 2, 17, "用品 <试用>", "images/products/FL-DLH-02/1.jpg", new BigDecimal("9.90"), 8, "ON_SALE"),
                new CartItemRow(12, 52, 3, 0, "已下架商品", "images/missing.jpg", new BigDecimal("31.00"), 0, "DRAFT"),
                new CartItemRow(13, 53, 1, 0, "已售完商品", "images/logo.png", new BigDecimal("25.45"), 0, "ON_SALE"),
                new CartItemRow(14, 54, 4, 9, "不足量商品", "images/logo.png", new BigDecimal("2.25"), 1, "ON_SALE"),
                new CartItemRow(15, 55, 1, 0, "另一件有效商品", "images/logo.png", new BigDecimal("2.25"), 1, "ON_SALE")
        ));

        mvc.perform(get("/cart").param("userId", "99").param("role", "ADMIN").with(customer("ENABLED")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(xpath("//a[@href='/cart']/@aria-current").string("page"))
                .andExpect(xpath("//*[@data-cart-count]").string("11"))
                .andExpect(xpath("//*[@data-cart-item-id]").nodeCount(5))
                .andExpect(xpath("//*[@data-cart-item-id='11']//a[@href='/product?id=51']").string("用品 <试用>"))
                .andExpect(xpath("//*[@data-cart-item-id='11']//img/@src").string("/images/products/FL-DLH-02/1.jpg"))
                .andExpect(xpath("//*[@data-cart-item-id='12']//img/@src").string("/images/logo.png"))
                .andExpect(xpath("//*[@data-cart-item-id='12']//a").doesNotExist())
                .andExpect(xpath("//*[@data-cart-item-id='12']//p[@class='cart-unavailable']").string("已下架"))
                .andExpect(xpath("//*[@data-cart-item-id='13']//p[@class='cart-unavailable']").string("售罄"))
                .andExpect(xpath("//*[@data-cart-item-id='14']//p[@class='cart-unavailable']").string("库存不足"))
                .andExpect(xpath("//*[@data-cart-item-id='14']//*[@data-cart-subtotal]").string("¥9.00"))
                .andExpect(xpath("//*[@data-cart-valid-total]").string("¥22.05"))
                .andExpect(xpath("//*[@data-cart-payable]").string("¥22.05"))
                .andExpect(xpath("//aside/p[@class='cart-unavailable']").exists())
                .andExpect(xpath("//*[@data-cart-eligibility='UNAVAILABLE_ITEMS']").string("购物车中有商品不可结算"))
                .andExpect(xpath("//main//a[@href='/checkout']").doesNotExist())
                .andExpect(xpath("//main//form[@action='/cart/items/update' and @method='post']").nodeCount(3))
                .andExpect(xpath("//main//form[@action='/cart/items/remove' and @method='post']").nodeCount(5))
                .andExpect(xpath("//main//form/input[@name='_csrf']").nodeCount(8))
                .andExpect(xpath("//*[@data-cart-item-id='11']//form[@action='/cart/items/update']/input[@name='version']/@value").string("17"))
                .andExpect(xpath("//*[@data-cart-item-id='14']//form[@action='/cart/items/update']/input[@name='quantity']/@value").string("4"))
                .andExpect(xpath("//*[@data-cart-item-id='12']//form[@action='/cart/items/update']").doesNotExist())
                .andExpect(xpath("//*[@data-cart-item-id='13']//form[@action='/cart/items/update']").doesNotExist())
                .andExpect(xpath("//script | //main//a[contains(@href, 'order')]").nodeCount(0));
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void aFullyEligibleCartLinksToCheckout() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(List.of(
                new CartItemRow(11, 51, 2, 7, "验收用品", "images/logo.png", new BigDecimal("32.50"), 12, "ON_SALE")));

        mvc.perform(get("/cart").with(customer("ENABLED")))
                .andExpect(status().isOk())
                .andExpect(xpath("//main//a[@href='/checkout']").string("去结算"));
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void thePublicHeaderReadsOnlyTheSignedInCustomersQuantitySum() throws Exception {
        when(carts.sumQuantity(CUSTOMER_ID)).thenReturn(10L);

        mvc.perform(get("/main").param("userId", "99").with(customer("ENABLED")))
                .andExpect(status().isOk())
                .andExpect(xpath("//a[@href='/cart']//*[@data-cart-count]").string("10"));
        verify(carts).sumQuantity(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void aDisabledCustomerCannotReadCartRows() throws Exception {
        mvc.perform(get("/cart").with(customer("DISABLED")))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));
        verifyNoInteractions(carts);
    }

    @Test
    void readFailureShowsGeneric500ForBothTheCartAndThePublicBadge() throws Exception {
        var outage = new DataAccessResourceFailureException("internal-database-fixture-address");
        when(carts.selectItems(CUSTOMER_ID)).thenThrow(outage);
        when(carts.sumQuantity(CUSTOMER_ID)).thenThrow(outage);

        for (String path : List.of("/cart", "/main")) {
            var result = mvc.perform(get(path).with(customer("ENABLED")))
                    .andExpect(status().isInternalServerError())
                    .andExpect(content().string(not(containsString("internal-database-fixture-address"))))
                    .andExpect(xpath("//main//*[normalize-space()='购物车还是空的']").doesNotExist())
                    .andExpect(xpath("//*[@data-cart-count]").doesNotExist());
            if ("/cart".equals(path)) {
                result.andExpect(xpath("//main/h1").string("购物车暂时无法访问"))
                        .andExpect(xpath("//main/a[@href='/cart']").exists());
            }
        }
    }

    private RequestPostProcessor customer(String status) {
        when(accounts.selectCustomerState(CUSTOMER_ID))
                .thenReturn(new CustomerStateRow(CUSTOMER_ID, "验收客户", "CUSTOMER", status));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new CustomerIdentity(CUSTOMER_ID), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }
}
