package com.mypetstore.cart;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import com.mypetstore.auth.ProtectedCustomerRoute;

@Configuration(proxyBeanMethods = false)
public class CartRouteConfiguration {
    public static final String ADD_ITEM_PATH = "/cart/items/add";

    @Bean
    ProtectedCustomerRoute cartPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, "/cart", "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute addCartItemRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, ADD_ITEM_PATH, "ROLE_CUSTOMER");
    }
}
