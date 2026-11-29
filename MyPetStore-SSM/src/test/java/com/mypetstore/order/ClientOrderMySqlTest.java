package com.mypetstore.order;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.mypetstore.cart.CartMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@EnabledIfEnvironmentVariable(named = "PETSTORE_ORDER_REAL_DB", matches = "true")
@Import({OrderFaultConfiguration.class, OrderTestClockConfiguration.class, OrderTestPaymentNumberConfiguration.class})
class ClientOrderMySqlTest {
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern CONFIRMATION = Pattern.compile("name=\"confirmationId\" value=\"([^\"]+)\"");
    private static final Pattern LIST_ROW = Pattern.compile("data-order-id=\"([0-9]+)\"");
    private static final String SNAPSHOT_COVER = "images/products/K9-RTV-11/1.jpg";

    @Autowired
    private JdbcTemplate database;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private CheckoutService checkout;

    @Autowired
    private OrderCreateService creation;

    @Autowired
    private OrderCancellationService cancellation;

    @Autowired
    private OrderPaymentService payment;

    @Autowired
    private OrderTestClockConfiguration.FixtureClock fixtureClock;

    @Autowired
    private OrderTestPaymentNumberConfiguration.FixturePaymentNumberGenerator fixturePaymentNumbers;

    @Autowired
    private OrderFaultConfiguration.AfterWriteFault writeFault;

    @Value("${local.server.port}")
    private int appPort;

    @BeforeEach
    void requireIsolatedMySqlBeforeWritingFixtures() throws Exception {
        int expectedPort = Integer.parseInt(Objects.requireNonNull(System.getenv("PETSTORE_ORDER_TEST_PORT"),
                "Set the disposable order test instance port"));
        assertTrue(expectedPort > 0 && expectedPort != 3306, "Use a disposable MySQL instance on a non-3306 port");
        Path expectedDirectory = Path.of(Objects.requireNonNull(System.getenv("PETSTORE_ORDER_TEST_DATADIR"),
                "Set the disposable order test data directory")).toRealPath();
        assertEquals("mypetstore", database.queryForObject("SELECT LOWER(DATABASE())", String.class));
        assertEquals(expectedPort, database.queryForObject("SELECT @@port", Integer.class));
        String actualDirectory = database.queryForObject("SELECT @@datadir", String.class);
        assertEquals(expectedDirectory, Path.of(Objects.requireNonNull(actualDirectory)).toRealPath());
    }

    @AfterEach
    void restoreSystemClock() {
        fixtureClock.reset();
        fixturePaymentNumbers.reset();
        writeFault.resetCounts();
    }

    @Test
    void checkoutReadsCurrentPricesAcrossSessionsWithoutLockingOrChangingBusinessRows() throws Exception {
        String key = fixtureKey();
        Account first = createAccount("checkout-a-" + key, "结算客户甲");
        Account second = createAccount("checkout-b-" + key, "结算客户乙");
        long category = createCategory(key);
        long productA = createProduct(category, "CK-A-" + key, "甲的牵引绳", "32.50", 12, "ON_SALE");
        long productB = createProduct(category, "CK-B-" + key, "甲的玩具", "18.00", 8, "ON_SALE");
        long otherProduct = createProduct(category, "CK-C-" + key, "乙的垫子", "5.25", 8, "ON_SALE");
        addFixtureLine(first, productA, 2, 3);
        addFixtureLine(first, productB, 1, 0);
        addFixtureLine(second, otherProduct, 4, 0);
        var before = snapshot(category);

        try (var client = newClient(); var sameCustomer = newClient(); var otherCustomer = newClient()) {
            signInViaCheckout(client, first);
            signInViaCheckout(sameCustomer, first);
            signInViaCheckout(otherCustomer, second);
            HttpResponse<String> page;
            try (var writer = dataSource.getConnection()) {
                writer.setAutoCommit(false);
                try (var lock = writer.prepareStatement("SELECT id FROM product WHERE id = ? FOR UPDATE")) {
                    lock.setLong(1, productA);
                    try (var row = lock.executeQuery()) {
                        assertTrue(row.next());
                    }
                }
                page = get(client, "/checkout?userId=" + second.id() + "&role=ADMIN&totalAmount=0.01");
                writer.rollback();
            }
            assertCheckout(page, 200, 3, "83.00");
            includes(page, "甲的牵引绳");
            includes(page, "¥65.00");
            includes(page, "¥18.00");
            includes(page, "结算客户甲");
            includes(page, "提交订单");
            assertFalse(page.body().contains("乙的垫子"));
            includes(page, "action=\"/orders/create\"");
            String firstId = field(page, CONFIRMATION);

            var otherPage = get(otherCustomer, "/checkout");
            assertCheckout(otherPage, 200, 4, "21.00");
            includes(otherPage, "乙的垫子");
            assertFalse(otherPage.body().contains("甲的牵引绳"));
            var independent = get(sameCustomer, "/checkout");
            assertCheckout(independent, 200, 3, "83.00");
            assertFalse(firstId.equals(field(independent, CONFIRMATION)), "An independent login must have its own ID");
            var reopened = get(client, "/checkout");
            assertCheckout(reopened, 200, 3, "83.00");
            assertFalse(firstId.equals(field(reopened, CONFIRMATION)), "Reopening must generate a new ID");
            assertEquals(400, post(client, "/orders/create", "_csrf=" + encode(field(reopened, CSRF))).statusCode());
            assertEquals(before, snapshot(category));

            assertEquals(1, database.update("UPDATE product SET price = ?, version = version + 1 WHERE id = ?",
                    new BigDecimal("36.50"), productA));
            var afterFixturePriceChange = snapshot(category);
            var atNewPrice = get(client, "/checkout");
            assertCheckout(atNewPrice, 200, 3, "91.00");
            assertCheckout(get(sameCustomer, "/checkout"), 200, 3, "91.00");
            assertCheckout(get(otherCustomer, "/checkout"), 200, 4, "21.00");
            assertEquals(before.cartItems(), afterFixturePriceChange.cartItems());
            assertEquals(afterFixturePriceChange, snapshot(category));

            String beforeLogoutId = field(atNewPrice, CONFIRMATION);
            var logout = post(client, "/logout", "_csrf=" + encode(field(atNewPrice, CSRF)));
            assertEquals(302, logout.statusCode());
            assertEquals("/main", logout.headers().firstValue("Location").orElseThrow());
            signInViaCheckout(client, first);
            var signedBackIn = get(client, "/checkout");
            assertCheckout(signedBackIn, 200, 3, "91.00");
            assertFalse(beforeLogoutId.equals(field(signedBackIn, CONFIRMATION)), "Logging in again must require a new confirmation");
            assertEquals(afterFixturePriceChange, snapshot(category));
        }
    }

