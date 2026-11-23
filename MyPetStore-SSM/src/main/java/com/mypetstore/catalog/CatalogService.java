package com.mypetstore.catalog;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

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

    private List<HomePage.Card> cards(List<CatalogProductRow> rows) {
        return rows.stream()
                .map(row -> new HomePage.Card(row.id(), row.name(), row.summary(),
                        images.resolve(row.coverImage()), row.price(), row.stock()))
                .toList();
    }
}
