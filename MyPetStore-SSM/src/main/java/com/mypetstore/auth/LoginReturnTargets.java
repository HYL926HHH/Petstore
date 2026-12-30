package com.mypetstore.auth;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.mypetstore.catalog.CategoryQuery.ProductType;
import com.mypetstore.catalog.CategoryQuery.Sort;
import com.mypetstore.web.DecimalFormInput;
import com.mypetstore.web.TextInput;

import static com.mypetstore.cart.CartRouteConfiguration.ADD_ITEM_PATH;
import static com.mypetstore.community.CommunityRouteConfiguration.COMMENT_PATH;
import static com.mypetstore.community.CommunityRouteConfiguration.REPLY_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.DETAIL_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.ORDERS_PATH;
import static com.mypetstore.order.OrderRouteConfiguration.PAYMENT_PATH;

final class LoginReturnTargets implements AuthenticationEntryPoint, AuthenticationSuccessHandler {
    private static final String RETURN_TARGET = LoginReturnTargets.class.getName();
    private static final String ORDER_DETAIL_TARGET = DETAIL_PATH + "?id=";
    private static final String ORDER_PAYMENT_TARGET = PAYMENT_PATH + "?id=";
    private final List<ProtectedCustomerRoute> protectedRoutes;
    private final List<MatchedRoute> matchedRoutes;

    LoginReturnTargets(List<ProtectedCustomerRoute> protectedRoutes) {
        this.protectedRoutes = protectedRoutes;
        this.matchedRoutes = protectedRoutes.stream()
                .map(route -> new MatchedRoute(route, route.matcher()))
                .toList();
    }

    void rememberPublicTarget(HttpServletRequest request, String candidate) {
        if (candidate == null) {
            return;
        }
        String target = publicTarget(candidate);
        if (target != null) {
            request.getSession().setAttribute(RETURN_TARGET, target);
        } else {
            clearReturnTarget(request);
        }
    }

    String currentPublicTarget(HttpServletRequest request) {
        String target = appPath(request);
        if (request.getQueryString() != null) {
            target += "?" + request.getQueryString();
        }
        return publicTarget(target);
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException failure) {
        // 使用与安全过滤链一致的 PathPatternRequestMatcher，确保等价编码路径按规范路由处理
        ProtectedCustomerRoute matched = matchedProtectedRoute(request);
        if (matched != null && matched.method().equals(HttpMethod.GET)) {
            String path = matched.path();
            String target = switch (path) {
                case DETAIL_PATH -> orderTarget(ORDER_DETAIL_TARGET, request.getParameterValues("id"));
                case PAYMENT_PATH -> orderTarget(ORDER_PAYMENT_TARGET, request.getParameterValues("id"));
                default -> path;
            };
            request.getSession().setAttribute(RETURN_TARGET, target);
        } else if (matched != null && matched.method().equals(HttpMethod.POST)) {
            if (ADD_ITEM_PATH.equals(matched.path())) {
                long productId = DecimalFormInput.parseNonNegativeLong(request.getParameterValues("productId")).orElse(0);
                if (productId > 0) {
                    rememberPublicTarget(request, "/product?id=" + productId);
                } else {
                    clearReturnTarget(request);
                }
            } else if (COMMENT_PATH.equals(matched.path()) || REPLY_PATH.equals(matched.path())) {
                rememberPublicTarget(request, "/community");
            } else {
                clearReturnTarget(request);
            }
        }
        redirect(request, response, "/login");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) {
        var session = request.getSession(false);
        String target = session == null ? null : (String) session.getAttribute(RETURN_TARGET);
        if (session != null) {
            session.removeAttribute(RETURN_TARGET);
        }
        ProtectedCustomerRoute route = protectedGetForTarget(target);
        String destination = route != null && route.permits(authentication) ? target : publicTarget(target);
        redirect(request, response, destination == null ? "/main" : destination);
    }

    static void redirect(HttpServletRequest request, HttpServletResponse response, String path) {
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", request.getContextPath() + path);
    }

