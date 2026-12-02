package whaa.video.source;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves and downloads videos through the system {@code yt-dlp} binary. Single videos and
 * playlists both go through {@link #expand}; each entry is then downloaded with
 * {@code --no-playlist}. Downloads land in a stable work directory under
 * {@code whaa.video.ytdlp-download-dir} with {@code --continue} so interrupted runs can resume.
 * Optional Netscape cookies from {@link YtDlpCookies} cover login walls. Paywalls and DRM remain
 * out of scope.
 */
@Component
public class YtDlpShareVideos {

    public static final int MAX_PLAYLIST_ITEMS = 100;

    private static final Pattern DOWNLOAD_PERCENT = Pattern.compile(
            "\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%\\s+of\\s+~?\\s*(\\S+)\\s+at\\s+\\s*(\\S+)\\s+ETA\\s+(\\S+)");
    private static final Pattern DOWNLOAD_FRAGMENT =
            Pattern.compile("Downloading fragment\\s+(\\d+)\\s*/\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private final String ytdlp;
    private final YtDlpCookies cookies;
    private final Duration downloadTimeout;
    private final Path downloadDir;

    /** Test helper: default 120-minute download timeout and a sibling downloads directory. */
    public YtDlpShareVideos(String ytdlp, YtDlpCookies cookies) {
        this(ytdlp, cookies, 120L, Path.of("data", "ytdlp-downloads"));
    }

    /** Test helper with an explicit download cache directory. */
    public YtDlpShareVideos(String ytdlp, YtDlpCookies cookies, Path downloadDir) {
        this(ytdlp, cookies, 120L, downloadDir);
    }

    @Autowired
    public YtDlpShareVideos(
            @Value("${whaa.video.ytdlp-path:yt-dlp}") String ytdlp,
            YtDlpCookies cookies,
            @Value("${whaa.video.ytdlp-download-timeout-minutes:120}") long downloadTimeoutMinutes,
            @Value("${whaa.video.ytdlp-download-dir:data/ytdlp-downloads}") String downloadDir) {
        this(ytdlp, cookies, downloadTimeoutMinutes, Path.of(downloadDir));
    }

    private YtDlpShareVideos(String ytdlp, YtDlpCookies cookies, long downloadTimeoutMinutes, Path downloadDir) {
        this.ytdlp = ytdlp;
        this.cookies = cookies;
        this.downloadTimeout = Duration.ofMinutes(Math.max(1, downloadTimeoutMinutes));
        this.downloadDir = downloadDir.toAbsolutePath().normalize();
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
        return download(page, null, null);
    }

    public DownloadedVideo download(URI page, URI referer) throws Exception {
        return download(page, referer, null);
    }

    /**
     * Downloads to a stable work directory so a later retry can resume with {@code --continue}.
     * On failure the directory is left in place; call {@link #deleteWork(Path)} after a successful
     * ingest.
     */
    public DownloadedVideo download(URI page, URI referer, Consumer<LineProgress> onProgress)
            throws Exception {
        Path work = workDirFor(page);
        Files.createDirectories(work);
        Path outputTemplate = work.resolve("media.%(ext)s");
        Path logFile = work.resolve("ytdlp.log");
        List<String> command = new ArrayList<>();
        command.add(ytdlp);
        command.add("--no-playlist");
        command.add("--no-warnings");
        command.add("--newline");
        command.add("--progress");
        command.add("--continue");
        appendCookies(command);
        appendReferer(command, referer);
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
        int code = run(command, work, logFile, downloadTimeout, line -> {
            LineProgress parsed = parseDownloadProgress(line);
            if (parsed != null && onProgress != null) onProgress.accept(parsed);
        });
        String log = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
        if (code != 0) throw new IOException(friendlyError(log, page, cookies.present()));
        Path media = findMedia(work);
        if (media == null) throw new IOException(friendlyError(log, page, cookies.present()));
        long size = Files.size(media);
        if (size <= 0) throw new IOException("yt-dlp 下载结果为空：" + canonicalAddress(page));
        String title = titleFromLog(log, media);
        String ext = extensionOf(media.getFileName().toString());
        if (ext.isBlank()) ext = "mp4";
        return new DownloadedVideo(fileNameFromTitle(title, ext), media, work);
    }

    /** Stable per-address work directory under the configured download cache root. */
    public Path workDirFor(URI page) {
        return downloadDir.resolve(addressKey(canonicalAddress(page)));
    }

    /** Removes a finished download work directory after successful ingest. */
    public void deleteWork(Path workDir) {
        deleteTree(workDir);
    }

    Path downloadDir() {
        return downloadDir;
    }

    /** Builds an ingest file name from a display title and media extension. */
    public static String fileNameFromTitle(String title, String extension) {
        String ext = extension == null ? "" : extension.trim().toLowerCase(Locale.ROOT);
        if (ext.startsWith(".")) ext = ext.substring(1);
        if (ext.isBlank()) ext = "mp4";
        return sanitizeFileName(title) + "." + ext;
    }

    static LineProgress parseDownloadProgress(String line) {
        if (line == null || line.isBlank()) return null;
        String trimmed = line.trim();
        Matcher percent = DOWNLOAD_PERCENT.matcher(trimmed);
        if (percent.find()) {
            Double value = parseDouble(percent.group(1));
            String speed = normalizeSpeed(percent.group(3));
            String eta = percent.group(4);
            if ("Unknown".equalsIgnoreCase(eta)) eta = "";
            return new LineProgress(value, speed, eta, trimmed);
        }
        Matcher fragment = DOWNLOAD_FRAGMENT.matcher(trimmed);
        if (fragment.find()) {
            int current = parseInt(fragment.group(1));
            int total = parseInt(fragment.group(2));
            if (current > 0 && total > 0) {
                double value = Math.min(100.0, current * 100.0 / total);
                return new LineProgress(value, "", "", "分片 " + current + "/" + total);
            }
        }
        return null;
    }

    private static Double parseDouble(String raw) {
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String normalizeSpeed(String speed) {
        if (speed == null) return "";
        String trimmed = speed.trim();
        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("Unknown") || trimmed.contains("Unknown")) {
            return "";
        }
        return trimmed;
    }

    private static void appendReferer(List<String> command, URI referer) {
        if (referer == null) return;
        String value = referer.toString();
        if (value.isBlank()) return;
        command.add("--referer");
        command.add(value);
        command.add("--add-header");
        command.add("User-Agent:" + UnlockPlayStreamResolver.USER_AGENT);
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
        return run(command, workDir, logFile, timeout, null);
    }

    private int run(
            List<String> command,
            Path workDir,
            Path logFile,
            Duration timeout,
            Consumer<String> onLine)
            throws IOException, InterruptedException, TimeoutException {
        Process process = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .start();
        StringBuilder captured = new StringBuilder();
        AtomicReference<IOException> readError = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader buffered = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = buffered.readLine()) != null) {
                    captured.append(line).append('\n');
                    if (onLine != null) {
                        try {
                            onLine.accept(line);
                        } catch (RuntimeException ignored) {
                        }
                    }
                }
            } catch (IOException ex) {
                readError.set(ex);
            }
        }, "ytdlp-stdout");
        reader.setDaemon(true);
        reader.start();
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
            reader.join(2000);
            Files.writeString(logFile, captured.toString(), StandardCharsets.UTF_8);
            throw new TimeoutException("yt-dlp 下载超时（超过 " + timeout.toMinutes() + " 分钟）。");
        }
        reader.join(5000);
        Files.writeString(logFile, captured.toString(), StandardCharsets.UTF_8);
        if (readError.get() != null) throw readError.get();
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
                                && !name.endsWith(".description")
                                && !name.endsWith(".part")
                                && !name.endsWith(".ytdl")
                                && !name.endsWith(".temp")
                                && !name.contains(".part.");
                    })
                    .max(Comparator.comparingLong(path -> {
                        try {
                            return Files.size(path);
                        } catch (IOException ex) {
                            return 0L;
                        }
                    }))
                    .orElse(null);
        }
    }

    static String addressKey(String canonicalAddress) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonicalAddress.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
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

    /** On-disk download result; caller streams {@link #media()} then {@link #deleteWork(Path)}. */
    public record DownloadedVideo(String fileName, Path media, Path workDir) {}

    public record LineProgress(Double percent, String speed, String eta, String raw) {}
}
