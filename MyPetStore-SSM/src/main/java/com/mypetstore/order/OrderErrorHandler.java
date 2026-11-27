package com.mypetstore.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.auth.CustomerSessionInvalidation;
import com.mypetstore.auth.InactiveCustomerException;

import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.ORDERS_PATH;

@Slf4j
@ControllerAdvice(assignableTypes = {CheckoutController.class, OrderController.class})
public class OrderErrorHandler {
    private final CustomerSessionInvalidation sessions;

    public OrderErrorHandler(CustomerSessionInvalidation sessions) {
        this.sessions = sessions;
    }

    @ExceptionHandler({CheckoutSessionConfirmations.Expired.class, InactiveCustomerException.class})
    void requireLogin(HttpServletRequest request, HttpServletResponse response) {
        sessions.clearAndRedirectToLogin(request, response);
    }

    @ExceptionHandler(Exception.class)
    ModelAndView unavailable(Exception failure, HttpServletRequest request) {
        log.warn("订单请求处理失败，类型：{}", failure.getClass().getSimpleName());
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (ORDERS_PATH.equals(path) || DETAIL_PATH.equals(path)) {
            return orderError(HttpStatus.INTERNAL_SERVER_ERROR, "订单暂时无法访问", "请稍后重试。");
        }
        var shipping = (ShippingInput.Validation) request.getAttribute(CheckoutController.VALIDATED_SHIPPING);
        return checkoutError(HttpStatus.INTERNAL_SERVER_ERROR, "结算暂时无法处理", "请稍后重试。", shipping);
    }

    static ModelAndView checkoutError(HttpStatus status, String title, String problem, ShippingInput.Validation shipping) {
        return errorPage(status, title, problem).addObject("shipping", shipping);
    }

    static ModelAndView orderError(HttpStatus status, String title, String problem) {
        return errorPage(status, title, problem).addObject("orderLookup", true);
    }

    private static ModelAndView errorPage(HttpStatus status, String title, String problem) {
        return new ModelAndView("order/request-error", status).addObject("errorTitle", title)
                .addObject("errorProblem", problem);
    }
}
