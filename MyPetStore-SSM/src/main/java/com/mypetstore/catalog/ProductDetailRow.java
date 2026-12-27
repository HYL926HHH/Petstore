package com.mypetstore.catalog;

import java.math.BigDecimal;

public record ProductDetailRow(Long id, String sku, String name, String summary, String description,
                               String coverImage, BigDecimal price, int stock, Long rootId, String rootName,
                               Long childId, String childName, String ageText, String temperament,
                               Boolean vaccinated, BigDecimal weightKg) {
}
