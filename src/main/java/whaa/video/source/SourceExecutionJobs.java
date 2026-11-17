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
    private final IngestSourceRepository sources;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final VideoTranscodingJobs transcoding;
    private final Executor executor;
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20)).build();

    public SourceExecutionJobs(
            IngestSourceRepository sources,
            LibraryFileRepository files,
            Originals originals,
            VideoTranscodingJobs transcoding,
            @Qualifier("sourceExecutionExecutor") Executor executor) {
        this.sources = sources;
        this.files = files;
        this.originals = originals;
        this.transcoding = transcoding;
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
            for (String address : addresses(source)) {
                if (sources.findById(id).isEmpty()) break;
                if (source.seen(address)) continue;
                try {
                    HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(URI.create(address))
                                    .timeout(Duration.ofMinutes(10)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        missed.add(address);
                        continue;
                    }
                    String name = fileName(address);
                    if (name.isBlank() || !FileFormats.video(FileFormats.extensionOf(name))) {
                        missed.add(address);
                        continue;
                    }
                    String key = UUID.randomUUID().toString();
                    originals.put(key, response.body());
                    LibraryFile file = files.save(new LibraryFile(name, source.directory(),
                            Instant.now().truncatedTo(ChronoUnit.MICROS), key));
                    sources.findById(id).ifPresent(current -> {
                        current.markIngested(address);
                        sources.save(current);
                    });
                    if (file.video()) transcoding.queue(file.id());
                    imported.incrementAndGet();
                } catch (Exception itemError) {
                    missed.add(address);
                    log.warn("Could not ingest source address {}", address);
                }
            }
        } catch (Exception ex) {
            error[0] = ex.getMessage() == null ? "来源执行失败" : ex.getMessage();
        } finally {
            if (!missed.isEmpty()) error[0] = missedError(error[0], missed);
            sources.findById(id).ifPresent(current -> {
                current.finish(Instant.now(), imported.get(), error[0]);
                sources.save(current);
            });
        }
    }

    private static String missedError(String existing, List<String> missed) {
        String summary = missed.size() + " 个地址未能入库：" + String.join("，", missed);
        String combined = existing == null ? summary : existing + " " + summary;
        return combined.length() > 2000 ? combined.substring(0, 2000) : combined;
    }

    private List<String> addresses(IngestSource source) throws Exception {
        if (!source.page()) return List.of(source.sourceText().split("\\R")).stream().map(String::trim).filter(s -> !s.isBlank()).distinct().toList();
        URI page = URI.create(source.sourceText());
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(page).timeout(Duration.ofMinutes(2)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) return List.of();
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = LINK.matcher(response.body());
        while (matcher.find()) {
            try {
                URI candidate = page.resolve(matcher.group(1));
                String scheme = candidate.getScheme();
                if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                        && FileFormats.video(FileFormats.extensionOf(candidate.getPath()))) found.add(candidate.toString());
            } catch (RuntimeException ignored) { }
        }
        return new ArrayList<>(found);
    }

    private static String fileName(String address) {
        String path = URI.create(address).getPath();
        if (path == null || path.isBlank()) return "";
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }
}
