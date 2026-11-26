package com.mypetstore.auth;

public class InactiveCustomerException extends RuntimeException {
    InactiveCustomerException() {
        super("客户身份已失效");
    }
}
