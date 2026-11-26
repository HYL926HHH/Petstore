package com.mypetstore.cart;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.view.RedirectView;

import com.mypetstore.auth.CustomerIdentity;
import com.mypetstore.web.DecimalFormInput;

import static com.mypetstore.cart.CartOperationException.Reason.INVALID_INPUT;
import static com.mypetstore.cart.CartRouteConfiguration.ADD_ITEM_PATH;

@Controller
public class CartItemController {
    private final CartService carts;

    public CartItemController(CartService carts) {
        this.carts = carts;
    }

    @PostMapping(ADD_ITEM_PATH)
    public RedirectView addItem(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long productId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("productId")).orElse(0);
        if (productId == 0) {
            throw new CartOperationException(INVALID_INPUT, "商品编号有误，请重新打开商品详情。");
        }
        long quantity = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("quantity"))
                .orElseThrow(() -> new CartOperationException(INVALID_INPUT, "数量必须是 1–99 的整数。"));
        carts.add(customer.userId(), productId, quantity);

        RedirectView redirect = new RedirectView("/cart#cart-product-" + productId, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return redirect;
    }
}
