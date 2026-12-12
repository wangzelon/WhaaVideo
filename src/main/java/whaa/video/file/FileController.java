package whaa.video.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryRepository;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;

@RestController
public class FileController {

    private static final Logger log = LoggerFactory.getLogger(FileController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final FileRemoval removal;
    private final OnlyOfficePreviewConfig previewConfig;
    private final VideoTranscodingJobs transcoding;

    public FileController(
            DirectoryRepository directories,
            LibraryFileRepository files,
            Originals originals,
            FileRemoval removal,
            OnlyOfficePreviewConfig previewConfig,
            VideoTranscodingJobs transcoding) {
        this.directories = directories;
        this.files = files;
        this.originals = originals;
        this.removal = removal;
        this.previewConfig = previewConfig;
        this.transcoding = transcoding;
    }

    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> upload(
            @RequestParam(required = false) UUID directoryId, @RequestParam("file") MultipartFile file) {
        String name = LocalFileNames.from(file.getOriginalFilename());
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Directory directory = directory(directoryId);
        String key = UUID.randomUUID().toString();
        try (var body = file.getInputStream()) {
            originals.put(key, body, file.getSize());
        } catch (IOException ex) {
            log.warn("Upload could not be read");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Instant ingestedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        LibraryFile stored = files.save(new LibraryFile(name, directory, ingestedAt, key));
        if (stored.video()) {
            transcoding.queue(stored.id());
        }
        log.info("Ingested file {}", stored.name());
        return FileViews.listed(stored, true);
    }

    /**
     * One page of the library, newest first. Without {@code directoryId} the
     * whole library is listed; with it, only what sits directly in that
     * directory ({@code root} means the root directory).
     */
    @GetMapping("/files")
    public Map<String, Object> list(
            @RequestParam(required = false) String directoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            HttpServletRequest request) {
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Pageable pageable = PageRequest.of(safePage, safeSize);
        Page<LibraryFile> found = directoryId == null || directoryId.isBlank()
                ? files.findAllByOrderByIngestedAtDesc(pageable)
                : files.findByDirectoryOrderByIngestedAtDesc(directory(directoryId), pageable);
        List<Map<String, Object>> listed = found.getContent().stream()
                .map(file -> FileViews.listed(file, login))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("files", listed);
        result.put("total", found.getTotalElements());
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    @GetMapping("/files/{id}/preview")
    public Map<String, Object> preview(@PathVariable UUID id, HttpServletRequest request) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        if (login == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return previewConfig.forFile(file, login.id().toString());
    }

    @GetMapping("/files/{id}/playback/status")
    public Map<String, Object> playbackStatus(@PathVariable UUID id, HttpServletRequest request) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        if (login == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return FileViews.listed(file, login);
    }

    @PostMapping("/files/{id}/playback/retry")
    public Map<String, Object> retryPlayback(@PathVariable UUID id) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!file.video() || file.videoStatus() != VideoStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        file.markTranscodePending();
        LibraryFile pending = files.save(file);
        transcoding.queue(id);
        return FileViews.listed(pending, true);
    }

    @GetMapping("/files/{id}/playback/{asset}")
    public ResponseEntity<StreamingResponseBody> playbackAsset(@PathVariable UUID id, @PathVariable String asset) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!file.video() || !file.watchable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (!asset.matches("index\\.m3u8|segment-[0-9]{5,}\\.ts|poster\\.jpg")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        MediaType contentType = asset.endsWith(".m3u8")
                ? MediaType.parseMediaType("application/vnd.apple.mpegurl")
                : asset.endsWith(".jpg")
                        ? MediaType.IMAGE_JPEG
                        : MediaType.parseMediaType("video/mp2t");
        // TS segments are immutable per ingest; allow short private cache so the
        // player can refill the forward buffer at full network speed on retries/seeks.
        CacheControl cache = asset.endsWith(".ts")
                ? CacheControl.maxAge(Duration.ofHours(6)).cachePrivate()
                : asset.endsWith(".jpg")
                        ? CacheControl.maxAge(Duration.ofDays(7)).cachePrivate()
                        : CacheControl.noCache().cachePrivate();
        try {
            return stream(file.playbackKey() + asset, contentType, cache, null, null);
        } catch (ResponseStatusException missing) {
            if ("poster.jpg".equals(asset)) {
                transcoding.schedulePoster(file);
            }
            throw missing;
        }
    }

    /**
     * Bytes a client can show itself: a picture, plain text, or one HTML page.
     * Both account kinds may read these. Anything else stays an
     * administrator-only download. HTML is served as a document, but with a
     * sandbox policy so a page opened on its own cannot use this origin.
     */
    @GetMapping("/files/{id}/inline")
    public ResponseEntity<StreamingResponseBody> inline(@PathVariable UUID id) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String extension = file.contentExtension();
        if (!FileFormats.image(extension) && !FileFormats.text(extension) && !FileFormats.html(extension)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        boolean html = FileFormats.html(extension);
        String disposition = ContentDisposition.inline()
                .filename(file.name(), StandardCharsets.UTF_8)
                .build()
                .toString();
        HttpHeaders extra = new HttpHeaders();
        if (html) {
            extra.add("Content-Security-Policy", "sandbox allow-scripts allow-forms allow-popups");
            extra.add("Referrer-Policy", "no-referrer");
        }
        try {
            return stream(
                    file.objectKey(),
                    html ? MediaType.TEXT_HTML : MediaType.parseMediaType(FileFormats.mimeType(extension)),
                    CacheControl.noStore(),
                    disposition,
                    extra);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/files/{id}/original")
    public ResponseEntity<StreamingResponseBody> original(@PathVariable UUID id) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        try {
            return stream(
                    file.objectKey(),
                    MediaType.parseMediaType(FileFormats.mimeType(file.contentExtension())),
                    CacheControl.noStore(),
                    ContentDisposition.attachment()
                            .filename(file.name(), StandardCharsets.UTF_8)
                            .build()
                            .toString(),
                    null);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PatchMapping("/files/{id}")
    public Map<String, Object> change(@PathVariable UUID id, @RequestBody ChangeFile request) {
        if (request.name() == null && request.directoryId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (request.name() != null) {
            String name = request.name().trim();
            if (name.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            file.rename(name);
        }
        if (request.directoryId() != null) {
            file.moveTo(directory(request.directoryId()));
        }
        log.info("Updated file {}", file.name());
        return FileViews.listed(files.save(file), true);
    }

    @PutMapping("/files/{id}/tags")
    public Map<String, Object> writeTags(@PathVariable UUID id, @RequestBody WriteTags request) {
        if (request.tags() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        file.replaceTags(TagWords.distinct(request.tags()));
        log.info("Wrote tags on {}", file.name());
        return FileViews.listed(files.save(file), true);
    }

    @DeleteMapping("/files/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        removal.discard(file);
    }

    public record ChangeFile(String name, String directoryId) {}

    public record WriteTags(List<String> tags) {}

    private ResponseEntity<StreamingResponseBody> stream(
            String key, MediaType contentType, CacheControl cache, String contentDisposition, HttpHeaders extra) {
        Originals.StoredObject stored;
        try {
            stored = originals.open(key);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(contentType)
                    .cacheControl(cache)
                    .header("X-Content-Type-Options", "nosniff");
            if (stored.length() >= 0) {
                builder.contentLength(stored.length());
            }
            if (contentDisposition != null) {
                builder.header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition);
            }
            if (extra != null) {
                extra.forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
            }
            return builder.body(output -> {
                try (InputStream in = stored.body()) {
                    in.transferTo(output);
                }
            });
        } catch (RuntimeException ex) {
            closeQuietly(stored);
            throw ex;
        }
    }

    private static void closeQuietly(Originals.StoredObject stored) {
        try {
            stored.close();
        } catch (IOException ignored) {
            // The response is already failing.
        }
    }

    private Directory directory(UUID directoryId) {
        if (directoryId == null) {
            return directories.findByRootTrue().orElseThrow();
        }
        return directories.findById(directoryId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Directory directory(String directoryId) {
        if ("root".equals(directoryId)) {
            return directories.findByRootTrue().orElseThrow();
        }
        try {
            return directory(UUID.fromString(directoryId));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
