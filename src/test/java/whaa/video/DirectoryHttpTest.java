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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase;

@AutoConfigureEmbeddedDatabase(provider = AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "whaa.bootstrap.login-name=admin",
            "whaa.bootstrap.password=correct-password"
        })
class DirectoryHttpTest {

    @Autowired
    private TestRestTemplate http;

    @Test
    @DisplayName("管理员在首页新建的目录位于根目录之下")
    void administratorCreatesAFirstLevelDirectory() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        ResponseEntity<Map<String, Object>> created = postDirectory(admin, "电影");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody().get("name")).isEqualTo("电影");
        assertThat(directoryNames(home(admin))).contains("电影").doesNotContain("根目录");
    }

    @Test
    @DisplayName("一级目录按名称的拼音序排列")
    void firstLevelDirectoriesFollowPinyinOrder() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        postDirectory(admin, "张");
        postDirectory(admin, "李");
        postDirectory(admin, "王");

        assertThat(directoryNames(home(admin)).stream().filter(name -> "张李王".contains(name)).toList())
                .containsExactly("李", "王", "张");
        String li = directoryId(home(admin), "李");
        assertThat((List<?>) openDirectory(admin, li).getBody().get("directories")).isEmpty();
    }

    @Test
    @DisplayName("普通账号可以进入空目录，这一层没有文件也没有下级目录")
    void ordinaryAccountOpensAnEmptyDirectory() {
        String admin = tokenOf(postLogin("admin", "correct-password"));
        String id = (String) postDirectory(admin, "空目录").getBody().get("id");
        postAccount(admin, "visitor", "initial-password", "ORDINARY");
        String viewer = tokenOf(postLogin("visitor", "initial-password"));

        assertThat(directoryNames(home(viewer))).contains("空目录");
        assertThat(http.getForEntity("/directories/" + id, String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map<String, Object>> opened = openDirectory(viewer, id);
        assertThat(opened.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) opened.getBody().get("files")).isEmpty();
        assertThat((List<?>) opened.getBody().get("directories")).isEmpty();
    }

    @Test
    @DisplayName("同一层目录在忽略大小写和首尾空白后不能同名")
    void siblingDirectoryNamesCannotRepeat() {
        String admin = tokenOf(postLogin("admin", "correct-password"));

        assertThat(postDirectory(admin, "  Movie ").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(postDirectory(admin, "\u3000Movie\u3000").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(postDirectory(admin, "movie").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(directoryNames(home(admin)).stream().filter(name -> name.equalsIgnoreCase("movie")).toList())
                .containsExactly("Movie");
    }

    private ResponseEntity<Map<String, Object>> home(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange("/home", HttpMethod.GET, new HttpEntity<>(headers), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> openDirectory(String token, String id) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(
                "/directories/" + id, HttpMethod.GET, new HttpEntity<>(headers), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postAccount(
            String token, String loginName, String password, String kind) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        Map<String, String> body = Map.of("loginName", loginName, "password", password, "kind", kind);
        return http.exchange("/accounts", HttpMethod.POST, new HttpEntity<>(body, headers), new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postDirectory(String token, String name) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(
                "/directories",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name), headers),
                new ParameterizedTypeReference<>() {});
    }

    private ResponseEntity<Map<String, Object>> postLogin(String loginName, String password) {
        return http.exchange(
                "/logins",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("loginName", loginName, "password", password)),
                new ParameterizedTypeReference<>() {});
    }

    private static String directoryId(ResponseEntity<Map<String, Object>> response, String name) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> directories = (List<Map<String, Object>>) response.getBody().get("directories");
        return directories.stream()
                .filter(directory -> name.equals(directory.get("name")))
                .map(directory -> (String) directory.get("id"))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> directoryNames(ResponseEntity<Map<String, Object>> response) {
        List<Map<String, Object>> directories = (List<Map<String, Object>>) response.getBody().get("directories");
        return directories.stream().map(directory -> (String) directory.get("name")).toList();
    }

    private static String tokenOf(ResponseEntity<Map<String, Object>> response) {
        return (String) response.getBody().get("token");
    }
}
