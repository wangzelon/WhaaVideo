package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;
import whaa.video.source.FakeYtDlpLaunchers;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class ShareHostHttpTest {

    private static final Path FAKE_YTDLP;

    static {
        try {
            FAKE_YTDLP = FakeYtDlpLaunchers.install();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void ytdlpPath(DynamicPropertyRegistry registry) {
        registry.add("whaa.video.ytdlp-path", () -> FAKE_YTDLP.toString());
    }

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("启动种子写入默认分享域名，含微博与短链")
    void bootstrapSeedsDefaultShareHosts() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        List<Map<String, Object>> hosts = shareHostsOf(admin);

        assertThat(hosts).isNotEmpty();
        assertThat(hosts.stream().map(row -> (String) row.get("host")))
                .contains("douyin.com", "bilibili.com", "weibo.com", "m.weibo.cn", "t.cn", "b23.tv");
    }

    @Test
    @DisplayName("管理员可以增改删分享域名")
    void anAdministratorCanMaintainShareHosts() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map<String, Object>> created = postShareHost(admin, "share-host-test.example", "测试站", true);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String id = (String) created.getBody().get("id");
        assertThat(created.getBody().get("host")).isEqualTo("share-host-test.example");

        ResponseEntity<Map<String, Object>> duplicate =
                postShareHost(admin, "SHARE-HOST-TEST.EXAMPLE", "重复", true);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<Map<String, Object>> updated =
                putShareHost(admin, id, "share-host-test.example", "测试站改名", false);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getBody().get("enabled")).isEqualTo(false);
        assertThat(updated.getBody().get("label")).isEqualTo("测试站改名");

        assertThat(delete(admin, "/share-hosts/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(shareHostsOf(admin).stream().map(row -> (String) row.get("id"))).doesNotContain(id);
    }

    @Test
    @DisplayName("空主机被拒绝")
    void blankHostIsRejected() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        assertThat(postShareHost(admin, "  ", "空", true).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("普通账号不能维护分享域名")
    void anOrdinaryAccountCannotMaintainShareHosts() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        postAccount(admin, "share-host-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("share-host-viewer", "initial-password"));

        assertThat(getShareHosts(viewer).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(postShareHost(viewer, "viewer-blocked.example", "禁止", true).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> shareHostsOf(String token) {
        return (List<Map<String, Object>>) getShareHosts(token).getBody().get("shareHosts");
    }

    private ResponseEntity<Map<String, Object>> getShareHosts(String token) {
        return http.exchange(
                "/share-hosts",
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postShareHost(
            String token, String host, String label, boolean enabled) {
        return http.exchange(
                "/share-hosts",
                HttpMethod.POST,
                new HttpEntity<>(
                        Map.of("host", host, "label", label, "enabled", enabled),
                        headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> putShareHost(
            String token, String id, String host, String label, boolean enabled) {
        return http.exchange(
                "/share-hosts/" + id,
                HttpMethod.PUT,
                new HttpEntity<>(
                        Map.of("host", host, "label", label, "enabled", enabled),
                        headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postAccount(
            String token, String loginName, String password, String kind) {
        Map<String, String> body = Map.of("loginName", loginName, "password", password, "kind", kind);
        return http.exchange(
                "/accounts",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postLogin(String loginName, String password) {
        return http.exchange(
                "/logins",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("loginName", loginName, "password", password)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<String> delete(String token, String path) {
        return http.exchange(
                path,
                HttpMethod.DELETE,
                new HttpEntity<>(headers(token, null)),
                String.class);
    }

    private static HttpHeaders headers(String token, MediaType contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (contentType != null) {
            headers.setContentType(contentType);
        }
        return headers;
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
