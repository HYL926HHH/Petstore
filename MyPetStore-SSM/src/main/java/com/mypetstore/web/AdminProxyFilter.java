package com.mypetstore.web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class AdminProxyFilter extends OncePerRequestFilter {
    private static final Set<String> SKIP_REQUEST_HEADERS = Set.of(
            "host", "connection", "content-length", "transfer-encoding", "keep-alive",
            "proxy-authenticate", "proxy-authorization", "te", "trailers", "upgrade",
            "expect", "http2-settings");
    private static final Set<String> SKIP_RESPONSE_HEADERS = Set.of(
            "connection", "content-length", "transfer-encoding", "keep-alive");

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private final String adminOrigin;

    public AdminProxyFilter(@Value("${mypetstore.admin-origin}") String adminOrigin) {
        this.adminOrigin = adminOrigin.endsWith("/") ? adminOrigin.substring(0, adminOrigin.length() - 1) : adminOrigin;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.equals("/admin") && !path.startsWith("/admin/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String query = request.getQueryString();
        URI target = URI.create(adminOrigin + request.getRequestURI() + (query == null ? "" : "?" + query));
        try {
            HttpRequest.Builder outgoing = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(20));
            request.getHeaderNames().asIterator().forEachRemaining(name -> {
                if (!SKIP_REQUEST_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                    outgoing.header(name, request.getHeader(name));
                }
            });
            String host = request.getHeader("Host");
            if (host != null && !host.isBlank()) {
                outgoing.header("X-Forwarded-Host", host);
            }
            outgoing.header("X-Forwarded-Proto", request.getScheme());
            byte[] body = request.getInputStream().readAllBytes();
            HttpRequest.BodyPublisher publisher = body.length == 0
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body);
            outgoing.method(request.getMethod(), publisher);
            HttpResponse<byte[]> incoming = http.send(outgoing.build(), HttpResponse.BodyHandlers.ofByteArray());
            response.setStatus(incoming.statusCode());
            incoming.headers().map().forEach((name, values) -> copyHeader(request, response, name, values));
            response.getOutputStream().write(incoming.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            writeUnavailable(response);
        } catch (IOException unavailable) {
            writeUnavailable(response);
        }
    }

    private void copyHeader(HttpServletRequest request, HttpServletResponse response, String name, List<String> values) {
        String header = name.toLowerCase(Locale.ROOT);
        if (SKIP_RESPONSE_HEADERS.contains(header)) {
            return;
        }
        for (String value : values) {
            response.addHeader(name, "location".equals(header) || "content-location".equals(header)
                    ? publicLocation(request, value)
                    : value);
        }
    }

    private String publicLocation(HttpServletRequest request, String location) {
        if (location == null || !location.startsWith(adminOrigin)) {
            return location;
        }
        String rest = location.substring(adminOrigin.length());
        if (rest.isEmpty()) {
            rest = "/";
        }
        String host = request.getHeader("Host");
        if (host == null || host.isBlank()) {
            return rest;
        }
        return request.getScheme() + "://" + host + rest;
    }

    private static void writeUnavailable(HttpServletResponse response) throws IOException {
        response.resetBuffer();
        response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("""
                <!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"><title>管理端暂时无法访问</title></head>
                <body><main><h1>管理端暂时无法访问</h1><p>请确认管理端已启动后重试。</p>
                <p><a href="/">返回身份选择</a></p></main></body></html>
                """);
    }
}
