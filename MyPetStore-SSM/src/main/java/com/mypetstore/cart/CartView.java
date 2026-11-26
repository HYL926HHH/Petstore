package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;

public record CartView(List<Line> lines, long totalQuantity, BigDecimal validTotal) {
    public boolean hasUnavailableItems() {
        return lines.stream().anyMatch(line -> !line.available());
    }

    public record Line(long itemId, long productId, int quantity, String name, String imagePath,
                       BigDecimal price, int stock, BigDecimal subtotal, Availability availability) {
        public boolean available() {
            return availability == Availability.AVAILABLE;
        }

        public boolean hasProductPage() {
            return availability != Availability.OFF_SHELF;
        }
    }

    public enum Availability {
        AVAILABLE("可购买"), OFF_SHELF("已下架"), SOLD_OUT("售罄"), INSUFFICIENT_STOCK("库存不足");

        private final String label;

        Availability(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
