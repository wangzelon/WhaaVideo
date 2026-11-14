package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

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

