package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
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
class FileHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员把本地文件上传到选定目录，文件名用本地文件名，不能预览也不能播放")
    void administratorUploadsALocalFileIntoTheSelectedDirectory() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directoryId = (String) postDirectory(admin, "培训").getBody().get("id");

        ResponseEntity<Map<String, Object>> uploaded = upload(admin, directoryId, "notes.zip", "hello");

        assertThat(uploaded.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(uploaded.getBody().get("name")).isEqualTo("notes.zip");
        assertThat(uploaded.getBody().get("previewable")).isEqualTo(false);
        assertThat(uploaded.getBody().get("watchable")).isEqualTo(false);
        assertThat(fileNames(library(admin))).contains("notes.zip");
        assertThat(fileNames(openDirectory(admin, directoryId))).containsExactly("notes.zip");
    }

    @Test
    @DisplayName("同一目录里可以有文件名相同的多个文件")
    void theSameDirectoryCanHoldFilesWithTheSameName() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directoryId = (String) postDirectory(admin, "重名").getBody().get("id");

        String first = (String) upload(admin, directoryId, "same.txt", "one").getBody().get("id");
        String second = (String) upload(admin, directoryId, "same.txt", "two").getBody().get("id");

        assertThat(first).isNotEqualTo(second);
        assertThat(fileNames(openDirectory(admin, directoryId))).containsExactlyInAnyOrder("same.txt", "same.txt");
    }

    @Test
    @DisplayName("首页按入库时间从新到旧列出全库文件")
    void homeListsEveryFileNewestFirst() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String earlierDirectory = (String) postDirectory(admin, "早").getBody().get("id");
        String laterDirectory = (String) postDirectory(admin, "晚").getBody().get("id");
        upload(admin, earlierDirectory, "earlier.txt", "old");
        Thread.sleep(50);
        upload(admin, laterDirectory, "later.txt", "new");

        List<String> names = fileNames(library(admin));
        assertThat(names.indexOf("later.txt")).isLessThan(names.indexOf("earlier.txt"));
    }

    @Test
    @DisplayName("直接放进根目录的文件出现在最新列表，首页没有根目录分类")
    void aFilePlacedInTheRootAppearsOnHome() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map<String, Object>> uploaded = upload(admin, null, "root.txt", "root");

        assertThat(uploaded.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(fileNames(library(admin))).contains("root.txt");
        assertThat(directoryNames(home(admin))).doesNotContain("根目录");
    }

    @Test
    @DisplayName("普通账号能在首页看到已入库的文件，但不能上传")
    void ordinaryAccountSeesFilesAndCannotUpload() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        upload(admin, null, "visible.txt", "see");
        postAccount(admin, "viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("viewer", "initial-password"));

        assertThat(fileNames(library(viewer))).contains("visible.txt");
        assertThat(upload(viewer, null, "hidden.txt", "no").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(fileNames(library(viewer))).doesNotContain("hidden.txt");
    }

    private ResponseEntity<Map<String, Object>> upload(
            String token, String directoryId, String filename, String content) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        if (directoryId != null) {
            body.add("directoryId", directoryId);
        }
        body.add("file", new ByteArrayResource(content.getBytes()) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        return http.exchange(
                "/files", HttpMethod.POST, new HttpEntity<>(body, headers), new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> home(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers), new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> library(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(
                "/files?size=200", HttpMethod.GET, new HttpEntity<>(headers), new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> openDirectory(String token, String id) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(
                "/directories/" + id, HttpMethod.GET, new HttpEntity<>(headers), new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> postAccount(
            String token, String loginName, String password, String kind) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        Map<String, String> body = Map.of("loginName", loginName, "password", password, "kind", kind);
        return http.exchange(
                "/accounts", HttpMethod.POST, new HttpEntity<>(body, headers), new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> postDirectory(String token, String name) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(
                "/directories",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers),
                new ParameterizedTypeReferenceMap());
    }

    private ResponseEntity<Map<String, Object>> postLogin(String loginName, String password) {
        return http.exchange(
                "/logins",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("loginName", loginName, "password", password)),
                new ParameterizedTypeReferenceMap());
    }

    @SuppressWarnings("unchecked")
    private static List<String> directoryNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> directories = (List<Map<String, Object>>) response.getBody().get("directories");
        return directories.stream().map(directory -> (String) directory.get("name")).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<String> fileNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream().map(file -> (String) file.get("name")).toList();
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }

    private static final class ParameterizedTypeReferenceMap
            extends org.springframework.core.ParameterizedTypeReference<Map<String, Object>> {}
}
