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
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class DirectoryLayerHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("打开目录只列出这一层的文件和下级目录")
    void aDirectoryShowsOnlyItsOwnLayer() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String parent = idOf(postDirectory(admin, "一层", null));
        postDirectory(admin, "张", parent);
        String middle = idOf(postDirectory(admin, "李", parent));
        postDirectory(admin, "王", parent);
        upload(admin, parent, "older.txt", "old");
        Thread.sleep(50);
        upload(admin, parent, "newer.txt", "new");
        upload(admin, middle, "nested.txt", "nested");

        ResponseEntity<Map<String, Object>> opened = openDirectory(admin, parent);

        assertThat(opened.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fileNames(opened)).containsExactly("newer.txt", "older.txt");
        assertThat(directoryNames(opened)).containsExactly("李", "王", "张");
        assertThat(fileNames(openDirectory(admin, middle))).containsExactly("nested.txt");
    }

    @Test
    @DisplayName("改名和移动不改变入库时间，也不能把目录移进自己的下级")
    void renameAndMoveKeepTheIngestTime() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String source = idOf(postDirectory(admin, "移出", null));
        String target = idOf(postDirectory(admin, "移入", null));
        ResponseEntity<Map<String, Object>> uploaded = upload(admin, source, "keep.txt", "keep");
        String fileId = (String) uploaded.getBody().get("id");
        String ingestedAt = (String) uploaded.getBody().get("ingestedAt");
        Thread.sleep(50);
        String laterId = (String) upload(admin, source, "later.txt", "later").getBody().get("id");

        ResponseEntity<Map<String, Object>> renamed =
                patch(admin, "/files/" + fileId, Map.of("name", "renamed.txt"));
        ResponseEntity<Map<String, Object>> moved =
                patch(admin, "/files/" + fileId, Map.of("directoryId", target));
        ResponseEntity<Map<String, Object>> directoryMoved =
                patch(admin, "/directories/" + source, Map.of("parentId", target));

        assertThat(renamed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(renamed.getBody().get("ingestedAt")).isEqualTo(ingestedAt);
        assertThat(moved.getBody().get("ingestedAt")).isEqualTo(ingestedAt);
        assertThat(fileNames(openDirectory(admin, target))).contains("renamed.txt");
        assertThat(fileNames(openDirectory(admin, source))).doesNotContain("renamed.txt");
        assertThat(directoryNames(openDirectory(admin, target))).contains("移出");
        assertThat(directoryNames(home(admin))).doesNotContain("移出");
        List<String> homeIds = fileIds(library(admin));
        assertThat(homeIds.indexOf(laterId)).isLessThan(homeIds.indexOf(fileId));
        assertThat(patch(admin, "/directories/" + target, Map.of("parentId", source)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(directoryMoved.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("删除目录会带走其中的下级目录和文件")
    void deletingADirectoryRemovesWhatItContains() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String top = idOf(postDirectory(admin, "会删", null));
        String child = idOf(postDirectory(admin, "下级", top));
        String fileId = (String) upload(admin, child, "gone.txt", "gone").getBody().get("id");

        ResponseEntity<String> deleted = delete(admin, "/directories/" + top);

        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(openDirectory(admin, top).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(openDirectory(admin, child).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(fileIds(library(admin))).doesNotContain(fileId);
    }

    @Test
    @DisplayName("再上传同名文件不会覆盖已经入库的那一份，删除视频后它不再出现")
    void aSecondUploadDoesNotReplaceTheOriginal() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "不覆盖", null));
        ResponseEntity<Map<String, Object>> first = upload(admin, directory, "clip.mp4", "original");
        String fileId = (String) first.getBody().get("id");
        String ingestedAt = (String) first.getBody().get("ingestedAt");

        ResponseEntity<Map<String, Object>> second = upload(admin, directory, "clip.mp4", "replacement");
        ResponseEntity<String> overwrite = http.exchange(
                "/files/" + fileId,
                HttpMethod.POST,
                new HttpEntity<>(multipart("clip.mp4", "replacement"), headers(admin, MediaType.MULTIPART_FORM_DATA)),
                String.class);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getBody().get("id")).isNotEqualTo(fileId);
        assertThat(ingestedAtOf(openDirectory(admin, directory), fileId)).isEqualTo(ingestedAt);
        assertThat(overwrite.getStatusCode().is2xxSuccessful()).isFalse();

        assertThat(delete(admin, "/files/" + fileId).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(fileIds(openDirectory(admin, directory))).doesNotContain(fileId);
        assertThat(fileIds(library(admin))).doesNotContain(fileId);
    }

    @Test
    @DisplayName("普通账号不能改名、移动或删除")
    void anOrdinaryAccountCannotChangeTheLibrary() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "只看", null));
        String fileId = (String) upload(admin, directory, "locked.txt", "locked").getBody().get("id");
        postAccount(admin, "layer-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("layer-viewer", "initial-password"));

        assertThat(patch(viewer, "/files/" + fileId, Map.of("name", "changed.txt")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(patch(viewer, "/files/" + fileId, Map.of("directoryId", "root")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(patch(viewer, "/directories/" + directory, Map.of("name", "改掉")).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(delete(viewer, "/files/" + fileId).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(delete(viewer, "/directories/" + directory).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(fileNames(openDirectory(viewer, directory))).containsExactly("locked.txt");
    }

    @Test
    @DisplayName("列出的文件带上它所在的目录和完整路径")
    void listedFilesNameTheirDirectory() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String top = idOf(postDirectory(admin, "路径-顶层", null));
        String nested = idOf(postDirectory(admin, "路径-下层", top));
        upload(admin, nested, "nested-path.txt", "path");

        Map<String, Object> listed = fileNamed(library(admin), "nested-path.txt");

        assertThat(listed.get("directoryId")).isEqualTo(nested);
        assertThat(listed.get("directoryName")).isEqualTo("路径-下层");
        assertThat(listed.get("directoryPath")).isEqualTo("根目录 / 路径-顶层 / 路径-下层");
    }

    @Test
    @DisplayName("根目录只列出直接放在根目录的文件")
    void rootShowsOnlyItsOwnFiles() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String inside = idOf(postDirectory(admin, "根-里层", null));
        upload(admin, null, "root-only.txt", "root");
        upload(admin, inside, "inside-only.txt", "inside");

        ResponseEntity<Map<String, Object>> root = http.exchange(
                "/directories/root",
                HttpMethod.GET,
                new HttpEntity<>(headers(admin, null)),
                new ParameterizedTypeReference<>() {});

        assertThat(root.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(root.getBody().get("name")).isEqualTo("根目录");
        assertThat(fileNames(root)).contains("root-only.txt").doesNotContain("inside-only.txt");
        assertThat(directoryNames(root)).contains("根-里层");
        assertThat(fileNames(library(admin))).contains("root-only.txt", "inside-only.txt");
    }

    @Test
    @DisplayName("资源库列表按页返回，新的在前，并带上总数")
    void libraryListIsPaged() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "分页-目录", null));
        for (int index = 0; index < 5; index++) {
            upload(admin, directory, "page-" + index + ".txt", "page " + index);
        }

        ResponseEntity<Map<String, Object>> first = listFiles(admin, directory, 0, 2);
        ResponseEntity<Map<String, Object>> last = listFiles(admin, directory, 2, 2);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().get("total")).isEqualTo(5);
        assertThat(first.getBody().get("page")).isEqualTo(0);
        assertThat(first.getBody().get("size")).isEqualTo(2);
        assertThat(fileNames(first)).containsExactly("page-4.txt", "page-3.txt");
        assertThat(fileNames(last)).containsExactly("page-0.txt");
    }

    @Test
    @DisplayName("资源库列表的每页条数有上下限")
    void pageSizeIsClamped() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "分页-上限", null));
        upload(admin, directory, "clamp.txt", "clamp");

        assertThat(listFiles(admin, directory, 0, 1000).getBody().get("size")).isEqualTo(200);
        assertThat(listFiles(admin, directory, 0, 0).getBody().get("size")).isEqualTo(1);
        assertThat(listFiles(admin, directory, -3, 10).getBody().get("page")).isEqualTo(0);
    }

    private ResponseEntity<Map<String, Object>> listFiles(
            String token, String directoryId, int page, int size) {
        String path = "/files?page=" + page + "&size=" + size + "&directoryId=" + directoryId;
        return http.exchange(
                path,
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> upload(
            String token, String directoryId, String filename, String content) {
        MultiValueMap<String, Object> body = multipart(filename, content);
        if (directoryId != null) {
            body.add("directoryId", directoryId);
        }
        return http.exchange(
                "/files",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.MULTIPART_FORM_DATA)),
                new ParameterizedTypeReference<>() {});
    }

    private static MultiValueMap<String, Object> multipart(String filename, String content) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content.getBytes()) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        return body;
    }

    private ResponseEntity<Map<String, Object>> patch(String token, String path, Map<String, String> body) {
        HttpHeaders headers = headers(token, MediaType.APPLICATION_JSON);
        return http.exchange(path, HttpMethod.PATCH, new HttpEntity<>(body, headers), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<String> delete(String token, String path) {
        return http.exchange(path, HttpMethod.DELETE, new HttpEntity<>(headers(token, null)), String.class);
    }

    private ResponseEntity<Map<String, Object>> home(String token) {
        return http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> library(String token) {
        return http.exchange(
                "/files?size=200", HttpMethod.GET, new HttpEntity<>(headers(token, null)), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> openDirectory(String token, String id) {
        return http.exchange(
                "/directories/" + id,
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postDirectory(String token, String name, String parentId) {
        Map<String, String> body = parentId == null ? Map.of("name", name) : Map.of("name", name, "parentId", parentId);
        return http.exchange(
                "/directories",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.APPLICATION_JSON)),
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
    private static String ingestedAtOf(ResponseEntity<Map<String, Object>> response, String id) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream()
                .filter(file -> id.equals(file.get("id")))
                .map(file -> (String) file.get("ingestedAt"))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> fileIds(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream().map(file -> (String) file.get("id")).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<String> fileNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream().map(file -> (String) file.get("name")).toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> fileNamed(
            ResponseEntity<Map<String, Object>> response, String name) {
        List<Map<String, Object>> files = (List<Map<String, Object>>) response.getBody().get("files");
        return files.stream()
                .filter(file -> name.equals(file.get("name")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> directoryNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> directories = (List<Map<String, Object>>) response.getBody().get("directories");
        return directories.stream().map(directory -> (String) directory.get("name")).toList();
    }

    private static String idOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("id");
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
