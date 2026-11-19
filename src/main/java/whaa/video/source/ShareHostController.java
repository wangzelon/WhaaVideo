package whaa.video.source;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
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

@RestController
public class ShareHostController {

    private final ShareHostRepository hosts;

    public ShareHostController(ShareHostRepository hosts) {
        this.hosts = hosts;
    }

    @GetMapping("/share-hosts")
    public Map<String, Object> list() {
        List<Map<String, Object>> items = hosts.findAllByOrderByHostAsc().stream().map(ShareHostController::view).toList();
        return Map.of("shareHosts", items);
    }

    @PostMapping("/share-hosts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@RequestBody ShareHostRequest request) {
        ShareHost host;
        try {
            host = new ShareHost(request.host(), request.label(), request.enabled() == null || request.enabled());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (hosts.existsByHost(host.host())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            return view(hosts.save(host));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PutMapping("/share-hosts/{id}")
    public Map<String, Object> update(@PathVariable UUID id, @RequestBody ShareHostRequest request) {
        ShareHost host = hosts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String previous = host.host();
        try {
            host.update(request.host(), request.label(), request.enabled() == null || request.enabled());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (!previous.equals(host.host()) && hosts.existsByHost(host.host())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        try {
            return view(hosts.save(host));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @DeleteMapping("/share-hosts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        ShareHost host = hosts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        hosts.delete(host);
    }

    private static Map<String, Object> view(ShareHost host) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", host.id().toString());
        result.put("host", host.host());
        result.put("label", host.label());
        result.put("enabled", host.enabled());
        result.put("createdAt", host.createdAt().toString());
        return result;
    }

    public record ShareHostRequest(String host, String label, Boolean enabled) {}
}
