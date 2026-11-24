package com.mypetstore.catalog;

import java.math.BigDecimal;

public record CatalogProductRow(Long id, String name, String summary, String coverImage, BigDecimal price,
                                int stock) {
}
