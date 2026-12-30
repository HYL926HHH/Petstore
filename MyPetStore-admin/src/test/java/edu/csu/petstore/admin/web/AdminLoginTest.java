package edu.csu.petstore.admin.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminLoginTest {

    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @LocalServerPort
    private int port;

    @Test
    void anonymousHomeGoesToLogin() throws Exception {
        HttpResponse<String> response = send(client(), "GET", "/", null, null);

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("location").orElse("")).contains("/login");
    }

    @Test
    void enabledAdminCanLoginAndLogout() throws Exception {
        HttpClient client = client();
        HttpResponse<String> loginPage = send(client, "GET", "/login", null, null);
        assertThat(loginPage.statusCode()).isEqualTo(200);
        assertThat(loginPage.body()).contains("管理员登录");
        assertThat(sessionCookie(loginPage)).startsWith("PETSTORE_ADMIN_SESSION=");

        HttpResponse<String> loggedIn = send(client, "POST", "/login",
                form(csrf(loginPage.body()), "admin", "PetStore123!"),
                sessionCookie(loginPage));
        assertThat(loggedIn.statusCode()).isEqualTo(302);
        assertThat(loggedIn.headers().firstValue("location").orElse("")).endsWith("/");
        String authenticated = sessionCookie(loggedIn);

        HttpResponse<String> home = send(client, "GET", "/", null, authenticated);
        assertThat(home.statusCode()).isEqualTo(200);
        assertThat(home.body()).contains("商城管理员");
        assertThat(home.body()).doesNotContain("PetStore123!");

        HttpResponse<String> loggedOut = send(client, "POST", "/logout",
                form(csrf(home.body()), null, null),
                authenticated);
        assertThat(loggedOut.statusCode()).isEqualTo(302);
        assertThat(loggedOut.headers().firstValue("location").orElse("")).contains("/login");

        HttpResponse<String> afterLogout = send(client, "GET", "/", null, authenticated);
        assertThat(afterLogout.statusCode()).isEqualTo(302);
    }

    @Test
    void rejectedAccountsSeeTheMatchingMessageAndNoPassword() throws Exception {
        assertRejected("admin", "wrong-pass", "账号或密码错误");
        assertRejected("alice", "PetStore123!", "账号或密码错误");
        assertRejected("disabled", "PetStore123!", "账号或密码错误");
        assertRejected("nobody", "PetStore123!", "请注册账号");
        assertRejected("", "", "请输入账号和密码");
    }

    @Test
    void logoutRequiresPostAndCsrf() throws Exception {
        HttpClient client = client();
        HttpResponse<String> loginPage = send(client, "GET", "/login", null, null);
        HttpResponse<String> loggedIn = send(client, "POST", "/login",
                form(csrf(loginPage.body()), "admin", "PetStore123!"),
                sessionCookie(loginPage));
        String authenticated = sessionCookie(loggedIn);
        HttpResponse<String> home = send(client, "GET", "/", null, authenticated);

        HttpResponse<String> getLogout = send(client, "GET", "/logout", null, authenticated);
        assertThat(getLogout.statusCode()).isNotEqualTo(302);

        HttpResponse<String> missingToken = send(client, "POST", "/logout", "x=1", authenticated);
        assertThat(missingToken.statusCode()).isEqualTo(403);

        HttpResponse<String> stillHome = send(client, "GET", "/", null, authenticated);
        assertThat(stillHome.body()).contains("商城管理员");
        assertThat(home.body()).contains("商城管理员");
    }

    private void assertRejected(String username, String password, String message) throws Exception {
        HttpClient client = client();
        HttpResponse<String> loginPage = send(client, "GET", "/login", null, null);
        HttpResponse<String> posted = send(client, "POST", "/login",
                form(csrf(loginPage.body()), username, password),
                sessionCookie(loginPage));
        assertThat(posted.statusCode()).isEqualTo(302);
        assertThat(posted.headers().firstValue("location").orElse("")).contains("/login");
        String cookie = sessionCookie(posted);
        if (cookie == null) {
            cookie = sessionCookie(loginPage);
        }

        HttpResponse<String> again = send(client, "GET", "/login", null, cookie);
        assertThat(again.body()).contains(message);
        if (!username.isEmpty()) {
            assertThat(again.body()).contains("value=\"" + username + "\"");
        }
        if (!password.isEmpty()) {
            assertThat(again.body()).doesNotContain(password);
        }
        assertThat(again.body()).doesNotContain("$2a$");
    }

    private HttpClient client() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private HttpResponse<String> send(HttpClient client, String method, String path, String body, String cookie)
            throws Exception {
        String requestPath = path.startsWith("/admin") ? path : "/admin" + (path.startsWith("/") ? path : "/" + path);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + requestPath));
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        if ("POST".equals(method)) {
            request.header("Content-Type", "application/x-www-form-urlencoded");
            request.POST(HttpRequest.BodyPublishers.ofString(body));
        } else {
            request.GET();
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String form(String csrf, String username, String password) {
        StringBuilder body = new StringBuilder("_csrf=").append(url(csrf));
        if (username != null) {
            body.append("&username=").append(url(username));
        }
        if (password != null) {
            body.append("&password=").append(url(password));
        }
        return body.toString();
    }

    private static String csrf(String html) {
        Matcher matcher = CSRF.matcher(html);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String sessionCookie(HttpResponse<?> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("PETSTORE_ADMIN_SESSION="))
                .map(value -> value.split(";", 2)[0])
                .findFirst()
                .orElse(null);
    }

    private static String url(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
