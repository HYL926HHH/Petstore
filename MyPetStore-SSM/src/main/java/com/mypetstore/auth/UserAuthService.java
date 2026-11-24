package com.mypetstore.auth;

import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class UserAuthService {
    private final StoreUserAuthMapper users;
    private final PasswordEncoder passwordEncoder;

    public UserAuthService(StoreUserAuthMapper users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    public Optional<CustomerIdentity> authenticate(String username, String password) {
        LoginCredentialsRow account = users.selectCredentials(username);
        if (account == null || !passwordEncoder.matches(password, account.passwordHash())
                || !"CUSTOMER".equals(account.role()) || !"ENABLED".equals(account.status())) {
            return Optional.empty();
        }
        return Optional.of(new CustomerIdentity(account.id()));
    }
}
