package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
import org.springframework.web.util.UriComponentsBuilder;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class SearchHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员给文件写多个标签，写法相同只保留一个，普通账号只能看")
    void anAdministratorWritesTagsOntoAFile() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String fileId = (String) upload(admin, "手册.txt", "正文").getBody().get("id");

        ResponseEntity<Map<String, Object>> written =
                putTags(admin, fileId, List.of("安全", " 安全 ", "培训"));

        assertThat(written.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tagsOf(written.getBody())).containsExactlyInAnyOrder("安全", "培训");
        assertThat(tagsOf(fileById(home(admin), fileId))).containsExactlyInAnyOrder("安全", "培训");
        assertThat(tagCatalog(admin)).contains("安全", "培训");

        postAccount(admin, "search-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("search-viewer", "initial-password"));
        assertThat(tagsOf(fileById(home(viewer), fileId))).containsExactlyInAnyOrder("安全", "培训");
        assertThat(putTags(viewer, fileId, List.of("不能写")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(tagsOf(fileById(home(viewer), fileId))).doesNotContain("不能写");
    }

    @Test
    @DisplayName("标签不能贴在目录上，文件删除后没有人再用的标签不再出现")
    void tagsStayOffDirectoriesAndDisappearWhenUnused() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directoryId = idOf(postDirectory(admin, "分类甲"));
        String only = (String) upload(admin, "独自.txt", "独自").getBody().get("id");
        String shared = (String) upload(admin, "共享.txt", "共享").getBody().get("id");
        putTags(admin, only, List.of("独有"));
        putTags(admin, shared, List.of("共用", "独有"));

        ResponseEntity<String> onDirectory = http.exchange(
                "/directories/" + directoryId + "/tags",
                HttpMethod.PUT,
                new HttpEntity<>(Map.of("tags", List.of("分类甲")), headers(admin, MediaType.APPLICATION_JSON)),
                String.class);

        assertThat(onDirectory.getStatusCode().is2xxSuccessful()).isFalse();
        assertThat(openDirectory(admin, directoryId).getBody()).doesNotContainKey("tags");

        assertThat(delete(admin, "/files/" + only).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(tagCatalog(admin)).contains("独有", "共用");
        delete(admin, "/files/" + shared);
        assertThat(tagCatalog(admin)).doesNotContain("独有", "共用");
    }

    @Test
    @DisplayName("按文件名或标签搜索整棵树，不搜目录名和文件内容")
    void searchMatchesNameOrTagAndSkipsDirectoriesAndContent() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        postDirectory(admin, "目录甲");
        upload(admin, "older-notes.txt", "秘密正文");
        Thread.sleep(50);
        String newer = (String) upload(admin, "newer-notes.txt", "别的正文").getBody().get("id");
        putTags(admin, newer, List.of("Safety"));

        assertThat(search(admin, " ").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(search(admin, "").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(fileNames(search(admin, "目录甲"))).isEmpty();
        assertThat(fileNames(search(admin, "秘密"))).isEmpty();

        ResponseEntity<Map<String, Object>> byName = search(admin, "NOTES");
        assertThat(fileNames(byName)).containsExactly("newer-notes.txt", "older-notes.txt");
        // 纯文本现在可以预览，但它仍然只是入库的文件，不能播放。
        assertThat(fileById(byName, newer).get("previewable")).isEqualTo(true);
        assertThat(fileById(byName, newer).get("watchable")).isEqualTo(false);
        assertThat(fileNames(search(admin, "safety"))).containsExactly("newer-notes.txt");
    }

    private ResponseEntity<Map<String, Object>> search(String token, String text) {
        String path = UriComponentsBuilder.fromPath("/search").queryParam("text", text).build().toUriString();
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> putTags(String token, String fileId, List<String> tags) {
        return http.exchange(
                "/files/" + fileId + "/tags",
                HttpMethod.PUT,
                new HttpEntity<>(Map.of("tags", tags), headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> upload(String token, String filename, String content) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content.getBytes()) {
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

    private ResponseEntity<String> delete(String token, String path) {
        return http.exchange(path, HttpMethod.DELETE, new HttpEntity<>(headers(token, null)), String.class);
    }

    private ResponseEntity<Map<String, Object>> home(String token) {
        return http.exchange(
                "/files?size=200", HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> openDirectory(String token, String id) {
        return http.exchange(
                "/directories/" + id, HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postDirectory(String token, String name) {
        return http.exchange(
                "/directories",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postAccount(
            String token, String loginName, String password, String kind) {
        return http.exchange(
                "/accounts",
                HttpMethod.POST,
                new HttpEntity<>(
                        Map.of("loginName", loginName, "password", password, "kind", kind),
                        headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postLogin(String loginName, String password) {
        return http.exchange(
                "/logins",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("loginName", loginName, "password", password)),
                new ParameterizedTypeReference<>() {});
    }

    @SuppressWarnings("unchecked")
    private List<String> tagCatalog(String token) {
        ResponseEntity<Map<String, Object>> response = http.exchange(
                "/tags", HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
        return (List<String>) response.getBody().get("tags");
    }

    @SuppressWarnings("unchecked")
    private static List<String> tagsOf(Map<String, Object> file) {
        return (List<String>) file.get("tags");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> fileById(ResponseEntity<Map<String, Object>> response, String id) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream().filter(file -> id.equals(file.get("id"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> fileNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream().map(file -> (String) file.get("name")).toList();
    }

    private static String idOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("id");
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }

    private static HttpHeaders headers(String token, MediaType contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (contentType != null) {
            headers.setContentType(contentType);
        }
        return headers;
    }
}
