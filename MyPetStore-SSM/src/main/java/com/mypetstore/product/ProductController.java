package com.mypetstore.product;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

@Slf4j
@Controller
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping("/demo/product")
    public String showProduct(Model model) {
        model.addAttribute("product", productService.findFirstOnSale().orElse(null));
        return "product-demo";
    }

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleDatabaseFailure(DataAccessException exception) {
        log.warn("上架商品读取失败，类型：{}", exception.getClass().getSimpleName());
        return "database-error";
    }
}
