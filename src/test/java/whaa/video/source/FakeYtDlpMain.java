package whaa.video.source;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Test double for the yt-dlp binary: writes a tiny media file for {@code -o}. */
public final class FakeYtDlpMain {

    private FakeYtDlpMain() {}

    public static void main(String[] args) throws Exception {
        String out = null;
        for (int i = 0; i < args.length; i++) {
            if ("-o".equals(args[i]) && i + 1 < args.length) {
                out = args[++i];
            }
        }
        if (out == null || out.isBlank()) {
            System.err.println("ERROR: missing -o");
            System.exit(2);
        }
        out = out.replace("%(ext)s", "mp4");
        Path path = Path.of(out);
        Files.createDirectories(path.getParent());
        Files.writeString(path, "fake-ytdlp-video-bytes", StandardCharsets.UTF_8);
        System.out.println("Fake Share Title");
        System.out.println(path.toAbsolutePath());
    }
}
