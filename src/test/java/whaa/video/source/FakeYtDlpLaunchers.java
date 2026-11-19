package whaa.video.source;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class FakeYtDlpLaunchers {

    private FakeYtDlpLaunchers() {}

    public static Path install() throws Exception {
        Path classes = Path.of(FakeYtDlpMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path dir = Files.createTempDirectory("fake-ytdlp-launcher-");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        if (windows) {
            Path cmd = dir.resolve("fake-ytdlp.cmd");
            String body =
                    "@echo off\r\n"
                            + "java -cp \""
                            + classes
                            + "\" whaa.video.source.FakeYtDlpMain %*\r\n";
            Files.writeString(cmd, body, StandardCharsets.UTF_8);
            return cmd;
        }
        Path sh = dir.resolve("fake-ytdlp");
        String body =
                "#!/bin/sh\n"
                        + "exec java -cp '"
                        + classes
                        + "' whaa.video.source.FakeYtDlpMain \"$@\"\n";
        Files.writeString(sh, body, StandardCharsets.UTF_8);
        sh.toFile().setExecutable(true);
        return sh;
    }

    public static URI sampleSharePage() {
        return URI.create("https://www.bilibili.com/video/BV1xx411c7mD");
    }
}
