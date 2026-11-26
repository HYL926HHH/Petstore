package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.auth.UserAuthService;
import com.mypetstore.cart.CartView.Availability;
import com.mypetstore.cart.CartView.CheckoutEligibility;
import com.mypetstore.catalog.CatalogImageResolver;

import static com.mypetstore.cart.CartOperationException.Reason.BUSINESS_RULE;
import static com.mypetstore.cart.CartOperationException.Reason.INVALID_INPUT;
import static com.mypetstore.cart.CartOperationException.Reason.ITEM_UNAVAILABLE;
import static com.mypetstore.cart.CartOperationException.Reason.VERSION_CONFLICT;

@Service
public class CartService {
    private static final int MAX_QUANTITY = 99;
    private static final int MAX_PRODUCTS = 20;
    private static final String ON_SALE = "ON_SALE";
    private static final BigDecimal MAX_CHECKOUT_TOTAL = new BigDecimal("9999999999.99");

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
        return new CartView(lines, totalQuantity, validTotal, checkoutEligibility(lines, validTotal));
    }

    public long countQuantity(long userId) {
        return carts.sumQuantity(userId);
    }

    @Transactional
    public void add(long userId, long productId, long quantity) {
        accounts.lockActiveCustomer(userId);
        int increment = requireQuantity(quantity);

        CartProductStateRow product = requireOnSaleProduct(productId);
        CartItemStateRow existing = carts.selectItemForProduct(userId, productId);
        int total = increment + (existing == null ? 0 : existing.quantity());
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
        requireOneAffectedRow(affected);
    }

    @Transactional
    public void update(long userId, long itemId, long quantity, long expectedVersion) {
        accounts.lockActiveCustomer(userId);
        int requested = requireQuantity(quantity);
        CartItemStateRow item = requireOwnedVersion(userId, itemId, expectedVersion);
        CartProductStateRow product = requireOnSaleProduct(item.productId());
        if (requested > product.stock()) {
            throw new CartOperationException(BUSINESS_RULE, "库存不足，请在当前库存内修改数量。");
        }
        requireOneAffectedRow(carts.updateQuantity(userId, itemId, expectedVersion, requested));
    }

    @Transactional
    public void remove(long userId, long itemId, long expectedVersion) {
        accounts.lockActiveCustomer(userId);
        requireOwnedVersion(userId, itemId, expectedVersion);
        requireOneAffectedRow(carts.deleteItem(userId, itemId, expectedVersion));
    }

    static int requireQuantity(long quantity) {
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new CartOperationException(INVALID_INPUT, "数量必须是 1–99 的整数。");
        }
        return (int) quantity;
    }

    private CartProductStateRow requireOnSaleProduct(long productId) {
        CartProductStateRow product = carts.selectProductForShare(productId);
        if (product == null || !ON_SALE.equals(product.status())) {
            throw new CartOperationException(BUSINESS_RULE, "商品不存在或已下架。");
        }
        return product;
    }

    private CartItemStateRow requireOwnedVersion(long userId, long itemId, long expectedVersion) {
        CartItemStateRow item = carts.selectOwnedItem(userId, itemId);
        if (item == null) {
            throw new CartOperationException(ITEM_UNAVAILABLE, "无法操作该购物车条目，请返回购物车刷新后重试");
        }
        if (item.version() != expectedVersion) {
            throw new CartOperationException(VERSION_CONFLICT, "购物车已变化，请刷新后重试");
        }
        return item;
    }

    private static void requireOneAffectedRow(int affected) {
        if (affected != 1) {
            throw new IllegalStateException("购物车写入影响行数异常");
        }
    }

    private static CheckoutEligibility checkoutEligibility(List<CartView.Line> lines, BigDecimal validTotal) {
        if (lines.isEmpty()) {
            return CheckoutEligibility.EMPTY;
        }
        if (lines.stream().anyMatch(line -> !line.available())) {
            return CheckoutEligibility.UNAVAILABLE_ITEMS;
        }
        if (validTotal.compareTo(MAX_CHECKOUT_TOTAL) > 0) {
            return CheckoutEligibility.TOTAL_OUT_OF_RANGE;
        }
        return CheckoutEligibility.ELIGIBLE;
    }

    private CartView.Line toLine(CartItemRow row) {
        BigDecimal subtotal = row.price().multiply(BigDecimal.valueOf(row.quantity()));
        return new CartView.Line(row.itemId(), row.productId(), row.quantity(), row.version(), row.name(),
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
