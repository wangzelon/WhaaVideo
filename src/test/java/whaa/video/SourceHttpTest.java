package whaa.video;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
class SourceHttpTest {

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

    private HttpServer videos;

    @BeforeEach
    void startVideoServer() throws Exception {
        videos = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        videos.createContext("/good.mp4", exchange -> {
            byte[] body = "video bytes".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "video/mp4");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        videos.createContext("/missing.mp4", exchange -> exchange.sendResponseHeaders(404, -1));
        videos.start();
    }

    @AfterEach
    void stopVideoServer() {
        videos.stop(0);
    }

    @Test
    @DisplayName("页面来源对 B 站分享页会经 yt-dlp 入库")
    void aSharePageSourceIngestsThroughYtDlp() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = idOf(postPageSource(
                admin, "来源-B站", "https://www.bilibili.com/video/BV1xx411c7mD", "root"));

        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> finished = waitForFinish(admin, id);

        assertThat(finished.get("lastImportedCount")).isEqualTo(1);
        assertThat((String) finished.get("lastError")).isBlank();
        assertThat(fileNames(home(admin))).contains("Fake Share Title.mp4");
    }

    @Test
    @DisplayName("页面来源对微博分享页也经 yt-dlp 入库")
    void aWeiboSharePageSourceIngestsThroughYtDlp() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = idOf(postPageSource(
                admin, "来源-微博", "https://m.weibo.cn/detail/1234567890", "root"));

        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> finished = waitForFinish(admin, id);

        assertThat(finished.get("lastImportedCount")).isEqualTo(1);
        assertThat((String) finished.get("lastError")).isBlank();
        assertThat(fileNames(home(admin))).contains("Fake Share Title.mp4");
    }

    @Test
    @DisplayName("页面来源解析不到视频时会记下明确错误，而不是静默成功")
    void aPageSourceWithNoVideosRecordsAnError() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = idOf(postPageSource(admin, "来源-空页", "https://example.com/empty-page", "root"));

        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> finished = waitForFinish(admin, id);

        assertThat(finished.get("lastImportedCount")).isEqualTo(0);
        assertThat((String) finished.get("lastError")).contains("解析出视频");
    }

    @Test
    @DisplayName("执行来源会入库能拿到的地址，并记下没有拿到的地址")
    void anExecutionIngestsWhatItCanAndRecordsTheRest() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String good = "https://example.com/good.mp4";
        String missing = "https://example.com/missing.mp4";
        String id = idOf(postSource(admin, "来源-部分成功", good + "\n" + missing, 0, "root"));

        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> finished = waitForFinish(admin, id);

        assertThat(finished.get("lastImportedCount")).isEqualTo(1);
        assertThat((String) finished.get("lastError")).contains(missing);
        assertThat(fileNames(home(admin))).contains("Fake Share Title.mp4");
    }

    @Test
    @DisplayName("播放列表来源会经 yt-dlp 展开并入库多条")
    void aPlaylistSourceIngestsMultipleVideos() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = idOf(postPageSource(
                admin, "来源-列表", "https://www.youtube.com/playlist?list=PLfake", "root"));

        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> finished = waitForFinish(admin, id);

        assertThat(finished.get("lastImportedCount")).isEqualTo(3);
        assertThat((String) finished.get("lastError")).isBlank();
        assertThat(fileNames(home(admin))).contains("Fake Share Title.mp4");
    }

    @Test
    @DisplayName("来源的周期不得短于 1 小时")
    void aCycleShorterThanAnHourIsRejected() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map<String, Object>> response =
                postSource(admin, "来源-太短", address("/good.mp4"), 30, "root");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("被来源指向的目录不能删除")
    void aDirectoryAUsedByASourceCannotBeDeleted() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "来源目标"));
        postSource(admin, "来源-占住目录", address("/good.mp4"), 0, directory);

        assertThat(delete(admin, "/directories/" + directory).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("删除来源会让已经入库的文件留在目录里")
    void deletingASourceKeepsTheFilesItIngested() throws Exception {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String directory = idOf(postDirectory(admin, "来源-保留文件"));
        String id = idOf(postSource(admin, "来源-保留", address("/good.mp4"), 0, directory));
        assertThat(post(admin, "/sources/" + id + "/executions").getStatusCode()).isEqualTo(HttpStatus.OK);
        waitForFinish(admin, id);

        assertThat(delete(admin, "/sources/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(delete(admin, "/directories/" + directory).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    @DisplayName("普通账号不能创建、执行或删除来源")
    void anOrdinaryAccountCannotMaintainSources() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = idOf(postSource(admin, "来源-只读", address("/good.mp4"), 0, "root"));
        postAccount(admin, "source-viewer", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("source-viewer", "initial-password"));

        assertThat(postSource(viewer, "来源-偷偷", address("/good.mp4"), 0, "root").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(viewer, "/sources/" + id + "/executions").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(delete(viewer, "/sources/" + id).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(getSources(viewer).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private String address(String path) {
        return "http://127.0.0.1:" + videos.getAddress().getPort() + path;
    }

    private Map<String, Object> waitForFinish(String token, String id) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            for (Map<String, Object> source : sourcesOf(token)) {
                if (id.equals(source.get("id"))
                        && Boolean.FALSE.equals(source.get("running"))
                        && !((String) source.get("lastFinishedAt")).isEmpty()) {
                    return source;
                }
            }
            Thread.sleep(200);
        }
        throw new AssertionError("来源没有在时限内执行完");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sourcesOf(String token) {
        return (List<Map<String, Object>>) getSources(token).getBody().get("sources");
    }

    private ResponseEntity<Map<String, Object>> getSources(String token) {
        return http.exchange(
                "/sources",
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postSource(
            String token, String name, String text, int cycleMinutes, String directoryId) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("name", name);
        body.put("sourceText", text);
        body.put("page", false);
        body.put("directoryId", directoryId);
        body.put("cycleMinutes", cycleMinutes == 0 ? null : cycleMinutes);
        return http.exchange(
                "/sources",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postPageSource(
            String token, String name, String text, String directoryId) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("name", name);
        body.put("sourceText", text);
        body.put("page", true);
        body.put("directoryId", directoryId);
        body.put("cycleMinutes", null);
        return http.exchange(
                "/sources",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token, MediaType.APPLICATION_JSON)),
                new ParameterizedTypeReference<>() {});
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

    private ResponseEntity<Map<String, Object>> home(String token) {
        return http.exchange(
                "/home",
                HttpMethod.GET,
                new HttpEntity<>(headers(token, null)),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<String> post(String token, String path) {
        return http.exchange(
                path,
                HttpMethod.POST,
                new HttpEntity<>(headers(token, null)),
                String.class);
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

    @SuppressWarnings("unchecked")
    private static List<String> fileNames(ResponseEntity<Map<String, Object>> response) {
        return ((List<Map<String, Object>>) response.getBody().get("files")).stream()
                .map(file -> (String) file.get("name"))
                .toList();
    }

    private static String idOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("id");
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
