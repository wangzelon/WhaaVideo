package whaa.video.file;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;

@RestController
public class SearchController {

    private final LibraryFileRepository files;

    public SearchController(LibraryFileRepository files) {
        this.files = files;
    }

    @GetMapping("/search")
    public Map<String, Object> search(
            @RequestParam(required = false) String text,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            HttpServletRequest request) {
        if (text == null || text.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Page<LibraryFile> found = files.search(
                like(text.trim()),
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "ingestedAt")));
        List<Map<String, Object>> hits = found.getContent().stream()
                .map(file -> FileViews.listed(file, login))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("files", hits);
        result.put("total", found.getTotalElements());
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    @GetMapping("/tags")
    public Map<String, List<String>> tags() {
        return Map.of("tags", files.tagsInUse());
    }

    private static String like(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
