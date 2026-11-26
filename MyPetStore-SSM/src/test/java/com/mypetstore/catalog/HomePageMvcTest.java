package com.mypetstore.catalog;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@WebMvcTest(HomeController.class)
@Import({CatalogService.class, CatalogImageResolver.class, UserAuthSecurityConfig.class,
        UserAuthService.class, CartService.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class})
class HomePageMvcTest {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryMapper categories;

    @MockitoBean
    private CatalogProductMapper products;

    @Test
    void buildsNavigationFromParentIdsAndSubmitsNameSearchToCategory() throws Exception {
        when(categories.selectNavigationRows()).thenReturn(List.of(
                new CategoryRow(81L, null, "BIRDS", "观鸟"),
                new CategoryRow(93L, null, "FISH", "水族"),
                new CategoryRow(94L, 93L, "FISH_SUPPLIES", "备用滤材"),
                new CategoryRow(82L, 81L, "BIRDS_PETS", "观赏鸟"),
                new CategoryRow(83L, 81L, "OTHER_CODE", "教学分类")));

        mvc.perform(get("/main"))
                .andExpect(status().isOk())
                .andExpect(xpath("//nav[@aria-label='商品分类']//a[@href='/category?categoryId=81']").string("观鸟"))
                .andExpect(xpath("//nav[@aria-label='商品分类']//*[@data-category-id='81']//a[@href='/category?categoryId=82']").string("观赏鸟"))
                .andExpect(xpath("//nav[@aria-label='商品分类']//*[@data-category-id='81']//a[@href='/category?categoryId=83']").string("教学分类"))
                .andExpect(xpath("//nav[@aria-label='商品分类']//*[@data-category-id='81']//a[@href='/category?categoryId=94']").doesNotExist())
                .andExpect(xpath("//form[@action='/category' and @method='get']//input[@name='keyword']/@placeholder")
                        .string("搜索商品名称"))
                .andExpect(xpath("//*[@data-cart-count]").string("0"))
                .andExpect(content().string(not(containsString("Cart.html"))));
    }

    @Test
    void rendersShortIndependentListsAndLinksToProductsById() throws Exception {
        CatalogProductRow shared = new CatalogProductRow(18L, "<猫咪>", null,
                "images/missing.jpg", new BigDecimal("19.20"), 0);
        CatalogProductRow other = new CatalogProductRow(19L, "浮萍", "水族植物",
                "images/products/AQ-KOI-04/1.jpg", new BigDecimal("5.00"), 6);
        when(products.selectNewestOnSale("ON_SALE")).thenReturn(List.of(other, shared));
        when(products.selectFeaturedOnSale("ON_SALE")).thenReturn(List.of(shared));

        mvc.perform(get("/main"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='new-arrivals']//article").nodeCount(2))
                .andExpect(xpath("(//*[@id='new-arrivals']//article)[1]/@data-product-id").string("19"))
                .andExpect(xpath("//*[@id='featured']//article").nodeCount(1))
                .andExpect(xpath("//article[@data-product-id='18']").nodeCount(2))
                .andExpect(xpath("//*[@id='featured']//a[@href='/product?id=18']//h3").string("<猫咪>"))
                .andExpect(xpath("//*[@id='featured']//img/@src").string("/images/logo.png"))
                .andExpect(xpath("//*[@id='new-arrivals']//article[@data-product-id='19']//img/@src")
                        .string("/images/products/AQ-KOI-04/1.jpg"))
                .andExpect(xpath("//*[@id='featured']//*[@class='card-price']").string("¥19.20"))
                .andExpect(xpath("//*[@id='featured']//*[@class='card-stock']").string("售罄"))
                .andExpect(xpath("//*[@id='new-arrivals' or @id='featured']//a[@href='/category']").nodeCount(2))
                .andExpect(content().string(containsString("&lt;猫咪&gt;")));
    }

    @Test
    void retainsBothHeadingsAndShowsEmptyCollectionStates() throws Exception {
        mvc.perform(get("/main"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='new-arrivals']//h2").string("新品上架"))
                .andExpect(xpath("//*[@id='featured']//h2").string("精选推荐"))
                .andExpect(xpath("//*[@id='new-arrivals']//*[@class='empty-state']").string("暂无上架商品"))
                .andExpect(xpath("//*[@id='featured']//*[@class='empty-state']").string("暂无上架商品"))
                .andExpect(xpath("//nav[@aria-label='商品分类']//a").nodeCount(0))
                .andExpect(xpath("//article").nodeCount(0));
    }

    @Test
    void databaseFailureReturnsSafeErrorAndRetryLink() throws Exception {
        when(categories.selectNavigationRows()).thenThrow(
                new DataAccessResourceFailureException("sensitive-jdbc-address"));

        mvc.perform(get("/main"))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//a[@href='/main']").exists())
                .andExpect(content().string(containsString("商品加载失败")))
                .andExpect(content().string(not(containsString("暂无上架商品"))))
                .andExpect(content().string(not(containsString("sensitive-jdbc-address"))));
    }
}
