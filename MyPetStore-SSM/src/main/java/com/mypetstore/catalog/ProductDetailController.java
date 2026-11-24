package com.mypetstore.catalog;

import java.util.regex.Pattern;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import static com.mypetstore.catalog.CatalogRequestException.Reason.INVALID_PARAMETER;

@Controller
public class ProductDetailController {
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");

    private final CatalogService catalog;

    public ProductDetailController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/product")
    public String showProduct(@RequestParam(name = "id", required = false) String id, Model model) {
        model.addAttribute("detail", catalog.loadProduct(productId(id)));
        return "Product";
    }

    private static long productId(String value) {
        if (value == null) {
            throw new CatalogRequestException(INVALID_PARAMETER, "缺少商品编号（id）。");
        }
        try {
            if (INTEGER.matcher(value).matches()) {
                return Long.parseLong(value);
            }
        } catch (NumberFormatException ignored) {
            // The same field error covers BIGINT overflow.
        }
        throw new CatalogRequestException(INVALID_PARAMETER, "商品编号（id）必须是有效整数。");
    }
}
