package whaa.video.source;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Test double for the yt-dlp binary.
 *
 * <p>Expand mode ({@code --flat-playlist} / {@code --skip-download}): prints one URL per line.
 * Download mode ({@code -o}): writes a tiny media file.
 */
public final class FakeYtDlpMain {

    private FakeYtDlpMain() {}

    public static void main(String[] args) throws Exception {
        boolean expand = false;
        String out = null;
        String url = null;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--flat-playlist".equals(arg) || "--skip-download".equals(arg)) {
                expand = true;
            } else if ("--continue".equals(arg) || "-c".equals(arg)) {
                // resumable downloads; no value
            } else if (("-o".equals(arg) || "--cookies".equals(arg) || "--referer".equals(arg) || "--add-header".equals(arg))
                    && i + 1 < args.length) {
                if ("-o".equals(arg)) out = args[++i];
                else i++; // skip cookies / referer / header value
            } else if (!arg.startsWith("-") && (arg.startsWith("http://") || arg.startsWith("https://"))) {
                url = arg;
            }
        }
        if (url == null || url.isBlank()) {
            System.err.println("ERROR: missing url");
            System.exit(2);
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("empty-page") || lower.contains("no-video")) {
            System.err.println("ERROR: Unable to extract; no video");
            System.exit(1);
        }
        if (expand) {
            for (String line : expandLines(url, lower)) {
                System.out.println(line);
            }
            return;
        }
        if (out == null || out.isBlank()) {
            System.err.println("ERROR: missing -o");
            System.exit(2);
        }
        if (lower.contains("missing")) {
            System.err.println("ERROR: Unable to download");
            System.exit(1);
        }
        out = out.replace("%(ext)s", "mp4");
        Path path = Path.of(out);
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, "fake-ytdlp-video-bytes", StandardCharsets.UTF_8);
        System.out.println("Fake Share Title");
        System.out.println(path.toAbsolutePath());
    }

    private static List<String> expandLines(String url, String lower) {
        List<String> lines = new ArrayList<>();
        if (lower.contains("many-items")) {
            for (int i = 1; i <= YtDlpShareVideos.MAX_PLAYLIST_ITEMS + 5; i++) {
                lines.add(String.format(Locale.ROOT, "https://www.youtube.com/watch?v=pad%03d", i));
            }
            return lines;
        }
        if (lower.contains("playlist") || lower.contains("list=")) {
            lines.add("https://www.youtube.com/watch?v=fakeVideo001");
            lines.add("https://www.youtube.com/watch?v=fakeVideo002");
            lines.add("https://www.youtube.com/watch?v=fakeVideo003");
            return lines;
        }
        lines.add(url);
        return lines;
    }
}
