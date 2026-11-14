package whaa.video.directory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.file.FileViews;
import whaa.video.file.LibraryFileRepository;

@RestController
public class DirectoryController {

    private static final Logger log = LoggerFactory.getLogger(DirectoryController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;

    public DirectoryController(DirectoryRepository directories, LibraryFileRepository files) {
        this.directories = directories;
        this.files = files;
    }

    @PostMapping("/directories")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> create(@Valid @RequestBody CreateDirectory request) {
        String name = DirectoryNames.normalized(request.name());
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Directory root = directories.findByRootTrue().orElseThrow();
        if (directories.findByParentAndNameIgnoreCase(root, name).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        Directory directory = directories.save(new Directory(name, root));
        log.info("Created directory {}", directory.name());
        return Map.of("id", directory.id().toString(), "name", directory.name());
    }

    @GetMapping("/directories/{id}")
    public Map<String, Object> open(@PathVariable UUID id) {
        Directory directory = directories.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<Map<String, String>> children = DirectoryNames.byPinyin(directories.findByParent(directory)).stream()
                .map(DirectoryNames::listed)
                .toList();
        List<Map<String, Object>> directFiles = files.findByDirectoryOrderByIngestedAtDesc(directory).stream()
                .map(FileViews::listed)
                .toList();
        return Map.of("name", directory.name(), "files", directFiles, "directories", children);
    }

    public record CreateDirectory(@NotBlank String name) {}
}
