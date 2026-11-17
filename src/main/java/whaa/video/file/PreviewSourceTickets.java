package whaa.video.file;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

@Component
class PreviewSourceTickets {

    private static final long LIFETIME_SECONDS = 600;

    private final ConcurrentMap<String, Ticket> active = new ConcurrentHashMap<>();

    String issue(String objectKey, String extension) {
        Instant now = Instant.now();
        active.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
        String id = UUID.randomUUID().toString();
        active.put(id, new Ticket(objectKey, extension, now.plusSeconds(LIFETIME_SECONDS)));
        return id + "." + extension;
    }

    Optional<Source> resolve(String ticketPath) {
        int dot = ticketPath.lastIndexOf('.');
        String id = dot < 0 ? ticketPath : ticketPath.substring(0, dot);
        Ticket ticket = active.get(id);
        if (ticket == null || !ticket.expiresAt().isAfter(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(new Source(ticket.objectKey(), ticket.extension()));
    }

    record Source(String objectKey, String extension) {}

    private record Ticket(String objectKey, String extension, Instant expiresAt) {}
}
