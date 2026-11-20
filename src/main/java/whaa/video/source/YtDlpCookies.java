package whaa.video.source;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Holds the Netscape-format cookies file that yt-dlp may use for sites behind a login wall.
 * Cookie bytes are never logged.
 */
@Component
public class YtDlpCookies {

    static final long MAX_BYTES = 2 * 1024 * 1024;

    private final Path file;

    public YtDlpCookies(@Value("${whaa.video.ytdlp-cookies-path:data/ytdlp-cookies.txt}") String path) {
        this.file = Path.of(path).toAbsolutePath().normalize();
    }

    public Path file() {
        return file;
    }

    public boolean present() {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0;
        } catch (IOException ex) {
            return false;
        }
    }

    public Status status() {
        if (!present()) return new Status(false, null, 0);
        try {
            return new Status(true, Files.getLastModifiedTime(file).toInstant(), Files.size(file));
        } catch (IOException ex) {
            return new Status(false, null, 0);
        }
    }

    public void save(MultipartFile upload) throws IOException {
        if (upload == null || upload.isEmpty()) {
            throw new IllegalArgumentException("empty cookies file");
        }
        if (upload.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("cookies file too large");
        }
        byte[] bytes = upload.getBytes();
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!looksLikeCookies(text)) {
            throw new IllegalArgumentException("not a cookies file");
        }
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path dir = parent == null ? Path.of(".") : parent;
        Path staging = Files.createTempFile(dir, "ytdlp-cookies-", ".tmp");
        try {
            Files.write(staging, bytes);
            try {
                Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ex) {
                Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            Files.deleteIfExists(staging);
            throw ex;
        }
    }

    public void clear() throws IOException {
        Files.deleteIfExists(file);
    }

    static boolean looksLikeCookies(String text) {
        if (text == null || text.isBlank()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("# netscape") || lower.contains("# httponly") || lower.contains("cookies.txt")) {
            return true;
        }
        int dataLines = 0;
        for (String raw : text.split("\\R")) {
            String line = raw.trim();
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length >= 7) dataLines++;
        }
        return dataLines > 0;
    }

    public record Status(boolean present, Instant updatedAt, long sizeBytes) {}
}
