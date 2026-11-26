package com.mypetstore.order;

import com.mypetstore.web.TextInput;

record ShippingInput(String receiverName, String receiverPhone, String receiverAddress) {
    static Validation validate(String[] names, String[] phones, String[] addresses) {
        return new Validation(check(names, "收货人", 50), check(phones, "联系电话", 30), check(addresses, "详细地址", 255));
    }

    private static Field check(String[] submitted, String label, int limit) {
        if (submitted == null || submitted.length == 0) {
            return new Field("", "请输入" + label + "。");
        }
        if (submitted.length != 1) {
            return new Field("", label + "只能提交一个值。");
        }
        String value = TextInput.stripWhitespace(submitted[0]);
        if (value.isEmpty()) {
            return new Field("", "请输入" + label + "。");
        }
        if (value.codePointCount(0, value.length()) > limit) {
            return new Field("", label + "最多 " + limit + " 个字符。");
        }
        return new Field(value, null);
    }

    record Field(String value, String error) {
    }

    record Validation(Field receiverName, Field receiverPhone, Field receiverAddress) {
        ShippingInput input() {
            if (receiverName.error() != null || receiverPhone.error() != null || receiverAddress.error() != null) {
                return null;
            }
            return new ShippingInput(receiverName.value(), receiverPhone.value(), receiverAddress.value());
        }
    }
}
