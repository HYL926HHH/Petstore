package com.mypetstore.auth;

import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@TestConfiguration(proxyBeanMethods = false)
class CustomerAccessProbes {
    static final String CUSTOMER_PATH = "/__auth-test/customer";
    static final String FORBIDDEN_PATH = "/__auth-test/forbidden";

    @Bean
    ProtectedCustomerRoute protectedGet() {
        return new ProtectedCustomerRoute(HttpMethod.GET, CUSTOMER_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute protectedPost() {
        return new ProtectedCustomerRoute(HttpMethod.POST, CUSTOMER_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute forbiddenGet() {
        return new ProtectedCustomerRoute(HttpMethod.GET, FORBIDDEN_PATH, "AUTH_TEST_EXTRA");
    }

    @TestComponent
    @RestController
    static class ProbeController {
        final AtomicInteger calls = new AtomicInteger();

        @GetMapping({CUSTOMER_PATH, FORBIDDEN_PATH})
        long get(@AuthenticationPrincipal CustomerIdentity customer) {
            calls.incrementAndGet();
            return customer.userId();
        }

        @PostMapping(CUSTOMER_PATH)
        long post(@AuthenticationPrincipal CustomerIdentity customer) {
            calls.incrementAndGet();
            return customer.userId();
        }
    }
}
