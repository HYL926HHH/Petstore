package com.mypetstore.order;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class OrderAmounts {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    private OrderAmounts() {
    }

    static boolean isStorable(BigDecimal amount) {
        if (amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            return false;
        }
        try {
            amount.setScale(2, RoundingMode.UNNECESSARY);
            return true;
        } catch (ArithmeticException excessPrecision) {
            return false;
        }
    }
}
