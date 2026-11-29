package com.mypetstore.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.auth.CustomerSessionInvalidation;
import com.mypetstore.auth.InactiveCustomerException;

import static com.mypetstore.order.OrderRouteConfiguration.CANCEL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.ORDERS_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.PAYMENT_PATH;

@Slf4j
@ControllerAdvice(assignableTypes = {CheckoutController.class, OrderController.class, OrderPaymentController.class})
public class OrderErrorHandler {
    private final CustomerSessionInvalidation sessions;

    public OrderErrorHandler(CustomerSessionInvalidation sessions) {
        this.sessions = sessions;
    }

    @ExceptionHandler({CheckoutSessionConfirmations.Expired.class, InactiveCustomerException.class})
    void requireLogin(HttpServletRequest request, HttpServletResponse response) {
        sessions.clearAndRedirectToLogin(request, response);
    }

    @ExceptionHandler(OrderCancellationRejected.class)
    ModelAndView cannotCancel(OrderCancellationRejected failure) {
        return switch (failure.reason()) {
            case ORDER_UNAVAILABLE -> orderUnavailable();
            case STATE_CONFLICT -> orderError(HttpStatus.CONFLICT, "当前状态无法取消", "只有待支付订单可以取消。");
            case STOCK_OVERFLOW -> orderError(HttpStatus.UNPROCESSABLE_CONTENT, "订单暂时无法取消",
                    "返还数量将使商品库存超过上限，请从我的订单返回详情。");
        };
    }

    @ExceptionHandler(OrderPaymentRejected.class)
    ModelAndView cannotPay(OrderPaymentRejected failure) {
        return switch (failure.reason()) {
            case ORDER_UNAVAILABLE -> orderUnavailable();
            case STATE_CONFLICT -> orderError(HttpStatus.CONFLICT, "当前状态无法模拟支付",
                    "只有待支付订单可以模拟支付，已支付订单不能模拟失败。");
        };
    }

    @ExceptionHandler(Exception.class)
    ModelAndView unavailable(Exception failure, HttpServletRequest request) {
        log.warn("订单请求处理失败，类型：{}", failure.getClass().getSimpleName());
        Object matched = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String path = matched != null ? matched.toString()
                : request.getRequestURI().substring(request.getContextPath().length());
        if (ORDERS_PATH.equals(path) || DETAIL_PATH.equals(path) || CANCEL_PATH.equals(path) || PAYMENT_PATH.equals(path)) {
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

    static ModelAndView orderUnavailable() {
        return orderError(HttpStatus.FORBIDDEN, "无法操作该订单", "请从我的订单打开详情。");
    }

    private static ModelAndView errorPage(HttpStatus status, String title, String problem) {
        return new ModelAndView("order/request-error", status).addObject("errorTitle", title)
                .addObject("errorProblem", problem);
    }
}
