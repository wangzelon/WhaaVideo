package whaa.video.source;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "share_host")
public class ShareHost {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    private String host;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false, length = 255)
    private String label;

    @Column(nullable = false)
    private Instant createdAt;

    protected ShareHost() {}

    public ShareHost(String host, String label, boolean enabled) {
        this.id = UUID.randomUUID();
        this.host = normalizeHost(host);
        this.label = requireLabel(label);
        this.enabled = enabled;
        this.createdAt = Instant.now();
    }

    public UUID id() {
        return id;
    }

    public String host() {
        return host;
    }

    public boolean enabled() {
        return enabled;
    }

    public String label() {
        return label;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public void update(String host, String label, boolean enabled) {
        this.host = normalizeHost(host);
        this.label = requireLabel(label);
        this.enabled = enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    static String normalizeHost(String host) {
        if (host == null) throw new IllegalArgumentException("host required");
        String value = host.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("https://")) value = value.substring("https://".length());
        if (value.startsWith("http://")) value = value.substring("http://".length());
        int slash = value.indexOf('/');
        if (slash >= 0) value = value.substring(0, slash);
        if (value.startsWith(".")) value = value.substring(1);
        if (value.isBlank() || value.contains(" ") || value.contains(":")) {
            throw new IllegalArgumentException("invalid host");
        }
        return value;
    }

    private static String requireLabel(String label) {
        String value = label == null ? "" : label.trim();
        if (value.isBlank()) throw new IllegalArgumentException("label required");
        if (value.length() > 255) throw new IllegalArgumentException("label too long");
        return value;
    }
}
