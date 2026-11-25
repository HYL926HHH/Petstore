package edu.csu.petstore.admin.account;

import java.io.Serializable;

public record AdminPrincipal(long id, String username, String displayName, String avatar) implements Serializable {
}
