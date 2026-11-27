package edu.csu.petstore.admin.web;

import edu.csu.petstore.admin.product.ProductAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ProductAdminController {

    private final ProductAdminService productAdminService;

    public ProductAdminController(ProductAdminService productAdminService) {
        this.productAdminService = productAdminService;
    }

    @PostMapping("/manage/product")
    public String create(@RequestParam(required = false) Long categoryId,
                         @RequestParam(required = false) String name,
                         @RequestParam(required = false) String intro,
                         @RequestParam(required = false) String age,
                         @RequestParam(required = false) String temperament,
                         @RequestParam(required = false) String vaccinated,
                         @RequestParam(required = false) String weight,
                         @RequestParam(required = false) String price,
                         @RequestParam(required = false) String stock,
                         @RequestParam(required = false) MultipartFile photo,
                         RedirectAttributes redirectAttributes) {
        String error = productAdminService.create(
                categoryId, name, intro, age, temperament, vaccinated, weight, price, stock, photo);
        if (error != null) {
            redirectAttributes.addFlashAttribute("productError", error);
        } else {
            redirectAttributes.addFlashAttribute("productNotice", "宠物已添加");
        }
        return "redirect:/manage/product";
    }
}
