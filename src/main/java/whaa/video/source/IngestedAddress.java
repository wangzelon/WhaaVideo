package whaa.video.source;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * One address a source has already ingested. Stored as its own row so finishing
 * one video does not rewrite every address that source has ever seen.
 */
@Entity
@Table(name = "ingest_source_address")
@IdClass(IngestedAddress.Key.class)
public class IngestedAddress {

    @Id
    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Id
    @Column(name = "address", nullable = false, length = 2048)
    private String address;

    protected IngestedAddress() {}

    public IngestedAddress(UUID sourceId, String address) {
        this.sourceId = sourceId;
        this.address = address;
    }

    public UUID sourceId() {
        return sourceId;
    }

    public String address() {
        return address;
    }

    public static final class Key implements Serializable {
        private UUID sourceId;
        private String address;

        public Key() {}

        public Key(UUID sourceId, String address) {
            this.sourceId = sourceId;
            this.address = address;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(sourceId, key.sourceId) && Objects.equals(address, key.address);
        }

        @Override
        public int hashCode() {
            return Objects.hash(sourceId, address);
        }
    }
}
