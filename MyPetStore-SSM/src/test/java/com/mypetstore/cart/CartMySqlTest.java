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
    private CartMapper cartMapper;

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
        long offShelf = createProduct(category, "B-" + key, "甲的下架商品", "99.00", 8, "ON_SALE");
        long soldOut = createProduct(category, "C-" + key, "甲的售罄商品", "25.00", 8, "ON_SALE");
        long shortStock = createProduct(category, "D-" + key, "甲的库存不足商品", "4.24", 8, "ON_SALE");
        long other = createProduct(category, "E-" + key, "乙的用品", "11.26", 4, "ON_SALE");
        var productsBeforeAdd = productRows(category);

        try (HttpClient clientA = newClient(); HttpClient clientB = newClient()) {
            signInViaCart(clientA, first);
            signInViaCart(clientB, second);
            var empty = get(clientB, "/cart");
            assertCart(empty, 0, "0.00");
            includes(empty, "购物车还是空的");
            includes(empty, ">去选购</a>");
            addFixtureItem(second.id(), other, 4);

            String csrf = csrfFrom(get(clientA, "/cart"));
            assertAdded(postAdd(clientA, available, "2", csrf), available);
            assertAdded(postAdd(clientA, offShelf, "3", csrf), offShelf);
            assertAdded(postAdd(clientA, soldOut, "1", csrf), soldOut);
            assertAdded(postAdd(clientA, shortStock, "5", csrf), shortStock);
            assertEquals(productsBeforeAdd, productRows(category));
            var availableCart = get(clientA, "/cart");
            assertCart(availableCart, 11, "364.70");
            assertEligibility(availableCart, "ELIGIBLE", "整车已满足结算条件");
            var beforeAvailabilityChange = snapshot(first, second, category);
            assertEquals(1, database.update("UPDATE product SET status = 'DRAFT', version = version + 1 WHERE id = ?", offShelf));
            assertEquals(1, database.update("UPDATE product SET stock = 0, version = version + 1 WHERE id = ?", soldOut));
            assertEquals(1, database.update("UPDATE product SET stock = 2, version = version + 1 WHERE id = ?", shortStock));
            var before = snapshot(first, second, category);
            assertEquals(beforeAvailabilityChange.cartItems(), before.cartItems());
            var firstCart = get(clientA, "/cart?userId=" + second.id() + "&role=ADMIN");
            assertCart(firstCart, 11, "21.50");
            includes(firstCart, "甲的用品");
            includes(firstCart, "已下架");
            includes(firstCart, ">售罄</p>");
            includes(firstCart, ">库存不足</p>");
            includes(firstCart, "金额仅含有效商品");
            assertEligibility(firstCart, "UNAVAILABLE_ITEMS", "购物车中有商品不可结算");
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
    void oldFormsCannotOverwriteAChangeOrARecreatedItem() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-edit-" + key, "改量客户");
        long category = createCategory(key);
        long product = createProduct(category, "EDIT-" + key, "改量验收用品", "4.10", 8, "ON_SALE");
        long item = addFixtureItem(customer.id(), product, 2);
        var productsBefore = productRows(category);

        try (HttpClient first = newClient(); HttpClient second = newClient()) {
            signInViaCart(first, customer);
            signInViaCart(second, customer);
            String firstCsrf = csrfFrom(get(first, "/cart"));
            String secondCsrf = csrfFrom(get(second, "/cart"));

            assertCartRedirect(postUpdate(first, item, "3", 0, firstCsrf));
            assertCart(get(first, "/cart"), 3, "12.30");
            var updated = cartRows(customer);
            assertEquals(3, updated.getFirst().get("quantity"));
            assertEquals(1L, updated.getFirst().get("version"));
            assertStale(postUpdate(second, item, "4", 0, secondCsrf));
            assertStale(postRemove(second, item, 0, secondCsrf));
            assertEquals(updated, cartRows(customer));

            assertAdded(postAdd(first, product, "2", firstCsrf), product);
            var merged = cartRows(customer);
            assertEquals(5, merged.getFirst().get("quantity"));
            assertEquals(2L, merged.getFirst().get("version"));
            assertStale(postUpdate(second, item, "4", 1, secondCsrf));
            assertStale(postRemove(second, item, 1, secondCsrf));
            assertEquals(merged, cartRows(customer));

            assertCartRedirect(postRemove(first, item, 2, firstCsrf));
            assertTrue(cartRows(customer).isEmpty());
            assertUnavailableItem(postUpdate(second, item, "4", 2, secondCsrf));
            assertUnavailableItem(postRemove(second, item, 2, secondCsrf));
            assertAdded(postAdd(first, product, "1", firstCsrf), product);
            var replacement = cartRows(customer);
            assertEquals(1, replacement.size());
            assertFalse(replacement.getFirst().get("id").equals(item));
            assertEquals(1, replacement.getFirst().get("quantity"));
            assertEquals(0L, replacement.getFirst().get("version"));
            assertUnavailableItem(postUpdate(second, item, "4", 0, secondCsrf));
            assertUnavailableItem(postRemove(second, item, 0, secondCsrf));
            assertEquals(replacement, cartRows(customer));
            assertCart(get(second, "/cart"), 1, "4.10");
        }
        assertEquals(productsBefore, productRows(category));
    }

    @Test
    void editingAnotherCustomersItemAndAnUnknownItemGiveTheSameForbiddenResponse() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account first = createAccount("cart-edit-a-" + key, "改量客户甲");
        Account second = createAccount("cart-edit-b-" + key, "改量客户乙");
        long category = createCategory(key);
        long firstProduct = createProduct(category, "EDIT-A-" + key, "甲的改量用品", "4.10", 8, "ON_SALE");
        long secondProduct = createProduct(category, "EDIT-B-" + key, "乙的专属用品", "5.20", 8, "ON_SALE");
        long firstItem = addFixtureItem(first.id(), firstProduct, 2);
        long secondItem = addFixtureItem(second.id(), secondProduct, 3);
        var before = snapshot(first, second, category);

        try (HttpClient clientA = newClient(); HttpClient clientB = newClient()) {
            signInViaCart(clientA, first);
            signInViaCart(clientB, second);
            var pageA = get(clientA, "/cart");
            var pageB = get(clientB, "/cart");
            assertCart(pageA, 2, "8.20");
            assertCart(pageB, 3, "15.60");
            assertFalse(pageA.body().contains("乙的专属用品"));
            assertFalse(pageB.body().contains("甲的改量用品"));
            String options = "&userId=" + second.id() + "&role=ADMIN";
            for (String path : List.of("/cart/items/update", "/cart/items/remove")) {
                String csrf = csrfFrom(pageA);
                var forbidden = postForm(clientA, path, itemForm(secondItem, 0, csrf) + "&quantity=1" + options);
                var unknown = postForm(clientA, path, itemForm(Long.MAX_VALUE, 0, csrf) + "&quantity=1");
                assertUnavailableItem(forbidden);
                assertUnavailableItem(unknown);
                assertEquals(unknown.body(), forbidden.body());
                assertFalse(forbidden.body().contains("乙的专属用品"));
            }
        }
        assertEquals(before, snapshot(first, second, category));

        // Execute the conditional SQL itself against the guarded database to check both independent predicates.
        assertEquals(0, cartMapper.updateQuantity(first.id(), secondItem, 0, 1));
        assertEquals(0, cartMapper.deleteItem(first.id(), secondItem, 0));
        assertEquals(0, cartMapper.updateQuantity(first.id(), firstItem, 1, 1));
        assertEquals(0, cartMapper.deleteItem(first.id(), firstItem, 1));
        assertEquals(before, snapshot(first, second, category));
    }

    @Test
    void invalidEditsAndInvalidCsrfLeaveTheCartAndVersionUntouched() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-edit-form-" + key, "表单验收客户");
        long category = createCategory(key);
        long product = createProduct(category, "EDIT-FORM-" + key, "表单验收用品", "4.10", 8, "ON_SALE");
        long item = addFixtureItem(customer.id(), product, 2);
        var before = cartRows(customer);

        try (HttpClient client = newClient()) {
            signInViaCart(client, customer);
            String csrf = csrfFrom(get(client, "/cart"));
            for (String invalid : List.of("0", "-1", "1.5", "100")) {
                assertEquals(400, postUpdate(client, item, invalid, 0, csrf).statusCode());
            }
            for (String path : List.of("/cart/items/update", "/cart/items/remove")) {
                String base = "itemId=" + item + "&quantity=3";
                assertEquals(400, postForm(client, path, base + "&_csrf=" + encode(csrf)).statusCode());
                var noToken = postForm(client, path, base + "&version=0");
                var wrongToken = postForm(client, path, base + "&version=0&_csrf=invalid-token");
                for (var response : List.of(noToken, wrongToken)) {
                    assertEquals(403, response.statusCode());
                    includes(response, "表单校验失败，请重新打开页面后提交");
                }
            }
        }
        assertEquals(before, cartRows(customer));
    }

    @Test
    void recoveringStockAndRemovingUnavailableLinesRestoresEligibility() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-recover-" + key, "失效条目验收客户");
        long category = createCategory(key);
        long available = createProduct(category, "RECOVER-A-" + key, "可购买用品", "2.10", 8, "ON_SALE");
        long offShelf = createProduct(category, "RECOVER-B-" + key, "下架用品", "11.30", 6, "DRAFT");
        long soldOut = createProduct(category, "RECOVER-C-" + key, "售罄用品", "7.49", 0, "ON_SALE");
        long shortStock = createProduct(category, "RECOVER-D-" + key, "库存不足用品", "3.25", 2, "ON_SALE");
        long otherShort = createProduct(category, "RECOVER-E-" + key, "待移除库存不足用品", "1.10", 3, "ON_SALE");
        long availableItem = addFixtureItem(customer.id(), available, 2);
        long offShelfItem = addFixtureItem(customer.id(), offShelf, 2);
        long soldOutItem = addFixtureItem(customer.id(), soldOut, 3);
        long shortItem = addFixtureItem(customer.id(), shortStock, 5);
        long otherShortItem = addFixtureItem(customer.id(), otherShort, 4);
        var productsBefore = productRows(category);

        try (HttpClient client = newClient()) {
            signInViaCart(client, customer);
            var page = get(client, "/cart");
            assertCart(page, 16, "4.20");
            assertEligibility(page, "UNAVAILABLE_ITEMS", "购物车中有商品不可结算");
            var before = cartRows(customer);
            String csrf = csrfFrom(page);
            assertStale(postUpdate(client, offShelfItem, "1", 1, csrf));
            assertBusinessRejection(postUpdate(client, offShelfItem, "1", 0, csrf), "不存在或已下架");
            assertBusinessRejection(postUpdate(client, soldOutItem, "1", 0, csrf), "库存不足");
            assertBusinessRejection(postUpdate(client, shortItem, "3", 0, csrf), "库存不足");
            assertEquals(before, cartRows(customer));

            assertCartRedirect(postUpdate(client, shortItem, "2", 0, csrf));
            assertEquals(List.of(Map.of("quantity", 2, "version", 1L)),
                    database.queryForList("SELECT quantity, version FROM cart_item WHERE id = ?", shortItem));
            assertCartRedirect(postRemove(client, offShelfItem, 0, csrf));
            assertCartRedirect(postRemove(client, soldOutItem, 0, csrf));
            assertCartRedirect(postRemove(client, otherShortItem, 0, csrf));
            var recovered = get(client, "/cart");
            assertCart(recovered, 4, "10.70");
            assertEligibility(recovered, "ELIGIBLE", "整车已满足结算条件");
            assertEquals(2, cartRows(customer).size());

            assertCartRedirect(postRemove(client, availableItem, 0, csrf));
            assertCartRedirect(postRemove(client, shortItem, 1, csrf));
            var empty = get(client, "/cart");
            assertCart(empty, 0, "0.00");
            assertEligibility(empty, "EMPTY", "购物车为空，无法结算");
            assertTrue(cartRows(customer).isEmpty());
        }
        assertEquals(productsBefore, productRows(category));
    }

    @Test
    void checkoutAmountLimitOnlyAffectsEligibilityAndKeepsTheExactTotal() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-amount-" + key, "金额验收客户");
        long category = createCategory(key);
        long product = createProduct(category, "AMOUNT-" + key, "金额验收用品", "9999999999.99", 8, "ON_SALE");
        var productsBefore = productRows(category);

        try (HttpClient client = newClient()) {
            signInViaCart(client, customer);
            String csrf = csrfFrom(get(client, "/cart"));
            assertAdded(postAdd(client, product, "2", csrf), product);
            var aboveLimit = get(client, "/cart");
            assertCart(aboveLimit, 2, "19999999999.98");
            assertEligibility(aboveLimit, "TOTAL_OUT_OF_RANGE", "商品合计超出可结算金额范围");

            long item = (long) cartRows(customer).getFirst().get("id");
            assertCartRedirect(postUpdate(client, item, "1", 0, csrf));
            var atLimit = get(client, "/cart");
            assertCart(atLimit, 1, "9999999999.99");
            assertEligibility(atLimit, "ELIGIBLE", "整车已满足结算条件");
            assertCartRedirect(postUpdate(client, item, "2", 1, csrf));
            assertEligibility(get(client, "/cart"), "TOTAL_OUT_OF_RANGE", "商品合计超出可结算金额范围");
        }
        assertEquals(productsBefore, productRows(category));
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
            long connectionId = lockUserRow(coordinator, customer.id());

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
        System.out.println("MySQL cart concurrency: same SKU, 2 waiting transactions and threads, 303 + 303, one row, quantity 5, version 1");
    }

    @Test
    void simultaneousNewSkusCompeteForTheTwentiethSlot() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-parallel-limit-" + key, "并发种类客户");
        long category = createCategory(key);
        for (int i = 0; i < 19; i++) {
            String status = i == 0 ? "DRAFT" : "ON_SALE";
            long product = createProduct(category, "PARALLEL-LIMIT-" + key + "-" + i, "已有用品 " + i, "2.10", 8, status);
            addFixtureItem(customer.id(), product, 1);
        }
        long productA = createProduct(category, "PARALLEL-LIMIT-A-" + key, "候选用品 A", "4.00", 8, "ON_SALE");
        long productB = createProduct(category, "PARALLEL-LIMIT-B-" + key, "候选用品 B", "4.50", 8, "ON_SALE");
        var before = cartRows(customer);
        var productsBefore = productRows(category);

        try (HttpClient first = newClient(); HttpClient second = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCart(first, customer);
            signInViaCart(second, customer);
            String csrfFirst = csrfFrom(get(first, "/product?id=" + productA));
            String csrfSecond = csrfFrom(get(second, "/product?id=" + productB));
            assertEquals(19, before.size());
            long connectionId = lockUserRow(coordinator, customer.id());

            var addA = first.sendAsync(formRequest("/cart/items/add", formAdd(productA, "2", csrfFirst)),
                    HttpResponse.BodyHandlers.ofString());
            var addB = second.sendAsync(formRequest("/cart/items/add", formAdd(productB, "3", csrfSecond)),
                    HttpResponse.BodyHandlers.ofString());
            awaitUserRowWait(customer.id(), connectionId, 2);
            assertFalse(addA.isDone());
            assertFalse(addB.isDone());
            coordinator.commit();

            var responseA = addA.get(8, TimeUnit.SECONDS);
            var responseB = addB.get(8, TimeUnit.SECONDS);
            boolean firstWon = responseA.statusCode() == 303;
            assertAdded(firstWon ? responseA : responseB, firstWon ? productA : productB);
            assertBusinessRejection(firstWon ? responseB : responseA, "最多 20 种");
            var after = cartRows(customer);
            assertEquals(20, after.size());
            assertEquals(before, after.subList(0, 19));
            var newItem = after.getLast();
            assertEquals(firstWon ? productA : productB, newItem.get("product_id"));
            assertEquals(firstWon ? 2 : 3, newItem.get("quantity"));
            assertEquals(0L, newItem.get("version"));
            System.out.printf("MySQL cart concurrency: twentieth SKU, 2 waiting transactions and threads, A=%d B=%d, 20 rows, new quantity %d, version 0%n",
                    responseA.statusCode(), responseB.statusCode(), newItem.get("quantity"));
        }
        assertEquals(productsBefore, productRows(category));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void simultaneousUpdateAndRemovalOfTheSameVersionOnlyAffectTheItemOnce(boolean updateQueuesFirst) throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        Account customer = createAccount("cart-parallel-edit-" + key, "并发版本客户");
        long category = createCategory(key);
        long product = createProduct(category, "PARALLEL-EDIT-" + key, "并发版本用品", "4.00", 8, "ON_SALE");
        long item = addFixtureItem(customer.id(), product, 2);
        var productsBefore = productRows(category);
        try (HttpClient first = newClient(); HttpClient second = newClient(); var coordinator = dataSource.getConnection()) {
            signInViaCart(first, customer);
            signInViaCart(second, customer);
            String csrfFirst = csrfFrom(get(first, "/cart"));
            String csrfSecond = csrfFrom(get(second, "/cart"));
            var update = formRequest("/cart/items/update", itemForm(item, 0, csrfFirst) + "&quantity=4");
            var remove = formRequest("/cart/items/remove", itemForm(item, 0, csrfSecond));
            long connectionId = lockUserRow(coordinator, customer.id());

            var queuedFirst = updateQueuesFirst ? first.sendAsync(update, HttpResponse.BodyHandlers.ofString())
                    : second.sendAsync(remove, HttpResponse.BodyHandlers.ofString());
            awaitUserRowWait(customer.id(), connectionId, 1);
            var queuedSecond = updateQueuesFirst ? second.sendAsync(remove, HttpResponse.BodyHandlers.ofString())
                    : first.sendAsync(update, HttpResponse.BodyHandlers.ofString());
            awaitUserRowWait(customer.id(), connectionId, 2);
            assertFalse(queuedFirst.isDone());
            assertFalse(queuedSecond.isDone());
            coordinator.commit();

            var responseFirst = queuedFirst.get(8, TimeUnit.SECONDS);
            var responseSecond = queuedSecond.get(8, TimeUnit.SECONDS);
            var updateResponse = updateQueuesFirst ? responseFirst : responseSecond;
            var removeResponse = updateQueuesFirst ? responseSecond : responseFirst;
            var after = cartRows(customer);
            if (updateResponse.statusCode() == 303) {
                assertCartRedirect(updateResponse);
                assertStale(removeResponse);
                assertEquals(1, after.size());
                var updated = after.getFirst();
                assertEquals(item, updated.get("id"));
                assertEquals(product, updated.get("product_id"));
                assertEquals(4, updated.get("quantity"));
                assertEquals(1L, updated.get("version"));
            } else {
                assertUnavailableItem(updateResponse);
                assertCartRedirect(removeResponse);
                assertTrue(after.isEmpty());
            }
            System.out.printf("MySQL cart concurrency: same version, 2 waiting transactions and threads, update=%d remove=%d, %s%n",
                    updateResponse.statusCode(), removeResponse.statusCode(),
                    after.isEmpty() ? "no row" : "one row, quantity 4, version 1");
        }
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

    private static long lockUserRow(Connection coordinator, long userId) throws Exception {
        coordinator.setAutoCommit(false);
        long connectionId = connectionId(coordinator);
        try (var statement = coordinator.prepareStatement("SELECT id FROM store_user WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, userId);
            try (var result = statement.executeQuery()) {
                assertTrue(result.next());
            }
        }
        return connectionId;
    }

    private void awaitUserRowWait(long userId, long connectionId, int expectedWaiters) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        UserRowWaiters waiting = null;
        while (System.nanoTime() < deadline) {
            waiting = database.queryForObject("""
                    SELECT COUNT(DISTINCT w.REQUESTING_ENGINE_TRANSACTION_ID), COUNT(DISTINCT w.REQUESTING_THREAD_ID)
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
                      AND held.OBJECT_SCHEMA = requested.OBJECT_SCHEMA AND held.OBJECT_NAME = requested.OBJECT_NAME
                      AND held.INDEX_NAME = requested.INDEX_NAME AND held.LOCK_DATA = requested.LOCK_DATA
                      AND held.LOCK_TYPE = 'RECORD' AND held.LOCK_STATUS = 'GRANTED' AND held.LOCK_MODE = 'X,REC_NOT_GAP'
                      AND w.REQUESTING_ENGINE_TRANSACTION_ID <> w.BLOCKING_ENGINE_TRANSACTION_ID
                      AND w.REQUESTING_THREAD_ID <> w.BLOCKING_THREAD_ID
                      AND blocker.PROCESSLIST_ID = ?
                    """, (row, rowNumber) -> new UserRowWaiters(row.getInt(1), row.getInt(2)), Long.toString(userId), connectionId);
            if (waiting != null && waiting.transactions() == expectedWaiters && waiting.threads() == expectedWaiters) {
                return;
            }
            Thread.sleep(35);
        }
        throw new AssertionError("Expected " + expectedWaiters + " distinct transactions and threads waiting on the same"
                + " MySQL user primary-key row. Last observation: " + waiting);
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

    private long addFixtureItem(long userId, long productId, int quantity) {
        return insert("INSERT INTO cart_item (user_id, product_id, quantity) VALUES (?, ?, ?)", userId, productId, quantity);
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

    private HttpResponse<String> postUpdate(HttpClient client, long itemId, String quantity, long version, String csrf)
            throws Exception {
        return postForm(client, "/cart/items/update", itemForm(itemId, version, csrf) + "&quantity=" + encode(quantity));
    }

    private HttpResponse<String> postRemove(HttpClient client, long itemId, long version, String csrf) throws Exception {
        return postForm(client, "/cart/items/remove", itemForm(itemId, version, csrf));
    }

    private static String itemForm(long itemId, long version, String csrf) {
        return "itemId=" + itemId + "&version=" + version + "&_csrf=" + encode(csrf);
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

    private static void assertCartRedirect(HttpResponse<String> result) {
        assertEquals(303, result.statusCode());
        assertEquals("/cart", result.headers().firstValue("Location").orElseThrow());
    }

    private static void assertStale(HttpResponse<String> result) {
        assertEquals(409, result.statusCode());
        includes(result, "购物车已变化，请刷新后重试");
        includes(result, "href=\"/cart\">返回购物车</a>");
    }

    private static void assertUnavailableItem(HttpResponse<String> result) {
        assertEquals(403, result.statusCode());
        includes(result, "无法操作该购物车条目，请返回购物车刷新后重试");
        includes(result, "href=\"/cart\">返回购物车</a>");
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

    private static void assertEligibility(HttpResponse<String> page, String value, String explanation) {
        includes(page, "data-cart-eligibility=\"" + value + "\">" + explanation + "</p>");
        assertEquals("ELIGIBLE".equals(value), page.body().contains("href=\"/checkout\""));
    }

    private static void includes(HttpResponse<String> page, String text) {
        assertTrue(page.body().contains(text), () -> "Expected to see " + text);
    }

    private record Account(long id, String username, String password) {
    }

    private record UserRowWaiters(int transactions, int threads) {
    }

    private record Snapshot(List<Map<String, Object>> cartItems, List<Map<String, Object>> products) {
    }
}
