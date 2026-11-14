package whaa.video.home;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;

@RestController
public class HomeController {

    @GetMapping("/home")
    public Map<String, Object> home(HttpServletRequest request) {
        LoginToken token = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        return Map.of(
                "accountKind", token.account().kind().name(),
                "files", List.of(),
                "directories", List.of());
    }
}
