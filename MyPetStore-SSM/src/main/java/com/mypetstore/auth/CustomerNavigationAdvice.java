package com.mypetstore.auth;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.mypetstore.catalog.CategoryController;
import com.mypetstore.catalog.HomeController;
import com.mypetstore.catalog.ProductDetailController;

@ControllerAdvice(assignableTypes = {HomeController.class, CategoryController.class, ProductDetailController.class})
class CustomerNavigationAdvice {
    private final LoginReturnTargets returnTargets;

    CustomerNavigationAdvice(LoginReturnTargets returnTargets) {
        this.returnTargets = returnTargets;
    }

    @ModelAttribute
    void accountNavigation(HttpServletRequest request, Model model) {
        model.addAttribute("customerDisplayName", request.getAttribute(CustomerAccessFilter.DISPLAY_NAME));
        model.addAttribute("loginReturnTo", returnTargets.currentPublicTarget(request));
    }
}
