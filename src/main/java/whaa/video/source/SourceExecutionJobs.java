package whaa.video.source;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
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

    /** One article run summarizes at most this many new addresses. */
    static final int MAX_ARTICLES = 30;

    private final IngestSourceRepository sources;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final VideoTranscodingJobs transcoding;
    private final YtDlpShareVideos ytdlp;
    private final UnlockPlayStreamResolver unlockPlay;
    private final ArticleIngest articles;
    private final IngestedAddresses ingested;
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
            ArticleIngest articles,
            IngestedAddresses ingested,
            @Qualifier("sourceExecutionExecutor") Executor executor,
            @Value("${whaa.video.source-download-concurrency:3}") int downloadConcurrency) {
        this.sources = sources;
        this.files = files;
        this.originals = originals;
        this.transcoding = transcoding;
        this.ytdlp = ytdlp;
        this.unlockPlay = unlockPlay;
        this.articles = articles;
        this.ingested = ingested;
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
        SourceExecutionProgress state = progress.computeIfAbsent(id, ignored -> new SourceExecutionProgress());
        if (source.kind() == SourceKind.ARTICLE) {
            state.articleStep("", "读取文章", 0, 0);
        } else {
            state.resolving(source.sourceText().trim());
        }
        logProgress(id, state);
        Object ingestLock = new Object();
        try {
            if (source.kind() == SourceKind.ARTICLE) {
                executeArticles(id, source, state, imported, missed, errors, resolveError);
                return;
            }
            String[] expandError = {null};
            List<VideoFetch> fetches = videoFetches(id, source, state, expandError);
            if (expandError[0] != null) resolveError.set(expandError[0]);
            if (fetches.isEmpty() && resolveError.get() == null) {
                resolveError.set(source.page()
                        ? "没有解析到可入库的视频：" + source.sourceText().trim()
                        : "没有可入库的视频地址。");
            }
            Set<String> already = ingested.existing(id, fetches.stream().map(VideoFetch::address).toList());
            List<VideoFetch> pending = new ArrayList<>();
            for (VideoFetch fetch : fetches) {
                if (!already.contains(fetch.address())) pending.add(fetch);
            }
            int total = pending.size();
            if (total == 0) {
                // nothing new to download
            } else {
                AtomicInteger completed = new AtomicInteger();
                state.beginDownloads(total);
                logProgress(id, state);
                int workers = Math.min(downloadConcurrency, total);
                ExecutorService downloads = Executors.newFixedThreadPool(workers, runnable -> {
                    Thread thread = new Thread(runnable, "source-download-" + id);
                    thread.setDaemon(true);
                    return thread;
                });
                try {
                    List<Callable<Void>> tasks = new ArrayList<>(pending.size());
                    for (int i = 0; i < pending.size(); i++) {
                        VideoFetch fetch = pending.get(i);
                        int itemIndex = i + 1;
                        tasks.add(() -> {
                            ingestOne(
                                    id,
                                    source,
                                    fetch,
                                    itemIndex,
                                    completed,
                                    imported,
                                    missed,
                                    errors,
                                    ingestLock,
                                    state);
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

    private void executeArticles(
            UUID id,
            IngestSource source,
            SourceExecutionProgress state,
            AtomicInteger imported,
            List<String> missed,
            ConcurrentLinkedQueue<String> errors,
            AtomicReference<String> resolveError) {
        List<String> addresses = new ArrayList<>();
        for (String line : source.sourceText().split("\\R")) {
            String address = line.trim();
            if (!address.isBlank() && !addresses.contains(address)) {
                addresses.add(address);
            }
        }
        if (addresses.isEmpty()) {
            resolveError.set("没有可入库的文章地址。");
            return;
        }
        if (addresses.size() > MAX_ARTICLES) {
            String note = "文章地址超过 " + MAX_ARTICLES + " 条，已截断。";
            resolveError.set(note);
            addresses = new ArrayList<>(addresses.subList(0, MAX_ARTICLES));
        }
        Set<String> already = ingested.existing(id, addresses);
        List<String> pending = new ArrayList<>();
        for (String address : addresses) {
            if (!already.contains(address)) {
                pending.add(address);
            }
        }
        int total = pending.size();
        for (int i = 0; i < pending.size(); i++) {
            if (sources.findById(id).isEmpty()) {
                return;
            }
            String address = pending.get(i);
            state.articleStep(address, articles.summarizes() ? "总结文章" : "读取文章", i, total);
            logProgress(id, state);
            try {
                ArticleIngest.PreparedArticle prepared = articles.prepare(address, source.documentFormat());
                String key = UUID.randomUUID().toString();
                originals.put(key, prepared.body());
                files.save(new LibraryFile(
                        prepared.fileName(),
                        source.directory(),
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        key));
                if (sources.existsById(id)) {
                    ingested.mark(id, address);
                }
                imported.incrementAndGet();
                state.articleStep(address, "已入库", i + 1, total);
                logProgress(id, state);
            } catch (RuntimeException ex) {
                missed.add(address);
                String detail = ex.getMessage();
                if (detail == null || detail.isBlank()) {
                    detail = "文章没有入库";
                }
                errors.add(detail);
                if (ex instanceof ArticleIngestException) {
                    log.warn("Could not ingest article {}: {}", address, detail);
                } else {
                    log.warn("Could not ingest article {}", address, ex);
                }
            }
        }
    }

    private void ingestOne(
            UUID id,
            IngestSource source,
            VideoFetch fetch,
            int itemIndex,
            AtomicInteger completed,
            AtomicInteger imported,
            List<String> missed,
            ConcurrentLinkedQueue<String> errors,
            Object ingestLock,
            SourceExecutionProgress state) {
        if (sources.findById(id).isEmpty()) return;
        publishLane(id, state, itemIndex, "downloading", fetch.address(), 0.0, "", "");
        YtDlpShareVideos.DownloadedVideo downloaded = null;
        try {
            downloaded = ytdlp.download(
                    fetch.page(),
                    fetch.referer(),
                    line -> publishLane(
                            id,
                            state,
                            itemIndex,
                            "downloading",
                            fetch.address(),
                            line.percent(),
                            line.speed(),
                            line.eta()));
            String name = downloaded.fileName();
            if (fetch.pageTitle() != null && !fetch.pageTitle().isBlank()) {
                String ext = FileFormats.extensionOf(name);
                name = YtDlpShareVideos.fileNameFromTitle(fetch.pageTitle(), ext);
            }
            if (name.isBlank() || !FileFormats.video(FileFormats.extensionOf(name))) {
                missed.add(fetch.address());
                String detail = "下载结果不是可入库的视频文件：" + (name.isBlank() ? "(空文件名)" : name);
                errors.add(detail);
                ytdlp.deleteWork(downloaded.workDir());
                downloaded = null;
                return;
            }
            publishLane(id, state, itemIndex, "importing", fetch.address(), 100.0, "", "");
            String key = UUID.randomUUID().toString();
            long size = Files.size(downloaded.media());
            try (InputStream in = Files.newInputStream(downloaded.media())) {
                originals.put(key, in, size);
            }
            LibraryFile file;
            synchronized (ingestLock) {
                file = files.save(new LibraryFile(
                        name,
                        source.directory(),
                        Instant.now().truncatedTo(ChronoUnit.MICROS),
                        key));
                if (sources.existsById(id)) {
                    ingested.mark(id, fetch.address());
                }
            }
            if (file.video()) transcoding.queue(file.id());
            imported.incrementAndGet();
            ytdlp.deleteWork(downloaded.workDir());
            downloaded = null;
        } catch (Throwable itemError) {
            if (itemError instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            missed.add(fetch.address());
            String detail = itemError.getMessage();
            if (detail == null || detail.isBlank()) {
                detail = itemError.getClass().getSimpleName();
            }
            errors.add(detail);
            log.warn("Could not ingest source address {}", fetch.address(), itemError);
            // Keep downloaded.workDir on disk so the next run can --continue.
        } finally {
            state.removeDownload(itemIndex);
            state.setDoneCount(completed.incrementAndGet());
            logProgress(id, state);
        }
    }

    private List<VideoFetch> videoFetches(
            UUID id, IngestSource source, SourceExecutionProgress state, String[] error) throws Exception {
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
            state.resolving(url);
            logProgress(id, state);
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
            state.expanding(url);
            logProgress(id, state);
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

    private void publishLane(
            UUID id,
            SourceExecutionProgress state,
            int itemIndex,
            String lanePhase,
            String address,
            Double percent,
            String speed,
            String eta) {
        if (state.putDownload(itemIndex, lanePhase, address, percent, speed, eta)) {
            logProgress(id, state);
        }
    }

    private void logProgress(UUID id, SourceExecutionProgress state) {
        log.info(state.logLine(id));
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
