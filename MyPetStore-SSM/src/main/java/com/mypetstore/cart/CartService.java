package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartView.Availability;
import com.mypetstore.catalog.CatalogImageResolver;

import static com.mypetstore.cart.CartOperationException.Reason.BUSINESS_RULE;
import static com.mypetstore.cart.CartOperationException.Reason.INVALID_INPUT;

@Service
public class CartService {
    private static final int MAX_QUANTITY = 99;
    private static final int MAX_PRODUCTS = 20;
    private static final String ON_SALE = "ON_SALE";

    private final CartMapper carts;
    private final CatalogImageResolver images;
    private final UserAuthService accounts;

    public CartService(CartMapper carts, CatalogImageResolver images, UserAuthService accounts) {
        this.carts = carts;
        this.images = images;
        this.accounts = accounts;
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

    @Transactional
    public void add(long userId, long productId, long quantity) {
        accounts.lockActiveCustomer(userId);
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new CartOperationException(INVALID_INPUT, "数量必须是 1–99 的整数。");
        }

        CartProductStateRow product = carts.selectProductForShare(productId);
        if (product == null || !ON_SALE.equals(product.status())) {
            throw new CartOperationException(BUSINESS_RULE, "商品不存在或已下架。");
        }
        CartItemStateRow existing = carts.selectItemForProduct(userId, productId);
        int total = (int) quantity + (existing == null ? 0 : existing.quantity());
        if (total > MAX_QUANTITY) {
            throw new CartOperationException(BUSINESS_RULE, "同一种商品在购物车中最多 99 件。");
        }
        if (total > product.stock()) {
            throw new CartOperationException(BUSINESS_RULE, "库存不足，无法加入该数量的商品。");
        }
        if (existing == null && carts.countItems(userId) >= MAX_PRODUCTS) {
            throw new CartOperationException(BUSINESS_RULE, "购物车最多 20 种商品。");
        }

        int affected = existing == null ? carts.insertItem(userId, productId, total)
                : carts.updateQuantity(userId, existing.itemId(), existing.version(), total);
        if (affected != 1) {
            throw new IllegalStateException("购物车写入影响行数异常");
        }
    }

    private CartView.Line toLine(CartItemRow row) {
        BigDecimal subtotal = row.price().multiply(BigDecimal.valueOf(row.quantity()));
        return new CartView.Line(row.itemId(), row.productId(), row.quantity(), row.name(),
                images.resolve(row.coverImage()), row.price(), row.stock(), subtotal, availability(row));
    }

    private static Availability availability(CartItemRow row) {
        if (!ON_SALE.equals(row.status())) {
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
