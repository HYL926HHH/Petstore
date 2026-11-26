package com.mypetstore.order;

import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.HttpSessionMutexListener;

import com.mypetstore.auth.ProtectedCustomerRoute;

@Configuration(proxyBeanMethods = false)
public class OrderRouteConfiguration {
    public static final String CHECKOUT_PATH = "/checkout";

    @Bean
    ProtectedCustomerRoute checkoutPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, CHECKOUT_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ServletListenerRegistrationBean<HttpSessionMutexListener> checkoutSessionMutexListener() {
        return new ServletListenerRegistrationBean<>(new HttpSessionMutexListener());
    }
}
