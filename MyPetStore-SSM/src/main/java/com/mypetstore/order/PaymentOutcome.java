package com.mypetstore.order;

import java.util.Optional;

public enum PaymentOutcome {
    SUCCESS,
    FAILURE;

    static Optional<PaymentOutcome> parse(String[] values) {
        if (values == null || values.length != 1 || values[0] == null) {
            return Optional.empty();
        }
        return switch (values[0]) {
            case "SUCCESS" -> Optional.of(SUCCESS);
            case "FAILURE" -> Optional.of(FAILURE);
            default -> Optional.empty();
        };
    }
}
