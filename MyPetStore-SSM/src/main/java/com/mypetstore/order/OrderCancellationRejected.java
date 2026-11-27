package com.mypetstore.order;

final class OrderCancellationRejected extends RuntimeException {
    enum Reason {
        ORDER_UNAVAILABLE, STATE_CONFLICT, STOCK_OVERFLOW
    }

    private final Reason reason;

    OrderCancellationRejected(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
