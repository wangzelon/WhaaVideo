package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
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
class AccountHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员账号可以创建普通账号，新账号用该登录名和口令登录")
    void administratorCreatesOrdinaryAccount() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map> created = postAccount(admin, "viewer", "initial-password", "ORDINARY");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> login = postLogin("viewer", "initial-password");
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tokenOf(login)).isNotBlank();
    }

    @Test
    @DisplayName("管理员账号可以创建其他管理员账号，新账号用该登录名和口令登录")
    void administratorCreatesAnotherAdministrator() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map> created = postAccount(admin, "second-admin", "initial-password", "ADMINISTRATOR");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(postLogin("second-admin", "initial-password").getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("普通账号不能新建目录、上传或配置来源")
    void ordinaryCannotMaintainTheLibrary() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        postAccount(admin, "blocked", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("blocked", "initial-password"));

        assertThat(post(viewer, "/directories").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(viewer, "/files").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(viewer, "/sources").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(admin, "/directories").getStatusCode()).isNotEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("首页标明这次登录是管理员账号还是普通账号")
    void homeNamesTheAccountKind() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        assertThat(home(admin).getBody().get("accountKind")).isEqualTo("ADMINISTRATOR");

        postAccount(admin, "reader", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("reader", "initial-password"));
        assertThat(home(viewer).getBody().get("accountKind")).isEqualTo("ORDINARY");
    }

    @Test
    @DisplayName("登录名已经存在时不能再创建")
    void duplicateLoginNameIsRejected() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map> created = postAccount(admin, "admin", "another-password", "ORDINARY");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("编码后的创建账号地址仍然要求登录")
    void encodedAccountPathStillRequiresLogin() {
        ResponseEntity<String> response = http.exchange(
                URI.create(http.getRootUri() + "/%61ccounts"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("loginName", "sneak", "password", "secret", "kind", "ADMINISTRATOR")),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(postLogin("sneak", "secret").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<Map> home(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }

    private ResponseEntity<String> post(String token, String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(Map.of(), headers), String.class);
    }

    private ResponseEntity<Map> postAccount(String token, String loginName, String password, String kind) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        Map<String, String> body = Map.of("loginName", loginName, "password", password, "kind", kind);
        return http.exchange("/accounts", HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
    }

    private ResponseEntity<Map> postLogin(String loginName, String password) {
        return http.postForEntity("/logins", Map.of("loginName", loginName, "password", password), Map.class);
    }

    private static String tokenOf(ResponseEntity<Map> response) {
        return (String) response.getBody().get("token");
    }
}
