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
import com.mypetstore.web.TextInput;

import static com.mypetstore.order.OrderRouteConfiguration.CHECKOUT_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.CREATE_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;

@Controller
public class CheckoutController {
    static final String VALIDATED_SHIPPING = CheckoutController.class.getName() + ".shipping";
    private final CheckoutService checkout;
    private final OrderCreateService orders;

    public CheckoutController(CheckoutService checkout, OrderCreateService orders) {
        this.checkout = checkout;
        this.orders = orders;
    }

    @GetMapping(CHECKOUT_PATH)
    public ModelAndView showCheckout(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long userId = customer.userId();
        var confirmations = new CheckoutSessionConfirmations(request.getSession(false));
        var previous = confirmations.current(userId);
        return renderCheckout(userId, confirmations, previous == null ? null : previous.id(),
                null, null, HttpStatus.OK, null);
    }

    @PostMapping(CREATE_PATH)
    public ModelAndView createOrder(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        String[] ids = request.getParameterValues("confirmationId");
        if (ids == null || ids.length != 1 || TextInput.stripWhitespace(ids[0]).isEmpty()) {
            return OrderErrorHandler.checkoutError(HttpStatus.BAD_REQUEST, "结算确认无效",
                    "请重新打开结算页，核对商品后再提交订单。", readShipping(request));
        }

        long userId = customer.userId();
        String id = ids[0];
        var confirmations = new CheckoutSessionConfirmations(request.getSession(false));
        var stored = confirmations.current(userId);
        if (stored == null || !stored.id().equals(id)) {
            return renderCheckout(userId, confirmations, id, null, readShipping(request), HttpStatus.CONFLICT,
                    "本次结算确认已失效，请重新确认后再提交。");
        }

        var shipping = readShipping(request);
        ShippingInput input = shipping.input();
        if (input == null) {
            return renderCheckout(userId, confirmations, id, stored.confirmation(), shipping,
                    HttpStatus.BAD_REQUEST, "请检查收货信息。");
        }

        long orderId;
        try {
            orderId = orders.create(userId, stored.confirmation(), input);
        } catch (CheckoutConflict rejected) {
            HttpStatus status = rejected.needsConfirmation() ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_CONTENT;
            return renderCheckout(userId, confirmations, id, null, shipping, status, rejected.getMessage());
        }
        try {
            confirmations.clearIfCurrent(userId, id);
        } catch (CheckoutSessionConfirmations.Expired expired) {
            // The order is committed and the expired session already discarded its confirmation.
        }
        var redirect = new RedirectView(DETAIL_PATH + "?id=" + orderId, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return new ModelAndView(redirect);
    }

    private ModelAndView renderCheckout(long userId, CheckoutSessionConfirmations confirmations, String previousId,
                                       CheckoutConfirmation matched, ShippingInput.Validation shipping,
                                       HttpStatus status, String notice) {
        boolean blockedByTransaction = status == HttpStatus.UNPROCESSABLE_CONTENT;
        if (blockedByTransaction) {
            confirmations.clearIfCurrent(userId, previousId);
        }
        var current = checkout.prepare(userId);
        var page = new ModelAndView("Checkout");
        page.addObject("checkout", current);
        page.addObject("cartQuantity", current.totalQuantity());
        page.addObject("shipping", shipping);
        page.addObject("checkoutNotice", notice);
        if (!blockedByTransaction) {
            if (current.confirmation() == null) {
                confirmations.clearIfCurrent(userId, previousId);
                if (status == HttpStatus.OK) {
                    status = HttpStatus.UNPROCESSABLE_CONTENT;
                }
            } else {
                boolean unchanged = current.confirmation().equals(matched);
                page.addObject("confirmationId", unchanged ? previousId : confirmations.replace(current.confirmation()));
                if (status == HttpStatus.BAD_REQUEST && !unchanged) {
                    page.addObject("checkoutNotice", "购物车或价格已变化，请检查收货信息并重新确认。");
                }
            }
        }
        page.setStatus(status);
        return page;
    }

    private static ShippingInput.Validation readShipping(HttpServletRequest request) {
        var validated = ShippingInput.validate(request.getParameterValues("receiverName"),
                request.getParameterValues("receiverPhone"), request.getParameterValues("receiverAddress"));
        request.setAttribute(VALIDATED_SHIPPING, validated);
        return validated;
    }
}
