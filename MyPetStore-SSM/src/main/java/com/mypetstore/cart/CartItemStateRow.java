package com.mypetstore.cart;

public record CartItemStateRow(long itemId, long productId, int quantity, long version) {
}
