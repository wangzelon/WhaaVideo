package whaa.video.file;

import java.util.Map;

public final class FileViews {

    private FileViews() {}

    public static Map<String, Object> listed(LibraryFile file) {
        return Map.of(
                "id", file.id().toString(),
                "name", file.name(),
                "ingestedAt", file.ingestedAt().toString(),
                "previewable", file.previewable(),
                "watchable", file.watchable(),
                "tags", file.tags());
    }
}
