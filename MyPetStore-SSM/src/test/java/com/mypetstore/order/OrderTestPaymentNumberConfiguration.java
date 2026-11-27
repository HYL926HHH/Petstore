package com.mypetstore.order;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
class OrderTestPaymentNumberConfiguration {
    @Bean
    @Primary
    FixturePaymentNumberGenerator fixturePaymentNumberGenerator() {
        return new FixturePaymentNumberGenerator();
    }

    static final class FixturePaymentNumberGenerator implements PaymentNumberGenerator {
        private final ConcurrentLinkedQueue<String> planned = new ConcurrentLinkedQueue<>();
        private final AtomicInteger calls = new AtomicInteger();

        void useSequence(String... values) {
            planned.clear();
            calls.set(0);
            planned.addAll(List.of(values));
        }

        int callCount() {
            return calls.get();
        }

        void reset() {
            planned.clear();
            calls.set(0);
        }

        @Override
        public String nextPaymentNo() {
            calls.incrementAndGet();
            String next = planned.poll();
            return next != null ? next : "MOCK-" + UUID.randomUUID().toString().replace("-", "");
        }
    }
}
