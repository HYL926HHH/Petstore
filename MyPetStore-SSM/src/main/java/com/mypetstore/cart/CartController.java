package com.mypetstore.cart;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import com.mypetstore.auth.CustomerIdentity;

@Controller
public class CartController {
    private final CartService carts;

    public CartController(CartService carts) {
        this.carts = carts;
    }

    @GetMapping("/cart")
    public String showCart(@AuthenticationPrincipal CustomerIdentity customer, Model model) {
        CartView cart = carts.loadCart(customer.userId());
        model.addAttribute("cart", cart);
        model.addAttribute("cartQuantity", cart.totalQuantity());
        return "Cart";
    }
}
