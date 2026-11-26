package com.mypetstore.product;

import java.math.BigDecimal;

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
import com.mypetstore.catalog.CatalogImageResolver;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Real Controller, Service, Spring injection and Thymeleaf; only the DB boundary is replaced.
@WebMvcTest(ProductController.class)
@Import({ProductService.class, UserAuthSecurityConfig.class, UserAuthService.class,
        CartService.class, CatalogImageResolver.class})
@MockitoBean(types = {StoreUserAuthMapper.class, CartMapper.class})
class ProductReadLoopTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProductMapper mapper;

    @Test
    void rendersTheReturnedProductNamePriceAndStock() throws Exception {
        when(mapper.selectFirstByStatus("ON_SALE"))
                .thenReturn(product("查询返回的商品甲", "23.40", 17));

        mvc.perform(get("/demo/product"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("查询返回的商品甲")))
                .andExpect(content().string(containsString("23.40")))
                .andExpect(content().string(containsString("data-field=\"stock\">17</td>")))
                .andExpect(content().string(not(containsString("暂无上架商品"))));
    }

    @Test
    void showsAnEmptyStateWithoutFabricatingAProduct() throws Exception {
        when(mapper.selectFirstByStatus("ON_SALE")).thenReturn(null);

        mvc.perform(get("/demo/product"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("暂无上架商品")))
                .andExpect(content().string(not(containsString("data-product-id"))));
    }

    @Test
    void reportsDatabaseFailureAs500WithoutLeakingDetailsOrShowingEmptyState() throws Exception {
        when(mapper.selectFirstByStatus("ON_SALE"))
                .thenThrow(new DataAccessResourceFailureException(
                        "jdbc:mysql://private-host/private_db password=never-show-this"));

        mvc.perform(get("/demo/product"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("商品加载失败")))
                .andExpect(content().string(not(containsString("暂无上架商品"))))
                .andExpect(content().string(not(containsString("private-host"))))
                .andExpect(content().string(not(containsString("never-show-this"))))
                .andExpect(content().string(not(containsString("DataAccessResourceFailureException"))));
    }

    @Test
    void escapesProductNamesAndDisplaysZeroStock() throws Exception {
        when(mapper.selectFirstByStatus("ON_SALE"))
                .thenReturn(product("<script>alert('x')</script>", "1.00", 0));

        mvc.perform(get("/demo/product"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>"))))
                .andExpect(content().string(containsString("1.00")))
                .andExpect(content().string(containsString("data-field=\"stock\">0</td>")));
    }

    private ProductSummary product(String name, String price, int stock) {
        ProductSummary product = new ProductSummary();
        product.setId(902L);
        product.setName(name);
        product.setPrice(new BigDecimal(price));
        product.setStock(stock);
        return product;
    }
}
