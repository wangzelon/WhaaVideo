package whaa.video.login;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LoginDeadline {

    private final Duration lifetime;

    public LoginDeadline(@Value("${whaa.login.lifetime:PT72H}") Duration lifetime) {
        this.lifetime = lifetime;
    }

    public Instant fromNow() {
        return Instant.now().plus(lifetime);
    }

    public boolean stillOpen(Instant expiresAt) {
        return expiresAt != null && expiresAt.isAfter(Instant.now());
    }
}
