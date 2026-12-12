package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class HtmlPreviewHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("HTML 标成可直接打开的网页，不走办公预览")
    void htmlIsMarkedForDirectPreview() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, "说明.html", "<p>说明</p>");

        assertThat(uploaded.getBody().get("html")).isEqualTo(true);
        assertThat(uploaded.getBody().get("text")).isEqualTo(false);
        assertThat(uploaded.getBody().get("image")).isEqualTo(false);
        assertThat(uploaded.getBody().get("previewable")).isEqualTo(false);
        assertThat(preview(admin, idOf(uploaded)).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("htm 与 html 一样可以直接打开")
    void htmIsTheSameKindOfPage() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, "说明.HTM", "<p>说明</p>");

        assertThat(uploaded.getBody().get("html")).isEqualTo(true);
    }

    @Test
    @DisplayName("普通账号可以直接拿到 HTML，响应把页面隔离开")
    void anOrdinaryAccountCanOpenHtml() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String content = "<!doctype html><title>页</title><p>正文</p>";
        String fileId = idOf(upload(admin, "页.html", content));
        postAccount(admin, "html-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("html-viewer", "initial-password"));

        ResponseEntity<byte[]> response = inline(viewer, fileId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_HTML);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("inline");
        assertThat(response.getHeaders().getFirst("Content-Security-Policy")).contains("sandbox");
        assertThat(response.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getBody()).isEqualTo(content.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseEntity<byte[]> inline(String token, String fileId) {
        return http.exchange(
                "/files/" + fileId + "/inline",
                HttpMethod.GET,
                new HttpEntity<>(headers(token)),
                byte[].class);
    }

    private ResponseEntity<Map<String, Object>> preview(String token, String fileId) {
        return http.exchange(
                "/files/" + fileId + "/preview",
                HttpMethod.GET,
                new HttpEntity<>(headers(token)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> upload(String token, String filename, String content) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        return http.exchange(
                "/files",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.MULTIPART_FORM_DATA)),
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

    private static HttpHeaders headers(String token, MediaType contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (contentType != null) {
            headers.setContentType(contentType);
        }
        return headers;
    }

    private static HttpHeaders headers(String token) {
        return headers(token, null);
    }

    private static String idOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("id");
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
