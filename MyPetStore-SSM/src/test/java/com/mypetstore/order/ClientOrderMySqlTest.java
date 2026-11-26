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
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
@EnabledIfEnvironmentVariable(named = "PETSTORE_ORDER_REAL_DB", matches = "true")
class ClientOrderMySqlTest {
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern CONFIRMATION = Pattern.compile("name=\"confirmationId\" value=\"([^\"]+)\"");

    @Autowired
    private JdbcTemplate database;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private DataSource dataSource;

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
            includes(page, "下单尚未开放");
            assertFalse(page.body().contains("乙的垫子"));
            assertFalse(page.body().contains("action=\"/orders/create\""));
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
            assertEquals(403, post(client, "/orders/create", "_csrf=" + encode(field(reopened, CSRF))).statusCode());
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
        var request = request(path).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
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

    private record BusinessSnapshot(List<Map<String, Object>> cartItems, List<Map<String, Object>> products,
                                    List<Map<String, Object>> orders, List<Map<String, Object>> orderItems) {
    }
}
