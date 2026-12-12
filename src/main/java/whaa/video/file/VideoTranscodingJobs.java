package whaa.video.file;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

@Component
public class VideoTranscodingJobs {

    private static final Logger log = LoggerFactory.getLogger(VideoTranscodingJobs.class);
    private static final int MAX_ERROR_LENGTH = 1900;
    private static final String SCALE_FILTER =
            "scale=w='min(1080,iw)':h='min(1080,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2";

    private final LibraryFileRepository files;
    private final Originals originals;
    private final TaskExecutor executor;
    private final TaskExecutor posters;
    private final String ffmpeg;
    private final long timeoutMinutes;
    private final TranscodeHwMode hwMode;
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();
    private final Set<UUID> posterQueued = ConcurrentHashMap.newKeySet();

    public VideoTranscodingJobs(
            LibraryFileRepository files,
            Originals originals,
            @Qualifier("videoTranscodingExecutor") TaskExecutor executor,
            @Qualifier("videoPosterExecutor") TaskExecutor posters,
            @Value("${whaa.video.ffmpeg-path:ffmpeg}") String ffmpeg,
            @Value("${whaa.video.transcode-timeout-minutes:1440}") long timeoutMinutes,
            @Value("${whaa.video.transcode-hw:auto}") String transcodeHw) {
        this.files = files;
        this.originals = originals;
        this.executor = executor;
        this.posters = posters;
        this.ffmpeg = ffmpeg;
        this.timeoutMinutes = timeoutMinutes;
        this.hwMode = TranscodeHwMode.parse(transcodeHw);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumePending() {
        files.findAllByVideoStatus(VideoStatus.PENDING).forEach(file -> queue(file.id()));
    }

    public void queue(UUID id) {
        if (!queued.add(id)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    transcode(id);
                } finally {
                    queued.remove(id);
                }
            });
        } catch (RuntimeException ex) {
            queued.remove(id);
            files.markVideoFailed(id, VideoStatus.FAILED, "转码队列暂不可用，请管理员稍后重试。");
            log.warn("Could not queue video transcode for {}", id);
        }
    }

    private void transcode(UUID id) {
        Path work = null;
        String prefix = prefixFor(id);
        try {
            originals.removePrefix(prefix);
            LibraryFile file = files.findById(id).orElse(null);
            if (file == null || !file.video()) {
                return;
            }
            work = Files.createTempDirectory("whaavideo-transcode-");
            Path input = work.resolve("input." + file.contentExtension());
            Path output = Files.createDirectory(work.resolve("hls"));
            originals.copyTo(file.objectKey(), input);
            Path logFile = work.resolve("ffmpeg.log");
            runFfmpeg(input, output, logFile);

            Path manifest = output.resolve("index.m3u8");
            if (!Files.isRegularFile(manifest)) {
                throw new IOException("FFmpeg 没有生成播放清单。");
            }
            try (Stream<Path> artifacts = Files.list(output)) {
                for (Path artifact : artifacts
                        .filter(path -> path.getFileName().toString().matches("segment-[0-9]{5,}\\.ts"))
                        .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                        .toList()) {
                    putFile(prefix + artifact.getFileName(), artifact);
                }
            }
            putFile(prefix + "index.m3u8", manifest);
            try {
                originals.put(prefix + "poster.jpg", extractPosterBytes(input, work));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("Poster extraction interrupted for {}", id);
            } catch (Exception ex) {
                log.warn(
                        "Could not extract poster from original for {}: {}",
                        id,
                        ex.getMessage());
                tryPutPosterFromFirstSegment(output, work, prefix, id);
            }
            if (files.markVideoReady(id, prefix, VideoStatus.READY) == 0) {
                removePlaybackArtifacts(id, prefix);
                return;
            }
            log.info("Video transcode completed for {}", id);
        } catch (Exception ex) {
            String detail = errorDetail(ex, work);
            removePlaybackArtifacts(id, prefix);
            queued.remove(id);
            files.markVideoFailed(id, VideoStatus.FAILED, detail);
            log.warn("Video transcode failed for {}: {}", id, detail);
        } finally {
            deleteTree(work);
        }
    }

    /**
     * Builds a missing poster off the request thread. Older videos transcoded
     * before posters existed hit this once; the next request then streams the file.
     */
    public void schedulePoster(LibraryFile file) {
        if (file == null || !file.watchable() || file.playbackKey() == null) {
            return;
        }
        String key = file.playbackKey() + "poster.jpg";
        if (originals.exists(key) || !posterQueued.add(file.id())) {
            return;
        }
        try {
            posters.execute(() -> {
                try {
                    ensurePoster(file);
                } finally {
                    posterQueued.remove(file.id());
                }
            });
        } catch (RuntimeException ex) {
            posterQueued.remove(file.id());
            log.warn("Could not queue poster extraction for {}", file.id());
        }
    }

    /**
     * Returns an existing poster, or builds one from the original for older videos
     * that were transcoded before posters existed. Returns null when unavailable.
     */
    public byte[] ensurePoster(LibraryFile file) {
        if (!file.watchable() || file.playbackKey() == null) {
            return null;
        }
        String key = file.playbackKey() + "poster.jpg";
        try {
            return originals.get(key);
        } catch (IllegalArgumentException missing) {
            // Fall through and build one.
        }
        Path work = null;
        try {
            work = Files.createTempDirectory("whaavideo-poster-");
            Path input = work.resolve("input." + file.contentExtension());
            originals.copyTo(file.objectKey(), input);
            byte[] poster = extractPosterBytes(input, work);
            originals.put(key, poster);
            return poster;
        } catch (Exception ex) {
            log.warn("Could not build poster for {}: {}", file.id(), ex.getMessage());
            return null;
        } finally {
            deleteTree(work);
        }
    }

    private void tryPutPosterFromFirstSegment(Path hlsOutput, Path work, String prefix, UUID id) {
        try {
            Path firstSegment;
            try (Stream<Path> artifacts = Files.list(hlsOutput)) {
                firstSegment = artifacts
                        .filter(path -> path.getFileName().toString().matches("segment-[0-9]{5,}\\.ts"))
                        .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                        .findFirst()
                        .orElse(null);
            }
            if (firstSegment == null) {
                return;
            }
            originals.put(prefix + "poster.jpg", extractPosterBytes(firstSegment, work));
            log.info("Stored poster from first HLS segment for {}", id);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Poster extraction from segment interrupted for {}", id);
        } catch (Exception ex) {
            log.warn("Could not extract poster from segment for {}: {}", id, ex.getMessage());
        }
    }

    /**
     * Grabs an early decoded frame as a JPEG cover for list cards.
     */
    private byte[] extractPosterBytes(Path input, Path work)
            throws IOException, InterruptedException, TimeoutException {
        IOException lastFailure = null;
        for (String seek : new String[] {"1", "0"}) {
            Path poster = work.resolve("poster-" + seek + ".jpg");
            Path logFile = work.resolve("poster-ffmpeg-" + seek + ".log");
            try {
                runPosterFfmpeg(input, poster, logFile, seek);
                if (Files.isRegularFile(poster) && Files.size(poster) > 0) {
                    return Files.readAllBytes(poster);
                }
                lastFailure = new IOException("FFmpeg 没有生成封面。");
            } catch (IOException | TimeoutException ex) {
                lastFailure = ex instanceof IOException io ? io : new IOException(ex);
            }
        }
        throw lastFailure == null ? new IOException("FFmpeg 没有生成封面。") : lastFailure;
    }

    private void runPosterFfmpeg(Path input, Path poster, Path logFile, String seekSeconds)
            throws IOException, InterruptedException, TimeoutException {
        Process process = new ProcessBuilder(
                        ffmpeg,
                        "-nostdin",
                        "-hide_banner",
                        "-loglevel",
                        "error",
                        "-y",
                        "-i",
                        input.toString(),
                        "-ss",
                        seekSeconds,
                        "-frames:v",
                        "1",
                        "-an",
                        "-f",
                        "image2",
                        "-update",
                        "1",
                        "-q:v",
                        "3",
                        poster.toString())
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile())
                .start();
        boolean finished;
        try {
            finished = process.waitFor(2, TimeUnit.MINUTES);
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw ex;
        }
        if (!finished) {
            process.destroyForcibly();
            throw new TimeoutException("封面抽取超时。");
        }
        if (process.exitValue() != 0) {
            String detail = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8).strip() : "";
            throw new IOException(detail.isBlank() ? "FFmpeg 没有生成封面。" : detail);
        }
    }

    private void runFfmpeg(Path input, Path output, Path logFile)
            throws IOException, InterruptedException, TimeoutException {
        if (hwMode == TranscodeHwMode.CPU) {
            runFfmpegOnce(input, output, logFile, false);
            return;
        }
        try {
            runFfmpegOnce(input, output, logFile, true);
        } catch (TimeoutException ex) {
            throw ex;
        } catch (IOException | InterruptedException ex) {
            if (hwMode == TranscodeHwMode.NVENC) {
                throw ex;
            }
            if (ex instanceof InterruptedException interrupted) {
                throw interrupted;
            }
            String detail = ex.getMessage() == null ? "NVENC 失败" : ex.getMessage();
            log.warn("NVENC transcode failed, falling back to libx264: {}", truncate(detail));
            clearDirectory(output);
            runFfmpegOnce(input, output, logFile, false);
        }
    }

    private void runFfmpegOnce(Path input, Path output, Path logFile, boolean nvenc)
            throws IOException, InterruptedException, TimeoutException {
        Path playlist = output.resolve("index.m3u8");
        Path segments = output.resolve("segment-%05d.ts");
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-nostdin");
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        command.add("-y");
        command.add("-i");
        command.add(input.toString());
        command.add("-map");
        command.add("0:v:0");
        command.add("-map");
        command.add("0:a:0?");
        command.add("-vf");
        command.add(SCALE_FILTER);
        if (nvenc) {
            command.add("-c:v");
            command.add("h264_nvenc");
            command.add("-preset");
            command.add("p4");
            command.add("-rc:v");
            command.add("vbr");
            command.add("-cq");
            command.add("23");
            command.add("-b:v");
            command.add("0");
        } else {
            command.add("-c:v");
            command.add("libx264");
            command.add("-preset");
            command.add("veryfast");
            command.add("-crf");
            command.add("23");
        }
        command.add("-pix_fmt");
        command.add("yuv420p");
        command.add("-c:a");
        command.add("aac");
        command.add("-b:a");
        command.add("128k");
        command.add("-hls_time");
        command.add("4");
        command.add("-hls_playlist_type");
        command.add("vod");
        command.add("-hls_flags");
        command.add("independent_segments");
        command.add("-hls_segment_filename");
        command.add(segments.toString());
        command.add(playlist.toString());

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile())
                .start();
        boolean finished;
        try {
            finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES);
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw ex;
        }
        if (!finished) {
            process.destroyForcibly();
            throw new TimeoutException("视频转码超时。");
        }
        if (process.exitValue() != 0) {
            String outputText = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
            String detail = outputText.isBlank() ? "FFmpeg 转码失败。" : outputText.strip();
            throw new IOException(truncate(detail));
        }
    }

    private static void clearDirectory(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.list(directory)) {
            for (Path path : paths.toList()) {
                if (Files.isDirectory(path)) {
                    deleteTree(path);
                } else {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private enum TranscodeHwMode {
        AUTO,
        CPU,
        NVENC;

        static TranscodeHwMode parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return AUTO;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "cpu" -> CPU;
                case "nvenc" -> NVENC;
                case "auto" -> AUTO;
                default -> throw new IllegalArgumentException(
                        "Unsupported whaa.video.transcode-hw value: " + raw + " (use auto, cpu, or nvenc)");
            };
        }
    }

    private void putFile(String key, Path path) throws IOException {
        long size = Files.size(path);
        try (var input = Files.newInputStream(path)) {
            originals.put(key, input, size);
        }
    }

    private static String prefixFor(UUID id) {
        return "playback/" + id + "/";
    }

    private void removePlaybackArtifacts(UUID id, String prefix) {
        try {
            originals.removePrefix(prefix);
        } catch (RuntimeException ex) {
            log.warn("Could not clean playback artifacts for {}", id);
        }
    }

    private static String errorDetail(Exception ex, Path work) {
        if (ex instanceof IOException && work != null) {
            Path logFile = work.resolve("ffmpeg.log");
            try {
                if (Files.exists(logFile)) {
                    String logText = Files.readString(logFile, StandardCharsets.UTF_8).strip();
                    if (!logText.isBlank()) {
                        return truncate(logText);
                    }
                }
            } catch (IOException ignored) {
                // Fall back to the process or storage error below.
            }
        }
        String message = ex.getMessage();
        return truncate(message == null || message.isBlank() ? "视频转码失败，请查看服务日志。" : message);
    }

    private static String truncate(String message) {
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(message.length() - MAX_ERROR_LENGTH);
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Temporary files are outside the library and can be cleaned on the next restart.
                }
            });
        } catch (IOException ignored) {
            // Temporary files are outside the library and can be cleaned on the next restart.
        }
    }
}
