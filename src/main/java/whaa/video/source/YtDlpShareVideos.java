package whaa.video.source;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves public share pages from Xiaohongshu / Douyin / Kuaishou / Bilibili / iQiyi /
 * Tencent Video / Youku through the system {@code yt-dlp} binary. Login walls, paywalls and
 * DRM are reported as failures — they are out of scope for sources.
 */
@Component
public class YtDlpShareVideos {

    private final String ytdlp;

    public YtDlpShareVideos(@Value("${whaa.video.ytdlp-path:yt-dlp}") String ytdlp) {
        this.ytdlp = ytdlp;
    }

    public boolean matches(URI page) {
        String host = page.getHost();
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return endsWithHost(h, "xiaohongshu.com")
                || endsWithHost(h, "xhslink.com")
                || endsWithHost(h, "douyin.com")
                || endsWithHost(h, "iesdouyin.com")
                || endsWithHost(h, "kuaishou.com")
                || endsWithHost(h, "gifshow.com")
                || endsWithHost(h, "chenzhongtech.com")
                || endsWithHost(h, "bilibili.com")
                || endsWithHost(h, "b23.tv")
                || endsWithHost(h, "iqiyi.com")
                || endsWithHost(h, "iq.com")
                || endsWithHost(h, "v.qq.com")
                || (endsWithHost(h, "qq.com") && pathLooksLikeTencentVideo(page))
                || endsWithHost(h, "youku.com")
                || endsWithHost(h, "soku.com");
    }

    public String canonicalAddress(URI page) {
        String scheme = page.getScheme() == null ? "https" : page.getScheme().toLowerCase(Locale.ROOT);
        String host = page.getHost() == null ? "" : page.getHost().toLowerCase(Locale.ROOT);
        String path = page.getPath() == null || page.getPath().isBlank() ? "/" : page.getPath();
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        String query = keptQuery(page);
        return scheme + "://" + host + path + (query.isEmpty() ? "" : "?" + query);
    }

    public DownloadedVideo download(URI page) throws Exception {
        Path work = Files.createTempDirectory("whaa-ytdlp-");
        try {
            Path outputTemplate = work.resolve("media.%(ext)s");
            Path logFile = work.resolve("ytdlp.log");
            List<String> command = List.of(
                    ytdlp,
                    "--no-playlist",
                    "--no-warnings",
                    "--newline",
                    "-f",
                    "bv*+ba/b/best",
                    "--merge-output-format",
                    "mp4",
                    "-o",
                    outputTemplate.toString(),
                    "--print",
                    "after_move:%(title)s",
                    "--print",
                    "after_move:%(filepath)s",
                    page.toString());
            int code = run(command, work, logFile, Duration.ofMinutes(15));
            String log = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
            if (code != 0) throw new IOException(friendlyError(log, page));
            Path media = findMedia(work);
            if (media == null) throw new IOException(friendlyError(log, page));
            String title = titleFromLog(log, media);
            byte[] bytes = Files.readAllBytes(media);
            if (bytes.length == 0) throw new IOException("yt-dlp 下载结果为空：" + canonicalAddress(page));
            String ext = extensionOf(media.getFileName().toString());
            if (ext.isBlank()) ext = "mp4";
            return new DownloadedVideo(sanitizeFileName(title) + "." + ext, bytes);
        } finally {
            deleteTree(work);
        }
    }

    static String friendlyError(String log, URI page) {
        String lower = log == null ? "" : log.toLowerCase(Locale.ROOT);
        String address = page == null ? "" : page.toString();
        if (containsAny(lower, "login", "sign in", "cookie", "cookies", "认证", "登录")) {
            return "需要登录后才能取这个视频，来源不进入登录墙：" + address;
        }
        if (containsAny(lower, "premium", "vip", "member only", "paid", "付费", "会员")) {
            return "这是付费或会员内容，来源不进入付费墙：" + address;
        }
        if (containsAny(lower, "drm", "widevine", "encrypted")) {
            return "视频受 DRM 保护，来源不处理：" + address;
        }
        if (containsAny(lower, "unsupported url", "no video", "unable to extract", "not available")) {
            return "yt-dlp 无法从这个地址解析出视频：" + address;
        }
        String detail = summarize(log);
        if (detail.isBlank()) return "yt-dlp 下载失败：" + address;
        return "yt-dlp 下载失败：" + address + "（" + detail + "）";
    }

    private int run(List<String> command, Path workDir, Path logFile, Duration timeout)
            throws IOException, InterruptedException, TimeoutException {
        Process process = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile())
                .start();
        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw ex;
        }
        if (!finished) {
            process.destroyForcibly();
            throw new TimeoutException("yt-dlp 下载超时。");
        }
        return process.exitValue();
    }

    private static Path findMedia(Path work) throws IOException {
        try (Stream<Path> stream = Files.list(work)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.startsWith("media.")
                                && !name.endsWith(".log")
                                && !name.endsWith(".json")
                                && !name.endsWith(".description");
                    })
                    .max(Comparator.comparingLong(path -> path.toFile().length()))
                    .orElse(null);
        }
    }

    private static String titleFromLog(String log, Path media) {
        List<String> lines = new ArrayList<>();
        for (String line : log.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isBlank()) lines.add(trimmed);
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i);
            if (line.equals(media.toString()) || line.endsWith(media.getFileName().toString())) continue;
            if (line.startsWith("ERROR") || line.startsWith("WARNING")) continue;
            return line;
        }
        String stem = media.getFileName().toString();
        int dot = stem.lastIndexOf('.');
        return dot > 0 ? stem.substring(0, dot) : stem;
    }

    private static String keptQuery(URI page) {
        String raw = page.getRawQuery();
        if (raw == null || raw.isBlank()) return "";
        List<String> kept = new ArrayList<>();
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String key = eq < 0 ? part : part.substring(0, eq);
            String lower = key.toLowerCase(Locale.ROOT);
            if (lower.equals("id")
                    || lower.equals("vid")
                    || lower.equals("aid")
                    || lower.equals("bvid")
                    || lower.equals("p")
                    || lower.equals("t")
                    || lower.equals("modal_id")
                    || lower.equals("note_id")
                    || lower.equals("feed_id")
                    || lower.equals("share_id")
                    || lower.equals("photoid")) {
                kept.add(part);
            }
        }
        return String.join("&", kept);
    }

    private static boolean pathLooksLikeTencentVideo(URI page) {
        String path = page.getPath() == null ? "" : page.getPath().toLowerCase(Locale.ROOT);
        return path.contains("/x/cover/") || path.contains("/x/page/") || path.startsWith("/v/");
    }

    private static boolean endsWithHost(String host, String suffix) {
        return host.equals(suffix) || host.endsWith("." + suffix);
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }

    private static String summarize(String log) {
        if (log == null || log.isBlank()) return "";
        String[] lines = log.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.isBlank()) {
                return line.length() > 240 ? line.substring(0, 240) : line;
            }
        }
        return "";
    }

    private static String sanitizeFileName(String title) {
        String cleaned = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_").trim();
        if (cleaned.isBlank()) cleaned = "video";
        return cleaned.length() > 180 ? cleaned.substring(0, 180) : cleaned;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    public record DownloadedVideo(String fileName, byte[] bytes) {}
}
