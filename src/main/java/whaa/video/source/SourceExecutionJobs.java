package whaa.video.source;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import whaa.video.file.FileFormats;
import whaa.video.file.LibraryFile;
import whaa.video.file.LibraryFileRepository;
import whaa.video.file.Originals;
import whaa.video.file.VideoTranscodingJobs;

@Component
public class SourceExecutionJobs {

    private static final Logger log = LoggerFactory.getLogger(SourceExecutionJobs.class);
    private static final Pattern LINK = Pattern.compile("(?i)(?:href|src)\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]");
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";
    private final IngestSourceRepository sources;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final VideoTranscodingJobs transcoding;
    private final YtDlpShareVideos ytdlp;
    private final Executor executor;
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();

    public SourceExecutionJobs(
            IngestSourceRepository sources,
            LibraryFileRepository files,
            Originals originals,
            VideoTranscodingJobs transcoding,
            YtDlpShareVideos ytdlp,
            @Qualifier("sourceExecutionExecutor") Executor executor) {
        this.sources = sources;
        this.files = files;
        this.originals = originals;
        this.transcoding = transcoding;
        this.ytdlp = ytdlp;
        this.executor = executor;
    }

    public boolean start(UUID id) {
        if (!active.add(id)) return false;
        try {
            executor.execute(() -> {
                try { execute(id); }
                finally { active.remove(id); }
            });
            return true;
        } catch (RuntimeException ex) {
            active.remove(id);
            throw ex;
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void scheduleDueSources() {
        Instant now = Instant.now();
        for (IngestSource source : sources.findAllByCycleMinutesIsNotNullAndNextRunAtLessThanEqual(now)) {
            if (!start(source.id())) {
                sources.findById(source.id()).ifPresent(current -> {
                    current.skipDueCycles(now);
                    sources.save(current);
                });
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void closeInterruptedExecutions() {
        Instant now = Instant.now();
        sources.findAllByLastStartedAtNotNullAndLastFinishedAtNull().forEach(source -> {
            source.finish(now, 0, "服务重启时执行尚未结束。");
            sources.save(source);
        });
    }

    private void execute(UUID id) {
        AtomicInteger imported = new AtomicInteger();
        List<String> missed = new ArrayList<>();
        String[] error = {null};
        IngestSource source = sources.findById(id).orElse(null);
        if (source == null) return;
        source.start(Instant.now());
        sources.save(source);
        try {
            List<VideoFetch> fetches = videoFetches(source);
            if (fetches.isEmpty()) {
                error[0] = source.page()
                        ? "页面上没有解析到视频：" + source.sourceText().trim()
                        : "没有可入库的视频地址。";
            }
            for (VideoFetch fetch : fetches) {
                if (sources.findById(id).isEmpty()) break;
                if (source.seen(fetch.address())) continue;
                try {
                    IngestedBytes ingested = loadBytes(fetch);
                    String name = ingested.fileName();
                    if (name.isBlank() || !FileFormats.video(FileFormats.extensionOf(name))) {
                        missed.add(fetch.address());
                        continue;
                    }
                    String key = UUID.randomUUID().toString();
                    originals.put(key, ingested.bytes());
                    LibraryFile file = files.save(new LibraryFile(name, source.directory(),
                            Instant.now().truncatedTo(ChronoUnit.MICROS), key));
                    sources.findById(id).ifPresent(current -> {
                        current.markIngested(fetch.address());
                        sources.save(current);
                    });
                    if (file.video()) transcoding.queue(file.id());
                    imported.incrementAndGet();
                } catch (Exception itemError) {
                    missed.add(fetch.address());
                    String detail = itemError.getMessage();
                    if (detail != null && !detail.isBlank()) {
                        error[0] = error[0] == null ? detail : error[0] + " " + detail;
                    }
                    log.warn("Could not ingest source address {}", fetch.address(), itemError);
                }
            }
        } catch (Exception ex) {
            error[0] = ex.getMessage() == null ? "来源执行失败" : ex.getMessage();
        } finally {
            if (!missed.isEmpty()) error[0] = missedError(error[0], missed);
            if (error[0] != null && error[0].length() > 2000) error[0] = error[0].substring(0, 2000);
            sources.findById(id).ifPresent(current -> {
                current.finish(Instant.now(), imported.get(), error[0]);
                sources.save(current);
            });
        }
    }

    private IngestedBytes loadBytes(VideoFetch fetch) throws Exception {
        if (fetch.ytdlpPage() != null) {
            YtDlpShareVideos.DownloadedVideo downloaded = ytdlp.download(fetch.ytdlpPage());
            return new IngestedBytes(downloaded.fileName(), downloaded.bytes());
        }
        HttpResponse<byte[]> response = http.send(
                downloadRequest(fetch.downloadUrl()),
                HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("下载失败 HTTP " + response.statusCode());
        }
        return new IngestedBytes(fetch.fileName(), response.body());
    }

    private static String missedError(String existing, List<String> missed) {
        String summary = missed.size() + " 个地址未能入库：" + String.join("，", missed);
        String combined = existing == null ? summary : existing + " " + summary;
        return combined.length() > 2000 ? combined.substring(0, 2000) : combined;
    }

    private List<VideoFetch> videoFetches(IngestSource source) throws Exception {
        if (!source.page()) {
            List<VideoFetch> direct = new ArrayList<>();
            for (String line : source.sourceText().split("\\R")) {
                String address = line.trim();
                if (address.isBlank()) continue;
                URI uri = URI.create(address);
                if (WeiboStatusVideos.statusId(uri).isPresent()) direct.addAll(weiboFetches(uri));
                else if (ytdlp.matches(uri)) direct.add(ytdlpFetch(uri));
                else direct.add(new VideoFetch(address, address, fileName(address), null));
            }
            return distinctByAddress(direct);
        }
        URI page = URI.create(source.sourceText().trim());
        if (WeiboStatusVideos.statusId(page).isPresent()) return weiboFetches(page);
        if (ytdlp.matches(page)) return List.of(ytdlpFetch(page));
        return htmlFetches(page);
    }

    private VideoFetch ytdlpFetch(URI page) {
        String address = ytdlp.canonicalAddress(page);
        return new VideoFetch(address, null, "video.mp4", page);
    }

    private List<VideoFetch> weiboFetches(URI page) throws Exception {
        var statusId = WeiboStatusVideos.statusId(page);
        if (statusId.isEmpty()) return List.of();
        String id = statusId.get();
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(WeiboStatusVideos.statusApi(id))
                        .timeout(Duration.ofMinutes(2))
                        .header("User-Agent", BROWSER_UA)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Referer", WeiboStatusVideos.canonicalAddress(id))
                        .header("X-Requested-With", "XMLHttpRequest")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) return List.of();
        List<WeiboStatusVideos.ResolvedVideo> videos = WeiboStatusVideos.parseStatusJson(response.body(), id);
        if (videos.isEmpty()) return List.of();
        String address = WeiboStatusVideos.canonicalAddress(id);
        if (videos.size() == 1) {
            WeiboStatusVideos.ResolvedVideo only = videos.get(0);
            return List.of(new VideoFetch(address, only.downloadUrl(), only.fileName(), null));
        }
        List<VideoFetch> fetches = new ArrayList<>();
        for (WeiboStatusVideos.ResolvedVideo video : videos) {
            fetches.add(new VideoFetch(address + "#" + video.fileName(), video.downloadUrl(), video.fileName(), null));
        }
        return fetches;
    }

    private List<VideoFetch> htmlFetches(URI page) throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(page)
                        .timeout(Duration.ofMinutes(2))
                        .header("User-Agent", BROWSER_UA)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) return List.of();
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = LINK.matcher(response.body());
        while (matcher.find()) {
            try {
                URI candidate = page.resolve(matcher.group(1));
                String scheme = candidate.getScheme();
                if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                        && FileFormats.video(FileFormats.extensionOf(candidate.getPath()))) {
                    found.add(candidate.toString());
                }
            } catch (RuntimeException ignored) { }
        }
        List<VideoFetch> fetches = new ArrayList<>();
        for (String address : found) {
            fetches.add(new VideoFetch(address, address, fileName(address), null));
        }
        return fetches;
    }

    private HttpRequest downloadRequest(String downloadUrl) {
        URI uri = URI.create(downloadUrl);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "*/*")
                .GET();
        if (weiboMediaHost(uri.getHost())) {
            builder.header("Referer", "https://weibo.com/");
        }
        return builder.build();
    }

    private static boolean weiboMediaHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.contains("weibo") || h.contains("sinaimg") || h.contains("sina.com");
    }

    private static List<VideoFetch> distinctByAddress(List<VideoFetch> fetches) {
        Set<String> seen = new LinkedHashSet<>();
        List<VideoFetch> result = new ArrayList<>();
        for (VideoFetch fetch : fetches) {
            if (seen.add(fetch.address())) result.add(fetch);
        }
        return result;
    }

    private static String fileName(String address) {
        String path = URI.create(address).getPath();
        if (path == null || path.isBlank()) return "";
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private record VideoFetch(String address, String downloadUrl, String fileName, URI ytdlpPage) {}

    private record IngestedBytes(String fileName, byte[] bytes) {}
}
