package com.mypetstore.order;

final class CheckoutConflict extends RuntimeException {
    private final boolean needsConfirmation;

    private CheckoutConflict(String message, boolean needsConfirmation) {
        super(message);
        this.needsConfirmation = needsConfirmation;
    }

    static CheckoutConflict changed() {
        return new CheckoutConflict("购物车或价格已变化，请重新确认后再提交。", true);
    }

    static CheckoutConflict unavailable(String message) {
        return new CheckoutConflict(message, false);
    }

    boolean needsConfirmation() {
        return needsConfirmation;
    }
}
