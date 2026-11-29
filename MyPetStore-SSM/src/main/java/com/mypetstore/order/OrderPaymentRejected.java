package com.mypetstore.order;

final class OrderPaymentRejected extends RuntimeException {
    enum Reason {
        ORDER_UNAVAILABLE, STATE_CONFLICT
    }

    private final Reason reason;

    OrderPaymentRejected(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
