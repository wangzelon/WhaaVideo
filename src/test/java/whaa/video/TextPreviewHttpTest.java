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
            "whaa.bootstrap.password=correct-password",
            "whaa.onlyoffice.public-url=http://localhost:8081",
            "whaa.onlyoffice.jwt-secret=test-onlyoffice-secret"
        })
class TextPreviewHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("纯文本文件算可预览，配置交给 ONLYOFFICE 的文字编辑器")
    @SuppressWarnings("unchecked")
    void plainTextIsPreviewedByTheWordEditor() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        ResponseEntity<Map<String, Object>> uploaded =
                upload(admin, "会议记录.txt", "第一行\n第二行\n");
        String fileId = idOf(uploaded);

        assertThat(uploaded.getBody().get("previewable")).isEqualTo(true);

        ResponseEntity<Map<String, Object>> preview = http.exchange(
                "/files/" + fileId + "/preview",
                HttpMethod.GET,
                new HttpEntity<>(headers(admin)),
                new ParameterizedTypeReference<>() {});

        assertThat(preview.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) preview.getBody().get("apiScriptUrl")).endsWith("/web-apps/apps/api/documents/api.js");
        Map<String, Object> config = (Map<String, Object>) preview.getBody().get("config");
        assertThat(config.get("documentType")).isEqualTo("word");
        Map<String, Object> document = (Map<String, Object>) config.get("document");
        assertThat(document.get("fileType")).isEqualTo("txt");
        assertThat(document.get("title")).isEqualTo("会议记录.txt");
        assertThat((String) config.get("token")).isNotBlank();
    }

    @Test
    @DisplayName("纯文本也能被普通账号预览")
    void anOrdinaryAccountCanPreviewPlainText() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "通知.txt", "通知内容"));
        postAccount(admin, "text-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("text-viewer", "initial-password"));

        ResponseEntity<Map<String, Object>> preview = http.exchange(
                "/files/" + fileId + "/preview",
                HttpMethod.GET,
                new HttpEntity<>(headers(viewer)),
                new ParameterizedTypeReference<>() {});

        assertThat(preview.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("纯文本标成文本，普通账号也能直接拿到内容")
    void plainTextIsServedInlineToBothKinds() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String content = "第一行\n第二行\n";
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, "笔记.txt", content);
        String fileId = idOf(uploaded);
        postAccount(admin, "text-inline-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("text-inline-viewer", "initial-password"));

        assertThat(uploaded.getBody().get("text")).isEqualTo(true);

        ResponseEntity<byte[]> inline = http.exchange(
                "/files/" + fileId + "/inline",
                HttpMethod.GET,
                new HttpEntity<>(headers(viewer)),
                byte[].class);

        assertThat(inline.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inline.getHeaders().getContentType().isCompatibleWith(MediaType.TEXT_PLAIN)).isTrue();
        assertThat(inline.getBody()).isEqualTo(content.getBytes(StandardCharsets.UTF_8));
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
