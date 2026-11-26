package com.mypetstore.auth;

import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
                || !isEnabledCustomer(account.role(), account.status())) {
            return Optional.empty();
        }
        return Optional.of(new CustomerIdentity(account.id()));
    }

    public Optional<String> activeCustomerDisplayName(long userId) {
        CustomerStateRow account = users.selectCustomerState(userId);
        if (account == null || !isEnabledCustomer(account.role(), account.status())) {
            return Optional.empty();
        }
        return Optional.of(account.displayName());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActiveCustomer(long userId) {
        CustomerStateRow account = users.selectCustomerStateForUpdate(userId);
        if (account == null || !isEnabledCustomer(account.role(), account.status())) {
            throw new InactiveCustomerException();
        }
    }

    private static boolean isEnabledCustomer(String role, String status) {
        return "CUSTOMER".equals(role) && "ENABLED".equals(status);
    }
}
