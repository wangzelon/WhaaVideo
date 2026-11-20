package whaa.video.source;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves and downloads videos through the system {@code yt-dlp} binary. Single videos and
 * playlists both go through {@link #expand}; each entry is then downloaded with
 * {@code --no-playlist}. Optional Netscape cookies from {@link YtDlpCookies} cover login walls.
 * Paywalls and DRM remain out of scope.
 */
@Component
public class YtDlpShareVideos {

    public static final int MAX_PLAYLIST_ITEMS = 100;

    private final String ytdlp;
    private final YtDlpCookies cookies;

    public YtDlpShareVideos(
            @Value("${whaa.video.ytdlp-path:yt-dlp}") String ytdlp, YtDlpCookies cookies) {
        this.ytdlp = ytdlp;
        this.cookies = cookies;
    }

    public String canonicalAddress(URI page) {
        String scheme = page.getScheme() == null ? "https" : page.getScheme().toLowerCase(Locale.ROOT);
        String host = page.getHost() == null ? "" : page.getHost().toLowerCase(Locale.ROOT);
        String path = page.getPath() == null || page.getPath().isBlank() ? "/" : page.getPath();
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        String query = keptQuery(page);
        return scheme + "://" + host + path + (query.isEmpty() ? "" : "?" + query);
    }

    /**
     * Lists videos for a page or playlist URL via {@code --flat-playlist}. At most
     * {@link #MAX_PLAYLIST_ITEMS} entries are returned; truncation is recorded on the result.
     */
    public ExpandResult expand(URI page) throws Exception {
        Path work = Files.createTempDirectory("whaa-ytdlp-expand-");
        try {
            Path logFile = work.resolve("ytdlp-expand.log");
            List<String> command = new ArrayList<>();
            command.add(ytdlp);
            command.add("--flat-playlist");
            command.add("--yes-playlist");
            command.add("--no-warnings");
            command.add("--skip-download");
            appendCookies(command);
            command.add("--print");
            command.add("%(webpage_url,url,original_url,id)s");
            command.add(page.toString());
            int code = run(command, work, logFile, Duration.ofMinutes(5));
            String log = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
            if (code != 0) throw new IOException(friendlyError(log, page, cookies.present()));
            List<PlaylistEntry> parsed = parseExpandLines(log, canonicalAddress(page));
            if (parsed.isEmpty()) {
                throw new IOException("yt-dlp 没有从这个地址解析出视频：" + canonicalAddress(page));
            }
            boolean truncated = parsed.size() > MAX_PLAYLIST_ITEMS;
            List<PlaylistEntry> limited =
                    truncated ? List.copyOf(parsed.subList(0, MAX_PLAYLIST_ITEMS)) : List.copyOf(parsed);
            return new ExpandResult(limited, truncated, parsed.size());
        } finally {
            deleteTree(work);
        }
    }

    public DownloadedVideo download(URI page) throws Exception {
        Path work = Files.createTempDirectory("whaa-ytdlp-");
        try {
            Path outputTemplate = work.resolve("media.%(ext)s");
            Path logFile = work.resolve("ytdlp.log");
            List<String> command = new ArrayList<>();
            command.add(ytdlp);
            command.add("--no-playlist");
            command.add("--no-warnings");
            command.add("--newline");
            appendCookies(command);
            command.add("-f");
            command.add("bv*+ba/b/best");
            command.add("--merge-output-format");
            command.add("mp4");
            // Xiaohongshu etc. often yield fMP4 (.m4s); remux so ingest accepts a real video container.
            command.add("--remux-video");
            command.add("mp4");
            command.add("-o");
            command.add(outputTemplate.toString());
            command.add("--print");
            command.add("after_move:%(title)s");
            command.add("--print");
            command.add("after_move:%(filepath)s");
            command.add(page.toString());
            int code = run(command, work, logFile, Duration.ofMinutes(15));
            String log = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
            if (code != 0) throw new IOException(friendlyError(log, page, cookies.present()));
            Path media = findMedia(work);
            if (media == null) throw new IOException(friendlyError(log, page, cookies.present()));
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

    private void appendCookies(List<String> command) {
        if (!cookies.present()) return;
        command.add("--cookies");
        command.add(cookies.file().toString());
    }

    static String friendlyError(String log, URI page) {
        return friendlyError(log, page, false);
    }

    static String friendlyError(String log, URI page, boolean cookiesConfigured) {
        String lower = log == null ? "" : log.toLowerCase(Locale.ROOT);
        String address = page == null ? "" : page.toString();
        if (containsAny(lower, "login", "sign in", "cookie", "cookies", "认证", "登录")) {
            if (cookiesConfigured) {
                return "登录态 Cookie 无效或已过期，请重新上传：" + address;
            }
            return "需要登录后才能取这个视频，请在数据来源上传 Cookie 文件：" + address;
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

    static List<PlaylistEntry> parseExpandLines(String log, String fallbackAddress) {
        Set<String> seen = new LinkedHashSet<>();
        List<PlaylistEntry> entries = new ArrayList<>();
        for (String raw : log.split("\\R")) {
            String line = raw.trim();
            if (line.isBlank()) continue;
            if (line.startsWith("ERROR") || line.startsWith("WARNING")) continue;
            String address = normalizeEntryAddress(line, fallbackAddress);
            if (address == null || !seen.add(address)) continue;
            try {
                entries.add(new PlaylistEntry(address, URI.create(address)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return entries;
    }

    private static String normalizeEntryAddress(String line, String fallback) {
        if (line.startsWith("http://") || line.startsWith("https://")) {
            try {
                URI uri = URI.create(line);
                if (uri.getHost() == null) return null;
                return line;
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        if (line.matches("[A-Za-z0-9_-]{6,}")) {
            return fallback + "#ytid=" + line;
        }
        return null;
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
                    || lower.equals("photoid")
                    || lower.equals("list")
                    || lower.equals("index")) {
                kept.add(part);
            }
        }
        return String.join("&", kept);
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

    public record PlaylistEntry(String address, URI page) {}

    public record ExpandResult(List<PlaylistEntry> entries, boolean truncated, int totalFound) {}

    public record DownloadedVideo(String fileName, byte[] bytes) {}
}
