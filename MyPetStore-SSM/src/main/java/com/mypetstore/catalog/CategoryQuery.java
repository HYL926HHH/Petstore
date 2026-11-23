package com.mypetstore.catalog;

public record CategoryQuery(Long categoryId, ProductType productType, String keyword, Sort sort,
                            int page, int pageSize) {
    public enum ProductType {
        ALL, PETS, SUPPLIES
    }

    public enum Sort {
        DEFAULT, PRICE_ASC, PRICE_DESC, NEWEST
    }

    CategoryQuery withCategoryAndType(Long categoryId, ProductType productType) {
        return new CategoryQuery(categoryId, productType, keyword, sort, page, pageSize);
    }

    long offset() {
        return (page - 1L) * pageSize;
    }
}
