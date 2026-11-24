package com.mypetstore.auth;

import java.util.List;

import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.mypetstore.web.TextInput;

final class CustomerAuthenticationProvider implements AuthenticationProvider {
    static final int USERNAME_LIMIT = 50;
    static final String BAD_CREDENTIALS = "账号或密码错误，或账号不可用";

    private final UserAuthService accounts;

    CustomerAuthenticationProvider(UserAuthService accounts) {
        this.accounts = accounts;
    }

    @Override
    public Authentication authenticate(Authentication submitted) {
        String username = normalizeUsername(submitted.getName());
        String password = submitted.getCredentials() instanceof String value ? value : "";
        String usernameError = null;
        if (username.isEmpty()) {
            usernameError = "请输入用户名。";
        } else if (usernameLength(username) > USERNAME_LIMIT) {
            usernameError = "用户名最多50个字符。";
        }
        String passwordError = password.isEmpty() ? "请输入密码。" : null;
        if (usernameError != null || passwordError != null) {
            throw new InvalidLoginFields(usernameError, passwordError);
        }
        try {
            CustomerIdentity identity = accounts.authenticate(username, password)
                    .orElseThrow(() -> new BadCredentialsException(BAD_CREDENTIALS));
            return UsernamePasswordAuthenticationToken.authenticated(identity, null,
                    List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        } catch (DataAccessException unavailable) {
            throw new AuthenticationServiceException("无法读取账号数据");
        }
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }

    static String normalizeUsername(String username) {
        return TextInput.stripWhitespace(username);
    }

    static int usernameLength(String username) {
        return username.codePointCount(0, username.length());
    }

    static final class InvalidLoginFields extends AuthenticationException {
        private final String usernameError;
        private final String passwordError;

        InvalidLoginFields(String usernameError, String passwordError) {
            super("登录字段无效");
            this.usernameError = usernameError;
            this.passwordError = passwordError;
        }

        String usernameError() {
            return usernameError;
        }

        String passwordError() {
            return passwordError;
        }
    }
}
