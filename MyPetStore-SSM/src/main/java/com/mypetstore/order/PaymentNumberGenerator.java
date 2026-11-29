package com.mypetstore.order;

@FunctionalInterface
public interface PaymentNumberGenerator {
    String nextPaymentNo();
}
