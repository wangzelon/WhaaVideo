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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class ImagePreviewHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("图片在列表里标成可预览的图片")
    void picturesAreMarkedAsImages() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, "图表.png", "png bytes");

        assertThat(uploaded.getBody().get("image")).isEqualTo(true);
        assertThat(uploaded.getBody().get("previewable")).isEqualTo(false);
    }

    @Test
    @DisplayName("普通账号可以拿到图片本身")
    void anOrdinaryAccountCanFetchThePicture() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "photo.jpg", "jpg bytes"));
        postAccount(admin, "image-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("image-viewer", "initial-password"));

        ResponseEntity<byte[]> response = inline(viewer, fileId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("jpg bytes".getBytes(StandardCharsets.UTF_8));
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("inline");
    }

    @Test
    @DisplayName("非图片文件不能从图片地址取")
    void nonPicturesAreNotServedInline() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "archive.zip", "zip bytes"));

        assertThat(inline(admin, fileId).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("没有登录不能取图片")
    void picturesStillNeedLogin() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "needs-login.png", "png bytes"));

        ResponseEntity<byte[]> response = http.exchange(
                "/files/" + fileId + "/inline",
                HttpMethod.GET,
                new HttpEntity<>(new HttpHeaders()),
                byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<byte[]> inline(String token, String fileId) {
        return http.exchange(
                "/files/" + fileId + "/inline",
                HttpMethod.GET,
                new HttpEntity<>(headers(token)),
                byte[].class);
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
