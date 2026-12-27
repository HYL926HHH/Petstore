package com.mypetstore.community;

final class CommunityRequestException extends RuntimeException {
    enum Reason {
        INVALID_INPUT, COMMENT_UNAVAILABLE
    }

    private final Reason reason;

    CommunityRequestException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    Reason reason() {
        return reason;
    }
}
