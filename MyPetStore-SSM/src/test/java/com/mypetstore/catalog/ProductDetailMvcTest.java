package com.mypetstore.catalog;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@WebMvcTest(ProductDetailController.class)
@Import({CatalogService.class, CatalogImageResolver.class, UserAuthSecurityConfig.class,
        UserAuthService.class, CartService.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class})
class ProductDetailMvcTest {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryMapper categories;

    @MockitoBean
    private CatalogProductMapper products;

    @Test
    void nonexistentProductGetsAnUnderstandableNotFoundPage() throws Exception {
        mvc.perform(get("/product").param("id", "99999"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("商品不存在或已下架")))
                .andExpect(xpath("//a[@href='/category']").exists())
                .andExpect(xpath("//*[@data-product-id]").doesNotExist())
                .andExpect(xpath("//input[@name='quantity']").doesNotExist());
        verify(products).selectDetail(99999L, "ON_SALE");
        verifyNoMoreInteractions(products);
    }

    @Test
    void showsOneProductWithRealCategoryLinksAndEscapesFields() throws Exception {
        String description = "第一行\n<script>纯文本</script>";
        when(products.selectDetail(431L, "ON_SALE")).thenReturn(new ProductDetailRow(
                431L, "TEST-431", "<宠物>", "<b>商品简介</b>", description, "images/products/K9-RTV-11/1.jpg",
                new BigDecimal("167.50"), 12, 20L, "犬&伴侣", 41L, "<宠物分类>",
                null, null, null, null));
        when(products.selectGallery(431L)).thenReturn(List.of(
                new ProductImageRow(51L, "images/products/K9-RTV-11/2.jpg", "左侧 & 背部"),
                new ProductImageRow(59L, "images/not-present.jpg", null),
                new ProductImageRow(18L, "https://example.invalid/photo.jpg", "图片缺位")));

        mvc.perform(get("/product").param("id", "431"))
                .andExpect(status().isOk())
                .andExpect(xpath("//main/@data-product-id").string("431"))
                .andExpect(xpath("//*[@id='detail-name']").string("<宠物>"))
                .andExpect(xpath("//*[@class='detail-sku']/span").string("TEST-431"))
                .andExpect(xpath("//*[@class='detail-summary']").string("<b>商品简介</b>"))
                .andExpect(xpath("//*[@class='detail-description']/p").string(description))
                .andExpect(xpath("//script[@src='/js/product-gallery.js']").nodeCount(1))
                .andExpect(xpath("//script").nodeCount(1))
                .andExpect(xpath("//*[@class='detail-price']").string("¥167.50"))
                .andExpect(xpath("//*[@class='detail-stock']").string("库存 12 件"))
                .andExpect(xpath("//nav[@aria-label='商品分类路径']//a[@href='/main']").string("首页"))
                .andExpect(xpath("//nav[@aria-label='商品分类路径']//a[@href='/category?categoryId=20']").string("犬&伴侣"))
                .andExpect(xpath("//nav[@aria-label='商品分类路径']//a[@href='/category?categoryId=41']").string("<宠物分类>"))
                .andExpect(xpath("//*[@id='detail-image']/@src").string("/images/products/K9-RTV-11/1.jpg"))
                .andExpect(xpath("(//*[@data-image-id])[1]/@data-image-id").string("51"))
                .andExpect(xpath("(//*[@data-image-id])[2]/@data-image-id").string("59"))
                .andExpect(xpath("(//*[@data-image-id])[3]/@href").string("/images/logo.png"))
                .andExpect(xpath("//*[@data-image-id='51']/img/@alt").string("左侧 & 背部"))
                .andExpect(xpath("//*[@data-image-id='59']/img/@alt").string("<宠物>相册图片"))
                .andExpect(xpath("//*[@data-image-id='59']/img/@src").string("/images/logo.png"))
                .andExpect(xpath("//*[@class='detail-actions']/a[normalize-space()='登录后加入购物车']/@href")
                        .string("/login?returnTo=/product?id%3D431"))
                .andExpect(xpath("//form[@action='/cart/items/add']").doesNotExist())
                .andExpect(xpath("//*[@class='detail-actions']/a[@href='/category']").exists())
                .andExpect(xpath("//*[@data-cart-count]").string("0"));
        verifyNoInteractions(categories);
    }

    @Test
    void keepsSoldOutProductVisibleAndUsesCoverWhenGalleryIsEmpty() throws Exception {
        when(products.selectDetail(90L, "ON_SALE")).thenReturn(new ProductDetailRow(
                90L, "ZERO-90", "售罄样品", null, null, "images/products/FL-DLH-02/1.jpg",
                new BigDecimal("7.00"), 0, 8L, "猫类", 9L, "宠物",
                null, null, null, null));
        mvc.perform(get("/product").param("id", "90"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='detail-name']").string("售罄样品"))
                .andExpect(xpath("//*[@class='detail-stock sold-out']").string("售罄"))
                .andExpect(xpath("//a[normalize-space()='登录后加入购物车'] | //form[@action='/cart/items/add']").nodeCount(0))
                .andExpect(xpath("//*[@id='detail-image']/@src").string("/images/products/FL-DLH-02/1.jpg"))
                .andExpect(xpath("//*[@data-image-id]").nodeCount(0))
                .andExpect(xpath("//script").nodeCount(0))
                .andExpect(xpath("//*[@class='detail-summary']").string("暂无商品简介。"))
                .andExpect(xpath("//*[@class='detail-description']/p").string("暂无详细介绍。"));

        when(products.selectDetail(91L, "ON_SALE")).thenReturn(new ProductDetailRow(
                91L, "ITEM-91", "另一个商品", null, null, "images/missing.png",
                new BigDecimal("8.00"), 3, 8L, "猫类", 9L, "宠物",
                null, null, null, null));
        mvc.perform(get("/product").param("id", "91"))
                .andExpect(status().isOk())
                .andExpect(xpath("//*[@id='detail-name']").string("另一个商品"))
                .andExpect(xpath("//*[@id='detail-image']/@src").string("/images/logo.png"))
                .andExpect(xpath("//script").nodeCount(0));
    }

    @Test
    void requiresIdAndDoesNotUseSkuAsAnAlternativeLocator() throws Exception {
        mvc.perform(get("/product").param("sku", "TEST-431"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("缺少商品编号")))
                .andExpect(xpath("//a[@href='/category']").exists());
        verifyNoInteractions(products);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "3.5", "1,2", " 52 ", "DOGS_PETS", "9223372036854775808", "-9223372036854775809"})
    void rejectsInvalidIdsBeforeQuerying(String id) throws Exception {
        mvc.perform(get("/product").param("id", id))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("商品编号（id）必须是有效整数")));
        verifyNoInteractions(products);
    }

    @Test
    void galleryTechnicalFailureReturns500RatherThanAnEmptyGallery() throws Exception {
        when(products.selectDetail(10L, "ON_SALE")).thenReturn(new ProductDetailRow(
                10L, "TEST-10", "样品", null, null, "images/logo.png",
                new BigDecimal("7.00"), 2, 5L, "鸟类", 6L, "用品",
                null, null, null, null));
        when(products.selectGallery(10L)).thenThrow(new DataAccessResourceFailureException("private gallery SQL"));
        mvc.perform(get("/product").param("id", "10"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("商品加载失败")))
                .andExpect(content().string(not(containsString("private gallery SQL"))))
                .andExpect(xpath("//a[@href='/category']").exists())
                .andExpect(xpath("//*[@id='detail-name']").doesNotExist());
    }
}
