package whaa.video.login;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LoginDeadline {

    private final Duration lifetime;

    public LoginDeadline(@Value("${whaa.login.lifetime:PT72H}") Duration lifetime) {
        this.lifetime = lifetime;
    }

    public Duration lifetime() {
        return lifetime;
    }

    public Instant fromNow() {
        // Postgres timestamp is microseconds. A finer instant would round on read
        // and look like the deadline moved even when the row was not rewritten.
        return Instant.now().plus(lifetime).truncatedTo(ChronoUnit.MICROS);
    }

    public boolean stillOpen(Instant expiresAt) {
        return expiresAt != null && expiresAt.isAfter(Instant.now());
    }
}
