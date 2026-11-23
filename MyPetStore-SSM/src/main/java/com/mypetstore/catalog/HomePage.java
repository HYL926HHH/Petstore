package com.mypetstore.catalog;

import java.math.BigDecimal;
import java.util.List;

public record HomePage(List<CategoryGroup> categories, List<Card> newest, List<Card> featured) {
    public record CategoryGroup(Long id, String name, List<CategoryRow> children) {
    }

    public record Card(Long id, String name, String summary, String imagePath, BigDecimal price, int stock) {
    }
}
