package com.mypetstore.order;

import java.util.UUID;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OrderPaymentConfiguration {
    @Bean
    PaymentNumberGenerator paymentNumberGenerator() {
        // 固定 37 字符（MOCK- 加 32 位小写十六进制），满足 VARCHAR(40) 与唯一约束
        return () -> "MOCK-" + UUID.randomUUID().toString().replace("-", "");
    }
}
