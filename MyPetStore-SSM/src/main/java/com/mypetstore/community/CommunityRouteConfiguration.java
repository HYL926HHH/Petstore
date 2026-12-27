package com.mypetstore.community;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import com.mypetstore.auth.ProtectedCustomerRoute;

@Configuration(proxyBeanMethods = false)
public class CommunityRouteConfiguration {
    public static final String COMMENT_PATH = "/community/comments";
    public static final String REPLY_PATH = "/community/replies";

    @Bean
    ProtectedCustomerRoute communityCommentRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, COMMENT_PATH, "ROLE_CUSTOMER");
    }

    @Bean
    ProtectedCustomerRoute communityReplyRoute() {
        return new ProtectedCustomerRoute(HttpMethod.POST, REPLY_PATH, "ROLE_CUSTOMER");
    }
}
