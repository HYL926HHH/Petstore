package com.mypetstore.catalog;

import java.util.List;

public record CatalogProductFilter(String status, List<Long> categoryIds, String namePattern,
                                   CategoryQuery.Sort sort) {
}
