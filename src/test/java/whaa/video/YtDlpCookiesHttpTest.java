package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;
import whaa.video.source.FakeYtDlpLaunchers;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class YtDlpCookiesHttpTest {

    private static final Path FAKE_YTDLP;
    private static final Path COOKIES_PATH;

    static {
        try {
            FAKE_YTDLP = FakeYtDlpLaunchers.install();
            COOKIES_PATH = Files.createTempDirectory("whaa-ytdlp-cookies-").resolve("ytdlp-cookies.txt");
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void paths(DynamicPropertyRegistry registry) {
        registry.add("whaa.video.ytdlp-path", () -> FAKE_YTDLP.toString());
        registry.add("whaa.video.ytdlp-cookies-path", () -> COOKIES_PATH.toString());
    }

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员可以上传和清除 yt-dlp Cookie 文件")
    void anAdministratorCanUploadAndClearCookies() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        assertThat(getCookies(admin).getBody().get("present")).isEqualTo(false);

        ResponseEntity<Map<String, Object>> uploaded = postCookies(
                admin,
                "# Netscape HTTP Cookie File\n.example.com\tTRUE\t/\tFALSE\t0\tsession\tok\n");
        assertThat(uploaded.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(uploaded.getBody().get("present")).isEqualTo(true);

        assertThat(deleteCookies(admin).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(getCookies(admin).getBody().get("present")).isEqualTo(false);
    }

    @Test
    @DisplayName("普通账号不能维护 Cookie 文件")
    void anOrdinaryAccountCannotMaintainCookies() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        postAccount(admin, "cookie-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("cookie-viewer", "initial-password"));

        assertThat(getCookies(viewer).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(postCookies(viewer, "# Netscape HTTP Cookie File\n").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    private ResponseEntity<Map<String, Object>> getCookies(String token) {
        return http.exchange(
                "/ytdlp-cookies",
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postCookies(String token, String body) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(body.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "cookies.txt";
            }
        });
        HttpHeaders headers = headers(token, MediaType.MULTIPART_FORM_DATA);
        return http.exchange(
                "/ytdlp-cookies",
                HttpMethod.POST,
                new HttpEntity<>(form, headers),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Void> deleteCookies(String token) {
        return http.exchange(
                "/ytdlp-cookies",
                HttpMethod.DELETE,
                new HttpEntity<>(headers(token, null)),
                Void.class);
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
