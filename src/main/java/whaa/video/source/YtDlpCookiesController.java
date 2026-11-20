package whaa.video.source;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/ytdlp-cookies")
public class YtDlpCookiesController {

    private final YtDlpCookies cookies;

    public YtDlpCookiesController(YtDlpCookies cookies) {
        this.cookies = cookies;
    }

    @GetMapping
    public Map<String, Object> status() {
        return view(cookies.status());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@RequestPart("file") MultipartFile file) {
        try {
            cookies.save(file);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        return view(cookies.status());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        try {
            cookies.clear();
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private static Map<String, Object> view(YtDlpCookies.Status status) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("present", status.present());
        result.put("sizeBytes", status.sizeBytes());
        result.put("updatedAt", status.updatedAt() == null ? "" : status.updatedAt().toString());
        return result;
    }
}
