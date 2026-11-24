package com.mypetstore.auth;

import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class UserLoginIntegrationTest {
    private static final Pattern TOKEN_INPUT = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private StoreUserAuthMapper accounts;

    @MockitoBean
    private CategoryMapper categories;

    @MockitoBean
    private CatalogProductMapper products;

    @Test
    void rendersTheServerLoginFormWithItsSessionCsrfToken() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(xpath("//form[@action='/login' and @method='post']//input[@name='_csrf']").nodeCount(1))
                .andExpect(xpath("//input[@type='password']/@value").doesNotExist())
                .andExpect(xpath("//a[@class='login-guest' and @href='/main']").exists())
                .andExpect(xpath("//script").nodeCount(0));
    }

    @Test
    void rotatesSessionAndStoresOnlyVerifiedCustomerIdentityWithNoCredentialsOrDetails() throws Exception {
        String password = randomPassword();
        String hash = account("fixture", password, "CUSTOMER", "ENABLED");
        Form login = form(null);
        String before = login.session().getId();

        MvcResult result = mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .with(request -> {
                            request.setRequestedSessionId(before);
                            request.setRequestedSessionIdFromCookie(true);
                            request.setRequestedSessionIdValid(true);
                            return request;
                        })
                        .param("username", " \tfixture\u3000 ").param("password", password)
                        .param("user_id", "2").param("role", "ADMIN").param("returnTo", "https://example.invalid"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/main"))
                .andExpect(authenticated())
                .andReturn();
        MockHttpSession current = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(current, "Successful authentication must have a session");
        assertFalse(before.equals(current.getId()), "Session ID must change at successful login");
        Authentication authentication = ((SecurityContext) current.getAttribute(SPRING_SECURITY_CONTEXT_KEY))
                .getAuthentication();
        assertEquals(new CustomerIdentity(431L), authentication.getPrincipal());
        assertNull(authentication.getCredentials());
        assertNull(authentication.getDetails());
        assertEquals(1, authentication.getAuthorities().size());
        assertTrue(authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_CUSTOMER")));
        assertSafeResponse(result, password, hash);
        verify(accounts).selectCredentials("fixture");

        mvc.perform(get("/main").session(current))
                .andExpect(status().isOk())
                .andExpect(authenticated().withAuthentication(auth ->
                        assertEquals(new CustomerIdentity(431L), auth.getPrincipal())));

        mvc.perform(post("/login").session(current).param("_csrf", login.token())
                        .param("username", "fixture").param("password", password))
                .andExpect(status().isForbidden());
        verify(accounts).selectCredentials("fixture");
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong password", "unknown user", "disabled", "administrator"})
    void givesOnePublicFailureMessageWithoutAnAuthenticatedSession(String failure) throws Exception {
        String actual = randomPassword();
        String submitted = failure.equals("wrong password") ? randomPassword() : actual;
        String user = failure.equals("unknown user") ? "<fixture>" : "fixture";
        String hash = failure.equals("unknown user") ? null : account(user, actual,
                failure.equals("administrator") ? "ADMIN" : "CUSTOMER",
                failure.equals("disabled") ? "DISABLED" : "ENABLED");
        Form login = form(null);

        MvcResult result = mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", user).param("password", submitted))
                .andExpect(status().isOk())
                .andExpect(unauthenticated())
                .andExpect(xpath("//*[@role='alert']").string("账号或密码错误，或账号不可用"))
                .andExpect(xpath("//input[@name='username']/@value").string(user))
                .andExpect(xpath("//input[@name='password']/@value").doesNotExist())
                .andReturn();
        assertNull(login.session().getAttribute(SPRING_SECURITY_CONTEXT_KEY));
        assertSafeResponse(result, submitted, hash);
        verify(accounts).selectCredentials(user);
    }

    @Test
    void checksRequiredAndOverlongFieldsBeforeQuerying() throws Exception {
        Form login = form(null);
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", " \u3000 ").param("password", ""))
                .andExpect(status().isBadRequest())
                .andExpect(unauthenticated())
                .andExpect(xpath("//*[@id='username-error']").string("请输入用户名。"))
                .andExpect(xpath("//*[@id='password-error']").string("请输入密码。"));
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", "𠀀".repeat(51)).param("password", randomPassword()))
                .andExpect(status().isBadRequest())
                .andExpect(unauthenticated())
                .andExpect(xpath("//*[@id='username-error']").string("用户名最多50个字符。"))
                .andExpect(xpath("//input[@name='password']/@value").doesNotExist());
        verifyNoInteractions(accounts);
    }

    @Test
    void acceptsFiftyCharactersAndUsesPasswordSpacesUnchanged() throws Exception {
        String username = "𠀀".repeat(50);
        String password = " " + randomPassword() + " ";
        account(username, password, "CUSTOMER", "ENABLED");
        Form login = form(null);
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", username).param("password", password.strip()))
                .andExpect(status().isOk())
                .andExpect(unauthenticated())
                .andExpect(xpath("//*[@role='alert']").exists());
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", username).param("password", password))
                .andExpect(redirectedUrl("/main"))
                .andExpect(authenticated());
    }

    @Test
    void rejectsMissingIncorrectAndForeignSessionTokensBeforeAuthentication() throws Exception {
        Form first = form(null);
        Form second = form(null);
        for (String token : new String[] {null, "invalid", second.token()}) {
            var login = post("/login").session(first.session())
                    .param("username", "fixture").param("password", randomPassword());
            if (token != null) {
                login.param("_csrf", token);
            }
            mvc.perform(login)
                    .andExpect(status().isForbidden())
                    .andExpect(unauthenticated())
                    .andExpect(xpath("//main/p").string("表单校验失败，请重新打开页面后提交。"));
        }
        assertNull(first.session().getAttribute(SPRING_SECURITY_CONTEXT_KEY));
        assertNull(second.session().getAttribute(SPRING_SECURITY_CONTEXT_KEY));
        verifyNoInteractions(accounts);
    }

    @Test
    void returnsSafeTechnicalFailureWhenAccountLookupFails() throws Exception {
        String internalMessage = UUID.randomUUID().toString();
        String password = randomPassword();
        when(accounts.selectCredentials("fixture")).thenThrow(new DataAccessResourceFailureException(internalMessage));
        Form login = form(null);
        MvcResult result = mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", "fixture").param("password", password))
                .andExpect(status().isInternalServerError())
                .andExpect(unauthenticated())
                .andExpect(xpath("//main/h1").string("暂时无法登录"))
                .andReturn();
        assertSafeResponse(result, password, internalMessage);
    }

    @Test
    void keepsFrameworkLogoutInactiveInTheLoginOnlyStage() throws Exception {
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        Form login = form(null);
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", "fixture").param("password", password))
                .andExpect(authenticated());
        Form fresh = form(login.session());
        mvc.perform(get("/logout").session(fresh.session())).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(fresh.session()).param("_csrf", fresh.token()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/main").session(fresh.session())).andExpect(authenticated());
    }

    private Form form(MockHttpSession existing) throws Exception {
        var request = get("/login");
        if (existing != null) {
            request.session(existing);
        }
        MvcResult response = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var token = TOKEN_INPUT.matcher(response.getResponse().getContentAsString());
        assertTrue(token.find(), "Expected a server-generated CSRF field");
        return new Form((MockHttpSession) response.getRequest().getSession(false), token.group(1));
    }

    private String account(String username, String password, String role, String status) {
        String hash = passwordEncoder.encode(password);
        when(accounts.selectCredentials(username)).thenReturn(new LoginCredentialsRow(431L, hash, role, status));
        return hash;
    }

    private static void assertSafeResponse(MvcResult response, String password, String otherSecret) throws Exception {
        String output = response.getResponse().getContentAsString();
        assertFalse(output.contains(password), "Response must not echo the password");
        assertFalse(otherSecret != null && output.contains(otherSecret), "Response must not expose the hash or internal error");
    }

    private static String randomPassword() {
        return UUID.randomUUID().toString();
    }

    private record Form(MockHttpSession session, String token) {
        @Override
        public String toString() {
            return "Login form";
        }
    }
}