    static String appPath(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private static void clearReturnTarget(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(RETURN_TARGET);
        }
    }

    private ProtectedCustomerRoute matchedProtectedRoute(HttpServletRequest request) {
        return matchedRoutes.stream()
                .filter(item -> item.matcher().matches(request))
                .map(MatchedRoute::route)
                .findFirst()
                .orElse(null);
    }

    private ProtectedCustomerRoute protectedGet(String path) {
        return protectedRoutes.stream().filter(route -> route.method().equals(HttpMethod.GET)
                && route.path().equals(path)).findFirst().orElse(null);
    }

    private record MatchedRoute(ProtectedCustomerRoute route, RequestMatcher matcher) {
    }

    private ProtectedCustomerRoute protectedGetForTarget(String target) {
        if (target != null && target.startsWith(ORDER_DETAIL_TARGET)) {
            return matchesOrderTarget(target, ORDER_DETAIL_TARGET) ? protectedGet(DETAIL_PATH) : null;
        }
        if (target != null && target.startsWith(ORDER_PAYMENT_TARGET)) {
            return matchesOrderTarget(target, ORDER_PAYMENT_TARGET) ? protectedGet(PAYMENT_PATH) : null;
        }
        return protectedGet(target);
    }

    private static boolean matchesOrderTarget(String target, String prefix) {
        String[] id = {target.substring(prefix.length())};
        return target.equals(orderTarget(prefix, id));
    }

    private static String orderTarget(String prefix, String[] ids) {
        long id = DecimalFormInput.parseNonNegativeLong(ids).orElse(0);
        return id > 0 ? prefix + id : ORDERS_PATH;
    }

    private static String publicTarget(String target) {
        if (target == null || target.length() > 4096 || !target.startsWith("/") || target.startsWith("//")) {
            return null;
        }
        try {
            URI uri = URI.create(target);
            if (uri.getRawAuthority() != null || uri.getRawFragment() != null) {
                return null;
            }
            Map<String, String> query = parseQuery(uri.getRawQuery());
            boolean valid = switch (uri.getRawPath()) {
                case "/", "/main", "/community", "/demo/product" -> query.isEmpty();
                case "/product" -> query.size() == 1 && query.containsKey("id") && validId(query.get("id"));
                case "/category" -> categoryQuery(query);
                default -> false;
            };
            return valid ? uri.toASCIIString() : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> values = new HashMap<>();
        if (query == null) {
            return values;
        }
        for (String pair : query.split("&", -1)) {
            int separator = pair.indexOf('=');
            if (separator < 1) {
                throw new IllegalArgumentException();
            }
            String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            if (value.codePoints().anyMatch(Character::isISOControl)
                    || values.putIfAbsent(pair.substring(0, separator), value) != null) {
                throw new IllegalArgumentException();
            }
        }
        return values;
    }

    private static boolean categoryQuery(Map<String, String> query) {
        return query.entrySet().stream().allMatch(parameter -> {
            String value = parameter.getValue();
            return switch (parameter.getKey()) {
                case "categoryId" -> validId(value);
                case "productType" -> validEnum(ProductType.class, value);
                case "keyword" -> keywordFits(value);
                case "sort" -> validEnum(Sort.class, value);
                case "page" -> inRange(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
                case "pageSize" -> inRange(value, 1, 50);
                default -> false;
            };
        });
    }

    private static boolean keywordFits(String value) {
        String keyword = TextInput.stripWhitespace(value);
        return keyword.codePointCount(0, keyword.length()) <= 120;
    }

    private static boolean validId(String value) {
        return inRange(value, Long.MIN_VALUE, Long.MAX_VALUE);
    }

    private static boolean inRange(String value, long min, long max) {
        if (!value.matches("[+-]?[0-9]+")) {
            return false;
        }
        long number = Long.parseLong(value);
        return number >= min && number <= max;
    }

    private static <E extends Enum<E>> boolean validEnum(Class<E> type, String value) {
        Enum.valueOf(type, value);
        return true;
    }
}
