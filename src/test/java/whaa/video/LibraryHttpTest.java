package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class LibraryHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("部署后的管理员账号用登录名和口令登录后得到 token")
    void seedAdminReceivesToken() {
        ResponseEntity<Map> response = postLogin("admin", "correct-password");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tokenOf(response)).isNotBlank();
    }

    @Test
    @DisplayName("登录从这次起 72 小时后结束")
    void loginLastsSeventyTwoHours() {
        ResponseEntity<Map> response = postLogin("admin", "correct-password");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Instant expiresAt = Instant.parse((String) response.getBody().get("expiresAt"));
        assertThat(expiresAt).isCloseTo(Instant.now().plus(72, ChronoUnit.HOURS), within(5, ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("带着登录的请求把到期时间改到这次请求之后的 72 小时")
    void authenticatedRequestRenewsTheLogin() throws Exception {
        ResponseEntity<Map> login = postLogin("admin", "correct-password");
        Instant originalExpiry = Instant.parse((String) login.getBody().get("expiresAt"));
        Thread.sleep(1100);

        ResponseEntity<Map> home = home(tokenOf(login));

        assertThat(home.getStatusCode()).isEqualTo(HttpStatus.OK);
        Instant renewed = Instant.parse(home.getHeaders().getFirst("X-Login-Expires-At"));
        assertThat(renewed).isAfter(originalExpiry);
        assertThat(renewed).isCloseTo(Instant.now().plus(72, ChronoUnit.HOURS), within(5, ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("带着登录去访问别的地址，也会把到期时间改到这次请求之后的 72 小时")
    void anyRequestCarryingTheLoginRenewsIt() throws Exception {
        ResponseEntity<Map> login = postLogin("admin", "correct-password");
        Instant originalExpiry = Instant.parse((String) login.getBody().get("expiresAt"));
        Thread.sleep(1100);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokenOf(login));

        ResponseEntity<String> other =
                http.exchange("/registrations", HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(other.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        Instant renewed = Instant.parse(other.getHeaders().getFirst("X-Login-Expires-At"));
        assertThat(renewed).isAfter(originalExpiry);
        assertThat(renewed).isCloseTo(Instant.now().plus(72, ChronoUnit.HOURS), within(5, ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("退出只结束这一次登录，另一个端继续有效")
    void logoutEndsOnlyThatLogin() {
        String phone = tokenOf(postLogin("admin", "correct-password"));
        String web = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Void> logout = logout(phone);

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(home(phone).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(home(web).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("错误口令不能登录")
    void wrongPasswordIsRejected() {
        ResponseEntity<Map> response = postLogin("admin", "wrong-password");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("不能自行注册")
    void selfRegistrationIsNotAvailable() {
        ResponseEntity<String> response = http.postForEntity(
                "/registrations", Map.of("loginName", "someone", "password", "secret"), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("没有文件和一级目录时首页是空的")
    void homeIsEmpty() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(tokenOf(postLogin("admin", "correct-password")));

        ResponseEntity<Map> response =
                http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list(response, "files")).isEmpty();
        assertThat(list(response, "directories")).isEmpty();
    }

    @Test
    @DisplayName("未登录不能打开首页")
    void homeRequiresLogin() {
        ResponseEntity<String> response = http.getForEntity("/home", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<Void> logout(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange("/logins/current", HttpMethod.DELETE, new HttpEntity<>(headers), Void.class);
    }

    private ResponseEntity<Map> home(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }

    private ResponseEntity<Map> postLogin(String loginName, String password) {
        return http.postForEntity("/logins", Map.of("loginName", loginName, "password", password), Map.class);
    }

    private static String tokenOf(ResponseEntity<Map> response) {
        return (String) response.getBody().get("token");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(ResponseEntity<Map> response, String name) {
        return (List<Object>) response.getBody().get(name);
    }
}

