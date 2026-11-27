package com.mypetstore.order;

import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.view.RedirectView;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.web.DecimalFormInput;

import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.PAYMENT_PATH;

@Controller
public class OrderPaymentController {
    static final String PAYMENT_RESULT_FLASH = "paymentResult";
    private final OrderPaymentService payments;

    public OrderPaymentController(OrderPaymentService payments) {
        this.payments = payments;
    }

    @GetMapping(PAYMENT_PATH)
    public ModelAndView showPayment(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long orderId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("id")).orElse(0);
        if (orderId == 0) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "订单编号有误", "请从我的订单打开详情。");
        }
        var order = payments.loadForPayment(customer.userId(), orderId);
        return new ModelAndView("Payment").addObject("order", order);
    }

    @PostMapping(PAYMENT_PATH)
    public ModelAndView submitPayment(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request,
                                      RedirectAttributes redirectAttributes) {
        long orderId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("orderId")).orElse(0);
        if (orderId == 0) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "订单编号有误", "请从我的订单打开详情。");
        }
        var outcome = PaymentOutcome.parse(request.getParameterValues("outcome"));
        if (outcome.isEmpty()) {
            return OrderErrorHandler.orderError(HttpStatus.BAD_REQUEST, "模拟支付动作有误",
                    "请从模拟支付页面选择模拟支付成功或模拟支付失败。");
        }
        PaymentResult result = payments.submit(customer.userId(), orderId, outcome.get());
        String noticeToken = UUID.randomUUID().toString().replace("-", "");
        redirectAttributes.addFlashAttribute(PAYMENT_RESULT_FLASH, result);
        var redirect = new RedirectView(DETAIL_PATH + "?id=" + orderId + "&notice=" + noticeToken, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return new ModelAndView(redirect);
    }
}
