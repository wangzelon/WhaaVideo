package whaa.video.directory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.file.FileRemoval;
import whaa.video.file.FileViews;
import whaa.video.file.LibraryFile;
import whaa.video.file.LibraryFileRepository;

@RestController
public class DirectoryController {

    private static final Logger log = LoggerFactory.getLogger(DirectoryController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;
    private final FileRemoval removal;

    public DirectoryController(
            DirectoryRepository directories, LibraryFileRepository files, FileRemoval removal) {
        this.directories = directories;
        this.files = files;
        this.removal = removal;
    }

    @PostMapping("/directories")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> create(@Valid @RequestBody CreateDirectory request) {
        String name = DirectoryNames.normalized(request.name());
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Directory parent = parentOf(request.parentId());
        if (directories.findByParentAndNameIgnoreCase(parent, name).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        Directory directory = directories.save(new Directory(name, parent));
        log.info("Created directory {}", directory.name());
        return Map.of("id", directory.id().toString(), "name", directory.name());
    }

    @GetMapping("/directories/{id}")
    public Map<String, Object> open(@PathVariable UUID id) {
        Directory directory = find(id);
        List<Map<String, String>> children = DirectoryNames.byPinyin(directories.findByParent(directory)).stream()
                .map(DirectoryNames::listed)
                .toList();
        List<Map<String, Object>> directFiles = files.findByDirectoryOrderByIngestedAtDesc(directory).stream()
                .map(FileViews::listed)
                .toList();
        return Map.of("name", directory.name(), "files", directFiles, "directories", children);
    }

    @PatchMapping("/directories/{id}")
    public Map<String, String> change(@PathVariable UUID id, @RequestBody ChangeDirectory request) {
        if (request.name() == null && request.parentId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Directory directory = find(id);
        if (directory.isRoot()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        String name = request.name() == null ? directory.name() : DirectoryNames.normalized(request.name());
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Directory parent = request.parentId() == null ? directory.parent() : place(request.parentId());
        if (wouldCycle(directory, parent)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        directories
                .findByParentAndNameIgnoreCase(parent, name)
                .filter(existing -> !existing.id().equals(directory.id()))
                .ifPresent(existing -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT);
                });
        directory.rename(name);
        directory.moveTo(parent);
        directories.save(directory);
        log.info("Updated directory {}", directory.name());
        return Map.of("id", directory.id().toString(), "name", directory.name());
    }

    @DeleteMapping("/directories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable UUID id) {
        Directory directory = find(id);
        if (directory.isRoot()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        deleteTree(directory);
        log.info("Deleted directory {}", directory.name());
    }

    private void deleteTree(Directory directory) {
        for (Directory child : List.copyOf(directories.findByParent(directory))) {
            deleteTree(child);
        }
        for (LibraryFile file : List.copyOf(files.findByDirectoryOrderByIngestedAtDesc(directory))) {
            removal.discard(file);
        }
        directories.delete(directory);
    }

    private Directory parentOf(UUID parentId) {
        if (parentId == null) {
            return directories.findByRootTrue().orElseThrow();
        }
        return find(parentId);
    }

    private Directory place(String parentId) {
        if ("root".equals(parentId)) {
            return directories.findByRootTrue().orElseThrow();
        }
        try {
            return find(UUID.fromString(parentId));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private Directory find(UUID id) {
        return directories.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static boolean wouldCycle(Directory directory, Directory parent) {
        Directory current = parent;
        while (current != null) {
            if (current.id().equals(directory.id())) {
                return true;
            }
            current = current.parent();
        }
        return false;
    }

    public record CreateDirectory(@NotBlank String name, UUID parentId) {}

    public record ChangeDirectory(String name, String parentId) {}
}
