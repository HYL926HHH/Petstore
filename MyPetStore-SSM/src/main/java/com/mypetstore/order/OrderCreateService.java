package com.mypetstore.order;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartItemStateRow;
import com.mypetstore.cart.CartMapper;

@Service
public class OrderCreateService {
    private final UserAuthService accounts;
    private final CartMapper carts;
    private final OrderProductMapper products;
    private final OrderMapper orders;
    private final Clock clock;

    public OrderCreateService(UserAuthService accounts, CartMapper carts, OrderProductMapper products,
                              OrderMapper orders, Clock clock) {
        this.accounts = accounts;
        this.carts = carts;
        this.products = products;
        this.orders = orders;
        this.clock = clock;
    }

    @Transactional
    public long create(long userId, CheckoutConfirmation confirmation, ShippingInput shipping) {
        accounts.lockActiveCustomer(userId);
        List<CartItemStateRow> actual = carts.selectCheckoutItems(userId);
        List<CartItemStateRow> expected = confirmation.lines().stream()
                .sorted(Comparator.comparingLong(CheckoutConfirmation.Line::itemId))
                .map(line -> new CartItemStateRow(line.itemId(), line.productId(), line.quantity(), line.version()))
                .toList();
        if (confirmation.userId() != userId || expected.isEmpty() || !expected.equals(actual)) {
            throw CheckoutConflict.changed();
        }

        List<LockedLine> lockedLines = lockProducts(confirmation);
        for (LockedLine line : lockedLines) {
            if (line.confirmed().unitPrice().compareTo(line.product().price()) != 0) {
                throw CheckoutConflict.changed();
            }
        }

        List<OrderMapper.Item> items = new ArrayList<>(lockedLines.size());
        BigDecimal total = BigDecimal.ZERO;
        for (LockedLine line : lockedLines) {
            OrderMapper.Item item = orderItem(line);
            items.add(item);
            total = total.add(item.lineAmount());
        }
        if (!OrderAmounts.isStorable(total)) {
            throw CheckoutConflict.unavailable("商品合计超出订单金额范围，请返回购物车处理。");
        }

        var pending = new OrderMapper.PendingOrder(userId, "PS" + UUID.randomUUID().toString().replace("-", ""),
                total, shipping, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
        requireOne(orders.insertPending(pending));
        if (pending.getId() == null || pending.getId() <= 0) {
            throw new IllegalStateException("未取得新订单主键");
        }
        long orderId = pending.getId();
        for (OrderMapper.Item item : items) {
            requireOne(orders.insertItem(orderId, item));
        }
        for (LockedLine line : lockedLines) {
            requireOne(products.deductStock(line.product().id(), line.product().version(), line.confirmed().quantity()));
        }
        for (CartItemStateRow item : actual) {
            requireOne(carts.deleteItem(userId, item.itemId(), item.version()));
        }
        return orderId;
    }

    private List<LockedLine> lockProducts(CheckoutConfirmation confirmation) {
        List<CheckoutConfirmation.Line> sorted = confirmation.lines().stream()
                .sorted(Comparator.comparingLong(CheckoutConfirmation.Line::productId))
                .toList();
        List<LockedLine> result = new ArrayList<>(sorted.size());
        for (CheckoutConfirmation.Line line : sorted) {
            var product = products.lockProduct(line.productId());
            if (product == null) {
                throw new IllegalStateException("购物车引用的商品不存在");
            }
            result.add(new LockedLine(line, product));
        }
        return result;
    }

    private static OrderMapper.Item orderItem(LockedLine line) {
        var product = line.product();
        int quantity = line.confirmed().quantity();
        BigDecimal lineAmount = product.price().multiply(BigDecimal.valueOf(quantity));
        String reason = CheckoutService.lineProblem(product.status(), product.stock(), quantity, product.price(), lineAmount);
        if (reason != null) {
            throw CheckoutConflict.unavailable("商品「" + product.name() + "」" + reason + "，请返回购物车处理。");
        }
        return new OrderMapper.Item(product.id(), product.sku(), product.name(), product.coverImage(),
                product.price(), quantity, lineAmount);
    }

    private static void requireOne(int affected) {
        if (affected != 1) {
            throw new IllegalStateException("下单写入行数异常");
        }
    }

    private record LockedLine(CheckoutConfirmation.Line confirmed, OrderProductMapper.Product product) {
    }
}
