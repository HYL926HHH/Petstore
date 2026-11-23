package com.mypetstore.catalog;

final class CatalogRequestException extends RuntimeException {
    enum Reason {
        INVALID_PARAMETER, CATEGORY_UNAVAILABLE, PRODUCT_UNAVAILABLE
    }

    private final Reason reason;

    CatalogRequestException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
