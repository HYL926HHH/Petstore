package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.order.OrderAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class OrderAdminController {

    private final OrderAdminService orderAdminService;

    public OrderAdminController(OrderAdminService orderAdminService) {
        this.orderAdminService = orderAdminService;
    }

    @PostMapping("/manage/order/ship")
    public String ship(@RequestParam(required = false) String orderNo, RedirectAttributes redirectAttributes) {
        String error = orderAdminService.ship(orderNo);
        if (error != null) {
            redirectAttributes.addFlashAttribute("orderError", error);
        } else {
            redirectAttributes.addFlashAttribute("orderNotice", "订单已发货");
        }
        return "redirect:/manage/order";
    }
}
