package com.mypetstore.cart;

import java.math.BigDecimal;
import java.util.List;

public record CartView(List<Line> lines, long totalQuantity, BigDecimal validTotal, CheckoutEligibility checkoutEligibility) {
    public boolean hasUnavailableItems() {
        return checkoutEligibility == CheckoutEligibility.UNAVAILABLE_ITEMS;
    }

    public record Line(long itemId, long productId, int quantity, long version, String name, String imagePath,
                       BigDecimal price, int stock, BigDecimal subtotal, Availability availability) {
        public boolean available() {
            return availability == Availability.AVAILABLE;
        }

        public boolean hasProductPage() {
            return availability != Availability.OFF_SHELF;
        }

        public boolean canChangeQuantity() {
            return availability == Availability.AVAILABLE || availability == Availability.INSUFFICIENT_STOCK;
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

    public enum CheckoutEligibility {
        ELIGIBLE("整车已满足结算条件"),
        EMPTY("购物车为空，无法结算"),
        UNAVAILABLE_ITEMS("购物车中有商品不可结算"),
        TOTAL_OUT_OF_RANGE("商品合计超出可结算金额范围");

        private final String label;

        CheckoutEligibility(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
