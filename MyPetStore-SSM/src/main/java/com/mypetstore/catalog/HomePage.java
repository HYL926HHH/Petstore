package com.mypetstore.catalog;

import java.util.List;

public record HomePage(List<CategoryGroup> categories, List<CatalogCard> newest, List<CatalogCard> featured) {
    public record CategoryGroup(Long id, String name, List<CategoryRow> children) {
    }
}
