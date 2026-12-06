package whaa.video.source;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryRepository;

@RestController
public class SourceController {

    private final IngestSourceRepository sources;
    private final DirectoryRepository directories;
    private final SourceExecutionJobs executions;

    public SourceController(IngestSourceRepository sources, DirectoryRepository directories, SourceExecutionJobs executions) {
        this.sources = sources;
        this.directories = directories;
        this.executions = executions;
    }

    @GetMapping("/sources")
    public Map<String, Object> list() {
        List<Map<String, Object>> items =
                sources.findAllByOrderByNameAsc().stream().map(this::view).toList();
        return Map.of("sources", items);
    }

    @PostMapping("/sources")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@RequestBody SourceRequest request) {
        String name = request.name() == null ? "" : request.name().trim();
        String text = request.sourceText() == null ? "" : request.sourceText().trim();
        if (name.isEmpty() || text.isEmpty() || name.length() > 255 || text.length() > 20000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        SourceKind kind = kindOf(request.kind());
        boolean page = kind == SourceKind.ARTICLE ? false : request.page();
        String documentFormat = kind == SourceKind.ARTICLE ? formatOf(request.documentFormat()) : null;
        validateAddresses(text, page, kind);
        Directory directory = resolveDirectory(request.directoryId());
        IngestSource source;
        try {
            source = new IngestSource(name, directory, text, page, request.cycleMinutes(), kind, documentFormat);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return view(sources.save(source));
    }

    @PutMapping("/sources/{id}")
    public Map<String, Object> update(@PathVariable UUID id, @RequestBody SourceRequest request) {
        IngestSource source = sources.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String name = request.name() == null ? "" : request.name().trim();
        String text = request.sourceText() == null ? "" : request.sourceText().trim();
        if (name.isEmpty() || text.isEmpty() || name.length() > 255 || text.length() > 20000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        SourceKind kind = kindOf(request.kind());
        boolean page = kind == SourceKind.ARTICLE ? false : request.page();
        String documentFormat = kind == SourceKind.ARTICLE ? formatOf(request.documentFormat()) : null;
        validateAddresses(text, page, kind);
        Directory directory = resolveDirectory(request.directoryId());
        try {
            source.update(name, directory, text, page, kind, documentFormat);
            source.setCycleMinutes(request.cycleMinutes());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return view(sources.save(source));
    }

    @PostMapping("/sources/{id}/executions")
    public Map<String, Object> execute(@PathVariable UUID id) {
        if (!sources.existsById(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!executions.start(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return Map.of("started", true);
    }

    @DeleteMapping("/sources/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        IngestSource source = sources.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        sources.delete(source);
    }

    private static SourceKind kindOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return SourceKind.VIDEO;
        }
        try {
            return SourceKind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static String formatOf(String raw) {
        if (raw == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (!"pdf".equals(value) && !"docx".equals(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return value;
    }

    private static void validateAddresses(String text, boolean page, SourceKind kind) {
        if (kind == SourceKind.ARTICLE || !page) {
            boolean any = false;
            for (String line : text.split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                any = true;
                validateHttpUrl(line.trim());
            }
            if (!any) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            return;
        }
        validateHttpUrl(text);
    }

    private static void validateHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private Directory resolveDirectory(String directoryId) {
        if (directoryId == null || "root".equals(directoryId)) return directories.findByRootTrue().orElseThrow();
        try {
            return directories.findById(UUID.fromString(directoryId))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private Map<String, Object> view(IngestSource source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", source.id().toString());
        result.put("name", source.name());
        result.put("directoryId", source.directory().id().toString());
        result.put("directoryName", source.directory().name());
        result.put("sourceText", source.sourceText());
        result.put("page", source.page());
        result.put("kind", source.kind().name());
        result.put("documentFormat", source.documentFormat() == null ? "" : source.documentFormat());
        result.put("cycleMinutes", source.cycleMinutes() == null ? 0 : source.cycleMinutes());
        result.put("nextRunAt", source.nextRunAt() == null ? "" : source.nextRunAt().toString());
        result.put("lastStartedAt", source.lastStartedAt() == null ? "" : source.lastStartedAt().toString());
        result.put("lastFinishedAt", source.lastFinishedAt() == null ? "" : source.lastFinishedAt().toString());
        result.put("lastImportedCount", source.lastImportedCount() == null ? 0 : source.lastImportedCount());
        boolean running = source.lastStartedAt() != null
                && (source.lastFinishedAt() == null || source.lastStartedAt().isAfter(source.lastFinishedAt()));
        result.put("running", running);
        result.put("lastError", source.lastError() == null ? "" : source.lastError());
        if (running) {
            executions.progressOf(source.id()).ifPresent(snapshot -> result.put("progress", snapshot.toMap()));
        }
        return result;
    }

    public record SourceRequest(
            String name,
            String directoryId,
            String sourceText,
            boolean page,
            Integer cycleMinutes,
            String kind,
            String documentFormat) {}
}
