package whaa.video.file;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
class PreviewSourceController {

    private final PreviewSourceTickets tickets;
    private final Originals originals;
    private final OnlyOfficeSourceAuthorizer authorizer;

    PreviewSourceController(
            PreviewSourceTickets tickets, Originals originals, OnlyOfficeSourceAuthorizer authorizer) {
        this.tickets = tickets;
        this.originals = originals;
        this.authorizer = authorizer;
    }

    @GetMapping("/internal/office-preview-source/{ticket}")
    ResponseEntity<StreamingResponseBody> fetchSource(@PathVariable String ticket, HttpServletRequest request) {
        if (!authorizer.permits(request.getHeader(HttpHeaders.AUTHORIZATION), request.getRequestURL().toString())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        PreviewSourceTickets.Source source = tickets.resolve(ticket)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Originals.StoredObject stored;
        try {
            stored = originals.open(source.objectKey());
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.parseMediaType(
                            FileFormats.mimeType(source.extension())))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=source." + source.extension())
                    .cacheControl(CacheControl.noStore());
            if (stored.length() >= 0) {
                builder.contentLength(stored.length());
            }
            return builder.body(output -> {
                try (InputStream in = stored.body()) {
                    in.transferTo(output);
                }
            });
        } catch (RuntimeException ex) {
            try {
                stored.close();
            } catch (IOException ignored) {
                // The preview response is already failing.
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
