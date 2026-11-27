package com.mypetstore.order;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.support.RequestContextUtils;
import org.springframework.web.servlet.view.RedirectView;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.web.DecimalFormInput;

import static com.mypetstore.order.OrderRouteConfiguration.CANCEL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.ORDERS_PATH;

@Controller
public class OrderController {
    private final OrderQueryService orders;
    private final OrderCancellationService cancellation;

    public OrderController(OrderQueryService orders, OrderCancellationService cancellation) {
        this.orders = orders;
        this.cancellation = cancellation;
    }

    @GetMapping(ORDERS_PATH)
    public ModelAndView listOrders(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        OrderListQuery query;
        try {
            query = OrderListQuery.parse(request.getParameterValues("status"), request.getParameterValues("orderNo"),
                    request.getParameterValues("page"), request.getParameterValues("pageSize"));
        } catch (OrderListQuery.InvalidParameters invalid) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "订单查询参数有误", invalid.getMessage());
        }
        return new ModelAndView("ListOrders")
                .addObject("results", orders.list(customer.userId(), query))
                .addObject("orderStatuses", OrderStatus.values());
    }

    @GetMapping(DETAIL_PATH)
    public ModelAndView orderDetail(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long orderId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("id")).orElse(0);
        if (orderId == 0) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "订单编号有误", "请从我的订单打开详情。");
        }
        var details = orders.detail(customer.userId(), orderId);
        if (details == null) {
            return OrderErrorHandler.orderUnavailable();
        }
        var page = new ModelAndView("ViewOrder").addObject("details", details);
        String paymentNotice = resolvePaymentNotice(request, details.order().status());
        if (paymentNotice != null) {
            page.addObject("paymentNotice", paymentNotice);
        }
        return page;
    }

    private static String resolvePaymentNotice(HttpServletRequest request, OrderStatus status) {
        Map<String, ?> flash = RequestContextUtils.getInputFlashMap(request);
        if (flash == null) {
            return null;
        }
        Object raw = flash.get(OrderPaymentController.PAYMENT_RESULT_FLASH);
        if (!(raw instanceof PaymentResult result)) {
            return null;
        }
        // 仅在数据库当前状态与一次性提示语义一致时展示，防止过时提示误导
        return switch (result) {
            case FAILED -> status == OrderStatus.PENDING_PAYMENT
                    ? "模拟支付失败，订单仍为待支付，可重新支付或取消。" : null;
            case PAID -> status == OrderStatus.PAID
                    ? "模拟支付成功，订单已转为待发货。" : null;
            case ALREADY_PAID -> status == OrderStatus.PAID
                    ? "支付已处理，已保留首次支付凭证与时间。" : null;
        };
    }

    @PostMapping(CANCEL_PATH)
    public ModelAndView cancelOrder(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long orderId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("orderId")).orElse(0);
        if (orderId == 0) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "订单编号有误", "请从我的订单打开详情。");
        }
        cancellation.cancel(customer.userId(), orderId);
        var redirect = new RedirectView(DETAIL_PATH + "?id=" + orderId, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return new ModelAndView(redirect);
    }
}
