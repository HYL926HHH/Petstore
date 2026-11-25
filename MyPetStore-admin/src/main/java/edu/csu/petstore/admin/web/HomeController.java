package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.dashboard.DashboardService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

@Controller
public class HomeController {

    private static final Map<String, String> SECTIONS = Map.of(
            "category", "分类管理",
            "product", "商品管理",
            "order", "订单发货",
            "stock", "库存补货",
            "user", "用户账号"
    );

    private final DashboardService dashboardService;

    public HomeController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/")
    public String home(Model model) {
        model.addAttribute("dashboard", dashboardService.load());
        model.addAttribute("active", "home");
        return "home";
    }

    @GetMapping("/manage/{code}")
    public String section(@PathVariable String code, Model model) {
        if ("revenue".equals(code)) {
            model.addAttribute("revenue", dashboardService.revenue());
            model.addAttribute("sectionTitle", "营收统计");
            model.addAttribute("active", "revenue");
            return "home";
        }
        String title = SECTIONS.get(code);
        if (title == null) {
            return "redirect:/";
        }
        model.addAttribute("sectionTitle", title);
        model.addAttribute("active", code);
        return "home";
    }
}
