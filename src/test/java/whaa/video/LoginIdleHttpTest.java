package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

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
            "whaa.bootstrap.password=correct-password",
            "whaa.login.lifetime=PT2S"
        })
class LoginIdleHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("连续超过时限没有任何请求后，这次登录结束")
    void idleLoginEnds() throws Exception {
        String token = tokenOf(postLogin("admin", "correct-password"));
        Thread.sleep(2500);

        assertThat(home(token).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("使用会把登录延过原来的到期时间，之后闲置才结束")
    void useExtendsTheLoginPastItsOriginalDeadline() throws Exception {
        String token = tokenOf(postLogin("admin", "correct-password"));
        Thread.sleep(1200);

        assertThat(home(token).getStatusCode()).isEqualTo(HttpStatus.OK);
        Thread.sleep(1200);
        assertThat(home(token).getStatusCode()).isEqualTo(HttpStatus.OK);
        Thread.sleep(2500);
        assertThat(home(token).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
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
}
