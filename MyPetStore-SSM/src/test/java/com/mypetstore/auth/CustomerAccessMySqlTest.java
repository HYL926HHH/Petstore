package com.mypetstore.auth;

import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import static com.mypetstore.auth.CustomerAccessProbes.CUSTOMER_PATH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(CustomerAccessProbes.class)
@EnabledIfEnvironmentVariable(named = "PETSTORE_AUTH_REAL_DB", matches = "true")
class CustomerAccessMySqlTest {
    private static final Pattern TOKEN_INPUT = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate database;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private CustomerAccessProbes.ProbeController probe;

    @BeforeEach
    void requireIsolatedSchema() {
        assertEquals("mypetstoreauthstage2", database.queryForObject("SELECT LOWER(DATABASE())", String.class),
                "Point this test at the dedicated disposable schema");
        probe.calls.set(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "role changed", "deleted"})
    void checksCommittedAccountChangesOnTheNextRequest(String change) throws Exception {
        try (Account account = account()) {
            MockHttpSession session = signIn(account);
            mvc.perform(get(CUSTOMER_PATH).session(session))
                    .andExpect(status().isOk()).andExpect(content().string(Long.toString(account.id())));
            switch (change) {
                case "disabled" -> database.update("UPDATE store_user SET status = 'DISABLED' WHERE id = ?", account.id());
                case "role changed" -> database.update("UPDATE store_user SET role = 'ADMIN' WHERE id = ?", account.id());
                case "deleted" -> database.update("DELETE FROM store_user WHERE id = ?", account.id());
                default -> throw new IllegalArgumentException(change);
            }

            mvc.perform(get(CUSTOMER_PATH).session(session)).andExpect(redirectedUrl("/login"));
            assertTrue(session.isInvalid());
            assertEquals(1, probe.calls.get());
        }
    }

    @Test
    void actualMyBatisReadFailureReturnsSafe500WithoutReachingBusiness() throws Exception {
        try (Account account = account()) {
            MockHttpSession session = signIn(account);
            database.execute("RENAME TABLE store_user TO store_user_fault_fixture");
            try {
                var failure = mvc.perform(get(CUSTOMER_PATH).session(session))
                        .andExpect(status().isInternalServerError())
                        .andExpect(xpath("//main/h1").string("暂时无法访问"))
                        .andReturn();
                assertFalse(failure.getResponse().getContentAsString().contains("store_user"));
                assertEquals(0, probe.calls.get());
            } finally {
                database.execute("RENAME TABLE store_user_fault_fixture TO store_user");
            }
        }
    }

    private Account account() {
        String username = "access-" + UUID.randomUUID();
        String password = UUID.randomUUID().toString();
        database.update("""
                INSERT INTO store_user (username, password_hash, display_name, role, status)
                VALUES (?, ?, '隔离访问测试', 'CUSTOMER', 'ENABLED')
                """, username, passwordEncoder.encode(password));
        Long id = database.queryForObject("SELECT id FROM store_user WHERE username = ?", Long.class, username);
        assertNotNull(id);
        return new Account(id, username, password);
    }

    private MockHttpSession signIn(Account account) throws Exception {
        var form = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
        var token = TOKEN_INPUT.matcher(form.getResponse().getContentAsString());
        assertTrue(token.find(), "Expected a server-generated CSRF field");
        MockHttpSession session = (MockHttpSession) form.getRequest().getSession(false);
        assertNotNull(session);
        mvc.perform(post("/login").session(session).param("_csrf", token.group(1))
                        .param("username", account.username()).param("password", account.password()))
                .andExpect(redirectedUrl("/main"))
                .andExpect(authenticated());
        return session;
    }

    private final class Account implements AutoCloseable {
        private final long id;
        private final String username;
        private final String password;

        Account(long id, String username, String password) {
            this.id = id;
            this.username = username;
            this.password = password;
        }

        long id() { return id; }
        String username() { return username; }
        String password() { return password; }

        @Override
        public void close() {
            database.update("DELETE FROM store_user WHERE id = ?", id);
        }
    }
}
