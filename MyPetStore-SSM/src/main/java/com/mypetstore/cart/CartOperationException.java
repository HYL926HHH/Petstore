package com.mypetstore.cart;

class CartOperationException extends RuntimeException {
    private final Reason reason;

    CartOperationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }

    enum Reason {
        INVALID_INPUT, BUSINESS_RULE, ITEM_UNAVAILABLE, VERSION_CONFLICT
    }
}
