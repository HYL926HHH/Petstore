package com.mypetstore.auth;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.mypetstore.cart.CartController;
import com.mypetstore.cart.CartService;
import com.mypetstore.catalog.CategoryController;
import com.mypetstore.catalog.HomeController;
import com.mypetstore.catalog.ProductDetailController;

@ControllerAdvice(assignableTypes = {
        HomeController.class, CategoryController.class, ProductDetailController.class, CartController.class
})
class CustomerNavigationAdvice {
    private final LoginReturnTargets returnTargets;
    private final CartService carts;

    CustomerNavigationAdvice(LoginReturnTargets returnTargets, CartService carts) {
        this.returnTargets = returnTargets;
        this.carts = carts;
    }

    @ModelAttribute
    void accountNavigation(HttpServletRequest request, @AuthenticationPrincipal CustomerIdentity customer, Model model) {
        Object displayName = request.getAttribute(CustomerAccessFilter.DISPLAY_NAME);
        model.addAttribute("customerDisplayName", displayName);
        model.addAttribute("loginReturnTo", returnTargets.currentPublicTarget(request));
        if (!"/cart".equals(LoginReturnTargets.appPath(request))) {
            long quantity = customer != null && displayName != null ? carts.countQuantity(customer.userId()) : 0;
            model.addAttribute("cartQuantity", quantity);
        }
    }
}
