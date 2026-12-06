package whaa.video.file;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import whaa.video.account.AccountKind;
import whaa.video.directory.Directory;
import whaa.video.login.LoginToken;

public final class FileViews {

    private FileViews() {}

    public static Map<String, Object> listed(LibraryFile file) {
        return listed(file, false);
    }

    public static Map<String, Object> listed(LibraryFile file, LoginToken login) {
        return listed(file, login.account().kind() == AccountKind.ADMINISTRATOR);
    }

    public static Map<String, Object> listed(LibraryFile file, boolean administrator) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", file.id().toString());
        result.put("name", file.name());
        result.put("ingestedAt", file.ingestedAt().toString());
        result.put("directoryId", file.directory().id().toString());
        result.put("directoryName", file.directory().name());
        result.put("directoryPath", pathOf(file.directory()));
        result.put("previewable", file.previewable());
        result.put("image", FileFormats.image(file.contentExtension()));
        result.put("text", FileFormats.text(file.contentExtension()));
        result.put("html", FileFormats.html(file.contentExtension()));
        result.put("watchable", file.watchable());
        result.put("videoStatus", file.videoStatus() == null ? null : file.videoStatus().name());
        result.put("transcodeError", administrator ? file.transcodeError() : null);
        result.put("tags", file.tags());
        return result;
    }

    /** The full path of a directory, root first, so a file can name where it lives. */
    static String pathOf(Directory directory) {
        List<String> names = new ArrayList<>();
        Directory current = directory;
        while (current != null && !current.isRoot()) {
            names.add(current.name());
            current = current.parent();
        }
        names.add("根目录");
        Collections.reverse(names);
        return String.join(" / ", names);
    }
}
