package whaa.video.file;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class FileRemoval {

    private static final Logger log = LoggerFactory.getLogger(FileRemoval.class);

    private final LibraryFileRepository files;
    private final Originals originals;

    public FileRemoval(LibraryFileRepository files, Originals originals) {
        this.files = files;
        this.originals = originals;
    }

    public void discard(LibraryFile file) {
        String objectKey = file.objectKey();
        String playbackKey = file.playbackKey();
        String name = file.name();
        files.delete(file);
        originals.remove(objectKey);
        if (playbackKey != null) {
            originals.removePrefix(playbackKey);
        }
        log.info("Deleted file {}", name);
    }
}
