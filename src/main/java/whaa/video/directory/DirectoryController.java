package whaa.video.directory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.file.FileRemoval;
import whaa.video.file.FileViews;
import whaa.video.file.LibraryFile;
import whaa.video.file.LibraryFileRepository;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;
import whaa.video.source.IngestSourceRepository;

@RestController
public class DirectoryController {

    private static final Logger log = LoggerFactory.getLogger(DirectoryController.class);

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;
    private final FileRemoval removal;
    private final IngestSourceRepository sources;

    public DirectoryController(
            DirectoryRepository directories, LibraryFileRepository files, FileRemoval removal, IngestSourceRepository sources) {
        this.directories = directories;
        this.files = files;
        this.removal = removal;
        this.sources = sources;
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

    @GetMapping("/directories/root")
    public Map<String, Object> openRoot(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            HttpServletRequest request) {
        return view(directories.findByRootTrue().orElseThrow(), page, size, request);
    }

    @GetMapping("/directories/{id}")
    public Map<String, Object> open(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            HttpServletRequest request) {
        return view(find(id), page, size, request);
    }

    private Map<String, Object> view(Directory directory, int page, int size, HttpServletRequest request) {
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        List<Map<String, String>> children = DirectoryNames.byPinyin(directories.findByParent(directory)).stream()
                .map(DirectoryNames::listed)
                .toList();
        Page<LibraryFile> found = files.findByDirectoryOrderByIngestedAtDesc(
                directory, PageRequest.of(safePage, safeSize));
        List<Map<String, Object>> directFiles = found.getContent().stream()
                .map(file -> FileViews.listed(file, login))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", directory.name());
        result.put("files", directFiles);
        result.put("directories", children);
        result.put("total", found.getTotalElements());
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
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
        if (sourceTargetsTree(directory)) {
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

    private boolean sourceTargetsTree(Directory directory) {
        if (sources.existsByDirectoryId(directory.id())) return true;
        return directories.findByParent(directory).stream().anyMatch(this::sourceTargetsTree);
    }

    public record CreateDirectory(@NotBlank String name, UUID parentId) {}

    public record ChangeDirectory(String name, String parentId) {}
}
