package whaa.video.source;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import whaa.video.file.FileFormats;
import whaa.video.file.LibraryFile;
import whaa.video.file.LibraryFileRepository;
import whaa.video.file.Originals;
import whaa.video.file.VideoTranscodingJobs;

@Component
public class SourceExecutionJobs {

    private static final Logger log = LoggerFactory.getLogger(SourceExecutionJobs.class);

    /** Hard cap for per-source parallel downloads. */
    static final int MAX_PARALLEL_DOWNLOADS = 3;

    private final IngestSourceRepository sources;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final VideoTranscodingJobs transcoding;
    private final YtDlpShareVideos ytdlp;
    private final UnlockPlayStreamResolver unlockPlay;
    private final Executor executor;
    private final int downloadConcurrency;
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, SourceExecutionProgress> progress = new ConcurrentHashMap<>();

    public SourceExecutionJobs(
            IngestSourceRepository sources,
            LibraryFileRepository files,
            Originals originals,
            VideoTranscodingJobs transcoding,
            YtDlpShareVideos ytdlp,
            UnlockPlayStreamResolver unlockPlay,
            @Qualifier("sourceExecutionExecutor") Executor executor,
            @Value("${whaa.video.source-download-concurrency:3}") int downloadConcurrency) {
        this.sources = sources;
        this.files = files;
        this.originals = originals;
        this.transcoding = transcoding;
        this.ytdlp = ytdlp;
        this.unlockPlay = unlockPlay;
        this.executor = executor;
        this.downloadConcurrency = Math.max(1, Math.min(downloadConcurrency, MAX_PARALLEL_DOWNLOADS));
    }

    public boolean start(UUID id) {
        if (!active.add(id)) return false;
        try {
            executor.execute(() -> {
                try {
                    execute(id);
                } finally {
                    active.remove(id);
                    progress.remove(id);
                }
            });
            return true;
        } catch (RuntimeException ex) {
            active.remove(id);
            progress.remove(id);
            throw ex;
        }
    }

    public Optional<SourceExecutionProgress> progressOf(UUID id) {
        return Optional.ofNullable(progress.get(id));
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
        List<String> missed = Collections.synchronizedList(new ArrayList<>());
        ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
        AtomicReference<String> resolveError = new AtomicReference<>();
        IngestSource source = sources.findById(id).orElse(null);
        if (source == null) return;
        source.start(Instant.now());
        sources.save(source);
        publish(id, SourceExecutionProgress.resolving(source.sourceText().trim()));
        Object ingestLock = new Object();
        try {
            String[] expandError = {null};
            List<VideoFetch> fetches = videoFetches(id, source, expandError);
            if (expandError[0] != null) resolveError.set(expandError[0]);
            if (fetches.isEmpty() && resolveError.get() == null) {
                resolveError.set(source.page()
                        ? "没有解析到可入库的视频：" + source.sourceText().trim()
                        : "没有可入库的视频地址。");
            }
            List<VideoFetch> pending = new ArrayList<>();
            for (VideoFetch fetch : fetches) {
                if (!source.seen(fetch.address())) pending.add(fetch);
            }
            int total = pending.size();
            if (total == 0) {
                // nothing new to download
            } else {
                AtomicInteger completed = new AtomicInteger();
                int workers = Math.min(downloadConcurrency, total);
                ExecutorService downloads = Executors.newFixedThreadPool(workers, runnable -> {
                    Thread thread = new Thread(runnable, "source-download-" + id);
                    thread.setDaemon(true);
                    return thread;
                });
                try {
                    List<Callable<Void>> tasks = new ArrayList<>(pending.size());
                    for (VideoFetch fetch : pending) {
                        tasks.add(() -> {
                            ingestOne(id, source, fetch, total, completed, imported, missed, errors, ingestLock);
                            return null;
                        });
                    }
                    downloads.invokeAll(tasks);
                } catch (InterruptedException interrupted) {
                    downloads.shutdownNow();
                    Thread.currentThread().interrupt();
                    resolveError.set("来源执行被中断");
                } finally {
                    downloads.shutdown();
                    try {
                        if (!downloads.awaitTermination(1, TimeUnit.MINUTES)) {
                            downloads.shutdownNow();
                        }
                    } catch (InterruptedException interrupted) {
                        downloads.shutdownNow();
                        Thread.currentThread().interrupt();
                    }
                }
            }
        } catch (Exception ex) {
            resolveError.set(ex.getMessage() == null ? "来源执行失败" : ex.getMessage());
        } finally {
            String combined = combineErrors(resolveError.get(), errors, missed);
            final String error =
                    combined != null && combined.length() > 2000 ? combined.substring(0, 2000) : combined;
            sources.findById(id).ifPresent(current -> {
                current.finish(Instant.now(), imported.get(), error);
                sources.save(current);
            });
        }
    }

