package com.mypetstore.catalog;

import java.math.BigDecimal;

public record CatalogCard(Long id, String name, String summary, String imagePath, BigDecimal price, int stock) {
}
