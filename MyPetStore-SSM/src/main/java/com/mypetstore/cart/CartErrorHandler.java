package com.mypetstore.cart;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.auth.CustomerSessionInvalidation;
import com.mypetstore.auth.InactiveCustomerException;

@Slf4j
@ControllerAdvice(assignableTypes = {CartController.class, CartItemController.class})
public class CartErrorHandler {
    private final CustomerSessionInvalidation sessions;

    public CartErrorHandler(CustomerSessionInvalidation sessions) {
        this.sessions = sessions;
    }

    @ExceptionHandler(InactiveCustomerException.class)
    void requireLogin(HttpServletRequest request, HttpServletResponse response) {
        sessions.clearAndRedirectToLogin(request, response);
    }

    @ExceptionHandler(CartOperationException.class)
    ModelAndView rejected(CartOperationException failure) {
        HttpStatus status = switch (failure.reason()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case BUSINESS_RULE -> HttpStatus.UNPROCESSABLE_CONTENT;
            case ITEM_UNAVAILABLE -> HttpStatus.FORBIDDEN;
            case VERSION_CONFLICT -> HttpStatus.CONFLICT;
        };
        return error(status, "购物车操作未完成", failure.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ModelAndView unavailable(Exception failure) {
        log.warn("购物车暂时无法处理请求，类型：{}", failure.getClass().getSimpleName());
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "购物车暂时无法访问", "请稍后返回购物车重试。");
    }

    private static ModelAndView error(HttpStatus status, String title, String message) {
        var response = new ModelAndView("cart/request-error");
        response.setStatus(status);
        response.addObject("title", title);
        response.addObject("message", message);
        return response;
    }
}
