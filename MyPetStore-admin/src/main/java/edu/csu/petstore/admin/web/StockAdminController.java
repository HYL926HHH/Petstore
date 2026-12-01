package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.stock.StockAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StockAdminController {

    private final StockAdminService stockAdminService;

    public StockAdminController(StockAdminService stockAdminService) {
        this.stockAdminService = stockAdminService;
    }

    @PostMapping("/manage/stock")
    public String restock(@RequestParam(required = false) Long productId,
                          @RequestParam(required = false) String version,
                          @RequestParam(required = false) String quantity,
                          RedirectAttributes redirectAttributes) {
        String error = stockAdminService.restock(productId, version, quantity);
        if (error != null) {
            redirectAttributes.addFlashAttribute("stockError", error);
        } else {
            redirectAttributes.addFlashAttribute("stockNotice", "库存已补上");
        }
        return "redirect:/manage/stock";
    }
}
