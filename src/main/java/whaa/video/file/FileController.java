package whaa.video.file;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryRepository;

@RestController
public class FileController {

    private static final Logger log = LoggerFactory.getLogger(FileController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;
    private final Originals originals;
    private final FileRemoval removal;

    public FileController(
            DirectoryRepository directories, LibraryFileRepository files, Originals originals, FileRemoval removal) {
        this.directories = directories;
        this.files = files;
        this.originals = originals;
        this.removal = removal;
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
        Instant ingestedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        LibraryFile stored = files.save(new LibraryFile(name, directory, ingestedAt, key));
        log.info("Ingested file {}", stored.name());
        return FileViews.listed(stored);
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
        return FileViews.listed(files.save(file));
    }

    @PutMapping("/files/{id}/tags")
    public Map<String, Object> writeTags(@PathVariable UUID id, @RequestBody WriteTags request) {
        if (request.tags() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        file.replaceTags(TagWords.distinct(request.tags()));
        log.info("Wrote tags on {}", file.name());
        return FileViews.listed(files.save(file));
    }

    @DeleteMapping("/files/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        LibraryFile file = files.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        removal.discard(file);
    }

    public record ChangeFile(String name, String directoryId) {}

    public record WriteTags(List<String> tags) {}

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
