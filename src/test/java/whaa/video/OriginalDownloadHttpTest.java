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
import org.springframework.http.ContentDisposition;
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
class OriginalDownloadHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员账号可以下载入库时的原件，内容与上传的那一份相同")
    void administratorDownloadsTheIngestedOriginal() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "download-me.txt", "downloaded bytes"));

        ResponseEntity<byte[]> response = download(admin, fileId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("downloaded bytes".getBytes(StandardCharsets.UTF_8));
        ContentDisposition disposition =
                ContentDisposition.parse(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
        assertThat(disposition.getType()).isEqualTo("attachment");
        assertThat(disposition.getFilename()).isEqualTo("download-me.txt");
    }

    @Test
    @DisplayName("中文文件名在下载的响应头里仍然可以读出来")
    void aChineseNameSurvivesTheDownloadHeader() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "月度报告.pdf", "%PDF-1.4 report"));

        ResponseEntity<byte[]> response = download(admin, fileId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).contains("filename*=UTF-8''");
        ContentDisposition disposition =
                ContentDisposition.parse(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
        assertThat(disposition.getFilename()).isEqualTo("月度报告.pdf");
    }

    @Test
    @DisplayName("普通账号不能下载原件")
    void anOrdinaryAccountCannotDownloadTheOriginal() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "admin-only.txt", "secret bytes"));
        postAccount(admin, "download-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("download-viewer", "initial-password"));

        assertThat(download(viewer, fileId).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("没有登录不能下载原件")
    void downloadingRequiresLogin() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = idOf(upload(admin, "needs-login.txt", "bytes"));

        ResponseEntity<byte[]> response = http.exchange(
                "/files/" + fileId + "/original",
                HttpMethod.GET,
                new HttpEntity<>(new HttpHeaders()),
                byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("文件不存在时下载得到 404")
    void anUnknownFileCannotBeDownloaded() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<byte[]> response = download(admin, "00000000-0000-0000-0000-000000000000");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("下载原件不改变入库时间和最新列表的先后")
    void downloadingDoesNotChangeTheLibrary() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, "kept.txt", "kept");
        String fileId = idOf(uploaded);
        String ingestedAt = (String) uploaded.getBody().get("ingestedAt");

        assertThat(download(admin, fileId).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map<String, Object>> home = http.exchange(
                "/files?size=200",
                HttpMethod.GET,
                new HttpEntity<>(headers(admin, null)),
                new ParameterizedTypeReference<>() {});
        Map<String, Object> listed = firstFile(home, fileId);
        assertThat(listed.get("ingestedAt")).isEqualTo(ingestedAt);
    }

    private ResponseEntity<byte[]> download(String token, String fileId) {
        return http.exchange(
                "/files/" + fileId + "/original",
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstFile(ResponseEntity<Map<String, Object>> response, String fileId) {
        return ((java.util.List<Map<String, Object>>) response.getBody().get("files")).stream()
                .filter(file -> fileId.equals(file.get("id")))
                .findFirst()
                .orElseThrow();
    }

    private static String idOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("id");
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
