package com.mypetstore.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import com.mypetstore.cart.CartItemRow;
import com.mypetstore.cart.CartItemStateRow;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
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
class CheckoutMvcTest {
    private static final long CUSTOMER_ID = 41L;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private CartMapper carts;

    @MockitoBean
    private OrderMapper orders;

    @MockitoBean
    private OrderProductMapper products;

    @Test
    void checkoutUsesOnlyThePrincipalAndOneQueryForItsAmountsAndBadge() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        var session = new MockHttpSession();

        var page = mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))
                        .param("userId", "47").param("role", "ADMIN").param("totalAmount", "1.00"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(xpath("//main/h1").string("结算确认"))
                .andExpect(xpath("//*[@data-checkout-item='11']//span[@class='checkout-product-name']").string("用品 <试用>"))
                .andExpect(xpath("//*[@data-checkout-item='11']//*[@data-checkout-subtotal]").string("¥65.00"))
                .andExpect(xpath("//*[@data-checkout-item='12']//*[@data-checkout-subtotal]").string("¥18.00"))
                .andExpect(xpath("//*[@data-checkout-total]").string("¥83.00"))
                .andExpect(xpath("//*[@data-cart-count]").string("3"))
                .andExpect(xpath("//header//div[@class='account-controls']/span").string("验收客户"))
                .andExpect(xpath("//header//form[@action='/logout']").exists())
                .andExpect(xpath("//main//*[@name='confirmationId']").exists())
                .andExpect(xpath("//main//*[@name='receiverName'] | //main//*[@name='receiverPhone'] | //main//*[@name='receiverAddress']").nodeCount(3))
                .andExpect(xpath("//main//form[@action='/orders/create' and @method='post']//input[@name='_csrf']").exists())
                .andExpect(xpath("//main//form[@action='/orders/create']//button[@type='submit']").exists());

        var stored = new CheckoutSessionConfirmations(session).current(CUSTOMER_ID);
        assertNotNull(stored);
        assertEquals(new CheckoutConfirmation(CUSTOMER_ID, List.of(
                new CheckoutConfirmation.Line(11, 51, 2, 7, new BigDecimal("32.50")),
                new CheckoutConfirmation.Line(12, 52, 1, 0, new BigDecimal("18.00")))), stored.confirmation());
        page.andExpect(xpath("//main//*[@name='confirmationId']/@value").string(stored.id()));
        assertNull(new CheckoutSessionConfirmations(session).current(47L));
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void guestLoginReturnsToTheCheckoutGet() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(get("/checkout"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"))
                .andReturn().getRequest().getSession(false);
        assertNotNull(session);
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("checkout-fixture")).thenReturn(new LoginCredentialsRow(
                CUSTOMER_ID, passwordEncoder.encode(password), "CUSTOMER", "ENABLED"));

        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "checkout-fixture").param("password", password))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/checkout"));
        verifyNoInteractions(carts);
    }

    @Test
    void disabledAccountsAndUnopenedWriteRoutesDoNotReadTheCart() throws Exception {
        mvc.perform(get("/checkout").session(new MockHttpSession()).with(customer("DISABLED")))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));

        for (String path : List.of("/checkout", "/orders")) {
            mvc.perform(post(path).session(new MockHttpSession()).with(customer("ENABLED")).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(carts);
    }

    @Test
    void anAccountThatChangesAfterTheFilterIsSignedOutByTheOrderHandler() throws Exception {
        var session = new MockHttpSession();
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        String id = new CheckoutSessionConfirmations(session).current(CUSTOMER_ID).id();
        when(accounts.selectCustomerStateForUpdate(CUSTOMER_ID)).thenReturn(
                new CustomerStateRow(CUSTOMER_ID, "验收客户", "CUSTOMER", "DISABLED"));

        mvc.perform(post("/orders/create").session(session).with(customer("ENABLED")).with(csrf())
                        .param("confirmationId", id).param("receiverName", "课程客户")
                        .param("receiverPhone", "010-1234").param("receiverAddress", "课程地址"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"))
                .andExpect(cookie().maxAge("PETSTORE_USER_SESSION", 0));
        assertTrue(session.isInvalid());
        verify(accounts).selectCustomerStateForUpdate(CUSTOMER_ID);
        verify(carts, times(0)).selectCheckoutItems(CUSTOMER_ID);
        verifyNoInteractions(orders, products);
    }

    @Test
    void confirmationIdValidationComesBeforeCartAndShippingValidation() throws Exception {
        var session = new MockHttpSession();
        for (String[] id : List.of(new String[]{}, new String[]{"　"}, new String[]{"first", "second"})) {
            var request = post("/orders/create").session(session).with(customer("ENABLED")).with(csrf());
            if (id.length != 0) {
                request.param("confirmationId", id);
            }
            mvc.perform(request)
                    .andExpect(status().isBadRequest())
                    .andExpect(xpath("//main/a[@href='/checkout']").exists())
                    .andExpect(xpath("//main//form").doesNotExist());
        }
        verifyNoInteractions(carts);
        verify(accounts, times(0)).selectCustomerStateForUpdate(CUSTOMER_ID);
    }

    @Test
    void staleIdWithBadShippingStillConflictsAndRendersAFreshConfirmationWithTheSignedInHeader() throws Exception {
        var session = new MockHttpSession();
        var confirmations = new CheckoutSessionConfirmations(session);
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        String oldId = confirmations.current(CUSTOMER_ID).id();
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        String newerId = confirmations.current(CUSTOMER_ID).id();
        var result = mvc.perform(post("/orders/create").session(session).with(customer("ENABLED")).with(csrf())
                        .param("confirmationId", oldId).param("receiverName", " 合法<姓名> ")
                        .param("receiverPhone", "duplicate", "extra").param("receiverAddress", "x".repeat(256)))
                .andExpect(status().isConflict())
                .andExpect(xpath("//*[@data-cart-count]").string("3"))
                .andExpect(xpath("//header//div[@class='account-controls']/span").string("验收客户"))
                .andExpect(xpath("//header//form[@action='/logout']").exists())
                .andExpect(xpath("//*[@name='receiverName']/@value").string("合法<姓名>"))
                .andExpect(xpath("//*[@name='receiverPhone']/@value").string(""))
                .andExpect(xpath("//*[@name='receiverAddress']").string(""));
        var fresh = confirmations.current(CUSTOMER_ID);
        assertFalse(oldId.equals(fresh.id()) || newerId.equals(fresh.id()));
        result.andExpect(xpath("//*[@name='confirmationId']/@value").string(fresh.id()));
        verify(carts, times(3)).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
        verify(accounts, times(0)).selectCustomerStateForUpdate(CUSTOMER_ID);
    }

    @Test
    void invalidShippingKeepsOnlyValidInputAndUsesTheSameConfirmationOnlyIfTheCartStillMatches() throws Exception {
        var session = new MockHttpSession();
        var confirmations = new CheckoutSessionConfirmations(session);
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        String id = confirmations.current(CUSTOMER_ID).id();
        mvc.perform(post("/orders/create").session(session).with(customer("ENABLED")).with(csrf())
                        .param("confirmationId", id).param("receiverName", "N".repeat(51))
                        .param("receiverPhone", " +86 0123 ").param("receiverAddress", "　"))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//*[@name='confirmationId']/@value").string(id))
                .andExpect(xpath("//*[@name='receiverName']/@value").string(""))
                .andExpect(xpath("//*[@name='receiverPhone']/@value").string("+86 0123"))
                .andExpect(xpath("//*[@name='receiverAddress']").string(""))
                .andExpect(xpath("//*[@data-cart-count]").string("3"))
                .andExpect(xpath("//header//form[@action='/logout']").exists());

        when(carts.selectItems(CUSTOMER_ID)).thenReturn(List.of(validItems().getLast()));
        var afterChange = mvc.perform(post("/orders/create").session(session).with(customer("ENABLED")).with(csrf())
                        .param("confirmationId", id).param("receiverPhone", " +86 0123 "))
                .andExpect(status().isBadRequest())
                .andExpect(xpath("//*[@data-checkout-total]").string("¥18.00"))
                .andExpect(xpath("//*[@data-cart-count]").string("1"));
        var fresh = confirmations.current(CUSTOMER_ID);
        assertFalse(id.equals(fresh.id()));
        afterChange.andExpect(xpath("//*[@name='confirmationId']/@value").string(fresh.id()));
        verify(carts, times(3)).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
        verify(accounts, times(0)).selectCustomerStateForUpdate(CUSTOMER_ID);
    }

    @Test
    void expiredSessionWhileCheckoutIsBeingPreparedRedirectsToLogin() throws Exception {
        var session = new MockHttpSession();
        when(carts.selectItems(CUSTOMER_ID)).thenAnswer(read -> {
            session.invalidate();
            return validItems();
        });
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED")))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
    }

    @Test
    void lockedRejectionKeepsAnotherPagesConfirmationAndHasNoSubmitForm() throws Exception {
        var session = new MockHttpSession();
        var confirmations = new CheckoutSessionConfirmations(session);
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        var old = confirmations.current(CUSTOMER_ID);
        when(accounts.selectCustomerStateForUpdate(CUSTOMER_ID)).thenReturn(
                new CustomerStateRow(CUSTOMER_ID, "验收客户", "CUSTOMER", "ENABLED"));
        when(carts.selectCheckoutItems(CUSTOMER_ID)).thenReturn(List.of(
                new CartItemStateRow(11, 51, 2, 7), new CartItemStateRow(12, 52, 1, 0)));
        when(products.lockProduct(51)).thenAnswer(lock -> {
            confirmations.replace(old.confirmation());
            return new OrderProductMapper.Product(51, "TEST-51", "示例用品", "images/logo.png",
                    new BigDecimal("32.50"), 1, "ON_SALE", 7);
        });
        when(products.lockProduct(52)).thenReturn(new OrderProductMapper.Product(52, "TEST-52", "另一件用品",
                "images/logo.png", new BigDecimal("18.00"), 8, "ON_SALE", 0));

        mvc.perform(post("/orders/create").session(session).with(customer("ENABLED")).with(csrf())
                        .param("confirmationId", old.id()).param("receiverName", " 课程客户 ")
                        .param("receiverPhone", "010-1234").param("receiverAddress", " 课程地址 "))
                .andExpect(status().is(422))
                .andExpect(xpath("//*[@role='alert']").string("商品「示例用品」库存不足，当前可用 1 件，请返回购物车处理。"))
                .andExpect(xpath("//*[@name='receiverName']/@value").string("课程客户"))
                .andExpect(xpath("//main/a[@href='/cart']").exists())
                .andExpect(xpath("//main//form").doesNotExist());
        var newer = confirmations.current(CUSTOMER_ID);
        assertNotNull(newer);
        assertFalse(old.id().equals(newer.id()));
        verifyNoInteractions(orders);
    }

    @Test
    void ordersNavigationReadsThePrincipalsBadgeOncePerPageAndFailsExplicitlyOnAnOutage() throws Exception {
        var query = new OrderListQuery("ALL", "", 1, 10);
        when(carts.sumQuantity(CUSTOMER_ID)).thenReturn(7L);
        when(orders.countOwnedOrders(CUSTOMER_ID, query)).thenReturn(0L);
        var order = new OrderMapper.Detail(15, "ORDER-FIXTURE", OrderStatus.PENDING_PAYMENT, new BigDecimal("83.00"),
                "<script>demo</script>", "010-1234", "课程地址", LocalDateTime.of(2026, 11, 27, 10, 0),
                null, null, null, null, null, null);
        when(orders.selectOwnedOrder(CUSTOMER_ID, 15)).thenReturn(order);
        for (String path : List.of("/orders", "/orders/detail?id=15")) {
            mvc.perform(get(path).with(customer("ENABLED")).param("userId", "45").param("role", "ADMIN"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(xpath("//*[@data-cart-count]").string("7"))
                    .andExpect(xpath("//header//div[@class='account-controls']/span").string("验收客户"))
                    .andExpect(xpath("//header//form[@action='/logout']").exists())
                    .andExpect(content().string(not(containsString("<script>demo</script>"))));
        }
        verify(carts, times(2)).sumQuantity(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
        verify(orders).countOwnedOrders(CUSTOMER_ID, query);
        verify(orders).selectOwnedOrder(CUSTOMER_ID, 15);
        verify(orders).selectOwnedItems(CUSTOMER_ID, 15);
        when(carts.sumQuantity(CUSTOMER_ID)).thenThrow(new DataAccessResourceFailureException("internal-fixture"));
        mvc.perform(get("/orders").with(customer("ENABLED")))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/orders']").exists())
                .andExpect(xpath("//*[@data-cart-count]").doesNotExist())
                .andExpect(content().string(not(containsString("internal-fixture"))));
    }

    @Test
    void invalidOrderReadParametersNeverInvokeTheOrderQueryService() throws Exception {
        for (String path : List.of("/orders?status=", "/orders?status=REFUNDED", "/orders?page=1.5",
                "/orders?page=2147483648", "/orders?pageSize=0", "/orders?pageSize=51", "/orders?page=1&page=2",
                "/orders?orderNo=" + "X".repeat(41), "/orders/detail", "/orders/detail?id=-1", "/orders/detail?id=1&id=2")) {
            mvc.perform(get(path).with(customer("ENABLED")))
                    .andExpect(status().isBadRequest()).andExpect(xpath("//main/a[@href='/orders']").exists());
        }
        verifyNoInteractions(orders);
    }

    @Test
    void loginCanReturnToACanonicalProtectedDetailButCannotObtainItFromPublicReturnTo() throws Exception {
        var canonical = new MockHttpSession();
        mvc.perform(get("/orders/detail?id=00015&price=1").session(canonical))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(canonical, "/orders/detail?id=15");

        var badDetail = new MockHttpSession();
        mvc.perform(get("/orders/detail?id=1&id=2").session(badDetail))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(badDetail, "/orders");

        var manual = new MockHttpSession();
        mvc.perform(get("/login").session(manual).param("returnTo", "/orders/detail?id=15"))
                .andExpect(status().isOk());
        signIn(manual, "/main");
        verifyNoInteractions(orders);
    }

    @Test
    void anonymousCreateClearsTheReturnTargetAndMissingCsrfNeverReachesOrderCreation() throws Exception {
        var stale = new MockHttpSession();
        mvc.perform(get("/orders/detail?id=15").session(stale))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/orders/create").session(stale).with(csrf()).param("confirmationId", "fixture"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        signIn(stale, "/main");
        for (var request : List.of(post("/orders/create"), post("/orders/create").with(csrf().useInvalidToken()))) {
            mvc.perform(request.with(customer("ENABLED"))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/orders/create").with(customer("ENABLED"))).andExpect(status().isForbidden());
        verifyNoInteractions(orders, products, carts);
    }

    private void signIn(MockHttpSession session, String destination) throws Exception {
        String password = UUID.randomUUID().toString();
        when(accounts.selectCredentials("orders-fixture")).thenReturn(new LoginCredentialsRow(
                CUSTOMER_ID, passwordEncoder.encode(password), "CUSTOMER", "ENABLED"));
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "orders-fixture").param("password", password))
                .andExpect(status().isFound()).andExpect(redirectedUrl(destination));
    }

    @Test
    void reopeningCheckoutReplacesOnlyThatSessionsConfirmation() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        var sessionA = new MockHttpSession();
        var sessionB = new MockHttpSession();
        var confirmationsA = new CheckoutSessionConfirmations(sessionA);
        var confirmationsB = new CheckoutSessionConfirmations(sessionB);

        mvc.perform(get("/checkout").session(sessionA).with(customer("ENABLED"))).andExpect(status().isOk());
        var first = confirmationsA.current(CUSTOMER_ID);
        assertNotNull(first);
        assertNull(confirmationsB.current(CUSTOMER_ID));
        mvc.perform(get("/checkout").session(sessionB).with(customer("ENABLED"))).andExpect(status().isOk());
        var independent = confirmationsB.current(CUSTOMER_ID);
        assertNotNull(independent);
        assertFalse(first.id().equals(independent.id()), "The second session must hold its own confirmation");

        mvc.perform(get("/checkout").session(sessionA).with(customer("ENABLED"))).andExpect(status().isOk());
        var latest = confirmationsA.current(CUSTOMER_ID);
        assertNotNull(latest);
        assertFalse(first.id().equals(latest.id()), "Opening a new checkout must supersede the previous ID");
        assertTrue(independent.id().equals(confirmationsB.current(CUSTOMER_ID).id()));
    }

    @Test
    void anEmptyCartClearsTheConfirmationThatRequestStartedWith() throws Exception {
        var session = new MockHttpSession();
        var confirmations = new CheckoutSessionConfirmations(session);
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(validItems());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED"))).andExpect(status().isOk());
        assertNotNull(confirmations.current(CUSTOMER_ID));

        when(carts.selectItems(CUSTOMER_ID)).thenReturn(List.of());
        mvc.perform(get("/checkout").session(session).with(customer("ENABLED")))
                .andExpect(status().is(422))
                .andExpect(xpath("//main//p[@class='cart-unavailable']").string("购物车为空，无法结算。"))
                .andExpect(xpath("//main//a[@href='/cart']").exists())
                .andExpect(xpath("//*[@data-cart-count]").string("0"))
                .andExpect(xpath("//main//*[@name='confirmationId']").doesNotExist());
        assertNull(confirmations.current(CUSTOMER_ID));
        verify(carts, times(2)).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @Test
    void aRejectedReadCannotClearAConfirmationPublishedDuringThatRead() throws Exception {
        var session = new MockHttpSession();
        var confirmations = new CheckoutSessionConfirmations(session);
        var item = new CheckoutConfirmation.Line(11, 51, 2, 7, new BigDecimal("32.50"));
        String oldId = confirmations.replace(new CheckoutConfirmation(CUSTOMER_ID, List.of(item)));
        var newer = new CheckoutConfirmation(CUSTOMER_ID, List.of(
                new CheckoutConfirmation.Line(11, 51, 3, 8, new BigDecimal("32.50"))));
        when(carts.selectItems(CUSTOMER_ID)).thenAnswer(read -> {
            confirmations.replace(newer);
            return List.of();
        });

        mvc.perform(get("/checkout").session(session).with(customer("ENABLED")))
                .andExpect(status().is(422))
                .andExpect(xpath("//main//*[@name='confirmationId']").doesNotExist());
        var current = confirmations.current(CUSTOMER_ID);
        assertNotNull(current);
        assertFalse(oldId.equals(current.id()));
        assertEquals(newer, current.confirmation());
    }

    @Test
    void unavailableItemsExplainTheirOwnProblemsAndRemainInTheBadge() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(List.of(
                validItems().getFirst(),
                new CartItemRow(12, 52, 1, 0, "下架用品", "images/logo.png", new BigDecimal("18.00"), 8, "DRAFT"),
                new CartItemRow(13, 53, 2, 0, "售罄用品", "images/logo.png", new BigDecimal("18.00"), 0, "ON_SALE"),
                new CartItemRow(14, 54, 3, 0, "库存不足用品", "images/logo.png", new BigDecimal("18.00"), 1, "ON_SALE")));

        mvc.perform(get("/checkout").session(new MockHttpSession()).with(customer("ENABLED")))
                .andExpect(status().is(422))
                .andExpect(xpath("//*[@data-checkout-item='12']//p").string("已下架"))
                .andExpect(xpath("//*[@data-checkout-item='13']//p").string("售罄"))
                .andExpect(xpath("//*[@data-checkout-item='14']//p").string("库存不足，当前可用 1 件"))
                .andExpect(xpath("//*[@data-cart-count]").string("8"))
                .andExpect(xpath("//header//form[@action='/logout']").exists())
                .andExpect(xpath("//main//*[@name='confirmationId']").doesNotExist());
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    @ParameterizedTest
    @MethodSource("moneyLimits")
    void eachLineAndTheWholeCartMustFitTheOrderAmountFields(List<CartItemRow> rows, String total, int statusCode,
                                                           String problem) throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenReturn(rows);
        var result = mvc.perform(get("/checkout").session(new MockHttpSession()).with(customer("ENABLED")))
                .andExpect(status().is(statusCode))
                .andExpect(xpath("//*[@data-checkout-total]").string("¥" + total));
        if (statusCode == 200) {
            result.andExpect(xpath("//main//*[@name='confirmationId']").exists());
        } else {
            result.andExpect(content().string(containsString(problem)))
                    .andExpect(xpath("//main//*[@name='confirmationId']").doesNotExist());
        }
    }

    @Test
    void aDatabaseOutageReturns500WithASafeRetryPath() throws Exception {
        when(carts.selectItems(CUSTOMER_ID)).thenThrow(new DataAccessResourceFailureException("internal-database-fixture"));
        mvc.perform(get("/checkout").session(new MockHttpSession()).with(customer("ENABLED")))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/a[@href='/checkout']").exists())
                .andExpect(xpath("//main/a[@href='/cart']").exists())
                .andExpect(xpath("//*[@data-cart-count]").doesNotExist())
                .andExpect(content().string(not(containsString("internal-database-fixture"))));
        verify(carts).selectItems(CUSTOMER_ID);
        verifyNoMoreInteractions(carts);
    }

    private RequestPostProcessor customer(String status) {
        when(accounts.selectCustomerState(CUSTOMER_ID)).thenReturn(
                new CustomerStateRow(CUSTOMER_ID, "验收客户", "CUSTOMER", status));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new CustomerIdentity(CUSTOMER_ID), null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
    }

    private static List<CartItemRow> validItems() {
        return List.of(new CartItemRow(11, 51, 2, 7, "用品 <试用>", "images/logo.png", new BigDecimal("32.50"), 12, "ON_SALE"),
                new CartItemRow(12, 52, 1, 0, "另一件用品", "images/logo.png", new BigDecimal("18.00"), 8, "ON_SALE"));
    }

    private static Stream<Arguments> moneyLimits() {
        var exact = new CartItemRow(11, 51, 1, 0, "金额验收用品", "images/logo.png", new BigDecimal("9999999999.99"), 8, "ON_SALE");
        var overflow = new CartItemRow(11, 51, 2, 0, "金额验收用品", "images/logo.png", exact.price(), 8, "ON_SALE");
        var combinedA = new CartItemRow(11, 51, 1, 0, "金额验收用品甲", "images/logo.png", new BigDecimal("5000000000.00"), 8, "ON_SALE");
        var combinedB = new CartItemRow(12, 52, 1, 0, "金额验收用品乙", "images/logo.png", combinedA.price(), 8, "ON_SALE");
        return Stream.of(Arguments.of(List.of(exact), "9999999999.99", 200, ""),
                Arguments.of(List.of(overflow), "19999999999.98", 422, "商品金额超出订单金额范围"),
                Arguments.of(List.of(combinedA, combinedB), "10000000000.00", 422, "商品合计超出订单金额范围"));
    }
}