    private void ingestOne(
            UUID id,
            IngestSource source,
            VideoFetch fetch,
            int total,
            AtomicInteger completed,
            AtomicInteger imported,
            List<String> missed,
            ConcurrentLinkedQueue<String> errors,
            Object ingestLock) {
        if (sources.findById(id).isEmpty()) return;
        int doneCount = completed.get();
        publish(id, SourceExecutionProgress.downloading(doneCount, total, fetch.address(), 0.0, "", ""));
        try {
            YtDlpShareVideos.DownloadedVideo downloaded = ytdlp.download(
                    fetch.page(),
                    fetch.referer(),
                    line -> publish(
                            id,
                            SourceExecutionProgress.downloading(
                                    completed.get(),
                                    total,
                                    fetch.address(),
                                    line.percent(),
                                    line.speed(),
                                    line.eta())));
            String name = downloaded.fileName();
            if (fetch.pageTitle() != null && !fetch.pageTitle().isBlank()) {
                String ext = FileFormats.extensionOf(name);
                name = YtDlpShareVideos.fileNameFromTitle(fetch.pageTitle(), ext);
            }
            if (name.isBlank() || !FileFormats.video(FileFormats.extensionOf(name))) {
                missed.add(fetch.address());
                String detail = "下载结果不是可入库的视频文件：" + (name.isBlank() ? "(空文件名)" : name);
                errors.add(detail);
                return;
            }
            publish(id, SourceExecutionProgress.importing(completed.get(), total, fetch.address()));
            String key = UUID.randomUUID().toString();
            originals.put(key, downloaded.bytes());
            LibraryFile file;
            synchronized (ingestLock) {
                file = files.save(new LibraryFile(
                        name,
                        source.directory(),
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        key));
                sources.findById(id).ifPresent(current -> {
                    current.markIngested(fetch.address());
                    sources.save(current);
                });
            }
            if (file.video()) transcoding.queue(file.id());
            imported.incrementAndGet();
        } catch (Exception itemError) {
            missed.add(fetch.address());
            String detail = itemError.getMessage();
            if (detail != null && !detail.isBlank()) errors.add(detail);
            log.warn("Could not ingest source address {}", fetch.address(), itemError);
        } finally {
            completed.incrementAndGet();
        }
    }

    private List<VideoFetch> videoFetches(UUID id, IngestSource source, String[] error) throws Exception {
        List<String> urls = new ArrayList<>();
        if (source.page()) {
            String address = source.sourceText().trim();
            if (!address.isBlank()) urls.add(address);
        } else {
            for (String line : source.sourceText().split("\\R")) {
                String address = line.trim();
                if (!address.isBlank()) urls.add(address);
            }
        }
        List<VideoFetch> fetches = new ArrayList<>();
        for (String url : urls) {
            URI page = URI.create(url);
            publish(id, SourceExecutionProgress.resolving(url));
            if (looksLikeM3u8(page)) {
                fetches.add(new VideoFetch(url, page, null, null));
                continue;
            }
            var unlocked = unlockPlay.resolve(page);
            if (unlocked.isPresent()) {
                UnlockPlayStreamResolver.ResolvedStream stream = unlocked.get();
                fetches.add(new VideoFetch(
                        stream.stream().toString(),
                        stream.stream(),
                        stream.referer(),
                        stream.pageTitle()));
                continue;
            }
            publish(id, SourceExecutionProgress.expanding(url));
            YtDlpShareVideos.ExpandResult expanded = ytdlp.expand(page);
            if (expanded.truncated()) {
                String note = "列表超过 " + YtDlpShareVideos.MAX_PLAYLIST_ITEMS + " 条，已截断（共解析到 "
                        + expanded.totalFound() + " 条）：" + url;
                error[0] = error[0] == null ? note : error[0] + " " + note;
            }
            for (YtDlpShareVideos.PlaylistEntry entry : expanded.entries()) {
                fetches.add(new VideoFetch(entry.address(), entry.page(), null, null));
            }
        }
        return distinctByAddress(fetches);
    }

    private void publish(UUID id, SourceExecutionProgress snapshot) {
        SourceExecutionProgress previous = progress.put(id, snapshot);
        if (!shouldLogProgress(previous, snapshot)) return;
        log.info(
                "source {} [{}] {}/{} {}% {} {}",
                id,
                snapshot.phase(),
                snapshot.doneCount(),
                snapshot.totalCount(),
                snapshot.percent() == null ? "-" : String.format(Locale.ROOT, "%.1f", snapshot.percent()),
                snapshot.speed().isBlank() ? "-" : snapshot.speed(),
                shortAddress(snapshot.currentAddress()));
    }

    private static boolean shouldLogProgress(SourceExecutionProgress previous, SourceExecutionProgress next) {
        if (previous == null) return true;
        if (!previous.phase().equals(next.phase())) return true;
        if (previous.doneCount() != next.doneCount()) return true;
        if (!previous.currentAddress().equals(next.currentAddress())) return true;
        double before = previous.percent() == null ? -1 : previous.percent();
        double after = next.percent() == null ? -1 : next.percent();
        return Math.floor(before) != Math.floor(after);
    }

    private static String shortAddress(String address) {
        if (address == null || address.isBlank()) return "";
        return address.length() > 96 ? address.substring(0, 96) + "…" : address;
    }

    private static boolean looksLikeM3u8(URI page) {
        String path = page.getPath();
        if (path == null) return false;
        return path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    private static String combineErrors(
            String resolveError, ConcurrentLinkedQueue<String> errors, List<String> missed) {
        StringBuilder out = new StringBuilder();
        if (resolveError != null && !resolveError.isBlank()) out.append(resolveError);
        for (String detail : errors) {
            if (detail == null || detail.isBlank()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(detail);
        }
        if (!missed.isEmpty()) {
            String summary = missed.size() + " 个地址未能入库：" + String.join("，", missed);
            if (out.length() > 0) out.append(' ');
            out.append(summary);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static List<VideoFetch> distinctByAddress(List<VideoFetch> fetches) {
        Set<String> seen = new LinkedHashSet<>();
        List<VideoFetch> result = new ArrayList<>();
        for (VideoFetch fetch : fetches) {
            if (seen.add(fetch.address())) result.add(fetch);
        }
        return result;
    }

    private record VideoFetch(String address, URI page, URI referer, String pageTitle) {}
}
