package com.mypetstore.order;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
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
        return new ModelAndView("ViewOrder").addObject("details", details);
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
