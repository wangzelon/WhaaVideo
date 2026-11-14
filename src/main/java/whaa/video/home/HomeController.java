package whaa.video.home;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import whaa.video.directory.Directory;
import whaa.video.directory.DirectoryNames;
import whaa.video.directory.DirectoryRepository;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;

@RestController
public class HomeController {

    private final DirectoryRepository directories;

    public HomeController(DirectoryRepository directories) {
        this.directories = directories;
    }

    @GetMapping("/home")
    public Map<String, Object> home(HttpServletRequest request) {
        LoginToken token = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        Directory root = directories.findByRootTrue().orElseThrow();
        List<Map<String, String>> firstLevel = DirectoryNames.byPinyin(directories.findByParent(root)).stream()
                .map(DirectoryNames::listed)
                .toList();
        return Map.of(
                "accountKind", token.account().kind().name(),
                "files", List.of(),
                "directories", firstLevel);
    }
}
