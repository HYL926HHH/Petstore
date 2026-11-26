package com.mypetstore.auth;

public record LoginCredentialsRow(long id, String passwordHash, String role, String status) {
    @Override
    public String toString() {
        return "LoginCredentialsRow";
    }
}
