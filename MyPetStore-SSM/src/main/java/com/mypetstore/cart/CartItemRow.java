package com.mypetstore.cart;

import java.math.BigDecimal;

public record CartItemRow(long itemId, long productId, int quantity, long version, String name,
                          String coverImage, BigDecimal price, int stock, String status) {
}
