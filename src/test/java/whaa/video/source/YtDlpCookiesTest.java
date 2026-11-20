package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class YtDlpCookiesTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("识别 Netscape Cookie 文件并保存")
    void savesNetscapeCookiesFile() throws Exception {
        Path target = temp.resolve("cookies.txt");
        YtDlpCookies cookies = new YtDlpCookies(target.toString());
        MockMultipartFile upload = new MockMultipartFile(
                "file",
                "cookies.txt",
                "text/plain",
                ("# Netscape HTTP Cookie File\n"
                                + ".xiaohongshu.com\tTRUE\t/\tTRUE\t0\tsession\tabc\n")
                        .getBytes(StandardCharsets.UTF_8));

        cookies.save(upload);

        assertThat(cookies.present()).isTrue();
        assertThat(Files.readString(target)).contains("xiaohongshu.com");
        assertThat(cookies.status().sizeBytes()).isPositive();
    }

    @Test
    @DisplayName("拒绝不像 Cookie 的内容")
    void rejectsNonCookiesContent() {
        YtDlpCookies cookies = new YtDlpCookies(temp.resolve("cookies.txt").toString());
        MockMultipartFile upload = new MockMultipartFile(
                "file", "notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> cookies.save(upload)).isInstanceOf(IllegalArgumentException.class);
        assertThat(cookies.present()).isFalse();
    }

    @Test
    @DisplayName("清除后不再 present")
    void clearRemovesFile() throws Exception {
        Path target = temp.resolve("cookies.txt");
        YtDlpCookies cookies = new YtDlpCookies(target.toString());
        cookies.save(new MockMultipartFile(
                "file",
                "cookies.txt",
                "text/plain",
                ("# Netscape HTTP Cookie File\n" + ".a.com\tTRUE\t/\tFALSE\t0\tk\tv\n")
                        .getBytes(StandardCharsets.UTF_8)));

        cookies.clear();

        assertThat(cookies.present()).isFalse();
        assertThat(Files.exists(target)).isFalse();
    }
}
