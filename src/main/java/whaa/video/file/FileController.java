package whaa.video.file;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryRepository;

@RestController
public class FileController {

    private static final Logger log = LoggerFactory.getLogger(FileController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;
    private final Originals originals;

    public FileController(DirectoryRepository directories, LibraryFileRepository files, Originals originals) {
        this.directories = directories;
        this.files = files;
        this.originals = originals;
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
        try {
            originals.put(key, file.getBytes());
        } catch (IOException ex) {
            log.warn("Upload could not be read");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LibraryFile stored = files.save(new LibraryFile(name, directory, Instant.now(), key));
        log.info("Ingested file {}", stored.name());
        return FileViews.listed(stored);
    }

    private Directory directory(UUID directoryId) {
        if (directoryId == null) {
            return directories.findByRootTrue().orElseThrow();
        }
        return directories.findById(directoryId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
