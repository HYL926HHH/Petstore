package com.mypetstore.catalog;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

import com.mypetstore.catalog.CategoryQuery.ProductType;
import com.mypetstore.catalog.CategoryQuery.Sort;

import static com.mypetstore.catalog.CatalogRequestException.Reason.INVALID_PARAMETER;

@Controller
public class CategoryController {
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern EDGE_SPACE = Pattern.compile("^\\s+|\\s+$", Pattern.UNICODE_CHARACTER_CLASS);

    private final CatalogService catalog;

    public CategoryController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/category")
    public String showCategory(@RequestParam(name = "categoryId", required = false) String categoryId,
                               @RequestParam(name = "productType", required = false) String productType,
                               @RequestParam(name = "keyword", required = false) String keyword,
                               @RequestParam(name = "sort", required = false) String sort,
                               @RequestParam(name = "page", required = false) String page,
                               @RequestParam(name = "pageSize", required = false) String pageSize,
                               Model model) {
        CategoryQuery input = new CategoryQuery(
                categoryId(categoryId), enumValue(productType, ProductType.ALL, "productType"),
                keyword(keyword), enumValue(sort, Sort.DEFAULT, "sort"),
                Math.max(1, integer(page, 1, "page")), pageSize(pageSize));
        CategoryPage results = catalog.browse(input);
        CategoryQuery current = results.query();
        model.addAttribute("results", results);
        model.addAttribute("allCategories", link(current, null, 1));
        model.addAttribute("categoryLinks", results.roots().stream()
                .map(category -> new CategoryLink(category.name(), link(current, category.id(), 1),
                        Objects.equals(category.id(), results.rootId())))
                .toList());

        if (results.beyondLastPage()) {
            model.addAttribute("validPage", link(current, current.categoryId(), Math.max(1, results.pageCount())));
        } else {
            if (current.page() > 1) {
                model.addAttribute("previousPage", link(current, current.categoryId(), current.page() - 1L));
            }
            if (current.page() < results.pageCount() && current.page() < Integer.MAX_VALUE) {
                model.addAttribute("nextPage", link(current, current.categoryId(), current.page() + 1L));
            }
        }
        return "Category";
    }

    private static String link(CategoryQuery query, Long categoryId, long page) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromPath("/category");
        if (categoryId != null) {
            uri.queryParam("categoryId", categoryId);
        }
        uri.queryParam("productType", query.productType());
        if (!query.keyword().isEmpty()) {
            uri.queryParam("keyword", "{keyword}");
        }
        return uri.queryParam("sort", query.sort())
                .queryParam("page", page)
                .queryParam("pageSize", query.pageSize())
                .encode().buildAndExpand(Map.of("keyword", query.keyword())).toUriString();
    }

    private static Long categoryId(String value) {
        if (value == null) {
            return null;
        }
        try {
            if (INTEGER.matcher(value).matches()) {
                return Long.parseLong(value);
            }
        } catch (NumberFormatException ignored) {
            // An out-of-range BIGINT gets the same field-specific reply.
        }
        throw invalid("分类编号（categoryId）必须是有效整数。");
    }

    private static String keyword(String value) {
        String cleaned = value == null ? "" : EDGE_SPACE.matcher(value).replaceAll("");
        if (cleaned.codePointCount(0, cleaned.length()) > 120) {
            throw invalid("搜索关键词（keyword）最多120个字符。");
        }
        return cleaned;
    }

    private static <E extends Enum<E>> E enumValue(String value, E fallback, String field) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), value);
        } catch (IllegalArgumentException ignored) {
            throw invalid(field + " 的取值不受支持。");
        }
    }

    private static int integer(String value, int fallback, String field) {
        if (value == null) {
            return fallback;
        }
        try {
            if (INTEGER.matcher(value).matches()) {
                return Integer.parseInt(value);
            }
        } catch (NumberFormatException ignored) {
            // An out-of-range int gets the same field-specific reply.
        }
        throw invalid(field + " 必须是有效整数。");
    }

    private static int pageSize(String value) {
        int size = integer(value, 6, "pageSize");
        if (size < 1 || size > 50) {
            throw invalid("每页数量（pageSize）必须在1—50之间。");
        }
        return size;
    }

    private static CatalogRequestException invalid(String message) {
        return new CatalogRequestException(INVALID_PARAMETER, message);
    }

    public record CategoryLink(String name, String url, boolean active) {
    }
}
