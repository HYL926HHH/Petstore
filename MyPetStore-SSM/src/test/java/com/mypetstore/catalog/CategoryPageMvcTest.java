package com.mypetstore.catalog;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.mypetstore.auth.StoreUserAuthMapper;
import com.mypetstore.auth.UserAuthSecurityConfig;
import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.cart.CartService;

import static com.mypetstore.catalog.CategoryQuery.Sort.DEFAULT;
import static com.mypetstore.catalog.CategoryQuery.Sort.PRICE_ASC;
import static com.mypetstore.catalog.CategoryQuery.Sort.PRICE_DESC;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@WebMvcTest(CategoryController.class)
@Import({CatalogService.class, CatalogImageResolver.class, UserAuthSecurityConfig.class,
        UserAuthService.class, CartService.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class})
class CategoryPageMvcTest {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryMapper categories;

    @MockitoBean
    private CatalogProductMapper products;

    @BeforeEach
    void coursesHaveTwoLevelsAndAnUnclassifiedCode() {
        when(categories.selectNavigationRows()).thenReturn(List.of(
                new CategoryRow(30L, null, "BIRDS", "鸟类"),
                new CategoryRow(40L, null, "CATS", "猫类"),
                new CategoryRow(31L, 30L, "BIRDS_PETS", "宠物"),
                new CategoryRow(33L, 30L, "BIRDS_SUPPLIES", "用品"),
                new CategoryRow(42L, 40L, "CATS_PETS", "宠物"),
                new CategoryRow(44L, 40L, "UNMAPPED", "猫咪用品风格"),
                new CategoryRow(46L, 40L, "CATS_SUPPLIES", "用品")));
    }

