package com.mypetstore.cart;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.HttpCookie;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
@EnabledIfEnvironmentVariable(named = "PETSTORE_CART_REAL_DB", matches = "true")
class CartMySqlTest {
    private static final Pattern CSRF_FIELD = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern GUEST_ADD_LINK = Pattern.compile("<a\\b[^>]*href=\"([^\"]+)\"[^>]*>\\s*登录后加入购物车\\s*</a>");
    private static final Pattern ADD_FORM = Pattern.compile(
            "(<form\\b[^>]*action=\"/cart/items/add\"[^>]*>)(.*?)</form>", Pattern.DOTALL);

    @Autowired
    private JdbcTemplate database;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private DataSource dataSource;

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
        long category = createCategory(key);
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

    @Test
    void addingTheSameProductTwiceMergesOneRowAndIncrementsItsVersion() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-add-" + key, "加购客户");
        long category = createCategory(key);
        long product = createProduct(category, "ADD-" + key, "加购用品", "3.20", 115, "ON_SALE");
        var productsBefore = productRows(category);

        Account other = createAccount("cart-other-" + key, "另一个客户");
        try (HttpClient client = newClient()) {
            String detailPath = "/product?id=" + product;
            var guestDetail = get(client, detailPath);
            assertEquals(200, guestDetail.statusCode());
            var loginLink = GUEST_ADD_LINK.matcher(guestDetail.body());
            assertTrue(loginLink.find(), "The guest detail page must offer the login-to-add link");
            URI loginPath = URI.create(loginLink.group(1));
            assertEquals("/login", loginPath.getPath());
            assertEquals("returnTo=" + detailPath, loginPath.getQuery());
            signIn(client, customer, loginPath.toString(), detailPath);
            var authenticatedDetail = get(client, detailPath);
            assertEquals(200, authenticatedDetail.statusCode());
            var addForm = ADD_FORM.matcher(authenticatedDetail.body());
            assertTrue(addForm.find(), "The authenticated detail page must render the add form");
            assertTrue(addForm.group(1).contains("method=\"post\""));
            assertTrue(addForm.group(2).contains("value=\"1\" min=\"1\" max=\"99\" step=\"1\""));
            assertTrue(cartRows(customer).isEmpty());
            String csrf = csrfFrom(addForm.group(2));
            String firstAdd = formAdd(product, "2", csrf) + "&userId=" + other.id() + "&role=ADMIN&price=0.01";
            assertAdded(postForm(client, "/cart/items/add", firstAdd), product);
            assertAdded(postAdd(client, product, "3", csrf), product);
            assertEquals(List.of(Map.of("quantity", 5, "version", 1L)),
                    database.queryForList("SELECT quantity, version FROM cart_item WHERE user_id = ? AND product_id = ?",
                            customer.id(), product));
            var cart = get(client, "/cart");
            assertCart(cart, 5, "16.00");
            includes(cart, "id=\"cart-product-" + product + "\"");
            assertTrue(cartRows(other).isEmpty());
        }
        assertEquals(productsBefore, productRows(category));
    }

    @Test
    void addValidatesQuantitiesStockAndTheSkuLimitUsingTheCommittedCart() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-limit-" + key, "边界验收客户");
        long category = createCategory(key);
        long available = createProduct(category, "LIMIT-A-" + key, "库存充足用品", "2.10", 120, "ON_SALE");
        long lowStock = createProduct(category, "LIMIT-B-" + key, "库存紧张用品", "2.10", 6, "ON_SALE");
        long soldOut = createProduct(category, "LIMIT-C-" + key, "售罄用品", "2.10", 0, "ON_SALE");
        long offShelf = createProduct(category, "LIMIT-D-" + key, "下架用品", "2.10", 4, "DRAFT");
        long extra = createProduct(category, "LIMIT-E-" + key, "第 21 种用品", "2.10", 8, "ON_SALE");
        addFixtureItem(customer.id(), available, 5);
        addFixtureItem(customer.id(), lowStock, 2);

        try (HttpClient client = newClient()) {
            signInViaCart(client, customer);
            String csrf = csrfFrom(get(client, "/product?id=" + available));
            var before = cartRows(customer);
            for (String invalid : List.of("0", "-1", "1.5", "100", "9223372036854775808")) {
                assertEquals(400, postAdd(client, available, invalid, csrf).statusCode(), "Rejected quantity " + invalid);
            }
            assertEquals(403, postForm(client, "/cart/items/add", "productId=" + available + "&quantity=1").statusCode());
            assertEquals(403, postAdd(client, available, "1", "invalid-token").statusCode());
            assertBusinessRejection(postAdd(client, available, "95", csrf), "最多 99 件");
            assertBusinessRejection(postAdd(client, lowStock, "5", csrf), "库存不足");
            assertBusinessRejection(postAdd(client, soldOut, "1", csrf), "库存不足");
            assertBusinessRejection(postAdd(client, offShelf, "1", csrf), "不存在或已下架");
            assertBusinessRejection(postAdd(client, Long.MAX_VALUE, "1", csrf), "不存在或已下架");
            assertEquals(before, cartRows(customer));

            addFixtureItem(customer.id(), offShelf, 1);
            for (int i = 0; i < 17; i++) {
                long product = createProduct(category, "LIMIT-F-" + key + "-" + i, "上限验收用品 " + i,
                        "2.10", 3, "ON_SALE");
                addFixtureItem(customer.id(), product, 1);
            }
            var full = cartRows(customer);
            assertEquals(20, full.size());
            var productsBefore = productRows(category);
            assertBusinessRejection(postAdd(client, extra, "1", csrf), "最多 20 种");
            assertEquals(full, cartRows(customer));
            assertAdded(postAdd(client, available, "1", csrf), available);
            assertEquals(20, cartRows(customer).size());
            assertEquals(List.of(Map.of("quantity", 6, "version", 1L)),
                    database.queryForList("SELECT quantity, version FROM cart_item WHERE user_id = ? AND product_id = ?",
                            customer.id(), available));
            assertEquals(productsBefore, productRows(category));
        }
    }

    @Test
    void simultaneousAddsToAnEmptyCartWaitForTheSameUserAndBothIncrementsSurvive() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-parallel-" + key, "并发加购客户");
        long category = createCategory(key);
        long product = createProduct(category, "PARALLEL-" + key, "并发加购用品", "4.00", 8, "ON_SALE");
        var productsBefore = productRows(category);
        try (HttpClient first = newClient(); HttpClient second = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCart(first, customer);
            signInViaCart(second, customer);
            String csrfFirst = csrfFrom(get(first, "/product?id=" + product));
            String csrfSecond = csrfFrom(get(second, "/product?id=" + product));
            assertTrue(cartRows(customer).isEmpty());
            coordinator.setAutoCommit(false);
            long connectionId = connectionId(coordinator);
            try (var statement = coordinator.prepareStatement("SELECT id FROM store_user WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, customer.id());
                try (var result = statement.executeQuery()) {
                    assertTrue(result.next());
                }
            }

            var two = first.sendAsync(formRequest("/cart/items/add", formAdd(product, "2", csrfFirst)),
                    HttpResponse.BodyHandlers.ofString());
            var three = second.sendAsync(formRequest("/cart/items/add", formAdd(product, "3", csrfSecond)),
                    HttpResponse.BodyHandlers.ofString());
            awaitUserRowWait(customer.id(), connectionId, 2);
            assertFalse(two.isDone());
            assertFalse(three.isDone());
            coordinator.commit();
            assertAdded(two.get(8, TimeUnit.SECONDS), product);
            assertAdded(three.get(8, TimeUnit.SECONDS), product);
        }
        assertEquals(List.of(Map.of("quantity", 5, "version", 1L)),
                database.queryForList("SELECT quantity, version FROM cart_item WHERE user_id = ? AND product_id = ?",
                        customer.id(), product));
        assertEquals(productsBefore, productRows(category));
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "role", "deleted"})
    void accountRevokedWhileAddWaitsForTheUserRowLosesItsOldSession(String change) throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-revoke-" + key, "锁内复查客户");
        long category = createCategory(key);
        long product = createProduct(category, "REVOKE-" + key, "锁内复查用品", "4.10", 5, "ON_SALE");
        if (!"deleted".equals(change)) {
            addFixtureItem(customer.id(), product, 2);
        }
        var before = cartRows(customer);
        var productsBefore = productRows(category);
        String changeSql = switch (change) {
            case "disabled" -> "UPDATE store_user SET status = 'DISABLED' WHERE id = ?";
            case "role" -> "UPDATE store_user SET role = 'ADMIN' WHERE id = ?";
            case "deleted" -> "DELETE FROM store_user WHERE id = ?";
            default -> throw new IllegalArgumentException(change);
        };

        try (HttpClient client = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCart(client, customer);
            String csrf = csrfFrom(get(client, "/product?id=" + product));
            var jar = (CookieManager) client.cookieHandler().orElseThrow();
            String oldSession = jar.getCookieStore().getCookies().stream()
                    .filter(cookie -> "PETSTORE_USER_SESSION".equals(cookie.getName()) && !cookie.hasExpired())
                    .findFirst().orElseThrow().getValue();
            coordinator.setAutoCommit(false);
            long connectionId = connectionId(coordinator);
            try (var statement = coordinator.prepareStatement(changeSql)) {
                statement.setLong(1, customer.id());
                assertEquals(1, statement.executeUpdate());
            }
            var pending = client.sendAsync(formRequest("/cart/items/add", formAdd(product, "1", csrf)),
                    HttpResponse.BodyHandlers.ofString());
            awaitUserRowWait(customer.id(), connectionId, 1);
            assertFalse(pending.isDone(), "The real HTTP request must still be waiting for the user row");
            coordinator.commit();

            var response = pending.get(8, TimeUnit.SECONDS);
            assertEquals(302, response.statusCode());
            assertEquals("/login", response.headers().firstValue("Location").orElseThrow());
            var cookies = response.headers().allValues("Set-Cookie").stream()
                    .flatMap(header -> HttpCookie.parse(header).stream())
                    .filter(cookie -> "PETSTORE_USER_SESSION".equals(cookie.getName())).toList();
            assertEquals(1, cookies.size(), "One old session cookie should expire without issuing a new one");
            assertTrue(cookies.getFirst().hasExpired());
            assertEquals(302, get(client, "/cart").statusCode());
            if (!"deleted".equals(change)) {
                assertEquals(1, database.update("UPDATE store_user SET role = 'CUSTOMER', status = 'ENABLED' WHERE id = ?",
                        customer.id()));
                try (HttpClient replay = HttpClient.newHttpClient()) {
                    var oldRequest = request("/cart").header("Cookie", "PETSTORE_USER_SESSION=" + oldSession).GET().build();
                    assertEquals(302, replay.send(oldRequest, HttpResponse.BodyHandlers.ofString()).statusCode());
                }
            }
        }
        assertEquals(before, cartRows(customer));
        assertEquals(productsBefore, productRows(category));
    }

    private static long connectionId(Connection connection) throws Exception {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("SELECT CONNECTION_ID()")) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }

    private void awaitUserRowWait(long userId, long connectionId, long expectedWaiters) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Long waiting = database.queryForObject("""
                    SELECT COUNT(DISTINCT w.REQUESTING_ENGINE_TRANSACTION_ID)
                    FROM performance_schema.data_lock_waits w
                    JOIN performance_schema.data_locks requested
                      ON requested.ENGINE = w.ENGINE AND requested.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID
                    JOIN performance_schema.data_locks held
                      ON held.ENGINE = w.ENGINE AND held.ENGINE_LOCK_ID = w.BLOCKING_ENGINE_LOCK_ID
                    JOIN performance_schema.threads blocker ON blocker.THREAD_ID = w.BLOCKING_THREAD_ID
                    WHERE requested.OBJECT_SCHEMA = DATABASE()
                      AND requested.OBJECT_NAME = 'store_user' AND requested.INDEX_NAME = 'PRIMARY'
                      AND requested.LOCK_TYPE = 'RECORD' AND requested.LOCK_STATUS = 'WAITING'
                      AND requested.LOCK_MODE = 'X,REC_NOT_GAP' AND requested.LOCK_DATA = ?
                      AND held.LOCK_STATUS = 'GRANTED' AND held.LOCK_DATA = requested.LOCK_DATA
                      AND w.REQUESTING_ENGINE_TRANSACTION_ID <> w.BLOCKING_ENGINE_TRANSACTION_ID
                      AND blocker.PROCESSLIST_ID = ?
                    """, Long.class, Long.toString(userId), connectionId);
            if (Long.valueOf(expectedWaiters).equals(waiting)) {
                return;
            }
            Thread.sleep(35);
        }
        throw new AssertionError("No MySQL wait on the requested user primary-key row was observed");
    }

    private long createCategory(String key) {
        long root = insert("INSERT INTO category (code, name) VALUES (?, ?)", "CART_" + key, "验收分类 " + key);
        return insert("INSERT INTO category (code, name, parent_id) VALUES (?, ?, ?)",
                "CART_" + key + "_SUPPLIES", "用品", root);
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
                productRows(category));
    }

    private List<Map<String, Object>> cartRows(Account customer) {
        return database.queryForList("SELECT * FROM cart_item WHERE user_id = ? ORDER BY id", customer.id());
    }

    private List<Map<String, Object>> productRows(long category) {
        return database.queryForList("SELECT * FROM product WHERE category_id = ? ORDER BY id", category);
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
        signIn(client, account, "/login", "/cart");
    }

    private void signIn(HttpClient client, Account account, String loginPath, String expectedDestination) throws Exception {
        var form = get(client, loginPath);
        assertEquals(200, form.statusCode());
        String body = "username=" + encode(account.username()) + "&password=" + encode(account.password())
                + "&_csrf=" + encode(csrfFrom(form));
        var signedIn = postForm(client, "/login", body);
        assertEquals(302, signedIn.statusCode());
        assertEquals(expectedDestination, signedIn.headers().firstValue("Location").orElseThrow());
    }

    private HttpResponse<String> postAdd(HttpClient client, long productId, String quantity, String csrf) throws Exception {
        return postForm(client, "/cart/items/add", formAdd(productId, quantity, csrf));
    }

    private static String formAdd(long productId, String quantity, String csrf) {
        return "productId=" + productId + "&quantity=" + encode(quantity) + "&_csrf=" + encode(csrf);
    }

    private HttpResponse<String> postForm(HttpClient client, String path, String body) throws Exception {
        return client.send(formRequest(path, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest formRequest(String path, String body) {
        return request(path).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static String csrfFrom(HttpResponse<String> page) {
        return csrfFrom(page.body());
    }

    private static String csrfFrom(String html) {
        var field = CSRF_FIELD.matcher(html);
        assertTrue(field.find(), "The rendered form must provide a CSRF field");
        return field.group(1);
    }

    private static void assertAdded(HttpResponse<String> result, long productId) {
        assertEquals(303, result.statusCode());
        assertEquals("/cart#cart-product-" + productId, result.headers().firstValue("Location").orElseThrow());
    }

    private static void assertBusinessRejection(HttpResponse<String> result, String explanation) {
        assertEquals(422, result.statusCode());
        includes(result, explanation);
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
