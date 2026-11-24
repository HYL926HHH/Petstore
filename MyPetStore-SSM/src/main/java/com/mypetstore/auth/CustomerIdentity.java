package com.mypetstore.auth;

import java.io.Serializable;
import java.security.Principal;

public record CustomerIdentity(long userId) implements Principal, Serializable {
    @Override
    public String getName() {
        return Long.toString(userId);
    }
}
