package whaa.video.file;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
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
    public Map<String, Object> search(@RequestParam(required = false) String text, HttpServletRequest request) {
        if (text == null || text.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LoginToken login = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        List<Map<String, Object>> hits = files.search(like(text.trim())).stream()
                .map(file -> FileViews.listed(file, login))
                .toList();
        return Map.of("files", hits);
    }

    @GetMapping("/tags")
    public Map<String, List<String>> tags() {
        return Map.of("tags", files.tagsInUse());
    }

    private static String like(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
