package com.mypetstore.auth;

import java.util.Arrays;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.mypetstore.cart.CartMapper;
import com.mypetstore.catalog.CatalogProductMapper;
import com.mypetstore.catalog.CategoryMapper;

import static com.mypetstore.auth.CustomerAccessProbes.CUSTOMER_PATH;
import static com.mypetstore.auth.CustomerAccessProbes.FORBIDDEN_PATH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/MyPetStore",
        "spring.datasource.username=unused",
        "spring.datasource.password="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(CustomerAccessProbes.class)
@MockitoBean(types = CartMapper.class)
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

    @Autowired
    private CustomerAccessProbes.ProbeController probe;

    @BeforeEach
    void resetProbe() {
        probe.calls.set(0);
    }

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
                        .param("username", " \t\u00A0fixture\u202F\u3000 ").param("password", password)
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
                        .param("username", " \u3000\u00A0\u202F ").param("password", ""))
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

    @ParameterizedTest
    @ValueSource(ints = {200, 400})
    void failedLoginRendersAFormThatCanBeSubmittedAgain(int failureStatus) throws Exception {
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        Form initial = form(null);
        String submitted = failureStatus == 400 ? "" : randomPassword();
        MvcResult failure = mvc.perform(post("/login").session(initial.session()).param("_csrf", initial.token())
                        .param("username", "fixture").param("password", submitted))
                .andExpect(status().is(failureStatus))
                .andExpect(unauthenticated())
                .andExpect(xpath("//form[@action='/login' and @method='post']//input[@name='_csrf']").nodeCount(1))
                .andExpect(xpath("//input[@type='password']/@value").doesNotExist())
                .andReturn();

        submit(readForm(failure), password, "/main");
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
    void logoutNeedsAPostAndInvalidatesTheClientSession() throws Exception {
        Form fresh = signIn();
        fresh.session().setAttribute("temporaryCheckoutFixture", new Object());
        mvc.perform(get("/logout").session(fresh.session()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"));
        mvc.perform(get("/main").session(fresh.session())).andExpect(authenticated());
        var logout = mvc.perform(post("/logout").session(fresh.session()).param("_csrf", fresh.token())
                        .cookie(new Cookie("PETSTORE_ADMIN_SESSION", "test-marker")))
                .andExpect(redirectedUrl("/main"))
                .andReturn();
        assertTrue(fresh.session().isInvalid(), "Logout must invalidate the client session");
        var cookies = Arrays.asList(logout.getResponse().getCookies());
        assertTrue(cookies.stream().anyMatch(cookie -> cookie.getName().equals("PETSTORE_USER_SESSION")
                && cookie.getMaxAge() == 0));
        assertFalse(cookies.stream().anyMatch(cookie -> cookie.getName().equals("PETSTORE_ADMIN_SESSION")));
        mvc.perform(get(CUSTOMER_PATH)).andExpect(redirectedUrl("/login"));
        assertEquals(0, probe.calls.get());
    }

    @Test
    void anonymousProtectedGetResumesOnlyAfterTheNextGetWithTheVerifiedIdentity() throws Exception {
        var denied = mvc.perform(get(CUSTOMER_PATH)).andExpect(redirectedUrl("/login")).andReturn();
        var session = (MockHttpSession) denied.getRequest().getSession(false);
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        submit(form(session), password, CUSTOMER_PATH);
        assertEquals(0, probe.calls.get());

        mvc.perform(get(CUSTOMER_PATH).session(session).param("user_id", "2").param("role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("431"));
        verify(accounts).selectCustomerState(431L);
        assertEquals(1, probe.calls.get());
    }

    @Test
    void anExpiredSessionIdWithoutServerStateCannotReachTheProtectedController() throws Exception {
        Form signedIn = signIn();
        String oldId = signedIn.session().getId();
        signedIn.session().invalidate();
        clearInvocations(accounts);
        mvc.perform(get(CUSTOMER_PATH).cookie(new Cookie("PETSTORE_USER_SESSION", oldId))
                        .with(request -> {
                            request.setRequestedSessionId(oldId);
                            request.setRequestedSessionIdFromCookie(true);
                            request.setRequestedSessionIdValid(false);
                            return request;
                        }))
                .andExpect(redirectedUrl("/login"))
                .andExpect(unauthenticated());
        assertEquals(0, probe.calls.get());
        verifyNoInteractions(accounts);
    }

    @Test
    void activeCustomerWithoutTheRouteAuthorityGets403() throws Exception {
        Form signedIn = signIn();
        mvc.perform(get(FORBIDDEN_PATH).session(signedIn.session()))
                .andExpect(status().isForbidden())
                .andExpect(xpath("//main/p").string("当前请求无权访问。"));
        assertFalse(signedIn.session().isInvalid());
        assertEquals(0, probe.calls.get());

        var denied = mvc.perform(get(FORBIDDEN_PATH)).andExpect(redirectedUrl("/login")).andReturn();
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        submit(form((MockHttpSession) denied.getRequest().getSession(false)), password, "/main");
        assertEquals(0, probe.calls.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "wrong role", "deleted"})
    void rejectsEachNewRequestWhenTheAccountChangesAfterSignIn(String state) throws Exception {
        Form signedIn = signIn();
        mvc.perform(get(CUSTOMER_PATH).session(signedIn.session())).andExpect(status().isOk());
        when(accounts.selectCustomerState(431L)).thenReturn(switch (state) {
            case "disabled" -> new CustomerStateRow(431L, "Fixture", "CUSTOMER", "DISABLED");
            case "wrong role" -> new CustomerStateRow(431L, "Fixture", "ADMIN", "ENABLED");
            default -> null;
        });
        mvc.perform(get(CUSTOMER_PATH).session(signedIn.session())).andExpect(redirectedUrl("/login"));
        assertTrue(signedIn.session().isInvalid());
        assertEquals(1, probe.calls.get());
    }

    @Test
    void accountLookupFailureStopsTheProtectedRequestWithASafeError() throws Exception {
        Form signedIn = signIn();
        String internalMessage = UUID.randomUUID().toString();
        when(accounts.selectCustomerState(431L)).thenThrow(new DataAccessResourceFailureException(internalMessage));
        var failure = mvc.perform(get(CUSTOMER_PATH).session(signedIn.session()))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/h1").string("暂时无法访问"))
                .andReturn();
        assertFalse(failure.getResponse().getContentAsString().contains(internalMessage));
        assertEquals(0, probe.calls.get());
    }

    @Test
    void catalogRemainsPublicWhenTheSignedInAccountIsDisabled() throws Exception {
        Form signedIn = signIn();
        when(accounts.selectCustomerState(431L))
                .thenReturn(new CustomerStateRow(431L, "Fixture", "CUSTOMER", "DISABLED"));

        mvc.perform(get("/main").session(signedIn.session()))
                .andExpect(status().isOk())
                .andExpect(unauthenticated())
                .andExpect(xpath("//a[normalize-space()='会员登录']").exists())
                .andExpect(xpath("//form[@action='/logout']").doesNotExist());
        assertTrue(signedIn.session().isInvalid());
    }

    @Test
    void catalogReturnsASafeErrorWhenTheNavigationIdentityCannotBeChecked() throws Exception {
        Form signedIn = signIn();
        String internalMessage = UUID.randomUUID().toString();
        when(accounts.selectCustomerState(431L)).thenThrow(new DataAccessResourceFailureException(internalMessage));

        var failure = mvc.perform(get("/main").session(signedIn.session()))
                .andExpect(status().isInternalServerError())
                .andExpect(xpath("//main/h1").string("暂时无法访问"))
                .andExpect(xpath("//form[@action='/logout']").doesNotExist())
                .andReturn();
        assertFalse(failure.getResponse().getContentAsString().contains(internalMessage));
        verifyNoInteractions(categories, products);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/logout", CUSTOMER_PATH})
    void rejectsMissingWrongAndForeignTokensBeforeRecheckingIdentity(String endpoint) throws Exception {
        Form signedIn = signIn();
        Form other = form(null);
        clearInvocations(accounts);
        for (String token : new String[] {null, "invalid", other.token()}) {
            var request = post(endpoint).session(signedIn.session());
            if (token != null) {
                request.param("_csrf", token);
            }
            mvc.perform(request).andExpect(status().isForbidden())
                    .andExpect(xpath("//main/p").string("表单校验失败，请重新打开页面后提交。"));
        }
        assertFalse(signedIn.session().isInvalid());
        assertNotNull(signedIn.session().getAttribute(SPRING_SECURITY_CONTEXT_KEY));
        assertEquals(0, probe.calls.get());
        verifyNoInteractions(accounts);
    }

    @Test
    void aValidTokenCannotAuthorizeAnAnonymousPostOrReplayItOnLogin() throws Exception {
        var anonymous = form(null);
        for (String endpoint : new String[] {CUSTOMER_PATH, "/logout"}) {
            mvc.perform(post(endpoint).session(anonymous.session()).param("_csrf", anonymous.token())
                            .param("user_id", "431").param("role", "CUSTOMER"))
                    .andExpect(redirectedUrl("/login"))
                    .andExpect(unauthenticated());
        }
        verifyNoInteractions(accounts);
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        submit(anonymous, password, "/main");
        assertEquals(0, probe.calls.get());

        Form fresh = form(anonymous.session());
        mvc.perform(post(CUSTOMER_PATH).session(fresh.session()).param("_csrf", fresh.token())
                        .param("user_id", "2").param("role", "ADMIN"))
                .andExpect(status().isOk()).andExpect(content().string("431"));
        assertEquals(1, probe.calls.get());
    }

    @Test
    void catalogNavigationDisplaysAnEscapedFreshDisplayNameAndARealLogoutForm() throws Exception {
        String displayName = "<示例 &>";
        mvc.perform(get("/main")).andExpect(status().isOk())
                .andExpect(xpath("//a[normalize-space()='会员登录']/@href").string("/login?returnTo=/main"))
                .andExpect(xpath("//form[@action='/logout']").doesNotExist());
        Form signedIn = signIn();
        when(accounts.selectCustomerState(431L))
                .thenReturn(new CustomerStateRow(431L, displayName, "CUSTOMER", "ENABLED"));
        var result = mvc.perform(get("/main").session(signedIn.session())).andExpect(status().isOk())
                .andExpect(xpath("//div[@class='account-controls']/span").string(displayName))
                .andExpect(xpath("//form[@action='/logout' and @method='post']//input[@name='_csrf']").nodeCount(1))
                .andReturn();
        String html = result.getResponse().getContentAsString();
        assertFalse(html.contains(displayName));
        assertTrue(html.contains("&lt;示例 &amp;&gt;"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/product?id=3", "/category?keyword=%E7%8C%AB%26%2B&sort=NEWEST&page=2"})
    void acceptsOnlyValidatedPublicGetTargets(String target) throws Exception {
        signInTo(target, target);
    }

    @Test
    void keepsAValidCategoryReturnWithUnicodeWhitespaceAroundTheKeyword() throws Exception {
        String prefix = "/category?keyword=%C2%A0";
        String encodedKeyword = "%E7%8C%AB".repeat(120);
        String suffix = "%E2%80%AF&sort=NEWEST";
        String target = prefix + encodedKeyword + suffix;
        signInTo(target, target);
        signInTo(prefix + encodedKeyword + "%E7%8C%AB" + suffix, "/main");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.invalid/main", "//example.invalid/main", "/%2Fexample.invalid",
            "/login", "/unknown", "/main#tab", "/product", "/product?id=3&id=4", "/category?pageSize=0",
            "/category?keyword=%0D%0Aheader"})
    void invalidReturnTargetsFallBackToMain(String target) throws Exception {
        signInTo(target, "/main");
    }

    private void signInTo(String candidate, String expected) throws Exception {
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        var form = readForm(mvc.perform(get("/login").param("returnTo", candidate)).andExpect(status().isOk()).andReturn());
        submit(form, password, expected);
    }

    private Form signIn() throws Exception {
        String password = randomPassword();
        account("fixture", password, "CUSTOMER", "ENABLED");
        Form login = form(null);
        submit(login, password, "/main");
        return form(login.session());
    }

    private void submit(Form login, String password, String target) throws Exception {
        mvc.perform(post("/login").session(login.session()).param("_csrf", login.token())
                        .param("username", "fixture").param("password", password))
                .andExpect(authenticated()).andExpect(redirectedUrl(target));
    }

    private Form form(MockHttpSession existing) throws Exception {
        var request = get("/login");
        if (existing != null) {
            request.session(existing);
        }
        return readForm(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    private static Form readForm(MvcResult response) throws Exception {
        var token = TOKEN_INPUT.matcher(response.getResponse().getContentAsString());
        assertTrue(token.find(), "Expected a server-generated CSRF field");
        return new Form((MockHttpSession) response.getRequest().getSession(false), token.group(1));
    }

    private String account(String username, String password, String role, String status) {
        String hash = passwordEncoder.encode(password);
        when(accounts.selectCredentials(username)).thenReturn(new LoginCredentialsRow(431L, hash, role, status));
        when(accounts.selectCustomerState(431L)).thenReturn(new CustomerStateRow(431L, "Fixture", role, status));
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
