package com.mypetstore.cart;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import com.mypetstore.auth.ProtectedCustomerRoute;

@Configuration(proxyBeanMethods = false)
class CartRouteConfiguration {
    @Bean
    ProtectedCustomerRoute cartPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, "/cart", "ROLE_CUSTOMER");
    }
}
