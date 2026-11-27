package com.mypetstore.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.transaction.PlatformTransactionManager;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.auth.CustomerStateRow;
import com.mypetstore.auth.LoginCredentialsRow;
import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.cart.CartMapper;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@MockitoBean(types = {CatalogProductMapper.class, CategoryMapper.class, PlatformTransactionManager.class})
class OrderCancellationMvcTest {
    private static final long CUSTOMER_ID = 41;
    private static final long ORDER_ID = 15;
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 27, 10, 0);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwords;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private OrderMapper orders;

    @MockitoBean
    private OrderProductMapper products;

    @MockitoBean
    private CartMapper carts;

    @Test
    void pendingDetailShowsAnExplicitSecondStepWithAnOwnedOrderIdAndCsrf() throws Exception {
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(OrderStatus.PENDING_PAYMENT));
        mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isOk())
                .andExpect(xpath("//main//details/summary").string("取消订单"))
                .andExpect(xpath("//main//details/p").string("取消会关闭订单并返还库存。"))
                .andExpect(xpath("//main//details[not(@open)]//form[@method='post' and @action='/orders/cancel']//input[@name='_csrf']").exists())
                .andExpect(xpath("//main//details//input[@name='orderId']/@value").string(Long.toString(ORDER_ID)))
                .andExpect(xpath("//main//details//button[@type='submit']").string("确认取消"));
    }

    @Test
    void missingOrMalformedOrderIdWithAValidCsrfTokenIsBadRequest() throws Exception {
        mvc.perform(post("/orders/cancel").with(customer()).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//main/a[@href='/orders']").exists());
        for (String[] ids : List.of(new String[]{"0"}, new String[]{"-1"}, new String[]{"1.5"},
                new String[]{"15", "16"}, new String[]{"9223372036854775808"})) {
            mvc.perform(post("/orders/cancel").with(customer()).with(csrf()).param("orderId", ids))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(orders, products, carts);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "PENDING_PAYMENT", mode = EnumSource.Mode.EXCLUDE)
    void onlyPendingDetailsOfferCancellation(OrderStatus state) throws Exception {
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(state));
        var result = mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isOk())
                .andExpect(xpath("//main//form[@action='/orders/cancel']").doesNotExist());
        if (state == OrderStatus.CANCELLED) {
            result.andExpect(content().string(containsString("取消已处理")))
                    .andExpect(content().string(containsString("2026-11-27 10:00:10")));
        }
    }

    @Test
    void repeatedCancellationUsesThePrincipalAndSkipsStockAndCartQueries() throws Exception {
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenReturn(new OrderMapper.CancellationState(OrderStatus.CANCELLED, CREATED_AT));
        mvc.perform(post("/orders/cancel").with(customer()).with(csrf()).param("orderId", Long.toString(ORDER_ID))
                        .param("userId", "99").param("role", "ADMIN").param("status", "PENDING_PAYMENT"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/orders/detail?id=" + ORDER_ID));
        verify(orders).lockOwnedOrder(CUSTOMER_ID, ORDER_ID);
        verifyNoMoreInteractions(orders);
        verifyNoInteractions(products, carts);
    }

    @Test
    void onlyPostWithValidCsrfCanReachTheCancellationTransaction() throws Exception {
        mvc.perform(get("/orders/cancel").with(customer()).param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/orders/cancel").with(customer()).param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/orders/cancel").with(customer()).with(csrf().useInvalidToken()).param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void anonymousCancellationClearsAnyPreviousProtectedGetAndNeverReplaysThePost() throws Exception {
        var session = new MockHttpSession();
        mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).session(session))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/orders/cancel").session(session).with(csrf()).param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("cancel-fixture")).thenReturn(new LoginCredentialsRow(
                CUSTOMER_ID, passwords.encode(password), "CUSTOMER", "ENABLED"));
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "cancel-fixture").param("password", password))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/main"));
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void aCancellationDatabaseErrorDirectsTheCustomerBackToOrders() throws Exception {
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenThrow(new DataAccessResourceFailureException("internal-order-fixture"));
        mvc.perform(post("/orders/cancel").with(customer()).with(csrf()).param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(xpath("//main/a[@href='/cart' or @href='/checkout']").doesNotExist())
                .andExpect(content().string(not(containsString("internal-order-fixture"))));
        verifyNoInteractions(products, carts);
    }

    private RequestPostProcessor customer() {
        when(accounts.selectCustomerState(CUSTOMER_ID)).thenReturn(
                new CustomerStateRow(CUSTOMER_ID, "取消验收客户", "CUSTOMER", "ENABLED"));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new CustomerIdentity(CUSTOMER_ID), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }

    private static OrderMapper.Detail detail(OrderStatus state) {
        return new OrderMapper.Detail(ORDER_ID, "CANCEL-FIXTURE", state, new BigDecimal("83.00"),
                "课程验收", "010-1234", "测试地址", CREATED_AT, null, null, null,
                state == OrderStatus.CANCELLED ? CREATED_AT.plusSeconds(10) : null, null, null);
    }
}
