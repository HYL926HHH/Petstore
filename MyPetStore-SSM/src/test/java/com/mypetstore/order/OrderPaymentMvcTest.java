package com.mypetstore.order;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
@MockitoBean(types = {CatalogProductMapper.class, CategoryMapper.class, PlatformTransactionManager.class})
class OrderPaymentMvcTest {
    private static final long CUSTOMER_ID = 41;
    private static final long ORDER_ID = 15;
    private static final long OTHER_ORDER_ID = 16;
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 27, 10, 0);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrderPaymentService paymentService;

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
    void pendingDetailShowsPaymentLinkAndKeepsCancellationWhileOtherStatesHideBoth() throws Exception {
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, OrderStatus.PENDING_PAYMENT));
        mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isOk())
                .andExpect(xpath("//main//a[@href='/orders/payment?id=15']").string("去模拟支付"))
                .andExpect(xpath("//main//details//form[@action='/orders/cancel']").exists())
                .andExpect(content().string(not(containsString("模拟支付尚未开放"))));

        for (OrderStatus state : List.of(OrderStatus.PAID, OrderStatus.SHIPPED, OrderStatus.COMPLETED, OrderStatus.CANCELLED)) {
            when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, state));
            mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).with(customer()))
                    .andExpect(status().isOk())
                    .andExpect(xpath("//main//a[starts-with(@href, '/orders/payment')]").doesNotExist())
                    .andExpect(xpath("//main//form[@action='/orders/cancel']").doesNotExist());
        }
    }

    @Test
    void paymentPageReadsOnlyTheOwnedOrderAmountAndRendersTwoCsrfProtectedFormsWithoutAmountInput() throws Exception {
        when(carts.sumQuantity(CUSTOMER_ID)).thenReturn(4L);
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, OrderStatus.PENDING_PAYMENT));

        mvc.perform(get("/orders/payment").param("id", Long.toString(ORDER_ID))
                        .param("userId", "99").param("role", "ADMIN").param("totalAmount", "0.01")
                        .with(customer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(xpath("//*[@data-cart-count]").string("4"))
                .andExpect(xpath("//header//div[@class='account-controls']/span").string("支付验收客户"))
                .andExpect(xpath("//main/a[@href='/orders/detail?id=15']").exists())
                .andExpect(xpath("//*[@data-payment-order-no]").string("PAY-FIXTURE-15"))
                .andExpect(xpath("//*[@data-payment-amount]").string("¥83.00"))
                .andExpect(content().string(containsString("教学模拟支付，不涉及真实资金")))
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='SUCCESS']]//input[@name='_csrf']").exists())
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='SUCCESS']]//input[@name='orderId']/@value").string("15"))
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='SUCCESS']]//button[@type='submit']").string("模拟支付成功"))
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='FAILURE']]//input[@name='_csrf']").exists())
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='FAILURE']]//input[@name='orderId']/@value").string("15"))
                .andExpect(xpath("//main//form[@method='post' and @action='/orders/payment'][.//input[@name='outcome' and @value='FAILURE']]//button[@type='submit']").string("模拟支付失败"))
                .andExpect(xpath("//main//form//input[@name='amount' or @name='totalAmount' or @name='price']").doesNotExist());

        verify(orders).selectOwnedOrder(CUSTOMER_ID, ORDER_ID);
        verifyNoMoreInteractions(orders);
        verify(carts).sumQuantity(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
        verifyNoInteractions(products);
    }

    @Test
    void invalidGetParametersNeverInvokeOrderPaymentRead() throws Exception {
        for (String path : List.of("/orders/payment", "/orders/payment?id=0", "/orders/payment?id=-1",
                "/orders/payment?id=1.5", "/orders/payment?id=15&id=16", "/orders/payment?id=9223372036854775808")) {
            mvc.perform(get(path).with(customer()))
                    .andExpect(status().isBadRequest())
                    .andExpect(xpath("//main/a[@href='/orders']").exists());
        }
        verifyNoInteractions(orders, products);
    }

    @Test
    void unavailableOrderReturnsUnifiedForbiddenOnGetAndPostWithoutLeakingDetails() throws Exception {
        String detail403 = mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();
        String paymentGet403 = mvc.perform(get("/orders/payment").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();
        String paymentPost403 = mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();

        assertEquals(detail403, paymentGet403);
        assertEquals(detail403, paymentPost403);
        verify(orders).lockOwnedOrder(CUSTOMER_ID, ORDER_ID);
        verifyNoInteractions(products);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "PENDING_PAYMENT", mode = EnumSource.Mode.EXCLUDE)
    void nonPendingOrdersRejectPaymentPageWithConflictAndRenderNoForms(OrderStatus state) throws Exception {
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, state));
        mvc.perform(get("/orders/payment").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isConflict())
                .andExpect(xpath("//main//form").doesNotExist())
                .andExpect(xpath("//main/a[@href='/orders']").exists());
        verifyNoInteractions(products);
    }

    @Test
    void authenticatedPostWithInvalidOrderIdOrOutcomeReturnsBadRequestWithoutTouchingOrderOrCartSql() throws Exception {
        mvc.perform(post("/orders/payment").with(customer()).with(csrf()).param("outcome", "SUCCESS"))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//main/a[@href='/orders']").exists());
        for (String[] ids : List.of(new String[]{"0"}, new String[]{"-1"}, new String[]{"1.5"},
                new String[]{"15", "16"}, new String[]{"9223372036854775808"})) {
            mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                            .param("orderId", ids).param("outcome", "SUCCESS"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)))
                .andExpect(status().isBadRequest());
        for (String[] outcomes : List.of(new String[]{""}, new String[]{" "}, new String[]{"success"},
                new String[]{" SUCCESS "}, new String[]{"PAID"}, new String[]{"SUCCESS", "FAILURE"},
                new String[]{"SUCCESS", "SUCCESS"})) {
            mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                            .param("orderId", Long.toString(ORDER_ID)).param("outcome", outcomes))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void missingOrInvalidCsrfIsForbiddenWithoutDatabaseAccess() throws Exception {
        mvc.perform(post("/orders/payment").with(customer())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/orders/payment").with(customer()).with(csrf().useInvalidToken())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void disallowedStateTransitionsReturnConflictWithoutUpdating() throws Exception {
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenReturn(new OrderMapper.CancellationState(OrderStatus.PAID, CREATED_AT));
        mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "FAILURE"))
                .andExpect(status().isConflict())
                .andExpect(xpath("//main/a[@href='/orders']").exists());

        for (OrderStatus state : List.of(OrderStatus.CANCELLED, OrderStatus.SHIPPED, OrderStatus.COMPLETED)) {
            when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                    .thenReturn(new OrderMapper.CancellationState(state, CREATED_AT));
            for (String outcome : List.of("SUCCESS", "FAILURE")) {
                mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                                .param("orderId", Long.toString(ORDER_ID)).param("outcome", outcome))
                        .andExpect(status().isConflict())
                        .andExpect(xpath("//main/a[@href='/orders']").exists());
            }
        }
        verify(orders, org.mockito.Mockito.never()).markPendingOrderPaid(eq(CUSTOMER_ID), eq(ORDER_ID), anyString(), any());
        verifyNoInteractions(products, carts);
    }

    @Test
    void pendingFailureWritesNothingAndShowsFailureNoticeAfterFollowing303() throws Exception {
        var session = new MockHttpSession();
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenReturn(new OrderMapper.CancellationState(OrderStatus.PENDING_PAYMENT, CREATED_AT));
        String location = mvc.perform(post("/orders/payment").session(session).with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "FAILURE")
                        .param("userId", "99").param("totalAmount", "0.01").param("status", "PAID"))
                .andExpect(status().isSeeOther())
                .andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        assertTrue(location.matches("/orders/detail\\?id=15&notice=[0-9a-f]{32}"));
        verify(orders).lockOwnedOrder(CUSTOMER_ID, ORDER_ID);
        verifyNoMoreInteractions(orders);
        verifyNoInteractions(products, carts);

        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, OrderStatus.PENDING_PAYMENT));
        mvc.perform(get(location).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("模拟支付失败，订单仍为待支付，可重新支付或取消。")))
                .andExpect(xpath("//main//a[@href='/orders/payment?id=15']").exists())
                .andExpect(xpath("//main//details//form[@action='/orders/cancel']").exists());

        // 串行刷新同一链接，一次性失败提示清空，不保留失败历史
        mvc.perform(get(location).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("模拟支付失败"))));
    }

    @Test
    void pendingSuccessGeneratesValidPaymentNoAndTwoTabsOpeningOutOfOrderMatchTheirOwnNotices() throws Exception {
        var session = new MockHttpSession();
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenReturn(new OrderMapper.CancellationState(OrderStatus.PENDING_PAYMENT, CREATED_AT));
        when(orders.markPendingOrderPaid(eq(CUSTOMER_ID), eq(ORDER_ID), anyString(), any())).thenReturn(1);

        String firstLocation = mvc.perform(post("/orders/payment").session(session).with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS")
                        .param("paymentNo", "FAKE-CLIENT-NO").param("totalAmount", "0.01"))
                .andExpect(status().isSeeOther())
                .andReturn().getResponse().getHeader("Location");
        assertNotNull(firstLocation);
        assertTrue(firstLocation.matches("/orders/detail\\?id=15&notice=[0-9a-f]{32}"));

        var paymentNoCaptor = ArgumentCaptor.forClass(String.class);
        var paidAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orders).markPendingOrderPaid(eq(CUSTOMER_ID), eq(ORDER_ID), paymentNoCaptor.capture(), paidAtCaptor.capture());
        assertTrue(paymentNoCaptor.getValue().matches("MOCK-[0-9a-f]{32}"));
        assertEquals(0, paidAtCaptor.getValue().getNano());
        assertTrue(!paidAtCaptor.getValue().isBefore(CREATED_AT));

        // 同一会话紧接着重复提交成功（此时锁内读到 PAID，不执行 UPDATE）
        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenReturn(new OrderMapper.CancellationState(OrderStatus.PAID, CREATED_AT));
        String secondLocation = mvc.perform(post("/orders/payment").session(session).with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isSeeOther())
                .andReturn().getResponse().getHeader("Location");
        assertNotNull(secondLocation);
        assertTrue(secondLocation.matches("/orders/detail\\?id=15&notice=[0-9a-f]{32}"));
        assertNotEquals(firstLocation, secondLocation);
        verify(orders, org.mockito.Mockito.times(1))
                .markPendingOrderPaid(eq(CUSTOMER_ID), eq(ORDER_ID), anyString(), any());

        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, OrderStatus.PAID));
        when(orders.selectOwnedOrder(CUSTOMER_ID, OTHER_ORDER_ID)).thenReturn(detail(OTHER_ORDER_ID, OrderStatus.PAID));

        // 普通无 notice 的详情请求、跨订单、跨会话和伪造 notice 均取不到提示
        mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("模拟支付成功"))))
                .andExpect(content().string(not(containsString("支付已处理"))));
        String token1 = firstLocation.substring(firstLocation.indexOf("notice=") + "notice=".length());
        mvc.perform(get("/orders/detail").param("id", Long.toString(OTHER_ORDER_ID)).param("notice", token1)
                        .session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("模拟支付成功"))));
        mvc.perform(get(firstLocation).session(new MockHttpSession()).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("模拟支付成功"))));
        mvc.perform(get("/orders/detail").param("id", Long.toString(ORDER_ID)).param("notice", "forged")
                        .param("paymentNotice", "伪造成功").param("paymentResult", "PAID")
                        .session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("伪造成功"))))
                .andExpect(content().string(not(containsString("模拟支付成功"))));

        // 双标签页反序打开：先打开第二次（已处理），再打开第一次（首次成功）
        mvc.perform(get(secondLocation).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("支付已处理，已保留首次支付凭证与时间。")))
                .andExpect(content().string(containsString("待发货")))
                .andExpect(content().string(containsString("已模拟支付")))
                .andExpect(content().string(containsString("MOCK-FIXTURE-15")));
        mvc.perform(get(firstLocation).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("模拟支付成功，订单已转为待发货。")));

        // 串行刷新两个链接，提示均已清空，数据库真实字段仍在
        mvc.perform(get(firstLocation).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("模拟支付成功"))))
                .andExpect(content().string(containsString("MOCK-FIXTURE-15")));
        mvc.perform(get(secondLocation).session(session).with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("支付已处理"))))
                .andExpect(content().string(containsString("MOCK-FIXTURE-15")));
    }

    @Test
    void flashNoticeIsSuppressedWhenOrderStateChangedBeforeFollowing303() throws Exception {
        for (OrderStatus changed : List.of(OrderStatus.PAID, OrderStatus.CANCELLED)) {
            var session = new MockHttpSession();
            when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                    .thenReturn(new OrderMapper.CancellationState(OrderStatus.PENDING_PAYMENT, CREATED_AT));
            String location = mvc.perform(post("/orders/payment").session(session).with(customer()).with(csrf())
                            .param("orderId", Long.toString(ORDER_ID)).param("outcome", "FAILURE"))
                    .andExpect(status().isSeeOther())
                    .andReturn().getResponse().getHeader("Location");
            when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID)).thenReturn(detail(ORDER_ID, changed));
            mvc.perform(get(location).session(session).with(customer()))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("模拟支付失败"))));
        }
    }

    @Test
    void loginReturnTargetsNormalizePaymentGetRejectPublicReturnToAndNeverReplayAnonymousPost() throws Exception {
        var validSession = new MockHttpSession();
        mvc.perform(get("/orders/payment?id=00015&amount=0.01").session(validSession))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(validSession, "/orders/payment?id=15");

        for (String invalidGet : List.of("/orders/payment", "/orders/payment?id=0",
                "/orders/payment?id=-1", "/orders/payment?id=15&id=16")) {
            var badSession = new MockHttpSession();
            mvc.perform(get(invalidGet).session(badSession))
                    .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
            signIn(badSession, "/orders");
        }

        var manualReturn = new MockHttpSession();
        mvc.perform(get("/login").session(manualReturn).param("returnTo", "/orders/payment?id=15"))
                .andExpect(status().isOk());
        signIn(manualReturn, "/main");

        var postSession = new MockHttpSession();
        mvc.perform(get("/orders/payment?id=15").session(postSession))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/orders/payment").session(postSession).with(csrf())
                        .param("orderId", "15").param("outcome", "SUCCESS"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(postSession, "/main");
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void disabledCustomerCannotReachPaymentGetOrPost() throws Exception {
        mvc.perform(get("/orders/payment").param("id", "15").session(new MockHttpSession()).with(customer("DISABLED")))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/orders/payment").session(new MockHttpSession()).with(customer("DISABLED")).with(csrf())
                        .param("orderId", "15").param("outcome", "SUCCESS"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        verifyNoInteractions(orders, products, carts);
    }

    @Test
    void paymentBusinessAndNavigationOutagesReturnOrder500WhileAuthFilterOutageKeepsAuthErrorPage() throws Exception {
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenThrow(new DataAccessResourceFailureException("internal-payment-read"));
        mvc.perform(get("/orders/payment").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(xpath("//main/a[@href='/checkout' or @href='/cart']").doesNotExist())
                .andExpect(content().string(not(containsString("internal-payment-read"))));

        when(carts.sumQuantity(CUSTOMER_ID)).thenThrow(new DataAccessResourceFailureException("internal-payment-badge"));
        mvc.perform(get("/orders/payment").param("id", Long.toString(ORDER_ID)).with(customer()))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(content().string(not(containsString("internal-payment-badge"))));

        when(orders.lockOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenThrow(new DataAccessResourceFailureException("internal-payment-lock"));
        mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(content().string(not(containsString("internal-payment-lock"))))
                .andExpect(content().string(not(containsString("支付成功"))));

        org.mockito.Mockito.doReturn(new OrderMapper.CancellationState(OrderStatus.PENDING_PAYMENT, CREATED_AT))
                .when(orders).lockOwnedOrder(CUSTOMER_ID, ORDER_ID);
        when(orders.markPendingOrderPaid(eq(CUSTOMER_ID), eq(ORDER_ID), anyString(), any())).thenReturn(0);
        mvc.perform(post("/orders/payment").with(customer()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(content().string(not(containsString("写入行数异常"))))
                .andExpect(content().string(not(containsString("支付成功"))));

        when(accounts.selectCustomerState(CUSTOMER_ID))
                .thenThrow(new DataAccessResourceFailureException("internal-auth-filter"));
        mvc.perform(post("/orders/payment").with(authenticatedPrincipal()).with(csrf())
                        .param("orderId", Long.toString(ORDER_ID)).param("outcome", "SUCCESS"))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").doesNotExist())
                .andExpect(content().string(not(containsString("internal-auth-filter"))));
    }

    @Test
    void encodedPaymentRouteMatchesCanonicalReturnTargetsBadgeSkipAndOrderErrorPage() throws Exception {
        // 1. 匿名访问等价编码 GET 路径，登录后仍回到规范化支付页
        var encodedGetSession = new MockHttpSession();
        mvc.perform(get(URI.create("/orders/%70ayment?id=00015&amount=0.01")).session(encodedGetSession))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(encodedGetSession, "/orders/payment?id=15");

        // 2. 匿名带有效 CSRF 提交等价编码 POST 路径，清除旧回跳并登录后落到 /main
        var encodedPostSession = new MockHttpSession();
        mvc.perform(get("/orders/payment?id=15").session(encodedPostSession))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(post(URI.create("/orders/%70ayment")).session(encodedPostSession).with(csrf())
                        .param("orderId", "15").param("outcome", "SUCCESS"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(encodedPostSession, "/main");

        // 3. 已鉴权的无效编码 POST 路径返回 400 且不触发 CartMapper.sumQuantity 或订单 SQL
        mvc.perform(post(URI.create("/orders/%70ayment")).with(customer()).with(csrf())
                        .param("orderId", "15").param("outcome", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//main/a[@href='/orders']").exists());
        verifyNoInteractions(orders, products, carts);

        // 4. 编码 GET 支付查询异常走订单 500 错误页并提供 /orders 入口
        when(orders.selectOwnedOrder(CUSTOMER_ID, ORDER_ID))
                .thenThrow(new DataAccessResourceFailureException("internal-encoded-read"));
        mvc.perform(get(URI.create("/orders/%70ayment?id=15")).with(customer()))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(xpath("//main/a[@href='/checkout' or @href='/cart']").doesNotExist())
                .andExpect(content().string(not(containsString("internal-encoded-read"))));
    }

    @Test
    void serviceRejectsNullOutcomeWithoutLockingOrUpdatingOrder() {
        assertThrows(IllegalArgumentException.class, () -> paymentService.submit(CUSTOMER_ID, ORDER_ID, null));
        verifyNoInteractions(orders, products, carts);
    }

    private void signIn(MockHttpSession session, String destination) throws Exception {
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("payment-fixture")).thenReturn(new LoginCredentialsRow(
                CUSTOMER_ID, passwords.encode(password), "CUSTOMER", "ENABLED"));
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "payment-fixture").param("password", password))
                .andExpect(status().isFound()).andExpect(redirectedUrl(destination));
    }

    private RequestPostProcessor customer() {
        return customer("ENABLED");
    }

    private RequestPostProcessor customer(String status) {
        when(accounts.selectCustomerState(CUSTOMER_ID)).thenReturn(
                new CustomerStateRow(CUSTOMER_ID, "支付验收客户", "CUSTOMER", status));
        return authenticatedPrincipal();
    }

    private static RequestPostProcessor authenticatedPrincipal() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new CustomerIdentity(CUSTOMER_ID), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }

    private static OrderMapper.Detail detail(long id, OrderStatus state) {
        boolean paid = state == OrderStatus.PAID || state == OrderStatus.SHIPPED || state == OrderStatus.COMPLETED;
        return new OrderMapper.Detail(id, "PAY-FIXTURE-" + id, state, new BigDecimal("83.00"),
                "支付验收", "010-1234", "测试地址", CREATED_AT,
                paid ? "MOCK" : null,
                paid ? "MOCK-FIXTURE-" + id : null,
                paid ? CREATED_AT.plusSeconds(10) : null,
                state == OrderStatus.CANCELLED ? CREATED_AT.plusSeconds(10) : null,
                state == OrderStatus.SHIPPED || state == OrderStatus.COMPLETED ? CREATED_AT.plusSeconds(20) : null,
                state == OrderStatus.COMPLETED ? CREATED_AT.plusSeconds(30) : null);
    }
}
