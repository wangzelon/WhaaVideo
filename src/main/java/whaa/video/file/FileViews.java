package whaa.video.file;

import java.util.Map;
import java.util.LinkedHashMap;
import whaa.video.account.AccountKind;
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
        result.put("previewable", file.previewable());
        result.put("watchable", file.watchable());
        result.put("videoStatus", file.videoStatus() == null ? null : file.videoStatus().name());
        result.put("transcodeError", administrator ? file.transcodeError() : null);
        result.put("tags", file.tags());
        return result;
    }
}