    @Test
    void directCheckoutRejectsAnEmptyCartAndShowsWhyEachUnavailableItemBlocksTheWholeCart() throws Exception {
        String key = fixtureKey();
        Account customer = createAccount("checkout-blocked-" + key, "失效条目客户");
        long category = createCategory(key);
        try (var client = newClient()) {
            signInViaCheckout(client, customer);
            var empty = get(client, "/checkout");
            assertCheckout(empty, 422, 0, "0.00");
            includes(empty, "购物车为空，无法结算");
            addFixtureLine(customer, createProduct(category, "CK-BLOCK-A-" + key, "有效用品", "2.00", 3, "ON_SALE"), 2, 0);
            addFixtureLine(customer, createProduct(category, "CK-BLOCK-B-" + key, "下架商品", "2.00", 3, "DRAFT"), 1, 1);
            addFixtureLine(customer, createProduct(category, "CK-BLOCK-C-" + key, "售罄商品", "2.00", 0, "ON_SALE"), 2, 2);
            addFixtureLine(customer, createProduct(category, "CK-BLOCK-D-" + key, "缺货商品", "2.00", 1, "ON_SALE"), 3, 3);
            var before = snapshot(category);

            var blocked = get(client, "/checkout");
            assertCheckout(blocked, 422, 8, "16.00");
            for (String reason : List.of("已下架", "售罄", "库存不足，当前可用 1 件")) {
                includes(blocked, ">" + reason + "</p>");
            }
            includes(blocked, "href=\"/cart\">返回购物车</a>");
            assertEquals(before, snapshot(category));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit", "line", "total"})
    void decimalBoundariesUseRealMySqlPrices(String boundary) throws Exception {
        String key = fixtureKey();
        Account customer = createAccount("checkout-amount-" + key, "金额验收客户");
        long category = createCategory(key);
        if ("total".equals(boundary)) {
            addFixtureLine(customer, createProduct(category, "CK-MONEY-A-" + key, "高价用品甲", "5000000000.00", 8, "ON_SALE"), 1, 0);
            addFixtureLine(customer, createProduct(category, "CK-MONEY-B-" + key, "高价用品乙", "5000000000.00", 8, "ON_SALE"), 1, 0);
        } else {
            addFixtureLine(customer, createProduct(category, "CK-MONEY-C-" + key, "最高单价用品", "9999999999.99", 8, "ON_SALE"),
                    "limit".equals(boundary) ? 1 : 2, 0);
        }
        var before = snapshot(category);
        try (var client = newClient()) {
            signInViaCheckout(client, customer);
            var page = get(client, "/checkout");
            switch (boundary) {
                case "limit" -> assertCheckout(page, 200, 1, "9999999999.99");
                case "line" -> {
                    assertCheckout(page, 422, 2, "19999999999.98");
                    includes(page, "商品金额超出订单金额范围");
                }
                case "total" -> {
                    assertCheckout(page, 422, 2, "10000000000.00");
                    includes(page, "商品合计超出订单金额范围");
                }
                default -> throw new AssertionError("Unexpected test scenario");
            }
        }
        assertEquals(before, snapshot(category));
    }

    @Test
    void createsOneOrderWithTwoSnapshotLinesAndOnlyTheOwnerCanReadThem() throws Exception {
        var fixture = createCheckoutCart();
        Account other = createAccount("other-order-" + fixture.key(), "另一订单客户");
        addFixtureLine(other, fixture.productB(), 3, 0);
        var before = snapshot(fixture.category());
        try (var buyer = newClient(); var stranger = newClient()) {
            signInViaCheckout(buyer, fixture.user());
            signInViaCheckout(stranger, other);
            var confirmation = get(buyer, "/checkout");
            assertCheckout(confirmation, 200, 3, "83.00");
            assertEquals(before, snapshot(fixture.category()));
            String tamperedForm = orderForm(confirmation) + "&userId=" + other.id()
                    + "&role=ADMIN&status=PAID&totalAmount=0.01&unitPrice=0.01&quantity=99";
            String detailPath = createdLocation(post(buyer, "/orders/create", tamperedForm));
            long orderId = Long.parseLong(detailPath.substring("/orders/detail?id=".length()));

            var result = database.queryForMap("SELECT * FROM sales_order WHERE id = ?", orderId);
            assertEquals(fixture.user().id(), result.get("user_id"));
            String orderNo = (String) result.get("order_no");
            assertTrue(orderNo.matches("PS[0-9a-f]{32}"));
            assertEquals("PENDING_PAYMENT", result.get("status"));
            assertEquals(new BigDecimal("83.00"), result.get("total_amount"));
            assertEquals("验收<收货人>", result.get("receiver_name"));
            assertEquals("010-1234", result.get("receiver_phone"));
            assertEquals("验收地址", result.get("receiver_address"));
            assertEquals(result.get("created_at"), result.get("updated_at"));
            assertEquals(0, assertInstanceOf(LocalDateTime.class, result.get("created_at")).getNano());
            for (String field : List.of("payment_method", "payment_no", "paid_at", "cancelled_at", "shipped_at", "completed_at")) {
                assertNull(result.get(field));
            }

            var bought = database.queryForList("SELECT * FROM sales_order_item WHERE order_id = ? ORDER BY id", orderId);
            assertEquals(2, bought.size());
            var itemA = bought.getFirst();
            var itemB = bought.getLast();
            assertEquals(fixture.productA(), itemA.get("product_id"));
            assertEquals("ORDER-A-" + fixture.key(), itemA.get("sku_snapshot"));
            assertEquals("示例用品 <甲>", itemA.get("product_name_snapshot"));
            assertEquals(SNAPSHOT_COVER, itemA.get("cover_image_snapshot"));
            assertEquals(new BigDecimal("32.50"), itemA.get("unit_price"));
            assertEquals(2, itemA.get("quantity"));
            assertEquals(new BigDecimal("65.00"), itemA.get("line_amount"));
            assertEquals(fixture.productB(), itemB.get("product_id"));
            assertEquals(new BigDecimal("18.00"), itemB.get("unit_price"));
            assertEquals(1, itemB.get("quantity"));
            assertEquals(new BigDecimal("18.00"), itemB.get("line_amount"));
            assertStock(fixture, "10:8", "7:4");
            var after = snapshot(fixture.category());
            assertEquals(1, after.orders().size() - before.orders().size());
            assertEquals(2, after.orderItems().size() - before.orderItems().size());
            assertEquals(before.cartItems().stream().filter(row -> row.get("user_id").equals(other.id())).toList(),
                    after.cartItems());
            assertEquals(0, countCart(fixture.user()));
            assertEquals(409, post(buyer, "/orders/create", tamperedForm).statusCode());
            assertEquals(after, snapshot(fixture.category()));

            var owned = get(buyer, detailPath);
            assertEquals(200, owned.statusCode());
            includes(owned, "href=\"/orders/payment?id=" + orderId + "\"");
            includes(owned, "去模拟支付");
            assertFalse(owned.body().contains("模拟支付尚未开放"));
            includes(owned, "验收&lt;收货人&gt;");
            includes(owned, "示例用品 &lt;甲&gt;");
            includes(owned, "/" + SNAPSHOT_COVER);
            includes(owned, "¥83.00");
            var ownedList = get(buyer, "/orders");
            assertEquals(List.of(orderId), listedIds(ownedList));
            includes(ownedList, orderNo);

            var forbidden = get(stranger, detailPath);
            assertEquals(403, forbidden.statusCode());
            assertEquals(forbidden.body(), get(stranger, "/orders/detail?id=" + Long.MAX_VALUE).body());
            assertFalse(forbidden.body().contains(orderNo));
            assertEquals(List.of(), listedIds(get(stranger, "/orders?orderNo=" + encode(orderNo))));

            assertEquals(1, database.update("""
                    UPDATE product SET name = '更新后的商品', price = 36.50, cover_image = 'images/logo.png',
                    status = 'DRAFT', version = version + 1 WHERE id = ?
                    """, fixture.productA()));
            var history = get(buyer, detailPath);
            assertEquals(200, history.statusCode());
            includes(history, "示例用品 &lt;甲&gt;");
            includes(history, "/" + SNAPSHOT_COVER);
            for (String amount : List.of("¥32.50", "¥65.00", "¥18.00", "¥83.00")) {
                includes(history, amount);
            }
            assertFalse(history.body().contains("更新后的商品") || history.body().contains("¥36.50"));
            assertEquals(bought, database.queryForList("SELECT * FROM sales_order_item WHERE order_id = ? ORDER BY id", orderId));
            assertEquals(result, database.queryForMap("SELECT * FROM sales_order WHERE id = ?", orderId));
        }
        System.out.println("MySQL order creation: 1 pending order, 2 snapshot lines, total 83.00, product stocks/versions 12:7 -> 10:8 and 8:3 -> 7:4, buyer cart empty.");
    }

    @Test
    void invalidShippingAndCsrfLeaveAllBusinessTablesUnchanged() throws Exception {
        var fixture = createCheckoutCart();
        var before = snapshot(fixture.category());
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            var confirmation = get(client, "/checkout");
            String valid = orderForm(confirmation);
            for (String body : List.of(orderForm(confirmation, "", "010-1234", "课程地址"),
                    orderForm(confirmation, "名".repeat(51), "1".repeat(31), "址".repeat(256)),
                    valid + "&receiverPhone=duplicate")) {
                var failure = post(client, "/orders/create", body);
                assertEquals(400, failure.statusCode());
                assertEquals(field(confirmation, CONFIRMATION), field(failure, CONFIRMATION));
                assertEquals(before, snapshot(fixture.category()));
            }
            assertEquals(403, post(client, "/orders/create", valid.substring(valid.indexOf('&') + 1)).statusCode());
            assertEquals(403, post(client, "/orders/create", "_csrf=wrong" + valid.substring(valid.indexOf('&'))).statusCode());
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @Test
    void neitherReopenedCheckoutNorReloginCanLendItsConfirmationToAnOldForm() throws Exception {
        var fixture = createCheckoutCart();
        var before = snapshot(fixture.category());
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            var old = get(client, "/checkout");
            var reopened = get(client, "/checkout");
            var stale = post(client, "/orders/create", orderForm(old));
            assertRefreshedConfirmation(old, stale);
            assertFalse(field(reopened, CONFIRMATION).equals(field(stale, CONFIRMATION)));
            assertEquals(before, snapshot(fixture.category()));

            assertEquals(302, post(client, "/logout", "_csrf=" + encode(field(stale, CSRF))).statusCode());
            signInViaCheckout(client, fixture.user());
            String newCsrf = field(get(client, "/cart"), CSRF);
            String expiredId = orderForm(stale).substring(orderForm(stale).indexOf('&'));
            assertRefreshedConfirmation(stale, post(client, "/orders/create", "_csrf=" + encode(newCsrf) + expiredId));
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @Test
    void differentUnitPricesWithTheSameTotalRequireExplicitReconfirmation() throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            var confirmation = get(client, "/checkout");
            assertCheckout(confirmation, 200, 3, "83.00");
            changePrice(fixture.productA(), "31.50");
            changePrice(fixture.productB(), "20.00");
            var before = snapshot(fixture.category());

            var rejected = post(client, "/orders/create", orderForm(confirmation));
            assertRefreshedConfirmation(confirmation, rejected);
            includes(rejected, "¥31.50");
            includes(rejected, "¥20.00");
            includes(rejected, "data-checkout-total=\"true\">¥83.00");
            assertEquals(before, snapshot(fixture.category()));
            createdLocation(post(client, "/orders/create", orderForm(rejected)));
            assertEquals(0, countCart(fixture.user()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"quantity", "add", "remove", "replace"})
    void anotherSessionsCartWriteInvalidatesTheConfirmedCart(String operation) throws Exception {
        var fixture = createCheckoutCart();
        try (var buyer = newClient(); var editor = newClient()) {
            signInViaCheckout(buyer, fixture.user());
            signInViaCheckout(editor, fixture.user());
            var old = get(buyer, "/checkout");
            String csrf = encode(field(get(editor, "/cart"), CSRF));
            long itemId = database.queryForObject("SELECT id FROM cart_item WHERE user_id = ? AND product_id = ?",
                    Long.class, fixture.user().id(), fixture.productA());
            String item = "_csrf=" + csrf + "&version=0&itemId=" + itemId;
            if ("quantity".equals(operation)) {
                assertEquals(303, post(editor, "/cart/items/update", item + "&quantity=3").statusCode());
            } else if ("add".equals(operation)) {
                long extra = createProduct(fixture.category(), "EXTRA-" + fixture.key(), "增购验收商品", "5.00", 12, "ON_SALE");
                assertEquals(303, post(editor, "/cart/items/add", addForm(csrf, extra, 1)).statusCode());
            } else {
                assertEquals(303, post(editor, "/cart/items/remove", item).statusCode());
                if ("replace".equals(operation)) {
                    assertEquals(303, post(editor, "/cart/items/add", addForm(csrf, fixture.productA(), 2)).statusCode());
                }
            }
            var afterEdit = snapshot(fixture.category());
            assertRefreshedConfirmation(old, post(buyer, "/orders/create", orderForm(old)));
            assertEquals(afterEdit, snapshot(fixture.category()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void lockedStockOrSaleStateRejectionLeavesAllRowsAndClearsTheSubmittedConfirmation(boolean offShelf) throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            var confirmation = get(client, "/checkout");
            if (offShelf) {
                assertEquals(1, database.update("UPDATE product SET status = 'DRAFT', version = version + 1 WHERE id = ?",
                        fixture.productA()));
            } else {
                assertEquals(1, database.update("UPDATE product SET stock = 1, version = version + 1 WHERE id = ?", fixture.productA()));
            }
            var before = snapshot(fixture.category());
            var rejected = post(client, "/orders/create", orderForm(confirmation));
            assertCheckout(rejected, 422, 3, "83.00");
            includes(rejected, "示例用品 &lt;甲&gt;");
            includes(rejected, offShelf ? "已下架" : "库存不足，当前可用 1 件");
            includes(rejected, "全部商品小计（含不可结算条目）");
            includes(rejected, "验收&lt;收货人&gt;");
            assertCheckout(post(client, "/orders/create", orderForm(confirmation)), 409, 3, "83.00");
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @ParameterizedTest
    @EnumSource(WritePoint.class)
    void anExceptionAfterSuccessfulJdbcWritesRollsBackTheEntireOrder(WritePoint point) throws Exception {
        var fixture = createCheckoutCart();
        var confirmation = checkout.prepare(fixture.user().id()).confirmation();
        try (var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            var before = snapshot(fixture.category(), reader);
            writeFault.arm(point.mapper, point.method, point.occurrence);
            try {
                var failure = assertThrows(RuntimeException.class, () -> creation.create(fixture.user().id(), confirmation,
                        new ShippingInput("事务验收", "010-1234", "测试地址")));
                assertInstanceOf(OrderFaultConfiguration.InjectedWriteFailure.class,
                        NestedExceptionUtils.getMostSpecificCause(failure));
            } finally {
                writeFault.clear();
            }
            assertEquals(before, snapshot(fixture.category(), reader));
        }
        System.out.printf("MySQL order rollback: %s executed before injected failure, independent connection saw unchanged order, items, stock, versions and cart.%n", point);
    }

    @Test
    void listsFiveStoredStatesWithExactOrderNumberAndStableServerPagination() throws Exception {
        var fixture = createCheckoutCart();
        var other = createAccount("order-list-other-" + fixture.key(), "历史订单其他客户");
        var time = LocalDateTime.of(2026, 10, 1, 9, 0);
        List<Long> sameTime = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        for (var orderStatus : OrderStatus.values()) {
            String number = "HIST-" + fixture.key() + "-" + orderStatus.name();
            sameTime.add(historyOrder(fixture.user(), fixture.productA(), number, orderStatus, time));
            numbers.add(number);
        }
        for (int i = 0; i < 6; i++) {
            sameTime.add(historyOrder(fixture.user(), fixture.productA(), "HIST-" + fixture.key() + "-" + i,
                    OrderStatus.PENDING_PAYMENT, time));
        }
        long older = historyOrder(fixture.user(), fixture.productA(), "HIST-OLD-" + fixture.key(),
                OrderStatus.PENDING_PAYMENT, time.minusDays(1));
        long anotherAccountOrder = historyOrder(other, fixture.productA(), "HIST-OTHER-" + fixture.key(),
                OrderStatus.PENDING_PAYMENT, time.plusDays(1));
        var sorted = new ArrayList<>(sameTime.reversed());
        sorted.add(older);
        var stateLabels = List.of("待支付", "待发货", "已发货", "已完成", "已取消");

        try (var client = newClient(); var another = newClient()) {
            signInViaCheckout(client, fixture.user());
            signInViaCheckout(another, other);
            var first = get(client, "/orders?page=-3&userId=" + other.id());
            assertEquals(sorted.subList(0, 10), listedIds(first));
            includes(first, "data-order-count=\"12\"");
            includes(first, "data-page=\"1\"");
            includes(first, "data-page-size=\"10\"");
            assertEquals(sorted.subList(10, 12), listedIds(get(client, "/orders?page=2")));
            assertEquals(sorted, listedIds(get(client, "/orders?pageSize=50")));
            assertEquals(List.of(anotherAccountOrder), listedIds(get(another, "/orders")));

            for (var orderStatus : OrderStatus.values()) {
                int index = orderStatus.ordinal();
                String number = numbers.get(index);
                String base = "/orders?status=" + orderStatus.name();
                var filtered = get(client, base);
                int expectedCount = orderStatus == OrderStatus.PENDING_PAYMENT ? 8 : 1;
                assertEquals(expectedCount, listedIds(filtered).size());
                includes(filtered, ">" + stateLabels.get(index) + "</td>");
                var exact = get(client, base + "&orderNo=" + encode("　" + number + "　"));
                assertEquals(List.of(sameTime.get(index)), listedIds(exact));
                assertEquals(List.of(), listedIds(get(client, base + "&orderNo=" + encode(number.substring(0, 8)))));
            }

            var beyond = get(client, "/orders?status=PAID&orderNo=" + numbers.get(1) + "&page=2147483647&pageSize=1");
            assertEquals(List.of(), listedIds(beyond));
            includes(beyond, "该页超出结果范围");
            includes(beyond, "status=PAID&amp;orderNo=" + numbers.get(1) + "&amp;page=1&amp;pageSize=1");
            var pending = get(client, "/orders?status=PENDING_PAYMENT&pageSize=2");
            includes(pending, "status=PENDING_PAYMENT&amp;orderNo=&amp;page=2&amp;pageSize=2");
            var missing = get(client, "/orders?status=CANCELLED&orderNo=" + numbers.getFirst());
            assertEquals(List.of(), listedIds(missing));
            includes(missing, "清空筛选");
            includes(missing, "继续选购");

            var paid = get(client, "/orders/detail?id=" + sameTime.get(1));
            assertEquals(200, paid.statusCode());
            for (String text : List.of("待发货", "已模拟支付", "教学模拟支付", "MOCK-" + numbers.get(1),
                    "2026-10-01 09:01:00")) {
                includes(paid, text);
            }
            var shipped = get(client, "/orders/detail?id=" + sameTime.get(2));
            includes(shipped, "发货时间");
            includes(shipped, "2026-10-01 09:02:00");
            var completed = get(client, "/orders/detail?id=" + sameTime.get(3));
            includes(completed, "完成时间");
            includes(completed, "2026-10-01 09:03:00");
            var cancelled = get(client, "/orders/detail?id=" + sameTime.get(4));
            includes(cancelled, "订单总额");
            includes(cancelled, "取消时间");
            includes(cancelled, "2026-10-01 09:01:00");
            assertFalse(cancelled.body().contains("教学模拟支付"));
        }
    }

    @Test
    void simultaneousOrdersFromIndependentSessionsWaitOnTheUserAndOnlyOneCommits() throws Exception {
        var fixture = createCheckoutCart();
        try (var first = newClient(); var second = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCheckout(first, fixture.user());
            signInViaCheckout(second, fixture.user());
            var pageA = get(first, "/checkout");
            var pageB = get(second, "/checkout");
            long owner = lockUserRow(coordinator, fixture.user().id());
            var before = snapshot(fixture.category());
            var pendingA = first.sendAsync(formRequest("/orders/create", orderForm(pageA)), HttpResponse.BodyHandlers.ofString());
            var pendingB = second.sendAsync(formRequest("/orders/create", orderForm(pageB)), HttpResponse.BodyHandlers.ofString());
            awaitRowWait("store_user", fixture.user().id(), owner, 2);
            assertFalse(pendingA.isDone());
            assertFalse(pendingB.isDone());
            assertEquals(before, snapshot(fixture.category()));
            coordinator.commit();

            var resultA = pendingA.get(8, TimeUnit.SECONDS);
            var resultB = pendingB.get(8, TimeUnit.SECONDS);
            var created = resultA.statusCode() == 303 ? resultA : resultB;
            var rejected = created == resultA ? resultB : resultA;
            createdLocation(created);
            assertCheckout(rejected, 409, 0, "0.00");
            includes(rejected, "购物车或价格已变化");
            includes(rejected, "购物车为空");
            var after = snapshot(fixture.category());
            assertEquals(1, after.orders().size() - before.orders().size());
            assertEquals(2, after.orderItems().size() - before.orderItems().size());
            assertEquals(0, countCart(fixture.user()));
            assertStock(fixture, "10:8", "7:4");
            System.out.printf("MySQL order concurrency: two transactions and threads waited on the same user PK, HTTP %d/%d, one order, two lines, cart empty, stock/version 10:8 and 7:4.%n",
                    resultA.statusCode(), resultB.statusCode());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void orderAndCartAddSerializeWithoutDeletingTheLaterSku(boolean addQueuesFirst) throws Exception {
        var fixture = createCheckoutCart();
        long extra = createProduct(fixture.category(), "RACE-" + fixture.key(), "并发增购用品", "5.00", 9, "ON_SALE");
        try (var buyer = newClient(); var editor = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCheckout(buyer, fixture.user());
            signInViaCheckout(editor, fixture.user());
            var page = get(buyer, "/checkout");
            String token = encode(field(get(editor, "/cart"), CSRF));
            var add = formRequest("/cart/items/add", addForm(token, extra, 1));
            var order = formRequest("/orders/create", orderForm(page));
            long owner = lockUserRow(coordinator, fixture.user().id());
            var before = snapshot(fixture.category());

            var queuedFirst = addQueuesFirst ? editor.sendAsync(add, HttpResponse.BodyHandlers.ofString())
                    : buyer.sendAsync(order, HttpResponse.BodyHandlers.ofString());
            awaitRowWait("store_user", fixture.user().id(), owner, 1);
            var queuedSecond = addQueuesFirst ? buyer.sendAsync(order, HttpResponse.BodyHandlers.ofString())
                    : editor.sendAsync(add, HttpResponse.BodyHandlers.ofString());
            awaitRowWait("store_user", fixture.user().id(), owner, 2);
            assertFalse(queuedFirst.isDone());
            assertFalse(queuedSecond.isDone());
            assertEquals(before, snapshot(fixture.category()));
            coordinator.commit();

            var responseFirst = queuedFirst.get(8, TimeUnit.SECONDS);
            var responseSecond = queuedSecond.get(8, TimeUnit.SECONDS);
            var addResponse = addQueuesFirst ? responseFirst : responseSecond;
            var orderResponse = addQueuesFirst ? responseSecond : responseFirst;
            assertEquals(303, addResponse.statusCode());
            var after = snapshot(fixture.category());
            assertEquals(1, database.queryForObject("SELECT quantity FROM cart_item WHERE user_id = ? AND product_id = ?",
                    Integer.class, fixture.user().id(), extra));
            assertEquals(before.products().getLast(), after.products().getLast());
            if (addQueuesFirst) {
                assertRefreshedConfirmation(page, orderResponse);
                includes(orderResponse, "并发增购用品");
                assertEquals(3, countCart(fixture.user()));
                assertEquals(before.orders(), after.orders());
                assertEquals(before.orderItems(), after.orderItems());
                assertEquals(before.products(), after.products());
            } else {
                createdLocation(orderResponse);
                assertEquals(1, countCart(fixture.user()));
                assertEquals(1, after.orders().size() - before.orders().size());
                assertEquals(2, after.orderItems().size() - before.orderItems().size());
                assertStock(fixture, "10:8", "7:4");
            }
            System.out.printf("MySQL order/add concurrency: two transactions and threads waited on the same user PK, queued %s first, add=%d order=%d, added SKU retained, cart rows=%d.%n",
                    addQueuesFirst ? "add" : "order", addResponse.statusCode(), orderResponse.statusCode(), countCart(fixture.user()));
        }
    }

    @Test
    void cancellationRestoresCurrentStockEvenForDraftAndRepeatingItKeepsTheFirstTime() throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            var pending = get(client, orderDetailPath(id));
            includes(pending, "<summary>取消订单</summary>");
            assertEquals(1, database.update("UPDATE product SET stock = 21, version = 20 WHERE id = ?", fixture.productA()));
            assertEquals(1, database.update("""
                    UPDATE product SET stock = 9, version = 11, status = 'DRAFT' WHERE id = ?
                    """, fixture.productB()));
            addFixtureLine(fixture.user(), fixture.productA(), 1, 6);
            var before = snapshot(fixture.category());
            var orderBefore = orderRow(id);
            var firstTime = createdAt(orderBefore).plusSeconds(1);
            fixtureClock.freezeAt(firstTime.plusNanos(950_000_000));

            String form = cancelForm(pending, id);
            assertCancelRedirect(post(client, "/orders/cancel", form), id);
            assertStock(fixture, "23:21", "10:12");
            assertEquals("DRAFT", database.queryForObject("SELECT status FROM product WHERE id = ?", String.class,
                    fixture.productB()));
            var cancelled = snapshot(fixture.category());
            assertEquals(before.cartItems(), cancelled.cartItems());
            assertEquals(before.orderItems(), cancelled.orderItems());
            assertCancelledRow(orderBefore, firstTime, orderRow(id));

            fixtureClock.freezeAt(firstTime.plusSeconds(4));
            assertCancelRedirect(post(client, "/orders/cancel", form), id);
            assertEquals(cancelled, snapshot(fixture.category()));
            var detail = get(client, orderDetailPath(id));
            assertEquals(200, detail.statusCode());
            for (String expected : List.of("已取消", "取消已处理", "<dt>取消时间</dt>", "¥83.00")) {
                includes(detail, expected);
            }
            assertFalse(detail.body().contains("action=\"/orders/cancel\""));
            assertEquals(List.of(id), listedIds(get(client, "/orders?status=CANCELLED")));
        }
        System.out.println("MySQL cancellation: A 21:v20 -> 23:v21, DRAFT B 9:v11 -> 10:v12. Second HTTP 303 left the first cancellation time, inventories, snapshots and cart unchanged.");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -10})
    void cancellationTimeUsesShanghaiSecondPrecisionAndNeverPrecedesCreation(int secondsFromCreation) throws Exception {
        var fixture = createCheckoutCart();
        fixtureClock.freezeAt(LocalDateTime.of(2026, 11, 27, 9, 21, 32, 950_000_000));
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            var before = orderRow(id);
            var created = LocalDateTime.of(2026, 11, 27, 9, 21, 32);
            assertEquals(created, createdAt(before));
            fixtureClock.freezeAt(created.plusSeconds(secondsFromCreation).plusNanos(990_000_000));
            assertCancelRedirect(post(client, "/orders/cancel", cancelForm(get(client, orderDetailPath(id)), id)), id);
            assertCancelledRow(before, created, orderRow(id));
            assertStock(fixture, "12:9", "8:5");
        }
        System.out.printf("MySQL cancellation time: clock offset from creation %d seconds, both stored times equal the created second.%n",
                secondsFromCreation);
    }

    @Test
    void otherBuyersAndInvalidCsrfCannotCancelAnOrder() throws Exception {
        var fixture = createCheckoutCart();
        var stranger = createAccount("cancel-other-" + fixture.key(), "另一取消验收客户");
        try (var buyer = newClient(); var other = newClient()) {
            signInViaCheckout(buyer, fixture.user());
            signInViaCheckout(other, stranger);
            long id = placeOrder(buyer);
            var before = snapshot(fixture.category());

            var list = get(other, "/orders");
            var forbidden = post(other, "/orders/cancel", cancelForm(list, id) + "&userId=" + fixture.user().id() + "&role=ADMIN");
            var absent = post(other, "/orders/cancel", cancelForm(list, Long.MAX_VALUE));
            assertEquals(403, forbidden.statusCode());
            assertEquals(403, absent.statusCode());
            assertEquals(absent.body(), forbidden.body());
            includes(forbidden, "href=\"/orders\"");

            var detail = get(buyer, orderDetailPath(id));
            assertEquals(403, post(buyer, "/orders/cancel", "orderId=" + id).statusCode());
            assertEquals(403, post(buyer, "/orders/cancel", "_csrf=invalid&orderId=" + id).statusCode());
            assertEquals(403, get(buyer, "/orders/cancel?orderId=" + id).statusCode());
            includes(detail, "<summary>取消订单</summary>");
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"PAID", "SHIPPED", "COMPLETED"})
    void paidAndLaterOrdersRejectCancellationWithoutChangingAnyBusinessRow(OrderStatus state) throws Exception {
        var fixture = createCheckoutCart();
        long id = historyOrder(fixture.user(), fixture.productA(), "CANCEL-" + fixture.key() + "-" + state, state,
                LocalDateTime.of(2026, 10, 1, 9, 0));
        var before = snapshot(fixture.category());
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            var detail = get(client, orderDetailPath(id));
            assertEquals(200, detail.statusCode());
            assertFalse(detail.body().contains("action=\"/orders/cancel\""));
            var rejected = post(client, "/orders/cancel", cancelForm(detail, id) + "&status=PENDING_PAYMENT");
            assertEquals(409, rejected.statusCode());
            includes(rejected, "只有待支付订单可以取消");
            includes(rejected, "href=\"/orders\"");
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @Test
    void stockReturnCannotExceedIntButMayReachTheExactLimit() throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            String form = cancelForm(get(client, orderDetailPath(id)), id);
            assertEquals(1, database.update("UPDATE product SET stock = ?, version = version + 1 WHERE id = ?",
                    Integer.MAX_VALUE, fixture.productB()));
            var before = snapshot(fixture.category());
            var overflow = post(client, "/orders/cancel", form);
            assertEquals(422, overflow.statusCode());
            includes(overflow, "库存超过上限");
            includes(overflow, "href=\"/orders\"");
            assertEquals(before, snapshot(fixture.category()));
            assertEquals(1, database.update("UPDATE product SET stock = ?, version = version + 1 WHERE id = ?",
                    Integer.MAX_VALUE - 1, fixture.productB()));
            assertCancelRedirect(post(client, "/orders/cancel", form), id);
            assertStock(fixture, "12:9", "2147483647:7");
            assertEquals("CANCELLED", orderRow(id).get("status"));
        }
    }

    @Test
    void aMissingItemSetIsAFailureAndLeavesThePendingOrderAndStocks() throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            assertEquals(2, database.update("DELETE FROM sales_order_item WHERE order_id = ?", id));
            var before = snapshot(fixture.category());
            var failure = post(client, "/orders/cancel", cancelForm(get(client, orderDetailPath(id)), id));
            assertEquals(500, failure.statusCode());
            includes(failure, "href=\"/orders\"");
            assertFalse(failure.body().contains("订单缺少商品明细"));
            assertEquals(before, snapshot(fixture.category()));
        }
    }

    @Test
    void cancellationRollsBackStatusTimeAndAllStockWhenFirstReturnAlreadyWrote() throws Exception {
        var fixture = createCheckoutCart();
        long id = creation.create(fixture.user().id(), checkout.prepare(fixture.user().id()).confirmation(),
                new ShippingInput("事务验收", "010-1234", "测试地址"));
        try (var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            var before = snapshot(fixture.category(), reader);
            var pending = orderRow(id);
            assertEquals("PENDING_PAYMENT", pending.get("status"));
            assertNull(pending.get("cancelled_at"));
            assertStock(fixture, "10:8", "7:4");
            writeFault.arm(OrderProductMapper.class, "restoreStock", 1);
            try {
                var failure = assertThrows(RuntimeException.class, () -> cancellation.cancel(fixture.user().id(), id));
                assertInstanceOf(OrderFaultConfiguration.InjectedWriteFailure.class,
                        NestedExceptionUtils.getMostSpecificCause(failure));
            } finally {
                writeFault.clear();
            }
            assertEquals(before, snapshot(fixture.category(), reader));
        }
        System.out.println("MySQL cancellation rollback: first inventory return executed before injected failure. Independent SELECTs saw PENDING_PAYMENT, NULL cancelled_at, stock/version 10:8 and 7:4.");
    }

    @Test
    void twoHttpCancellationsWaitOnTheSameOrderAndReturnInventoryOnlyOnce() throws Exception {
        var fixture = createCheckoutCart();
        try (var first = newClient(); var second = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCheckout(first, fixture.user());
            signInViaCheckout(second, fixture.user());
            long id = placeOrder(first);
            String detailPath = orderDetailPath(id);
            var pageA = get(first, detailPath);
            var pageB = get(second, detailPath);
            var orderBefore = orderRow(id);
            LocalDateTime firstTime = createdAt(orderBefore).plusSeconds(2);
            fixtureClock.tickSecondsFrom(firstTime);
            long owner = lockRow(coordinator, "SELECT CONNECTION_ID() FROM sales_order WHERE id = ? FOR UPDATE", id);
            var before = snapshot(fixture.category());

            var requestA = first.sendAsync(formRequest("/orders/cancel", cancelForm(pageA, id)), HttpResponse.BodyHandlers.ofString());
            var requestB = second.sendAsync(formRequest("/orders/cancel", cancelForm(pageB, id)), HttpResponse.BodyHandlers.ofString());
            awaitRowWait("sales_order", id, owner, 2);
            assertFalse(requestA.isDone());
            assertFalse(requestB.isDone());
            assertEquals(before, snapshot(fixture.category()));
            coordinator.commit();

            assertCancelRedirect(requestA.get(8, TimeUnit.SECONDS), id);
            assertCancelRedirect(requestB.get(8, TimeUnit.SECONDS), id);
            assertCancelledRow(orderBefore, firstTime, orderRow(id));
            assertStock(fixture, "12:9", "8:5");
            var after = snapshot(fixture.category());
            assertEquals(before.cartItems(), after.cartItems());
            assertEquals(before.orderItems(), after.orderItems());
            includes(get(first, detailPath), "取消已处理");
            includes(get(second, detailPath), "取消已处理");
        }
        System.out.println("MySQL cancellation concurrency: 2 distinct transactions and threads waited on the same sales_order PK, 303/303, stock/version 12:9 and 8:5, first timestamp persisted.");
    }

    @Test
    void paymentFailureThenSuccessThenRepeatedSuccessPreservesFirstReceiptAndStock() throws Exception {
        var fixture = createCheckoutCart();
        try (var client = newClient(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            var orderBefore = orderRow(id, reader);
            String orderNo = (String) orderBefore.get("order_no");

            var paymentPage = get(client, orderPaymentPath(id));
            assertEquals(200, paymentPage.statusCode());
            includes(paymentPage, orderNo);
            includes(paymentPage, "¥83.00");
            includes(paymentPage, "教学模拟支付，不涉及真实资金");
            includes(paymentPage, "模拟支付成功");
            includes(paymentPage, "模拟支付失败");
            assertFalse(paymentPage.body().contains("name=\"totalAmount\"") || paymentPage.body().contains("name=\"amount\""));

            var beforeFailure = snapshot(fixture.category(), reader);
            String failRedirect = assertPaymentRedirect(post(client, "/orders/payment",
                    paymentForm(paymentPage, id, "FAILURE") + "&totalAmount=0.01&amount=0.01&paymentNo=FAKE&status=PAID"), id);
            assertEquals(beforeFailure, snapshot(fixture.category(), reader));
            assertEquals(orderBefore, orderRow(id, reader));
            var afterFailureDetail = get(client, failRedirect);
            assertEquals(200, afterFailureDetail.statusCode());
            includes(afterFailureDetail, "模拟支付失败，订单仍为待支付，可重新支付或取消。");
            includes(afterFailureDetail, "href=\"/orders/payment?id=" + id + "\"");
            includes(afterFailureDetail, "<summary>取消订单</summary>");
            var refreshedAfterFailure = get(client, failRedirect);
            assertEquals(200, refreshedAfterFailure.statusCode());
            assertFalse(refreshedAfterFailure.body().contains("模拟支付失败"));

            var firstPaidAt = createdAt(orderBefore).plusSeconds(2);
            fixtureClock.freezeAt(firstPaidAt.plusNanos(850_000_000));
            var retryPage = get(client, orderPaymentPath(id));
            String successForm = paymentForm(retryPage, id, "SUCCESS");
            String firstRedirect = assertPaymentRedirect(post(client, "/orders/payment",
                    successForm + "&totalAmount=0.01&paymentNo=CLIENT-FORGED&paymentMethod=ALIPAY"), id);
            var paidRow = orderRow(id, reader);
            String paymentNo = assertInstanceOf(String.class, paidRow.get("payment_no"));
            assertTrue(paymentNo.matches("MOCK-[0-9a-f]{32}"));
            assertPaidRow(orderBefore, paymentNo, firstPaidAt, paidRow);
            assertStock(fixture, "10:8", "7:4");
            var afterFirstPaid = snapshot(fixture.category(), reader);
            assertEquals(beforeFailure.cartItems(), afterFirstPaid.cartItems());
            assertEquals(beforeFailure.orderItems(), afterFirstPaid.orderItems());
            assertEquals(beforeFailure.products(), afterFirstPaid.products());

            var paidDetail = get(client, firstRedirect);
            assertEquals(200, paidDetail.statusCode());
            String formattedPaidAt = firstPaidAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            for (String expected : List.of("模拟支付成功，订单已转为待发货。", "待发货", "已模拟支付",
                    "教学模拟支付", paymentNo, formattedPaidAt, "¥83.00")) {
                includes(paidDetail, expected);
            }
            assertFalse(paidDetail.body().contains("/orders/payment"));
            assertFalse(paidDetail.body().contains("action=\"/orders/cancel\""));
            assertEquals(List.of(id), listedIds(get(client, "/orders?status=PAID")));

            fixtureClock.freezeAt(firstPaidAt.plusSeconds(5));
            String repeatRedirect = assertPaymentRedirect(post(client, "/orders/payment", successForm), id);
            assertFalse(firstRedirect.equals(repeatRedirect));
            assertEquals(afterFirstPaid, snapshot(fixture.category(), reader));
            assertEquals(paidRow, orderRow(id, reader));
            var repeatDetail = get(client, repeatRedirect);
            assertEquals(200, repeatDetail.statusCode());
            for (String expected : List.of("支付已处理，已保留首次支付凭证与时间。", paymentNo, formattedPaidAt)) {
                includes(repeatDetail, expected);
            }
            System.out.printf("MySQL mock payment lifecycle: failure left row unchanged, success persisted %s at %s, repeat +5s preserved receipt/paid_at/updated_at and stocks 10:8, 7:4.%n",
                    paymentNo, formattedPaidAt);
        }
    }

    @Test
    void paymentUsesOrderSnapshotAmountEvenAfterPriceIncreaseAndOffShelf() throws Exception {
        var fixture = createCheckoutCart();
        Account other = createAccount("payment-tamper-" + fixture.key(), "另一位客户");
        try (var client = newClient(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);

            assertEquals(1, database.update("""
                    UPDATE product SET name = '涨价并下架商品', price = 99.90, cover_image = 'images/logo.png',
                    status = 'DRAFT', version = version + 1 WHERE id = ?
                    """, fixture.productA()));
            assertEquals(1, database.update("""
                    UPDATE product SET price = 45.00, stock = 0, version = version + 1 WHERE id = ?
                    """, fixture.productB()));
            var before = snapshot(fixture.category(), reader);
            var orderBefore = orderRow(id, reader);
            var itemsBefore = reader.queryForList("SELECT * FROM sales_order_item WHERE order_id = ? ORDER BY id", id);

            var paymentPage = get(client, orderPaymentPath(id));
            assertEquals(200, paymentPage.statusCode());
            includes(paymentPage, "¥83.00");
            assertFalse(paymentPage.body().contains("99.90") || paymentPage.body().contains("45.00"));

            var paidAt = createdAt(orderBefore).plusSeconds(1);
            fixtureClock.freezeAt(paidAt);
            String forgedPaymentNo = "CLIENT-FORGED-AC19";
            String redirect = assertPaymentRedirect(post(client, "/orders/payment",
                    paymentForm(paymentPage, id, "SUCCESS")
                            + "&totalAmount=0.01&amount=0.01&price=0.01&unitPrice=0.01"
                            + "&userId=" + other.id() + "&paymentNo=" + encode(forgedPaymentNo)), id);
            var paidRow = orderRow(id, reader);
            String paymentNo = assertInstanceOf(String.class, paidRow.get("payment_no"));
            assertEquals(fixture.user().id(), paidRow.get("user_id"));
            assertFalse(forgedPaymentNo.equals(paymentNo));
            assertTrue(paymentNo.matches("MOCK-[0-9a-f]{32}"));
            assertPaidRow(orderBefore, paymentNo, paidAt, paidRow);
            assertEquals(new BigDecimal("83.00"), paidRow.get("total_amount"));
            assertEquals(itemsBefore, reader.queryForList("SELECT * FROM sales_order_item WHERE order_id = ? ORDER BY id", id));
            var after = snapshot(fixture.category(), reader);
            assertEquals(before.products(), after.products());
            assertEquals(before.cartItems(), after.cartItems());
            assertEquals(before.orderItems(), after.orderItems());

            var detail = get(client, redirect);
            assertEquals(200, detail.statusCode());
            for (String expected : List.of("待发货", "已模拟支付", "示例用品 &lt;甲&gt;", "/" + SNAPSHOT_COVER,
                    "¥32.50", "¥65.00", "¥18.00", "¥83.00", paymentNo)) {
                includes(detail, expected);
            }
            assertFalse(detail.body().contains(forgedPaymentNo));
            assertFalse(detail.body().contains("涨价并下架商品") || detail.body().contains("99.90") || detail.body().contains("45.00"));
            System.out.println("MySQL mock payment snapshot: price increase, off-shelf, sold-out and forged totalAmount/userId/paymentNo left owner, server receipt, total 83.00 and both sales_order_item snapshots intact.");
        }
    }

    @Test
    void encodedPaymentPathBehavesIdenticallyOnRealTomcatAndNullOutcomeNeverWrites() throws Exception {
        var fixture = createCheckoutCart();
        try (var ownerClient = newClient(); var getGuest = newClient(); var postGuest = newClient();
             var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(ownerClient, fixture.user());
            long id = placeOrder(ownerClient);
            var before = snapshot(fixture.category(), reader);
            var orderBefore = orderRow(id, reader);

            // 1. 真实 Tomcat 匿名访问 /orders/%70ayment?id=000<id>&amount=0.01，登录后回到规范支付页
            var encodedGetRedirect = get(getGuest, "/orders/%70ayment?id=000" + id + "&amount=0.01");
            assertEquals(302, encodedGetRedirect.statusCode());
            assertEquals("/login", encodedGetRedirect.headers().firstValue("Location").orElseThrow());
            var loginFormA = get(getGuest, "/login");
            var signedInA = post(getGuest, "/login", "username=" + encode(fixture.user().username())
                    + "&password=" + encode(fixture.user().password()) + "&_csrf=" + encode(field(loginFormA, CSRF)));
            assertEquals(302, signedInA.statusCode());
            assertEquals(orderPaymentPath(id), signedInA.headers().firstValue("Location").orElseThrow());

            // 2. 真实 Tomcat 先记旧支付页，再带有效 CSRF 匿名 POST /orders/%70ayment，登录后清旧目标落到 /main
            var savedOldTarget = get(postGuest, orderPaymentPath(id));
            assertEquals(302, savedOldTarget.statusCode());
            assertEquals("/login", savedOldTarget.headers().firstValue("Location").orElseThrow());
            var loginFormB = get(postGuest, "/login");
            String guestCsrf = field(loginFormB, CSRF);
            var encodedPostRedirect = post(postGuest, "/orders/%70ayment",
                    "_csrf=" + encode(guestCsrf) + "&orderId=" + id + "&outcome=SUCCESS");
            assertEquals(302, encodedPostRedirect.statusCode());
            assertEquals("/login", encodedPostRedirect.headers().firstValue("Location").orElseThrow());
            var loginFormB2 = get(postGuest, "/login");
            var signedInB = post(postGuest, "/login", "username=" + encode(fixture.user().username())
                    + "&password=" + encode(fixture.user().password()) + "&_csrf=" + encode(field(loginFormB2, CSRF)));
            assertEquals(302, signedInB.statusCode());
            assertEquals("/main", signedInB.headers().firstValue("Location").orElseThrow());

            // 3. 服务边界拒绝 null 动作，不生成凭证、不写库
            assertThrows(IllegalArgumentException.class, () -> payment.submit(fixture.user().id(), id, null));
            assertEquals(0, fixturePaymentNumbers.callCount());
            assertEquals(before, snapshot(fixture.category(), reader));
            assertEquals(orderBefore, orderRow(id, reader));
            System.out.println("MySQL encoded payment route & null outcome: Tomcat normalized /orders/%70ayment GET/POST return targets and service rejected null outcome without writes.");
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -10})
    void paymentTimeUsesShanghaiSecondPrecisionAndNeverPrecedesCreation(int secondsFromCreation) throws Exception {
        var fixture = createCheckoutCart();
        fixtureClock.freezeAt(LocalDateTime.of(2026, 11, 27, 9, 21, 32, 950_000_000));
        try (var client = newClient()) {
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            var before = orderRow(id);
            var created = LocalDateTime.of(2026, 11, 27, 9, 21, 32);
            assertEquals(created, createdAt(before));
            fixtureClock.freezeAt(created.plusSeconds(secondsFromCreation).plusNanos(990_000_000));
            var paymentPage = get(client, orderPaymentPath(id));
            assertPaymentRedirect(post(client, "/orders/payment", paymentForm(paymentPage, id, "SUCCESS")), id);
            var actual = orderRow(id);
            String paymentNo = assertInstanceOf(String.class, actual.get("payment_no"));
            assertPaidRow(before, paymentNo, created, actual);
            assertStock(fixture, "10:8", "7:4");
        }
        System.out.printf("MySQL payment time: clock offset from creation %d seconds, paid_at and updated_at equal the created second.%n",
                secondsFromCreation);
    }

    @Test
    void paymentRollsBackWhenWriteFaultOccursAfterUpdate() throws Exception {
        var fixture = createCheckoutCart();
        long id = creation.create(fixture.user().id(), checkout.prepare(fixture.user().id()).confirmation(),
                new ShippingInput("支付回滚验收", "010-1234", "测试地址"));
        try (var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            var before = snapshot(fixture.category(), reader);
            var orderBefore = orderRow(id, reader);
            assertEquals("PENDING_PAYMENT", orderBefore.get("status"));
            assertNull(orderBefore.get("payment_method"));
            assertNull(orderBefore.get("payment_no"));
            assertNull(orderBefore.get("paid_at"));

            writeFault.arm(OrderMapper.class, "markPendingOrderPaid", 1);
            try {
                var failure = assertThrows(RuntimeException.class,
                        () -> payment.submit(fixture.user().id(), id, PaymentOutcome.SUCCESS));
                assertInstanceOf(OrderFaultConfiguration.InjectedWriteFailure.class,
                        NestedExceptionUtils.getMostSpecificCause(failure));
            } finally {
                writeFault.clear();
            }
            assertEquals(before, snapshot(fixture.category(), reader));
            assertEquals(orderBefore, orderRow(id, reader));
        }
        System.out.println("MySQL payment rollback: markPendingOrderPaid executed before injected failure. Independent SELECTs saw unchanged order row (including updated_at), items, stock/version and cart.");
    }

    @Test
    void duplicatePaymentNumberConflictReturns500AndRollsBackAllRows() throws Exception {
        var fixture = createCheckoutCart();
        String duplicateOrderNo = "DUP-" + fixture.key();
        historyOrder(fixture.user(), fixture.productA(), duplicateOrderNo, OrderStatus.PAID,
                LocalDateTime.of(2026, 10, 1, 9, 0));
        String existingPaymentNo = "MOCK-" + duplicateOrderNo;

        try (var client = newClient(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(client, fixture.user());
            long id = placeOrder(client);
            var paymentPage = get(client, orderPaymentPath(id));
            var before = snapshot(fixture.category(), reader);
            var orderBefore = orderRow(id, reader);

            fixturePaymentNumbers.useSequence(existingPaymentNo);
            var response = post(client, "/orders/payment", paymentForm(paymentPage, id, "SUCCESS"));
            assertEquals(500, response.statusCode());
            includes(response, "href=\"/orders\"");
            assertFalse(response.body().contains(existingPaymentNo));
            assertFalse(response.body().contains("uk_order_payment_no"));
            assertFalse(response.body().contains("支付成功"));
            assertEquals(before, snapshot(fixture.category(), reader));
            assertEquals(orderBefore, orderRow(id, reader));
        }
        System.out.println("MySQL payment duplicate key rollback: HTTP 500 with /orders link, no internal leakage, independent SELECTs saw unchanged order row (including updated_at), items, stock/version and cart.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentPaymentAndCancellationSerializeOnOrderRowAndOnlyWinnerTransitions(boolean paymentQueuesFirst) throws Exception {
        var fixture = createCheckoutCart();
        try (var payer = newClient(); var canceller = newClient();
             var coordinator = dataSource.getConnection(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(payer, fixture.user());
            signInViaCheckout(canceller, fixture.user());
            long id = placeOrder(payer);
            var paymentPage = get(payer, orderPaymentPath(id));
            var detailPage = get(canceller, orderDetailPath(id));
            var orderBefore = orderRow(id, reader);
            var expectedTime = createdAt(orderBefore).plusSeconds(2);
            fixtureClock.freezeAt(expectedTime);

            long owner = lockRow(coordinator, "SELECT CONNECTION_ID() FROM sales_order WHERE id = ? FOR UPDATE", id);
            var before = snapshot(fixture.category(), reader);
            var payRequest = formRequest("/orders/payment", paymentForm(paymentPage, id, "SUCCESS"));
            var cancelRequest = formRequest("/orders/cancel", cancelForm(detailPage, id));

            var queuedFirst = paymentQueuesFirst
                    ? payer.sendAsync(payRequest, HttpResponse.BodyHandlers.ofString())
                    : canceller.sendAsync(cancelRequest, HttpResponse.BodyHandlers.ofString());
            var firstWaiter = awaitOrderRowWaiters(id, owner, 1);
            // 故意由独立只读连接在首笔入队时读取一次 INNODB_TRX，复现 MySQL 8.4.10 的 100ms 事务快照缓存复用场景
            assertNotNull(reader.queryForObject("SELECT COUNT(*) FROM information_schema.innodb_trx", Long.class));
            var queuedSecond = paymentQueuesFirst
                    ? canceller.sendAsync(cancelRequest, HttpResponse.BodyHandlers.ofString())
                    : payer.sendAsync(payRequest, HttpResponse.BodyHandlers.ofString());
            var bothWaiters = awaitOrderRowWaiters(id, owner, 2);
            assertTrue(bothWaiters.stream().anyMatch(w -> w.txId().equals(firstWaiter.getFirst().txId())));
            var weights = awaitEqualScheduleWeights(bothWaiters.stream().map(RowWaiter::txId).toList());
            assertFalse(queuedFirst.isDone());
            assertFalse(queuedSecond.isDone());
            assertEquals(before, snapshot(fixture.category(), reader));
            coordinator.commit();

            var firstResponse = queuedFirst.get(8, TimeUnit.SECONDS);
            var secondResponse = queuedSecond.get(8, TimeUnit.SECONDS);
            var payResponse = paymentQueuesFirst ? firstResponse : secondResponse;
            var cancelResponse = paymentQueuesFirst ? secondResponse : firstResponse;

            var after = snapshot(fixture.category(), reader);
            var orderAfter = orderRow(id, reader);
            assertEquals(before.cartItems(), after.cartItems());
            assertEquals(before.orderItems(), after.orderItems());
            assertEquals(new BigDecimal("83.00"), orderAfter.get("total_amount"));

            if (paymentQueuesFirst) {
                String redirect = assertPaymentRedirect(payResponse, id);
                assertEquals(409, cancelResponse.statusCode());
                includes(cancelResponse, "只有待支付订单可以取消");
                includes(cancelResponse, "href=\"/orders\"");
                String paymentNo = assertInstanceOf(String.class, orderAfter.get("payment_no"));
                assertTrue(paymentNo.matches("MOCK-[0-9a-f]{32}"));
                assertPaidRow(orderBefore, paymentNo, expectedTime, orderAfter);
                assertNull(orderAfter.get("cancelled_at"));
                assertStock(fixture, "10:8", "7:4");
                assertEquals(before.products(), after.products());
                var detail = get(payer, redirect);
                assertEquals(200, detail.statusCode());
                LocalDateTime storedPaidAt = assertInstanceOf(LocalDateTime.class, orderAfter.get("paid_at"));
                String formattedPaidAt = storedPaidAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                for (String text : List.of("模拟支付成功，订单已转为待发货。", "待发货", "已模拟支付", "教学模拟支付",
                        paymentNo, "<dt>支付时间</dt><dd>" + formattedPaidAt + "</dd>")) {
                    includes(detail, text);
                }
                assertFalse(detail.body().contains("/orders/payment") || detail.body().contains("action=\"/orders/cancel\""));
            } else {
                assertCancelRedirect(cancelResponse, id);
                assertEquals(409, payResponse.statusCode());
                includes(payResponse, "当前状态无法模拟支付");
                includes(payResponse, "href=\"/orders\"");
                assertCancelledRow(orderBefore, expectedTime, orderAfter);
                assertNull(orderAfter.get("payment_method"));
                assertNull(orderAfter.get("payment_no"));
                assertNull(orderAfter.get("paid_at"));
                assertStock(fixture, "12:9", "8:5");
                var detail = get(canceller, orderDetailPath(id));
                assertEquals(200, detail.statusCode());
                LocalDateTime storedCancelledAt = assertInstanceOf(LocalDateTime.class, orderAfter.get("cancelled_at"));
                String formattedCancelledAt = storedCancelledAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                for (String text : List.of("已取消", "取消已处理", "订单总额", "¥83.00",
                        "<dt>取消时间</dt><dd>" + formattedCancelledAt + "</dd>")) {
                    includes(detail, text);
                }
                assertFalse(detail.body().contains("/orders/payment") || detail.body().contains("action=\"/orders/cancel\"")
                        || detail.body().contains("教学模拟支付"));
            }
            System.out.printf("MySQL pay/cancel concurrency: winner=%s, waiters=%s, TRX_SCHEDULE_WEIGHT=%s, pay=%d, cancel=%d, finalStatus=%s, stocks=%s.%n",
                    paymentQueuesFirst ? "PAYMENT" : "CANCELLATION", bothWaiters, weights,
                    payResponse.statusCode(), cancelResponse.statusCode(), orderAfter.get("status"),
                    database.queryForList("SELECT CONCAT(stock, ':', version) FROM product WHERE id IN (?, ?) ORDER BY id",
                            String.class, fixture.productA(), fixture.productB()));
        }
    }

    @Test
    void concurrentDuplicatePaymentSuccessWritesFirstReceiptOnceAndPreservesStock() throws Exception {
        var fixture = createCheckoutCart();
        try (var first = newClient(); var second = newClient();
             var coordinator = dataSource.getConnection(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(first, fixture.user());
            signInViaCheckout(second, fixture.user());
            long id = placeOrder(first);
            var pageA = get(first, orderPaymentPath(id));
            var pageB = get(second, orderPaymentPath(id));
            var orderBefore = orderRow(id, reader);
            var firstTime = createdAt(orderBefore).plusSeconds(2);
            String firstReceipt = "MOCK-" + fixture.key() + "000000000000000000000001";
            String secondReceipt = "MOCK-" + fixture.key() + "000000000000000000000002";
            fixtureClock.tickSecondsFrom(firstTime);
            fixturePaymentNumbers.useSequence(firstReceipt, secondReceipt);
            writeFault.resetCounts();

            long owner = lockRow(coordinator, "SELECT CONNECTION_ID() FROM sales_order WHERE id = ? FOR UPDATE", id);
            var before = snapshot(fixture.category(), reader);
            var reqA = first.sendAsync(formRequest("/orders/payment", paymentForm(pageA, id, "SUCCESS")),
                    HttpResponse.BodyHandlers.ofString());
            var reqB = second.sendAsync(formRequest("/orders/payment", paymentForm(pageB, id, "SUCCESS")),
                    HttpResponse.BodyHandlers.ofString());
            var waiters = awaitOrderRowWaiters(id, owner, 2);
            assertFalse(reqA.isDone());
            assertFalse(reqB.isDone());
            assertEquals(before, snapshot(fixture.category(), reader));
            coordinator.commit();

            String locationA = assertPaymentRedirect(reqA.get(8, TimeUnit.SECONDS), id);
            String locationB = assertPaymentRedirect(reqB.get(8, TimeUnit.SECONDS), id);
            assertFalse(locationA.equals(locationB));

            var detailA = get(first, locationA);
            var detailB = get(second, locationB);
            assertEquals(200, detailA.statusCode());
            assertEquals(200, detailB.statusCode());
            String formattedFirstTime = firstTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            for (var detail : List.of(detailA, detailB)) {
                includes(detail, firstReceipt);
                includes(detail, formattedFirstTime);
                assertFalse(detail.body().contains(secondReceipt));
                assertFalse(detail.body().contains("/orders/payment") || detail.body().contains("action=\"/orders/cancel\""));
            }
            boolean aFirst = detailA.body().contains("模拟支付成功，订单已转为待发货。");
            boolean bFirst = detailB.body().contains("模拟支付成功，订单已转为待发货。");
            boolean aRepeat = detailA.body().contains("支付已处理，已保留首次支付凭证与时间。");
            boolean bRepeat = detailB.body().contains("支付已处理，已保留首次支付凭证与时间。");
            assertTrue((aFirst && bRepeat && !bFirst && !aRepeat) || (bFirst && aRepeat && !aFirst && !bRepeat),
                    "Exactly one concurrent session must see first-paid notice and the other already-paid notice");

            var orderAfter = orderRow(id, reader);
            assertPaidRow(orderBefore, firstReceipt, firstTime, orderAfter);
            assertEquals(1, fixturePaymentNumbers.callCount());
            assertEquals(1, writeFault.count(OrderMapper.class, "markPendingOrderPaid"));
            assertStock(fixture, "10:8", "7:4");
            var after = snapshot(fixture.category(), reader);
            assertEquals(before.products(), after.products());
            assertEquals(before.orderItems(), after.orderItems());
            assertEquals(before.cartItems(), after.cartItems());
            System.out.printf("MySQL duplicate payment concurrency: waiters=%s, 303/303 (1 first-paid, 1 already-paid), generatorCalls=1, updateCalls=1, receipt=%s, paid_at=%s, stocks=10:8 and 7:4.%n",
                    waiters, firstReceipt, formattedFirstTime);
        }
    }

    @Test
    void otherBuyersDisabledAccountsInvalidRequestsAndDisallowedStatesCannotPayOrder() throws Exception {
        var fixture = createCheckoutCart();
        Account stranger = createAccount("pay-other-" + fixture.key(), "越权支付客户乙");
        try (var ownerA = newClient(); var ownerB = newClient(); var other = newClient();
             var guest = newClient(); var observer = dataSource.getConnection()) {
            observer.setAutoCommit(true);
            var reader = new JdbcTemplate(new SingleConnectionDataSource(observer, true));
            signInViaCheckout(ownerA, fixture.user());
            signInViaCheckout(ownerB, fixture.user());
            signInViaCheckout(other, stranger);
            long pendingId = placeOrder(ownerA);
            var pendingRow = orderRow(pendingId, reader);
            String pendingNo = (String) pendingRow.get("order_no");
            var before = snapshot(fixture.category(), reader);

            // 1. 乙持有效会话与 CSRF 越权请求甲的支付页与支付 POST（成功/失败 + 篡改字段），均返回与未知 ID 一致的 403 且不泄露甲资料
            var otherOrders = get(other, "/orders");
            var otherGet = get(other, orderPaymentPath(pendingId));
            var unknownGet = get(other, orderPaymentPath(Long.MAX_VALUE));
            assertEquals(403, otherGet.statusCode());
            assertEquals(403, unknownGet.statusCode());
            assertEquals(unknownGet.body(), otherGet.body());
            assertFalse(otherGet.body().contains(pendingNo) || otherGet.body().contains("83.00"));

            for (String outcome : List.of("SUCCESS", "FAILURE")) {
                var otherPost = post(other, "/orders/payment",
                        paymentForm(otherOrders, pendingId, outcome)
                                + "&userId=" + fixture.user().id() + "&role=ADMIN&totalAmount=0.01");
                var unknownPost = post(other, "/orders/payment", paymentForm(otherOrders, Long.MAX_VALUE, outcome));
                assertEquals(403, otherPost.statusCode());
                assertEquals(403, unknownPost.statusCode());
                assertEquals(unknownPost.body(), otherPost.body());
                assertFalse(otherPost.body().contains(pendingNo) || otherPost.body().contains("83.00"));
            }

            // 2. 未登录（规范路径 GET 302、无 CSRF POST 403、带有效 CSRF POST 302 且清旧目标不重放）、缺/错 CSRF、非法动作与非法订单 ID 均不能写库
            var guestGet = get(guest, orderPaymentPath(pendingId));
            assertEquals(302, guestGet.statusCode());
            assertEquals("/login", guestGet.headers().firstValue("Location").orElseThrow());
            assertEquals(403, post(guest, "/orders/payment", "orderId=" + pendingId + "&outcome=SUCCESS").statusCode());
            var guestLoginPage = get(guest, "/login");
            String guestCsrf = field(guestLoginPage, CSRF);
            var guestPostWithCsrf = post(guest, "/orders/payment",
                    "_csrf=" + encode(guestCsrf) + "&orderId=" + pendingId + "&outcome=SUCCESS");
            assertEquals(302, guestPostWithCsrf.statusCode());
            assertEquals("/login", guestPostWithCsrf.headers().firstValue("Location").orElseThrow());
            var guestLoginPage2 = get(guest, "/login");
            var guestSignedIn = post(guest, "/login", "username=" + encode(fixture.user().username())
                    + "&password=" + encode(fixture.user().password()) + "&_csrf=" + encode(field(guestLoginPage2, CSRF)));
            assertEquals(302, guestSignedIn.statusCode());
            assertEquals("/main", guestSignedIn.headers().firstValue("Location").orElseThrow());
            var ownerPage = get(ownerA, orderPaymentPath(pendingId));
            String validCsrf = encode(field(ownerPage, CSRF));
            assertEquals(403, post(ownerA, "/orders/payment", "orderId=" + pendingId + "&outcome=SUCCESS").statusCode());
            assertEquals(403, post(ownerA, "/orders/payment", "_csrf=wrong&orderId=" + pendingId + "&outcome=SUCCESS").statusCode());
            assertEquals(400, post(ownerA, "/orders/payment", "_csrf=" + validCsrf + "&orderId=" + pendingId + "&outcome=INVALID").statusCode());
            assertEquals(400, post(ownerA, "/orders/payment", "_csrf=" + validCsrf + "&orderId=" + pendingId + "&outcome=success").statusCode());
            assertEquals(400, post(ownerA, "/orders/payment", "_csrf=" + validCsrf + "&orderId=0&outcome=SUCCESS").statusCode());
            assertEquals(before, snapshot(fixture.category(), reader));
            assertEquals(pendingRow, orderRow(pendingId, reader));

            // 3. 历史非待支付订单（CANCELLED/SHIPPED/COMPLETED 任意动作，PAID 提交 FAILURE）均返回 409 且四表不变
            for (OrderStatus state : List.of(OrderStatus.PAID, OrderStatus.CANCELLED, OrderStatus.SHIPPED, OrderStatus.COMPLETED)) {
                long histId = historyOrder(fixture.user(), fixture.productA(), "PAY-STATE-" + fixture.key() + "-" + state,
                        state, LocalDateTime.of(2026, 10, 1, 9, 0));
                var stateBefore = snapshot(fixture.category(), reader);
                var histRowBefore = orderRow(histId, reader);
                var getConflict = get(ownerA, orderPaymentPath(histId));
                assertEquals(409, getConflict.statusCode());
                assertFalse(getConflict.body().contains("<form"));
                List<String> disallowedOutcomes = state == OrderStatus.PAID ? List.of("FAILURE") : List.of("SUCCESS", "FAILURE");
                for (String outcome : disallowedOutcomes) {
                    var postConflict = post(ownerA, "/orders/payment",
                            "_csrf=" + validCsrf + "&orderId=" + histId + "&outcome=" + outcome + "&status=PENDING_PAYMENT");
                    assertEquals(409, postConflict.statusCode());
                    includes(postConflict, "当前状态无法模拟支付");
                }
                assertEquals(stateBefore, snapshot(fixture.category(), reader));
                assertEquals(histRowBefore, orderRow(histId, reader));
            }

            // 4. 账号被禁用后，已登录会话请求支付页和提交支付均被拒绝重定向登录，数据不变
            var pageForDisabledPost = get(ownerB, orderPaymentPath(pendingId));
            var beforeDisable = snapshot(fixture.category(), reader);
            assertEquals(1, database.update("UPDATE store_user SET status = 'DISABLED' WHERE id = ?", fixture.user().id()));
            var disabledGet = get(ownerA, orderPaymentPath(pendingId));
            assertEquals(302, disabledGet.statusCode());
            assertEquals("/login", disabledGet.headers().firstValue("Location").orElseThrow());
            var disabledPost = post(ownerB, "/orders/payment", paymentForm(pageForDisabledPost, pendingId, "SUCCESS"));
            assertEquals(302, disabledPost.statusCode());
            assertEquals("/login", disabledPost.headers().firstValue("Location").orElseThrow());
            assertEquals(beforeDisable, snapshot(fixture.category(), reader));
            assertEquals(pendingRow, orderRow(pendingId, reader));
            System.out.println("MySQL payment authorization & request protection: stranger 403 identical to absent, guest/disabled 302 /login, invalid CSRF 403, invalid outcome 400, disallowed states 409, all rows intact.");
        }
    }

    private long placeOrder(HttpClient client) throws Exception {
        String path = createdLocation(post(client, "/orders/create", orderForm(get(client, "/checkout"))));
        return Long.parseLong(path.substring("/orders/detail?id=".length()));
    }

    private Map<String, Object> orderRow(long id) {
        return orderRow(id, database);
    }

    private static Map<String, Object> orderRow(long id, JdbcTemplate jdbc) {
        return jdbc.queryForMap("SELECT * FROM sales_order WHERE id = ?", id);
    }

    private static LocalDateTime createdAt(Map<String, Object> order) {
        return assertInstanceOf(LocalDateTime.class, order.get("created_at"));
    }

    private static void assertCancelledRow(Map<String, Object> before, LocalDateTime cancelledAt, Map<String, Object> actual) {
        var expected = new LinkedHashMap<>(before);
        expected.put("status", "CANCELLED");
        expected.put("cancelled_at", cancelledAt);
        expected.put("updated_at", cancelledAt);
        assertEquals(expected, actual);
    }

    private static void assertPaidRow(Map<String, Object> before, String paymentNo, LocalDateTime paidAt, Map<String, Object> actual) {
        var expected = new LinkedHashMap<>(before);
        expected.put("status", "PAID");
        expected.put("payment_method", "MOCK");
        expected.put("payment_no", paymentNo);
        expected.put("paid_at", paidAt);
        expected.put("updated_at", paidAt);
        assertEquals(expected, actual);
    }

    private static String orderDetailPath(long id) {
        return "/orders/detail?id=" + id;
    }

    private static String orderPaymentPath(long id) {
        return "/orders/payment?id=" + id;
    }

    private static String cancelForm(HttpResponse<String> page, long id) {
        assertEquals(200, page.statusCode());
        return "_csrf=" + encode(field(page, CSRF)) + "&orderId=" + id;
    }

    private static String paymentForm(HttpResponse<String> page, long id, String outcome) {
        assertEquals(200, page.statusCode());
        return "_csrf=" + encode(field(page, CSRF)) + "&orderId=" + id + "&outcome=" + encode(outcome);
    }

    private static void assertCancelRedirect(HttpResponse<String> response, long id) {
        assertEquals(303, response.statusCode());
        assertEquals(orderDetailPath(id), response.headers().firstValue("Location").orElseThrow());
    }

    private static String assertPaymentRedirect(HttpResponse<String> response, long id) {
        assertEquals(303, response.statusCode());
        String location = response.headers().firstValue("Location").orElseThrow();
        assertTrue(location.matches("/orders/detail\\?id=" + id + "&notice=[0-9a-f]{32}"),
                () -> "Unexpected payment redirect location: " + location);
        return location;
    }

    private CartFixture createCheckoutCart() {
        String key = fixtureKey();
        Account user = createAccount("create-order-" + key, "下单验收客户");
        long category = createCategory(key);
        long productA = createProduct(category, "ORDER-A-" + key, "示例用品 <甲>", "32.50", 12, "ON_SALE");
        long productB = createProduct(category, "ORDER-B-" + key, "示例用品乙", "18.00", 8, "ON_SALE");
        assertEquals(1, database.update("UPDATE product SET cover_image = ? WHERE id = ?", SNAPSHOT_COVER, productA));
        assertEquals(1, database.update("UPDATE product SET version = 3 WHERE id = ?", productB));
        addFixtureLine(user, productA, 2, 0);
        addFixtureLine(user, productB, 1, 0);
        return new CartFixture(key, user, category, productA, productB);
    }

    private long historyOrder(Account user, long productId, String number, OrderStatus state, LocalDateTime createdAt) {
        boolean shipped = state == OrderStatus.SHIPPED || state == OrderStatus.COMPLETED;
        boolean paid = state == OrderStatus.PAID || shipped;
        long orderId = insert("""
                INSERT INTO sales_order (user_id, order_no, status, total_amount, receiver_name, receiver_phone,
                    receiver_address, created_at, updated_at, payment_method, payment_no, paid_at, cancelled_at, shipped_at, completed_at)
                VALUES (?, ?, ?, 10.00, '历史验收', '010-1234', '测试地址', ?, ?, ?, ?, ?, ?, ?, ?)
                """, user.id(), number, state.name(), createdAt, createdAt, paid ? "MOCK" : null,
                paid ? "MOCK-" + number : null, paid ? createdAt.plusMinutes(1) : null,
                state == OrderStatus.CANCELLED ? createdAt.plusMinutes(1) : null,
                shipped ? createdAt.plusMinutes(2) : null, state == OrderStatus.COMPLETED ? createdAt.plusMinutes(3) : null);
        assertEquals(1, database.update("""
                INSERT INTO sales_order_item (order_id, product_id, sku_snapshot, product_name_snapshot,
                    cover_image_snapshot, quantity, unit_price, line_amount)
                VALUES (?, ?, 'HISTORY-SKU', '历史商品快照', 'images/logo.png', 1, 10.00, 10.00)
                """, orderId, productId));
        return orderId;
    }

    private static long lockUserRow(Connection connection, long userId) throws Exception {
        return lockRow(connection, "SELECT CONNECTION_ID() FROM store_user WHERE id = ? FOR UPDATE", userId);
    }

    private static long lockRow(Connection connection, String query, long id) throws Exception {
        connection.setAutoCommit(false);
        try (var lock = connection.prepareStatement(query)) {
            lock.setLong(1, id);
            try (var result = lock.executeQuery()) {
                assertTrue(result.next());
                return result.getLong(1);
            }
        }
    }

    private void awaitRowWait(String table, long id, long connectionId, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var waiting = database.queryForObject("""
                    SELECT COUNT(DISTINCT w.REQUESTING_ENGINE_TRANSACTION_ID), COUNT(DISTINCT w.REQUESTING_THREAD_ID)
                    FROM performance_schema.data_lock_waits w
                    JOIN performance_schema.data_locks requested
                      ON requested.ENGINE = w.ENGINE AND requested.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID
                    JOIN performance_schema.data_locks held
                      ON held.ENGINE = w.ENGINE AND held.ENGINE_LOCK_ID = w.BLOCKING_ENGINE_LOCK_ID
                    JOIN performance_schema.threads blocker ON blocker.THREAD_ID = w.BLOCKING_THREAD_ID
                    WHERE requested.OBJECT_SCHEMA = DATABASE()
                      AND requested.OBJECT_NAME = ? AND requested.INDEX_NAME = 'PRIMARY'
                      AND requested.LOCK_TYPE = 'RECORD' AND requested.LOCK_STATUS = 'WAITING'
                      AND requested.LOCK_MODE = 'X,REC_NOT_GAP' AND requested.LOCK_DATA = ?
                      AND held.OBJECT_SCHEMA = requested.OBJECT_SCHEMA AND held.OBJECT_NAME = requested.OBJECT_NAME
                      AND held.INDEX_NAME = requested.INDEX_NAME AND held.LOCK_DATA = requested.LOCK_DATA
                      AND held.LOCK_TYPE = 'RECORD' AND held.LOCK_STATUS = 'GRANTED' AND held.LOCK_MODE = 'X,REC_NOT_GAP'
                      AND w.REQUESTING_ENGINE_TRANSACTION_ID <> w.BLOCKING_ENGINE_TRANSACTION_ID
                      AND w.REQUESTING_THREAD_ID <> w.BLOCKING_THREAD_ID
                      AND blocker.PROCESSLIST_ID = ?
                    """, (row, number) -> List.of(row.getInt(1), row.getInt(2)), table, Long.toString(id), connectionId);
            if (List.of(expected, expected).equals(waiting)) {
                return;
            }
            Thread.sleep(35);
        }
        throw new AssertionError("Did not observe " + expected + " distinct transactions and threads waiting on the same " + table + " PK.");
    }

    private List<RowWaiter> awaitOrderRowWaiters(long orderId, long connectionId, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var waiters = database.query("""
                    SELECT DISTINCT CAST(w.REQUESTING_ENGINE_TRANSACTION_ID AS CHAR) AS tx_id,
                                    w.REQUESTING_THREAD_ID AS thread_id
                    FROM performance_schema.data_lock_waits w
                    JOIN performance_schema.data_locks requested
                      ON requested.ENGINE = w.ENGINE AND requested.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID
                    JOIN performance_schema.data_locks held
                      ON held.ENGINE = w.ENGINE AND held.ENGINE_LOCK_ID = w.BLOCKING_ENGINE_LOCK_ID
                    JOIN performance_schema.threads blocker ON blocker.THREAD_ID = w.BLOCKING_THREAD_ID
                    WHERE requested.OBJECT_SCHEMA = DATABASE()
                      AND requested.OBJECT_NAME = 'sales_order' AND requested.INDEX_NAME = 'PRIMARY'
                      AND requested.LOCK_TYPE = 'RECORD' AND requested.LOCK_STATUS = 'WAITING'
                      AND requested.LOCK_MODE = 'X,REC_NOT_GAP' AND requested.LOCK_DATA = ?
                      AND held.OBJECT_SCHEMA = requested.OBJECT_SCHEMA AND held.OBJECT_NAME = requested.OBJECT_NAME
                      AND held.INDEX_NAME = requested.INDEX_NAME AND held.LOCK_DATA = requested.LOCK_DATA
                      AND held.LOCK_TYPE = 'RECORD' AND held.LOCK_STATUS = 'GRANTED' AND held.LOCK_MODE = 'X,REC_NOT_GAP'
                      AND w.REQUESTING_ENGINE_TRANSACTION_ID <> w.BLOCKING_ENGINE_TRANSACTION_ID
                      AND w.REQUESTING_THREAD_ID <> w.BLOCKING_THREAD_ID
                      AND blocker.PROCESSLIST_ID = ?
                    ORDER BY tx_id
                    """, (row, number) -> new RowWaiter(row.getString("tx_id"), row.getLong("thread_id")),
                    Long.toString(orderId), connectionId);
            long distinctTx = waiters.stream().map(RowWaiter::txId).distinct().count();
            long distinctThreads = waiters.stream().map(RowWaiter::threadId).distinct().count();
            if (waiters.size() == expected && distinctTx == expected && distinctThreads == expected) {
                return waiters;
            }
            Thread.sleep(35);
        }
        throw new AssertionError("Did not observe " + expected + " distinct transactions and threads waiting on sales_order PK " + orderId);
    }

    private Map<String, Long> awaitEqualScheduleWeights(List<String> txIds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        Map<String, Long> lastObserved = Map.of();
        while (System.nanoTime() < deadline) {
            var weights = queryScheduleWeights(txIds);
            lastObserved = weights;
            Long weightA = weights.get(txIds.getFirst());
            Long weightB = weights.get(txIds.getLast());
            if (weights.size() == 2 && weightA != null && weightA.equals(weightB)) {
                return weights;
            }
            // MySQL 8.4.10 trx0i_s.cc 在 100ms 内会复用旧快照，等待超过缓存窗口后重新采样
            Thread.sleep(120);
        }
        throw new AssertionError("Did not observe both waiting transactions with equal CATS TRX_SCHEDULE_WEIGHT in INFORMATION_SCHEMA.INNODB_TRX; last observed="
                + lastObserved + ", expected txIds=" + txIds);
    }

    private Map<String, Long> queryScheduleWeights(List<String> txIds) {
        var weights = new LinkedHashMap<String, Long>();
        database.query("""
                SELECT trx_id, trx_schedule_weight
                FROM information_schema.innodb_trx
                WHERE trx_id IN (?, ?)
                ORDER BY trx_id
                """, row -> {
            Number weight = (Number) row.getObject("trx_schedule_weight");
            weights.put(row.getString("trx_id"), weight == null ? null : weight.longValue());
        }, txIds.getFirst(), txIds.getLast());
        return weights;
    }

    private record RowWaiter(String txId, long threadId) {
    }

    private long countCart(Account user) {
        return database.queryForObject("SELECT COUNT(*) FROM cart_item WHERE user_id = ?", Long.class, user.id());
    }

    private void assertStock(CartFixture fixture, String expectedA, String expectedB) {
        assertEquals(List.of(expectedA, expectedB), database.queryForList("""
                SELECT CONCAT(stock, ':', version) FROM product WHERE id IN (?, ?) ORDER BY id
                """, String.class, fixture.productA(), fixture.productB()));
    }

    private void changePrice(long id, String price) {
        assertEquals(1, database.update("UPDATE product SET price = ?, version = version + 1 WHERE id = ?",
                new BigDecimal(price), id));
    }

    private static String fixtureKey() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private long createCategory(String key) {
        long parent = insert("INSERT INTO category (code, name) VALUES (?, ?)", "CHECKOUT_" + key, "结算验收 " + key);
        return insert("INSERT INTO category (code, name, parent_id) VALUES (?, ?, ?)", "CHECKOUT_" + key + "_ITEMS", "用品", parent);
    }

    private Account createAccount(String username, String displayName) {
        String password = UUID.randomUUID().toString();
        long id = insert("""
                INSERT INTO store_user (username, password_hash, display_name, role, status)
                VALUES (?, ?, ?, 'CUSTOMER', 'ENABLED')
                """, username, passwords.encode(password), displayName);
        return new Account(id, username, password);
    }

    private long createProduct(long category, String sku, String name, String price, int stock, String status) {
        return insert("""
                INSERT INTO product (category_id, sku, name, price, stock, status, version)
                VALUES (?, ?, ?, ?, ?, ?, 7)
                """, category, sku, name, new BigDecimal(price), stock, status);
    }

    private void addFixtureLine(Account user, long product, int quantity, long version) {
        assertEquals(1, database.update("INSERT INTO cart_item (user_id, product_id, quantity, version) VALUES (?, ?, ?, ?)",
                user.id(), product, quantity, version));
    }

    private long insert(String sql, Object... values) {
        var keys = new GeneratedKeyHolder();
        assertEquals(1, database.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement;
        }, keys));
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    private BusinessSnapshot snapshot(long category) {
        return snapshot(category, database);
    }

    private static BusinessSnapshot snapshot(long category, JdbcTemplate database) {
        return new BusinessSnapshot(
                database.queryForList("""
                        SELECT c.* FROM cart_item c JOIN product p ON p.id = c.product_id
                        WHERE p.category_id = ? ORDER BY c.id
                        """, category),
                database.queryForList("SELECT * FROM product WHERE category_id = ? ORDER BY id", category),
                database.queryForList("SELECT * FROM sales_order ORDER BY id"),
                database.queryForList("SELECT * FROM sales_order_item ORDER BY id"));
    }

    private static HttpClient newClient() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).connectTimeout(Duration.ofSeconds(5)).build();
    }

    private void signInViaCheckout(HttpClient client, Account user) throws Exception {
        var guest = get(client, "/checkout");
        assertEquals(302, guest.statusCode());
        assertEquals("/login", guest.headers().firstValue("Location").orElseThrow());
        var form = get(client, "/login");
        assertEquals(200, form.statusCode());
        String body = "username=" + encode(user.username()) + "&password=" + encode(user.password())
                + "&_csrf=" + encode(field(form, CSRF));
        var result = post(client, "/login", body);
        assertEquals(302, result.statusCode());
        assertEquals("/checkout", result.headers().firstValue("Location").orElseThrow());
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient client, String path, String form) throws Exception {
        return client.send(formRequest(path, form), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest formRequest(String path, String form) {
        return request(path).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + appPort + path)).timeout(Duration.ofSeconds(8));
    }

    private static String field(HttpResponse<String> response, Pattern pattern) {
        var match = pattern.matcher(response.body());
        assertTrue(match.find(), "The expected hidden field must be rendered");
        return match.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String orderForm(HttpResponse<String> page) {
        return orderForm(page, " 验收<收货人> ", " 010-1234 ", " 验收地址 ");
    }

    private static String orderForm(HttpResponse<String> page, String name, String phone, String address) {
        return "_csrf=" + encode(field(page, CSRF)) + "&confirmationId=" + encode(field(page, CONFIRMATION))
                + "&receiverName=" + encode(name) + "&receiverPhone=" + encode(phone) + "&receiverAddress=" + encode(address);
    }

    private static String addForm(String csrf, long productId, int quantity) {
        return "_csrf=" + csrf + "&productId=" + productId + "&quantity=" + quantity;
    }

    private static String createdLocation(HttpResponse<String> response) {
        assertEquals(303, response.statusCode());
        String location = response.headers().firstValue("Location").orElseThrow();
        assertTrue(location.matches("/orders/detail\\?id=[1-9][0-9]*"));
        return location;
    }

    private static List<Long> listedIds(HttpResponse<String> list) {
        assertEquals(200, list.statusCode());
        return LIST_ROW.matcher(list.body()).results().map(match -> Long.parseLong(match.group(1))).toList();
    }

    private static void assertRefreshedConfirmation(HttpResponse<String> stale, HttpResponse<String> refreshed) {
        assertEquals(409, refreshed.statusCode());
        assertFalse(field(stale, CONFIRMATION).equals(field(refreshed, CONFIRMATION)));
        includes(refreshed, "重新确认");
        includes(refreshed, "验收&lt;收货人&gt;");
    }

    private static void assertCheckout(HttpResponse<String> response, int status, int quantity, String total) {
        assertEquals(status, response.statusCode());
        includes(response, "data-cart-count=\"true\">" + quantity + "</b>");
        includes(response, "data-checkout-total=\"true\">¥" + total + "</dd>");
        assertEquals(status == 200, CONFIRMATION.matcher(response.body()).find());
    }

    private static void includes(HttpResponse<String> response, String text) {
        assertTrue(response.body().contains(text), () -> "Expected to see " + text);
    }

    private record Account(long id, String username, String password) {
    }

    private record CartFixture(String key, Account user, long category, long productA, long productB) {
    }

    private record BusinessSnapshot(List<Map<String, Object>> cartItems, List<Map<String, Object>> products,
                                    List<Map<String, Object>> orders, List<Map<String, Object>> orderItems) {
    }

    private enum WritePoint {
        ORDER_INSERT(OrderMapper.class, "insertPending", 1),
        FIRST_STOCK_DEDUCTION(OrderProductMapper.class, "deductStock", 1),
        LAST_CART_DELETE(CartMapper.class, "deleteItem", 2);

        private final Class<?> mapper;
        private final String method;
        private final int occurrence;

        WritePoint(Class<?> mapper, String method, int occurrence) {
            this.mapper = mapper;
            this.method = method;
            this.occurrence = occurrence;
        }
    }
}
