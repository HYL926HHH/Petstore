package com.mypetstore.order;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OrderTimeConfiguration {
    @Bean
    Clock orderClock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }
}
