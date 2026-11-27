package com.mypetstore.order;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.catalog.CatalogImageResolver;

@Service
public class OrderQueryService {
    private final OrderMapper orders;
    private final CatalogImageResolver images;

    public OrderQueryService(OrderMapper orders, CatalogImageResolver images) {
        this.orders = orders;
        this.images = images;
    }

    @Transactional(readOnly = true)
    public Page list(long userId, OrderListQuery query) {
        long total = orders.countOwnedOrders(userId, query);
        var rows = query.offset() < total ? orders.selectOwnedOrders(userId, query, query.offset())
                : List.<OrderMapper.Summary>of();
        return new Page(query, total, rows);
    }

    @Transactional(readOnly = true)
    public Details detail(long userId, long orderId) {
        OrderMapper.Detail order = orders.selectOwnedOrder(userId, orderId);
        if (order == null) {
            return null;
        }
        var lines = orders.selectOwnedItems(userId, orderId).stream()
                .map(item -> new Line(item, images.resolve(item.coverImage())))
                .toList();
        return new Details(order, lines);
    }

    public record Page(OrderListQuery query, long total, List<OrderMapper.Summary> rows) {
        public long lastPage() {
            return total == 0 ? 1 : Math.min(Integer.MAX_VALUE, (total - 1) / query.pageSize() + 1);
        }
    }

    public record Details(OrderMapper.Detail order, List<Line> lines) {
    }

    public record Line(OrderMapper.Item item, String imagePath) {
    }
}
