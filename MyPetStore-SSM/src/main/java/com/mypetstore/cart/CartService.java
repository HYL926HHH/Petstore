package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;

import com.mypetstore.cart.CartView.Availability;
import com.mypetstore.catalog.CatalogImageResolver;

@Service
public class CartService {
    private final CartMapper carts;
    private final CatalogImageResolver images;

    public CartService(CartMapper carts, CatalogImageResolver images) {
        this.carts = carts;
        this.images = images;
    }

    public CartView loadCart(long userId) {
        List<CartView.Line> lines = carts.selectItems(userId).stream().map(this::toLine).toList();
        long totalQuantity = lines.stream().mapToLong(CartView.Line::quantity).sum();
        BigDecimal validTotal = lines.stream().filter(CartView.Line::available)
                .map(CartView.Line::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartView(lines, totalQuantity, validTotal);
    }

    public long countQuantity(long userId) {
        return carts.sumQuantity(userId);
    }

    private CartView.Line toLine(CartItemRow row) {
        BigDecimal subtotal = row.price().multiply(BigDecimal.valueOf(row.quantity()));
        return new CartView.Line(row.itemId(), row.productId(), row.quantity(), row.name(),
                images.resolve(row.coverImage()), row.price(), row.stock(), subtotal, availability(row));
    }

    private static Availability availability(CartItemRow row) {
        if (!"ON_SALE".equals(row.status())) {
            return Availability.OFF_SHELF;
        }
        if (row.stock() == 0) {
            return Availability.SOLD_OUT;
        }
        if (row.stock() < row.quantity()) {
            return Availability.INSUFFICIENT_STOCK;
        }
        return Availability.AVAILABLE;
    }
}
