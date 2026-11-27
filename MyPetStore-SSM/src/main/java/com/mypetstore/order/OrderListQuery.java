package com.mypetstore.order;

import com.mypetstore.web.TextInput;

public record OrderListQuery(String status, String orderNo, int page, int pageSize) {
    static OrderListQuery parse(String[] statuses, String[] orderNumbers, String[] pages, String[] pageSizes) {
        String status = single(statuses, "订单状态");
        String orderNo = TextInput.stripWhitespace(single(orderNumbers, "订单号"));
        if (orderNo.codePointCount(0, orderNo.length()) > 40) {
            throw new InvalidParameters("订单号最多 40 个字符。");
        }
        int page = Math.max(1, integer(single(pages, "页码"), 1, "页码"));
        int pageSize = integer(single(pageSizes, "每页条数"), 10, "每页条数");
        if (pageSize < 1 || pageSize > 50) {
            throw new InvalidParameters("每页条数须为 1–50 的整数。");
        }
        return new OrderListQuery(orderStatus(status), orderNo, page, pageSize);
    }

    long offset() {
        return (page - 1L) * pageSize;
    }

    private static String single(String[] values, String label) {
        if (values == null) {
            return null;
        }
        if (values.length != 1) {
            throw new InvalidParameters(label + "只能提供一个值。");
        }
        return values[0];
    }

    private static String orderStatus(String value) {
        if (value == null || "ALL".equals(value)) {
            return "ALL";
        }
        try {
            return OrderStatus.valueOf(value).name();
        } catch (IllegalArgumentException invalid) {
            throw new InvalidParameters("请选择有效的订单状态。");
        }
    }

    private static int integer(String value, int defaultValue, String label) {
        if (value == null) {
            return defaultValue;
        }
        if (value.matches("[+-]?[0-9]+")) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException outOfRange) {
                throw new InvalidParameters(label + "超出整数范围。");
            }
        }
        throw new InvalidParameters(label + "须为整数。");
    }

    static final class InvalidParameters extends RuntimeException {
        InvalidParameters(String message) {
            super(message);
        }
    }
}
