package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class YtDlpShareVideosTest {

    private final YtDlpShareVideos videos = new YtDlpShareVideos("yt-dlp");

    @Test
    @DisplayName("规范化分享地址时去掉无关查询参数")
    void canonicalAddressDropsNoiseQuery() {
        URI page = URI.create("https://www.bilibili.com/video/BV1xx411c7mD/?spm_id_from=333&p=2");
        assertThat(videos.canonicalAddress(page))
                .isEqualTo("https://www.bilibili.com/video/BV1xx411c7mD?p=2");
    }

    @Test
    @DisplayName("把登录付费 DRM 失败映射成中文说明")
    void mapsRestrictedFailuresToChinese() {
        URI page = URI.create("https://www.iqiyi.com/v_abc.html");
        assertThat(YtDlpShareVideos.friendlyError("ERROR: Login required", page))
                .contains("登录墙");
        assertThat(YtDlpShareVideos.friendlyError("premium members only", page))
                .contains("付费墙");
        assertThat(YtDlpShareVideos.friendlyError("DRM protected stream", page))
                .contains("DRM");
    }

    @Test
    @DisplayName("假 yt-dlp 能写出视频字节并带上标题文件名")
    void downloadsThroughFakeBinary() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString());

        YtDlpShareVideos.DownloadedVideo downloaded = client.download(FakeYtDlpLaunchers.sampleSharePage());

        assertThat(downloaded.fileName()).isEqualTo("Fake Share Title.mp4");
        assertThat(new String(downloaded.bytes(), StandardCharsets.UTF_8))
                .isEqualTo("fake-ytdlp-video-bytes");
    }

    @Test
    @DisplayName("假 yt-dlp 不存在时给出失败信息")
    void missingBinaryFailsClearly() {
        YtDlpShareVideos client = new YtDlpShareVideos("yt-dlp-does-not-exist-whaa");
        assertThatThrownBy(() -> client.download(FakeYtDlpLaunchers.sampleSharePage()))
                .isInstanceOf(Exception.class);
    }
}
