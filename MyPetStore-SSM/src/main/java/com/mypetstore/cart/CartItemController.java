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
import static com.mypetstore.cart.CartRouteConfiguration.REMOVE_ITEM_PATH;
import static com.mypetstore.cart.CartRouteConfiguration.UPDATE_ITEM_PATH;

@Controller
public class CartItemController {
    private final CartService carts;

    public CartItemController(CartService carts) {
        this.carts = carts;
    }

    @PostMapping(ADD_ITEM_PATH)
    public RedirectView addItem(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long productId = positiveId(request, "productId", "商品编号有误，请重新打开商品详情。");
        carts.add(customer.userId(), productId, quantity(request));
        return seeOther("/cart#cart-product-" + productId);
    }

    @PostMapping(UPDATE_ITEM_PATH)
    public RedirectView updateItem(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long itemId = positiveId(request, "itemId", "购物车条目编号有误，请刷新后重试。");
        carts.update(customer.userId(), itemId, quantity(request), version(request));
        return seeOther("/cart");
    }

    @PostMapping(REMOVE_ITEM_PATH)
    public RedirectView removeItem(@AuthenticationPrincipal CustomerIdentity customer, HttpServletRequest request) {
        long itemId = positiveId(request, "itemId", "购物车条目编号有误，请刷新后重试。");
        carts.remove(customer.userId(), itemId, version(request));
        return seeOther("/cart");
    }

    private static long positiveId(HttpServletRequest request, String field, String message) {
        long id = DecimalFormInput.parseNonNegativeLong(request.getParameterValues(field)).orElse(0);
        if (id == 0) {
            throw new CartOperationException(INVALID_INPUT, message);
        }
        return id;
    }

    private static int quantity(HttpServletRequest request) {
        return CartService.requireQuantity(DecimalFormInput.parseNonNegativeLong(request.getParameterValues("quantity"))
                .orElse(0));
    }

    private static long version(HttpServletRequest request) {
        return DecimalFormInput.parseNonNegativeLong(request.getParameterValues("version"))
                .orElseThrow(() -> new CartOperationException(INVALID_INPUT, "购物车条目版本有误，请刷新后重试。"));
    }

    private static RedirectView seeOther(String path) {
        RedirectView redirect = new RedirectView(path, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        redirect.setExposeModelAttributes(false);
        return redirect;
    }
}
