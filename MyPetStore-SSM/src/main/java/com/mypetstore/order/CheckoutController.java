package com.mypetstore.order;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

import com.mypetstore.auth.CustomerIdentity;

import static com.mypetstore.order.OrderRouteConfiguration.CHECKOUT_PATH;

@Controller
public class CheckoutController {
    private final CheckoutService checkout;

    public CheckoutController(CheckoutService checkout) {
        this.checkout = checkout;
    }

    @GetMapping(CHECKOUT_PATH)
    public ModelAndView showCheckout(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long userId = customer.userId();
        var confirmations = new CheckoutSessionConfirmations(request.getSession(false));
        var previous = confirmations.current(userId);
        var current = checkout.prepare(userId);
        var page = new ModelAndView("Checkout");
        page.addObject("checkout", current);
        page.addObject("cartQuantity", current.totalQuantity());

        if (current.confirmation() == null) {
            confirmations.clearIfCurrent(userId, previous == null ? null : previous.id());
            page.setStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        } else {
            page.addObject("confirmationId", confirmations.replace(current.confirmation()));
        }
        return page;
    }
}
