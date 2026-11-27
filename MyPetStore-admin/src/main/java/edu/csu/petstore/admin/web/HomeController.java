package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.category.CategoryBoardService;
import edu.csu.petstore.admin.dashboard.DashboardService;
import edu.csu.petstore.admin.order.OrderAdminService;
import edu.csu.petstore.admin.product.ProductAdminService;
import edu.csu.petstore.admin.stock.StockAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Map;

@Controller
public class HomeController {

    private static final Map<String, String> SECTIONS = Map.of(
            "category", "分类管理",
            "product", "宠物管理",
            "order", "订单发货",
            "stock", "库存补货",
            "user", "用户账号"
    );

    private final DashboardService dashboardService;
    private final CategoryBoardService categoryBoardService;
    private final ProductAdminService productAdminService;
    private final OrderAdminService orderAdminService;
    private final StockAdminService stockAdminService;

    public HomeController(DashboardService dashboardService,
                          CategoryBoardService categoryBoardService,
                          ProductAdminService productAdminService,
                          OrderAdminService orderAdminService,
                          StockAdminService stockAdminService) {
        this.dashboardService = dashboardService;
        this.categoryBoardService = categoryBoardService;
        this.productAdminService = productAdminService;
        this.orderAdminService = orderAdminService;
        this.stockAdminService = stockAdminService;
    }

    @GetMapping("/")
    public String home(Model model) {
        model.addAttribute("dashboard", dashboardService.load());
        model.addAttribute("active", "home");
        return "home";
    }

    @GetMapping("/manage/{code}")
    public String section(@PathVariable String code, Model model) {
        if ("product".equals(code)) {
            model.addAttribute("catalog", productAdminService.load());
            model.addAttribute("sectionTitle", "宠物管理");
            model.addAttribute("active", "product");
            return "home";
        }
        if ("category".equals(code)) {
            model.addAttribute("groups", categoryBoardService.load());
            model.addAttribute("sectionTitle", "分类管理");
            model.addAttribute("active", "category");
            return "home";
        }
        if ("order".equals(code)) {
            model.addAttribute("shipments", orderAdminService.load());
            model.addAttribute("sectionTitle", "订单发货");
            model.addAttribute("active", "order");
            return "home";
        }
        if ("stock".equals(code)) {
            model.addAttribute("stockBoard", stockAdminService.load());
            model.addAttribute("sectionTitle", "库存补货");
            model.addAttribute("active", "stock");
            return "home";
        }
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
