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
    public static final String CREATE_PATH = "/orders/create";
    public static final String ORDERS_PATH = "/orders";
    public static final String DETAIL_PATH = "/orders/detail";
    public static final String CANCEL_PATH = "/orders/cancel";
    public static final String PAYMENT_PATH = "/orders/payment";

    @Bean
    ProtectedCustomerRoute checkoutPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, CHECKOUT_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute createOrderRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, CREATE_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute orderListRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, ORDERS_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute orderDetailRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, DETAIL_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute cancelOrderRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, CANCEL_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute paymentPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, PAYMENT_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute submitPaymentRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, PAYMENT_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ServletListenerRegistrationBean<HttpSessionMutexListener> checkoutSessionMutexListener() {
        return new ServletListenerRegistrationBean<>(new HttpSessionMutexListener());
    }
}
