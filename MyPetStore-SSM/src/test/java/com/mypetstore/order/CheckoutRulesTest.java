package com.mypetstore.order;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckoutRulesTest {
    @Test
    void orderAmountsArePositiveExactToCentsAndInRange() {
        assertTrue(OrderAmounts.isStorable(new BigDecimal("0.01")));
        assertTrue(OrderAmounts.isStorable(new BigDecimal("9999999999.990")));
        assertFalse(OrderAmounts.isStorable(new BigDecimal("0.00")));
        assertFalse(OrderAmounts.isStorable(new BigDecimal("-1.00")));
        assertFalse(OrderAmounts.isStorable(new BigDecimal("1.005")));
        assertFalse(OrderAmounts.isStorable(new BigDecimal("10000000000.00")));
    }

    @Test
    void shippingNormalizesWhitespaceAndKeepsInternationalPhoneText() {
        var validation = ShippingInput.validate(new String[]{"\u3000验收客户\u00a0"},
                new String[]{" +852 1234-5678 转 7 "}, new String[]{"\t验收地址 3 号\n"});

        var input = validation.input();
        assertNotNull(input);
        assertEquals("验收客户", input.receiverName());
        assertEquals("+852 1234-5678 转 7", input.receiverPhone());
        assertEquals("验收地址 3 号", input.receiverAddress());
    }

    @Test
    void shippingUsesCharacterLimitsAfterTrimming() {
        String name = "𠮷".repeat(50);
        String phone = "1".repeat(30);
        String address = "路".repeat(255);
        var validation = ShippingInput.validate(new String[]{" " + name + " "}, new String[]{phone}, new String[]{address});
        assertNotNull(validation.input());
        assertEquals(name, validation.input().receiverName());
        assertEquals(phone, validation.input().receiverPhone());
        assertEquals(address, validation.input().receiverAddress());
    }

    @Test
    void oversizedShippingFieldsAreDiscardedAndIndividuallyExplained() {
        var validation = ShippingInput.validate(new String[]{"𠮷".repeat(51)}, new String[]{"1".repeat(31)},
                new String[]{"路".repeat(256)});

        assertNull(validation.input());
        assertEquals(new ShippingInput.Field("", "收货人最多 50 个字符。"), validation.receiverName());
        assertEquals(new ShippingInput.Field("", "联系电话最多 30 个字符。"), validation.receiverPhone());
        assertEquals(new ShippingInput.Field("", "详细地址最多 255 个字符。"), validation.receiverAddress());
    }

    @Test
    void missingBlankAndRepeatedFieldsAreRejectedWhileValidFieldsSurvive() {
        var validation = ShippingInput.validate(null, new String[]{"1", "2"}, new String[]{"\u3000"});
        assertNull(validation.input());
        assertEquals(new ShippingInput.Field("", "请输入收货人。"), validation.receiverName());
        assertEquals(new ShippingInput.Field("", "联系电话只能提交一个值。"), validation.receiverPhone());
        assertEquals(new ShippingInput.Field("", "请输入详细地址。"), validation.receiverAddress());

        var partial = ShippingInput.validate(new String[]{" 验收客户 "}, new String[]{"\t"}, new String[]{" 验收地址 "});
        assertNull(partial.input());
        assertEquals(new ShippingInput.Field("验收客户", null), partial.receiverName());
        assertEquals(new ShippingInput.Field("", "请输入联系电话。"), partial.receiverPhone());
        assertEquals(new ShippingInput.Field("验收地址", null), partial.receiverAddress());
    }
}
