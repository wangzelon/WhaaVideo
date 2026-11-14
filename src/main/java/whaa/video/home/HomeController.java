package whaa.video.home;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HomeController {

    @GetMapping("/home")
    public Map<String, List<Object>> home() {
        return Map.of("files", List.of(), "directories", List.of());
    }
}
