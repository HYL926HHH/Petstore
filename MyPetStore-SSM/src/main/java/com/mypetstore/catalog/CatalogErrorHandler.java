package com.mypetstore.catalog;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.cart.CartController;

@Slf4j
@ControllerAdvice(assignableTypes = {
        HomeController.class, CategoryController.class, ProductDetailController.class, CartController.class
})
public class CatalogErrorHandler {
    @ExceptionHandler(CatalogRequestException.class)
    public ModelAndView handleRequestError(CatalogRequestException error) {
        ModelAndView response = new ModelAndView("catalog/request-error");
        switch (error.reason()) {
            case INVALID_PARAMETER -> {
                response.setStatus(HttpStatus.BAD_REQUEST);
                response.addObject("title", "查询参数有误");
            }
            case CATEGORY_UNAVAILABLE -> {
                response.setStatus(HttpStatus.NOT_FOUND);
                response.addObject("title", "分类不可用");
            }
            case PRODUCT_UNAVAILABLE -> {
                response.setStatus(HttpStatus.NOT_FOUND);
                response.addObject("title", "商品不可用");
            }
        }
        response.addObject("message", error.getMessage());
        return response;
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleFailure(Exception exception) {
        log.warn("商城页面加载失败，类型：{}", exception.getClass().getSimpleName());
        return "error/500";
    }
}
