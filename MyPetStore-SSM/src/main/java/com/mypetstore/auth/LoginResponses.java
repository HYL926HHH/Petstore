package com.mypetstore.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.ViewResolver;

final class LoginResponses implements AuthenticationFailureHandler, AccessDeniedHandler {
    private final ViewResolver views;

    LoginResponses(ViewResolver views) {
        this.views = views;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException failure) throws IOException, ServletException {
        if (failure instanceof AuthenticationServiceException) {
            render(request, response, 500, "auth/error", Map.of(
                    "title", "暂时无法登录", "message", "服务暂时不可用，请稍后再试。"));
            return;
        }

        Map<String, Object> model = new HashMap<>();
        String username = CustomerAuthenticationProvider.normalizeUsername(request.getParameter("username"));
        if (CustomerAuthenticationProvider.usernameLength(username) <= CustomerAuthenticationProvider.USERNAME_LIMIT) {
            model.put("username", username);
        }
        if (failure instanceof CustomerAuthenticationProvider.InvalidLoginFields fields) {
            model.put("usernameError", fields.usernameError());
            model.put("passwordError", fields.passwordError());
            render(request, response, 400, "Login", model);
        } else {
            model.put("loginError", CustomerAuthenticationProvider.BAD_CREDENTIALS);
            render(request, response, 200, "Login", model);
        }
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException denied)
            throws IOException, ServletException {
        String message = denied instanceof CsrfException
                ? "表单校验失败，请重新打开页面后提交。" : "当前请求无权访问。";
        render(request, response, 403, "auth/error", Map.of("title", "无法处理请求", "message", message));
    }

    void accessUnavailable(HttpServletRequest request, HttpServletResponse response)
            throws IOException, ServletException {
        render(request, response, 500, "auth/error", Map.of(
                "title", "暂时无法访问", "message", "服务暂时不可用，请稍后再试。"));
    }

    private void render(HttpServletRequest request, HttpServletResponse response, int status, String template,
                        Map<String, ?> model) throws IOException, ServletException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try {
            View view = views.resolveViewName(template, request.getLocale());
            if (view == null) {
                throw new ServletException("认证响应模板不可用");
            }
            view.render(model, request, response);
        } catch (IOException | ServletException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ServletException("无法渲染认证响应", exception);
        }
    }
}