    @Test
    void emptyCatalogIsAValidPageForVisitors() throws Exception {
        mvc.perform(get("/category"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@data-total]/@data-page-size").string("6"))
                .andExpect(xpath("//*[@data-cart-count]").string("0"))
                .andExpect(xpath("//a[@href='/category' and text()='清空筛选']").exists())
                .andExpect(xpath("//article").nodeCount(0));
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", null, null, DEFAULT));
    }

    @Test
    void childSelectsParentAndTypeButChangingTypeDropsIncompatibleChild() throws Exception {
        mvc.perform(get("/category").param("categoryId", "31"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='category-title']").string("鸟类 / 宠物"))
                .andExpect(xpath("//nav[@aria-label='商品分类']//a[@aria-current='page']").string("鸟类"))
                .andExpect(xpath("//form[@class='category-filters']//input[@name='categoryId']/@value").string("30"))
                .andExpect(xpath("//form[@class='category-filters']//input[@value='PETS']/@checked").exists());
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", List.of(31L), null, DEFAULT));

        mvc.perform(get("/category").param("categoryId", "31").param("productType", "SUPPLIES"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='category-title']").string("鸟类"))
                .andExpect(xpath("//form[@class='category-filters']//input[@value='SUPPLIES']/@checked").exists());
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", List.of(33L), null, DEFAULT));
    }

    @Test
    void acceptsUnknownCodingInCategoryScopeAndFiltersKnownTypesAcrossRoots() throws Exception {
        mvc.perform(get("/category").param("categoryId", "40")).andExpect(status().isOk());
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", List.of(42L, 44L, 46L), null, DEFAULT));

        mvc.perform(get("/category").param("categoryId", "44"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='category-title']").string("猫类 / 猫咪用品风格"))
                .andExpect(xpath("//form[@class='category-filters']//input[@value='ALL']/@checked").exists())
                .andExpect(xpath("//form[@class='category-filters']//input[@name='categoryId']/@value").string("44"));
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", List.of(44L), null, DEFAULT));

        mvc.perform(get("/category").param("productType", "SUPPLIES")).andExpect(status().isOk());
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", List.of(33L, 46L), null, DEFAULT));
    }

    @Test
    void rendersEscapedDataAndRetainsEveryPaginationCondition() throws Exception {
        CatalogProductFilter filter = new CatalogProductFilter("ON_SALE", List.of(31L), "%!%!_!!+&%", PRICE_ASC);
        when(products.countCatalog(filter)).thenReturn(2L);
        when(products.selectCatalog(filter, 0L, 1)).thenReturn(List.of(
                new CatalogProductRow(56L, "<鸟>", "<b>简介</b>", "images/missing.jpg", new BigDecimal("12.30"), 0)));
        mvc.perform(get("/category").param("categoryId", "31").param("productType", "PETS")
                        .param("keyword", "　%_!+&  ").param("sort", "PRICE_ASC").param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(xpath("//a[@rel='next']/@href").string(
                        "/category?categoryId=31&productType=PETS&keyword=%25_%21%2B%26&sort=PRICE_ASC&page=2&pageSize=1"))
                .andExpect(xpath("//form[@class='category-filters']//input[@name='page']").doesNotExist())
                .andExpect(xpath("//form[@role='search']//input[@name='keyword']/@value").string("%_!+&"))
                .andExpect(xpath("//article[@data-product-id='56']//a/@href").string("/product?id=56"))
                .andExpect(xpath("//article//h3").string("<鸟>"))
                .andExpect(xpath("//article//img/@src").string("/images/logo.png"))
                .andExpect(xpath("//article//*[@class='card-stock']").string("售罄"))
                .andExpect(xpath("//article//*[@class='card-price']").string("¥12.30"))
                .andExpect(content().string(containsString("&lt;b&gt;简介&lt;/b&gt;")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "page | 2.5", "page | 2147483648", "page | -2147483649", "page | ''",
            "pageSize | 51", "pageSize | 0", "pageSize | 1x", "pageSize | 2147483648",
            "categoryId | cats", "categoryId | 9223372036854775808",
            "productType | pets", "productType | ''", "sort | POPULAR"
    })
    void rejectsMalformedOrOutOfRangeParameters(String param, String value) throws Exception {
        mvc.perform(get("/category").param(param, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString(param)))
                .andExpect(xpath("//a[@href='/category']").exists());
        verifyNoInteractions(products);
    }

    @Test
    void countsUnicodeCharactersAfterTrimmingBeforeAcceptingTheQuery() throws Exception {
        String limit = "🐾".repeat(120);
        mvc.perform(get("/category").param("keyword", "\u3000" + limit + "\u00a0"))
                .andExpect(status().isOk());
        verify(products).countCatalog(new CatalogProductFilter("ON_SALE", null, "%" + limit + "%", DEFAULT));

        mvc.perform(get("/category").param("keyword", limit + "猫"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("120个字符")));
    }

    @Test
    void normalizesNegativePageAndKeepsOversizedPageEmptyWithARecoveryLink() throws Exception {
        CatalogProductFilter filter = new CatalogProductFilter("ON_SALE", null, null, PRICE_DESC);
        when(products.countCatalog(filter)).thenReturn(51L);

        mvc.perform(get("/category").param("page", "-2147483648").param("pageSize", "50")
                        .param("sort", "PRICE_DESC").param("keyword", " \t　"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@data-total]/@data-page").string("1"));
        verify(products).selectCatalog(filter, 0L, 50);

        mvc.perform(get("/category").param("page", "2147483647").param("pageSize", "50")
                        .param("sort", "PRICE_DESC"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@data-total]/@data-page").string("2147483647"))
                .andExpect(xpath("//article").nodeCount(0))
                .andExpect(xpath("//a[text()='返回有效页']/@href")
                        .string("/category?productType=ALL&sort=PRICE_DESC&page=2&pageSize=50"));
    }

    @Test
    void distinguishesAnUnavailableCategoryFromDatabaseFailure() throws Exception {
        mvc.perform(get("/category").param("categoryId", "9999"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("分类不可用")))
                .andExpect(xpath("//a[@href='/category']").exists());
        verifyNoInteractions(products);

        when(products.countCatalog(new CatalogProductFilter("ON_SALE", null, null, DEFAULT)))
                .thenThrow(new DataAccessResourceFailureException("private SQL detail"));
        mvc.perform(get("/category"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("商品加载失败")))
                .andExpect(content().string(not(containsString("private SQL detail"))));
    }
}
