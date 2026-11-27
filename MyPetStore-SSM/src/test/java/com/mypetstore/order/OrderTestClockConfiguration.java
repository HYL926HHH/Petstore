package com.mypetstore.order;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
class OrderTestClockConfiguration {
    @Bean
    @Primary
    FixtureClock fixtureClock(@Qualifier("orderClock") Clock orderClock) {
        return new FixtureClock(orderClock.getZone(), new AtomicReference<>(Instant::now));
    }

    static final class FixtureClock extends Clock {
        private final ZoneId zone;
        private final AtomicReference<Supplier<Instant>> time;

        private FixtureClock(ZoneId zone, AtomicReference<Supplier<Instant>> time) {
            this.zone = zone;
            this.time = time;
        }

        void freezeAt(LocalDateTime value) {
            Instant instant = value.atZone(zone).toInstant();
            time.set(() -> instant);
        }

        void tickSecondsFrom(LocalDateTime value) {
            Instant start = value.atZone(zone).toInstant();
            AtomicLong elapsed = new AtomicLong();
            time.set(() -> start.plusSeconds(elapsed.getAndIncrement()));
        }

        void reset() {
            time.set(Instant::now);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId requested) {
            return new FixtureClock(requested, time);
        }

        @Override
        public Instant instant() {
            return time.get().get();
        }
    }
}
