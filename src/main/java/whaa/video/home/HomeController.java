package whaa.video.home;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryNames;
import whaa.video.directory.DirectoryRepository;
import whaa.video.file.FileViews;
import whaa.video.file.LibraryFileRepository;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;

@RestController
public class HomeController {

    private final DirectoryRepository directories;
    private final LibraryFileRepository files;

    public HomeController(DirectoryRepository directories, LibraryFileRepository files) {
        this.directories = directories;
        this.files = files;
    }

    @GetMapping("/home")
    public Map<String, Object> home(HttpServletRequest request) {
        LoginToken token = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        Directory root = directories.findByRootTrue().orElseThrow();
        List<Map<String, String>> firstLevel = DirectoryNames.byPinyin(directories.findByParent(root)).stream()
                .map(DirectoryNames::listed)
                .toList();
        List<Map<String, Object>> latest = files.findAllByOrderByIngestedAtDesc().stream()
                .map(file -> FileViews.listed(file, token))
                .toList();
        return Map.of(
                "accountKind", token.account().kind().name(),
                "files", latest,
                "directories", firstLevel);
    }
}
