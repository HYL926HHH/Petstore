package com.mypetstore.catalog;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {
    private final CatalogService catalog;

    public HomeController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/main")
    public String showHome(Model model) {
        model.addAttribute("home", catalog.loadHome());
        return "Main";
    }
}
