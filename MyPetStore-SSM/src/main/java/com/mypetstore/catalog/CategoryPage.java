package com.mypetstore.catalog;

import java.util.List;

public record CategoryPage(CategoryQuery query, List<CategoryRow> roots, CategoryRow root, CategoryRow child,
                           List<CatalogCard> cards, long total) {
    public String title() {
        if (root == null) {
            return "全部商品";
        }
        return child == null ? root.name() : root.name() + " / " + child.name();
    }

    public Long rootId() {
        return root == null ? null : root.id();
    }

    public Long filterCategoryId() {
        // A recognized type has a unique child under this parent. Submitting "全部"
        // restores the whole parent, while an untyped child stays directly selectable.
        if (child != null && query.productType() == CategoryQuery.ProductType.ALL) {
            return child.id();
        }
        return rootId();
    }

    public long pageCount() {
        return total == 0 ? 0 : 1 + (total - 1) / query.pageSize();
    }

    public boolean beyondLastPage() {
        return query.page() > Math.max(1, pageCount());
    }

    public long firstRecord() {
        return cards.isEmpty() ? 0 : query.offset() + 1;
    }

    public long lastRecord() {
        return cards.isEmpty() ? 0 : query.offset() + cards.size();
    }
}
