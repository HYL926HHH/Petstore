package com.mypetstore.web;

import java.util.OptionalLong;
import java.util.regex.Pattern;

public final class DecimalFormInput {
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    private DecimalFormInput() {
    }

    public static OptionalLong parseNonNegativeLong(String[] values) {
        if (values == null || values.length != 1 || values[0] == null || !DIGITS.matcher(values[0]).matches()) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(values[0]));
        } catch (NumberFormatException outOfRange) {
            return OptionalLong.empty();
        }
    }
}
