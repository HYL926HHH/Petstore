package com.mypetstore.cart;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import com.mypetstore.auth.ProtectedCustomerRoute;

@Configuration(proxyBeanMethods = false)
public class CartRouteConfiguration {
    public static final String ADD_ITEM_PATH = "/cart/items/add";
    public static final String UPDATE_ITEM_PATH = "/cart/items/update";
    public static final String REMOVE_ITEM_PATH = "/cart/items/remove";

    @Bean
    ProtectedCustomerRoute cartPageRoute() {
        return new ProtectedCustomerRoute(HttpMethod.GET, "/cart", "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute addCartItemRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, ADD_ITEM_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute updateCartItemRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, UPDATE_ITEM_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute removeCartItemRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, REMOVE_ITEM_PATH, "ROLE_CUSTOMER");
    }
}
