package com.mypetstore.order;

import java.util.UUID;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpSession;

import org.springframework.web.util.WebUtils;

final class CheckoutSessionConfirmations {
    private static final String ATTRIBUTE = CheckoutSessionConfirmations.class.getName();

    private final HttpSession session;

    CheckoutSessionConfirmations(HttpSession session) {
        if (session == null) {
            throw new Expired(null);
        }
        this.session = session;
    }

    StoredConfirmation current(long userId) {
        return withSession(() -> ownedConfirmation(userId));
    }

    String replace(CheckoutConfirmation confirmation) {
        String confirmationId = UUID.randomUUID().toString();
        return withSession(() -> {
            session.setAttribute(ATTRIBUTE, new StoredConfirmation(confirmationId, confirmation));
            return confirmationId;
        });
    }

    void clearIfCurrent(long userId, String confirmationId) {
        withSession(() -> {
            StoredConfirmation current = ownedConfirmation(userId);
            if (current != null && current.id().equals(confirmationId)) {
                session.removeAttribute(ATTRIBUTE);
            }
            return null;
        });
    }

    private StoredConfirmation ownedConfirmation(long userId) {
        var stored = (StoredConfirmation) session.getAttribute(ATTRIBUTE);
        return stored != null && stored.confirmation().userId() == userId ? stored : null;
    }

    private <T> T withSession(Supplier<T> operation) {
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                return operation.get();
            }
        } catch (IllegalStateException expired) {
            throw new Expired(expired);
        }
    }

    record StoredConfirmation(String id, CheckoutConfirmation confirmation) {
    }

    static final class Expired extends RuntimeException {
        private Expired(Throwable cause) {
            super("登录会话已失效", cause);
        }
    }
}
