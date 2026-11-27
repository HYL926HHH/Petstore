package com.mypetstore.order;

import java.math.BigDecimal;
import java.util.List;

public record CheckoutConfirmation(long userId, List<Line> lines) {
    public CheckoutConfirmation {
        lines = List.copyOf(lines);
    }

    public record Line(long itemId, long productId, int quantity, long version, BigDecimal unitPrice) {
    }
}
