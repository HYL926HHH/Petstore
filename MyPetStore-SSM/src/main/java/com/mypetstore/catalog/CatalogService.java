package com.mypetstore.catalog;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.catalog.CategoryQuery.ProductType;

import static com.mypetstore.catalog.CatalogRequestException.Reason.CATEGORY_UNAVAILABLE;
import static com.mypetstore.catalog.CatalogRequestException.Reason.PRODUCT_UNAVAILABLE;

@Service
public class CatalogService {
    private static final String ON_SALE = "ON_SALE";

    private final CategoryMapper categories;
    private final CatalogProductMapper products;
    private final CatalogImageResolver images;

    public CatalogService(CategoryMapper categories, CatalogProductMapper products, CatalogImageResolver images) {
        this.categories = categories;
        this.products = products;
        this.images = images;
    }

    public HomePage loadHome() {
        List<CategoryRow> rows = categories.selectNavigationRows();
        Map<Long, List<CategoryRow>> childrenByParent = rows.stream()
                .filter(row -> row.parentId() != null)
                .collect(Collectors.groupingBy(CategoryRow::parentId));
        List<HomePage.CategoryGroup> navigation = rows.stream()
                .filter(row -> row.parentId() == null)
                .map(root -> new HomePage.CategoryGroup(root.id(), root.name(),
                        List.copyOf(childrenByParent.getOrDefault(root.id(), List.of()))))
                .toList();

        return new HomePage(navigation, cards(products.selectNewestOnSale(ON_SALE)),
                cards(products.selectFeaturedOnSale(ON_SALE)));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CategoryPage browse(CategoryQuery query) {
        List<CategoryRow> rows = categories.selectNavigationRows();
        List<CategoryRow> roots = rows.stream().filter(row -> row.parentId() == null).toList();
        Map<Long, CategoryRow> rootsById = roots.stream()
                .collect(Collectors.toMap(CategoryRow::id, Function.identity()));

        CategoryRow selected = query.categoryId() == null ? null : rows.stream()
                .filter(row -> row.id().equals(query.categoryId()))
                .findFirst().orElseThrow(CatalogService::unavailableCategory);
        CategoryRow child = selected != null && selected.parentId() != null ? selected : null;
        CategoryRow root = child == null ? selected : rootsById.get(child.parentId());
        ProductType type = query.productType();
        if (child != null) {
            if (root == null) {
                throw unavailableCategory();
            }
            ProductType childType = typeOf(child, root);
            if (type == ProductType.ALL) {
                type = childType;
            } else if (type != childType) {
                child = null;
            }
        }

        Long effectiveId = child != null ? child.id() : root == null ? null : root.id();
        CategoryQuery effective = query.withCategoryAndType(effectiveId, type);
        List<Long> categoryIds = allowedCategories(rows, rootsById, root, child, type);
        CatalogProductFilter filter = new CatalogProductFilter(
                ON_SALE, categoryIds, namePattern(effective.keyword()), effective.sort());
        long total = products.countCatalog(filter);
        List<CatalogCard> page = effective.offset() < total
                ? cards(products.selectCatalog(filter, effective.offset(), effective.pageSize())) : List.of();
        return new CategoryPage(effective, roots, root, child, page, total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProductDetailPage loadProduct(long id) {
        ProductDetailRow product = products.selectDetail(id, ON_SALE);
        if (product == null) {
            throw new CatalogRequestException(PRODUCT_UNAVAILABLE, "商品不存在或已下架。");
        }
        if (product.rootId() == null) {
            throw new IllegalStateException("商品的两级分类路径不完整。");
        }

        ProductDetailPage.Image cover = new ProductDetailPage.Image(
                null, images.resolve(product.coverImage()), product.name() + "封面");
        List<ProductDetailPage.Image> gallery = products.selectGallery(id).stream()
                .map(row -> new ProductDetailPage.Image(row.id(), images.resolve(row.imagePath()),
                        row.altText() == null || row.altText().isBlank() ? product.name() + "相册图片" : row.altText()))
                .toList();
        return new ProductDetailPage(product, cover, gallery);
    }

    private static List<Long> allowedCategories(List<CategoryRow> rows, Map<Long, CategoryRow> roots,
                                                CategoryRow root, CategoryRow child, ProductType type) {
        if (child != null) {
            return List.of(child.id());
        }
        if (root == null && type == ProductType.ALL) {
            return null;
        }
        return rows.stream().filter(row -> row.parentId() != null)
                .filter(row -> root == null || root.id().equals(row.parentId()))
                .filter(row -> type == ProductType.ALL || typeOf(row, roots.get(row.parentId())) == type)
                .map(CategoryRow::id)
                .toList();
    }

    private static ProductType typeOf(CategoryRow child, CategoryRow root) {
        if (root != null) {
            if (child.code().equals(root.code() + "_PETS")) {
                return ProductType.PETS;
            }
            if (child.code().equals(root.code() + "_SUPPLIES")) {
                return ProductType.SUPPLIES;
            }
        }
        return ProductType.ALL;
    }

    private static String namePattern(String keyword) {
        if (keyword.isEmpty()) {
            return null;
        }
        return "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static CatalogRequestException unavailableCategory() {
        return new CatalogRequestException(CATEGORY_UNAVAILABLE, "该分类不存在或不可用。");
    }

    private List<CatalogCard> cards(List<CatalogProductRow> rows) {
        return rows.stream()
                .map(row -> new CatalogCard(row.id(), row.name(), row.summary(),
                        images.resolve(row.coverImage()), row.price(), row.stock()))
                .toList();
    }
}
