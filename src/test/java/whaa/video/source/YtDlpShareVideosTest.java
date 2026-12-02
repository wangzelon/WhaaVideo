package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class YtDlpShareVideosTest {

    @TempDir
    Path temp;

    private YtDlpCookies cookies;
    private Path downloadRoot;
    private YtDlpShareVideos videos;

    @BeforeEach
    void setUp() {
        cookies = new YtDlpCookies(temp.resolve("missing-cookies.txt").toString());
        downloadRoot = temp.resolve("ytdlp-downloads");
        videos = new YtDlpShareVideos("yt-dlp", cookies, downloadRoot);
    }

    @Test
    @DisplayName("规范化分享地址时去掉无关查询参数，保留列表参数")
    void canonicalAddressDropsNoiseQuery() {
        URI page = URI.create("https://www.bilibili.com/video/BV1xx411c7mD/?spm_id_from=333&p=2");
        assertThat(videos.canonicalAddress(page))
                .isEqualTo("https://www.bilibili.com/video/BV1xx411c7mD?p=2");
        URI playlist = URI.create("https://www.youtube.com/playlist?list=PLabc&utm_source=x");
        assertThat(videos.canonicalAddress(playlist))
                .isEqualTo("https://www.youtube.com/playlist?list=PLabc");
    }

    @Test
    @DisplayName("解析 yt-dlp 进度行得到百分比和速度")
    void parsesDownloadProgressLines() {
        YtDlpShareVideos.LineProgress line = YtDlpShareVideos.parseDownloadProgress(
                "[download]  45.2% of ~ 10.00MiB at  1.23MiB/s ETA 00:05");
        assertThat(line).isNotNull();
        assertThat(line.percent()).isEqualTo(45.2);
        assertThat(line.speed()).isEqualTo("1.23MiB/s");
        assertThat(line.eta()).isEqualTo("00:05");

        YtDlpShareVideos.LineProgress fragment =
                YtDlpShareVideos.parseDownloadProgress("[download] Downloading fragment 45/100");
        assertThat(fragment).isNotNull();
        assertThat(fragment.percent()).isEqualTo(45.0);
        assertThat(fragment.raw()).contains("分片 45/100");
    }

    @Test
    @DisplayName("把登录付费 DRM 失败映射成中文说明")
    void mapsRestrictedFailuresToChinese() {
        URI page = URI.create("https://www.iqiyi.com/v_abc.html");
        assertThat(YtDlpShareVideos.friendlyError("ERROR: Login required", page, false))
                .contains("上传 Cookie");
        assertThat(YtDlpShareVideos.friendlyError("ERROR: Login required", page, true))
                .contains("重新上传");
        assertThat(YtDlpShareVideos.friendlyError("premium members only", page))
                .contains("付费墙");
        assertThat(YtDlpShareVideos.friendlyError("DRM protected stream", page))
                .contains("DRM");
    }

    @Test
    @DisplayName("解析 expand 输出并按上限截断")
    void parseExpandLinesTruncatesAtLimit() {
        String log = IntStream.rangeClosed(1, 105)
                .mapToObj(i -> "https://www.youtube.com/watch?v=v" + i)
                .collect(Collectors.joining("\n"));
        List<YtDlpShareVideos.PlaylistEntry> parsed =
                YtDlpShareVideos.parseExpandLines(log, "https://www.youtube.com/playlist?list=x");
        assertThat(parsed).hasSize(105);
        assertThat(parsed.get(0).address()).isEqualTo("https://www.youtube.com/watch?v=v1");
    }

    @Test
    @DisplayName("假 yt-dlp expand 单视频返回一条")
    void expandSingleVideoThroughFakeBinary() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);

        YtDlpShareVideos.ExpandResult result = client.expand(FakeYtDlpLaunchers.sampleSharePage());

        assertThat(result.truncated()).isFalse();
        assertThat(result.entries()).hasSize(1);
        assertThat(result.entries().get(0).address()).contains("bilibili.com");
    }

    @Test
    @DisplayName("有 Cookie 文件时假 yt-dlp 仍能下载")
    void downloadPassesCookiesFlagWhenConfigured() throws Exception {
        Path cookieFile = temp.resolve("cookies.txt");
        Files.writeString(
                cookieFile,
                "# Netscape HTTP Cookie File\n"
                        + ".example.com\tTRUE\t/\tFALSE\t0\tsession\tvalue\n",
                StandardCharsets.UTF_8);
        YtDlpCookies configured = new YtDlpCookies(cookieFile.toString());
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), configured, downloadRoot);

        YtDlpShareVideos.DownloadedVideo downloaded = client.download(FakeYtDlpLaunchers.sampleSharePage());

        assertThat(configured.present()).isTrue();
        assertThat(downloaded.fileName()).isEqualTo("Fake Share Title.mp4");
        assertThat(Files.readString(downloaded.media(), StandardCharsets.UTF_8))
                .isEqualTo("fake-ytdlp-video-bytes");
        client.deleteWork(downloaded.workDir());
    }

    @Test
    @DisplayName("假 yt-dlp expand 播放列表返回多条")
    void expandPlaylistThroughFakeBinary() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);

        YtDlpShareVideos.ExpandResult result =
                client.expand(URI.create("https://www.youtube.com/playlist?list=PLfake"));

        assertThat(result.truncated()).isFalse();
        assertThat(result.entries()).hasSize(3);
    }

    @Test
    @DisplayName("假 yt-dlp expand 超过上限会截断")
    void expandTruncatesLargePlaylist() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);

        YtDlpShareVideos.ExpandResult result =
                client.expand(URI.create("https://www.youtube.com/playlist?list=many-items"));

        assertThat(result.truncated()).isTrue();
        assertThat(result.entries()).hasSize(YtDlpShareVideos.MAX_PLAYLIST_ITEMS);
        assertThat(result.totalFound()).isGreaterThan(YtDlpShareVideos.MAX_PLAYLIST_ITEMS);
    }

    @Test
    @DisplayName("假 yt-dlp 能写出视频文件并带上标题文件名")
    void downloadsThroughFakeBinary() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);

        YtDlpShareVideos.DownloadedVideo downloaded = client.download(FakeYtDlpLaunchers.sampleSharePage());

        assertThat(downloaded.fileName()).isEqualTo("Fake Share Title.mp4");
        assertThat(Files.readString(downloaded.media(), StandardCharsets.UTF_8))
                .isEqualTo("fake-ytdlp-video-bytes");
        assertThat(downloaded.workDir()).startsWith(downloadRoot.toAbsolutePath().normalize());
        client.deleteWork(downloaded.workDir());
    }

    @Test
    @DisplayName("带 Referer 下载 m3u8 时假 yt-dlp 仍能写出文件")
    void downloadsM3u8WithRefererThroughFakeBinary() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);

        YtDlpShareVideos.DownloadedVideo downloaded = client.download(
                URI.create("https://cdn.example.com/video/index.m3u8"),
                URI.create("https://play.example.com/v5/1-1-1.html"));

        assertThat(downloaded.fileName()).isEqualTo("Fake Share Title.mp4");
        assertThat(Files.size(downloaded.media())).isPositive();
        client.deleteWork(downloaded.workDir());
    }

    @Test
    @DisplayName("同一地址两次下载复用同一工作目录")
    void reusesStableWorkDirForSameAddress() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);
        URI page = FakeYtDlpLaunchers.sampleSharePage();

        YtDlpShareVideos.DownloadedVideo first = client.download(page);
        YtDlpShareVideos.DownloadedVideo second = client.download(page);

        assertThat(second.workDir()).isEqualTo(first.workDir());
        assertThat(Files.isDirectory(first.workDir())).isTrue();
        client.deleteWork(first.workDir());
        assertThat(Files.exists(first.workDir())).isFalse();
    }

    @Test
    @DisplayName("下载失败时保留工作目录供续传")
    void keepsWorkDirWhenDownloadFails() throws Exception {
        Path launcher = FakeYtDlpLaunchers.install();
        YtDlpShareVideos client = new YtDlpShareVideos(launcher.toString(), cookies, downloadRoot);
        URI page = URI.create("https://example.com/missing-video");
        Path work = client.workDirFor(page);

        assertThatThrownBy(() -> client.download(page)).isInstanceOf(Exception.class);
        assertThat(Files.isDirectory(work)).isTrue();
    }

    @Test
    @DisplayName("假 yt-dlp 不存在时给出失败信息")
    void missingBinaryFailsClearly() {
        YtDlpShareVideos client = new YtDlpShareVideos("yt-dlp-does-not-exist-whaa", cookies, downloadRoot);
        assertThatThrownBy(() -> client.download(FakeYtDlpLaunchers.sampleSharePage()))
                .isInstanceOf(Exception.class);
    }
}
