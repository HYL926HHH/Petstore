package com.mypetstore.catalog;

import java.util.List;

public record ProductDetailPage(ProductDetailRow product, Image cover, List<Image> gallery) {
    public record Image(Long id, String path, String alt) {
    }
}
