package com.mypetstore.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.auth.CustomerSessionInvalidation;

@Slf4j
@ControllerAdvice(assignableTypes = CheckoutController.class)
public class OrderErrorHandler {
    private final CustomerSessionInvalidation sessions;

    public OrderErrorHandler(CustomerSessionInvalidation sessions) {
        this.sessions = sessions;
    }

    @ExceptionHandler(CheckoutSessionConfirmations.Expired.class)
    void requireLogin(HttpServletRequest request, HttpServletResponse response) {
        sessions.clearAndRedirectToLogin(request, response);
    }

    @ExceptionHandler(Exception.class)
    ModelAndView unavailable(Exception failure) {
        log.warn("结算确认无法加载，类型：{}", failure.getClass().getSimpleName());
        var page = new ModelAndView("order/request-error");
        page.setStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        return page;
    }
}
