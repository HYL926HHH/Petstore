package com.mypetstore.order;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.mypetstore.order.OrderCancellationRejected.Reason.ORDER_UNAVAILABLE;
import static com.mypetstore.order.OrderCancellationRejected.Reason.STATE_CONFLICT;
import static com.mypetstore.order.OrderCancellationRejected.Reason.STOCK_OVERFLOW;

@Service
public class OrderCancellationService {
    private final OrderMapper orders;
    private final OrderProductMapper products;
    private final Clock clock;

    public OrderCancellationService(OrderMapper orders, OrderProductMapper products, Clock clock) {
        this.orders = orders;
        this.products = products;
        this.clock = clock;
    }

    @Transactional
    public void cancel(long userId, long orderId) {
        var order = orders.lockOwnedOrder(userId, orderId);
        if (order == null) {
            throw new OrderCancellationRejected(ORDER_UNAVAILABLE);
        }
        if (order.status() == OrderStatus.CANCELLED) {
            return;
        }
        if (order.status() != OrderStatus.PENDING_PAYMENT) {
            throw new OrderCancellationRejected(STATE_CONFLICT);
        }

        var items = orders.selectOwnedItems(userId, orderId);
        if (items.isEmpty()) {
            throw new IllegalStateException("订单缺少商品明细");
        }
        var stockReturns = lockStockForReturn(items);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime cancelledAt = now.isBefore(order.createdAt()) ? order.createdAt() : now;
        requireOne(orders.cancelPendingOrder(userId, orderId, cancelledAt));
        for (StockReturn item : stockReturns) {
            requireOne(products.restoreStock(item.productId(), item.version(), item.quantity()));
        }
    }

    private List<StockReturn> lockStockForReturn(List<OrderMapper.Item> items) {
        var sorted = items.stream().sorted(Comparator.comparingLong(OrderMapper.Item::productId)).toList();
        List<StockReturn> result = new ArrayList<>(sorted.size());
        for (OrderMapper.Item item : sorted) {
            var product = products.lockProduct(item.productId());
            if (product == null) {
                throw new IllegalStateException("订单明细引用的商品不存在");
            }
            if ((long) product.stock() + item.quantity() > Integer.MAX_VALUE) {
                throw new OrderCancellationRejected(STOCK_OVERFLOW);
            }
            result.add(new StockReturn(product.id(), product.version(), item.quantity()));
        }
        return result;
    }

    private static void requireOne(int affected) {
        if (affected != 1) {
            throw new IllegalStateException("取消订单写入行数异常");
        }
    }

    private record StockReturn(long productId, long version, int quantity) {
    }
}
