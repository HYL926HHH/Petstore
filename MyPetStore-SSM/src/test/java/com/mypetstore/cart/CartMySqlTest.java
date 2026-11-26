package com.mypetstore.cart;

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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
@EnabledIfEnvironmentVariable(named = "PETSTORE_CART_REAL_DB", matches = "true")
class CartMySqlTest {
    private static final Pattern CSRF_FIELD = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @Autowired
    private JdbcTemplate database;

    @Autowired
    private PasswordEncoder passwords;

    @Value("${local.server.port}")
    private int appPort;

    @BeforeEach
    void requireIsolatedInstance() throws Exception {
        int expectedPort = Integer.parseInt(Objects.requireNonNull(System.getenv("PETSTORE_CART_TEST_PORT"),
                "Set the port of the disposable MySQL instance"));
        assertTrue(expectedPort > 0 && expectedPort != 3306, "Use a dedicated non-3306 MySQL port");
        Path expectedDirectory = Path.of(Objects.requireNonNull(System.getenv("PETSTORE_CART_TEST_DATADIR"),
                "Set the data directory of the disposable MySQL instance")).toRealPath();

        assertEquals("mypetstore", database.queryForObject("SELECT LOWER(DATABASE())", String.class));
        assertEquals(expectedPort, database.queryForObject("SELECT @@port", Integer.class));
        String actualDirectory = database.queryForObject("SELECT @@datadir", String.class);
        assertEquals(expectedDirectory, Path.of(Objects.requireNonNull(actualDirectory)).toRealPath());
    }

    @Test
    void realSessionsSeeTheirOwnRowsAndCurrentProductPricesWithoutWritingCartOrStock() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account first = createAccount("cart-a-" + key, "客户甲");
        Account second = createAccount("cart-b-" + key, "客户乙");
        long root = insert("INSERT INTO category (code, name) VALUES (?, ?)", "CART_" + key, "验收分类 " + key);
        long category = insert("INSERT INTO category (code, name, parent_id) VALUES (?, ?, ?)",
                "CART_" + key + "_SUPPLIES", "用品", root);
        long available = createProduct(category, "A-" + key, "甲的用品", "10.75", 8, "ON_SALE");
        long offShelf = createProduct(category, "B-" + key, "甲的下架商品", "99.00", 0, "DRAFT");
        long soldOut = createProduct(category, "C-" + key, "甲的售罄商品", "25.00", 0, "ON_SALE");
        long shortStock = createProduct(category, "D-" + key, "甲的库存不足商品", "4.24", 2, "ON_SALE");
        long other = createProduct(category, "E-" + key, "乙的用品", "11.26", 4, "ON_SALE");
        addFixtureItem(first.id(), available, 2);
        addFixtureItem(first.id(), offShelf, 3);
        addFixtureItem(first.id(), soldOut, 1);
        addFixtureItem(first.id(), shortStock, 5);

        try (HttpClient clientA = newClient(); HttpClient clientB = newClient()) {
            signInViaCart(clientA, first);
            signInViaCart(clientB, second);
            var empty = get(clientB, "/cart");
            assertCart(empty, 0, "0.00");
            includes(empty, "购物车还是空的");
            includes(empty, ">去选购</a>");
            addFixtureItem(second.id(), other, 4);

            var before = snapshot(first, second, category);
            var firstCart = get(clientA, "/cart?userId=" + second.id() + "&role=ADMIN");
            assertCart(firstCart, 11, "21.50");
            includes(firstCart, "甲的用品");
            includes(firstCart, "已下架");
            includes(firstCart, ">售罄</p>");
            includes(firstCart, ">库存不足</p>");
            includes(firstCart, "金额仅含有效商品");
            includes(firstCart, "结算尚未开放");
            assertFalse(firstCart.body().contains("乙的用品"));

            var secondCart = get(clientB, "/cart?userId=" + first.id());
            assertCart(secondCart, 4, "45.04");
            includes(secondCart, "乙的用品");
            assertFalse(secondCart.body().contains("甲的"));
            for (String path : List.of("/main", "/category", "/product?id=" + available)) {
                var page = get(clientA, path);
                assertEquals(200, page.statusCode());
                includes(page, "data-cart-count=\"true\">11</b>");
            }
            assertEquals(before, snapshot(first, second, category));

            assertEquals(1, database.update("UPDATE product SET price = ?, version = version + 1 WHERE id = ?",
                    new BigDecimal("12.35"), available));
            var afterPriceChange = snapshot(first, second, category);
            assertCart(get(clientA, "/cart"), 11, "24.70");
            assertCart(get(clientB, "/cart"), 4, "45.04");
            assertEquals(afterPriceChange, snapshot(first, second, category));
        }
    }

    private Account createAccount(String username, String displayName) {
        String password = UUID.randomUUID().toString();
        long id = insert("""
                INSERT INTO store_user (username, password_hash, display_name, role, status)
                VALUES (?, ?, ?, 'CUSTOMER', 'ENABLED')
                """, username, passwords.encode(password), displayName);
        return new Account(id, username, password);
    }

    private long createProduct(long categoryId, String sku, String name, String price, int stock, String status) {
        return insert("INSERT INTO product (category_id, sku, name, price, stock, status) VALUES (?, ?, ?, ?, ?, ?)",
                categoryId, sku, name, new BigDecimal(price), stock, status);
    }

    private void addFixtureItem(long userId, long productId, int quantity) {
        assertEquals(1, database.update("INSERT INTO cart_item (user_id, product_id, quantity) VALUES (?, ?, ?)",
                userId, productId, quantity));
    }

    private long insert(String query, Object... parameters) {
        var keys = new GeneratedKeyHolder();
        assertEquals(1, database.update(connection -> {
            var statement = connection.prepareStatement(query, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            return statement;
        }, keys));
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    private Snapshot snapshot(Account first, Account second, long category) {
        return new Snapshot(
                database.queryForList("SELECT * FROM cart_item WHERE user_id IN (?, ?) ORDER BY id", first.id(), second.id()),
                database.queryForList("SELECT * FROM product WHERE category_id = ? ORDER BY id", category));
    }

    private static HttpClient newClient() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofSeconds(5)).build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + appPort + path)).timeout(Duration.ofSeconds(10));
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private void signInViaCart(HttpClient client, Account account) throws Exception {
        var anonymous = get(client, "/cart");
        assertEquals(302, anonymous.statusCode());
        assertEquals("/login", anonymous.headers().firstValue("Location").orElseThrow());
        var form = get(client, "/login");
        assertEquals(200, form.statusCode());
        var csrf = CSRF_FIELD.matcher(form.body());
        assertTrue(csrf.find(), "Login form must provide a CSRF field");
        String body = "username=" + encode(account.username()) + "&password=" + encode(account.password())
                + "&_csrf=" + encode(csrf.group(1));
        var signedIn = client.send(request("/login").header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(302, signedIn.statusCode());
        assertEquals("/cart", signedIn.headers().firstValue("Location").orElseThrow());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void assertCart(HttpResponse<String> page, int quantity, String total) {
        assertEquals(200, page.statusCode());
        includes(page, "data-cart-count=\"true\">" + quantity + "</b>");
        includes(page, "data-cart-valid-total=\"true\">¥" + total + "</dd>");
        includes(page, "data-cart-payable=\"true\">¥" + total + "</dd>");
    }

    private static void includes(HttpResponse<String> page, String text) {
        assertTrue(page.body().contains(text), () -> "Expected to see " + text);
    }

    private record Account(long id, String username, String password) {
    }

    private record Snapshot(List<Map<String, Object>> cartItems, List<Map<String, Object>> products) {
    }
}
