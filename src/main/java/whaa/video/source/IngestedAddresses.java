package whaa.video.source;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class IngestedAddresses {

    private final IngestedAddressRepository addresses;

    public IngestedAddresses(IngestedAddressRepository addresses) {
        this.addresses = addresses;
    }

    @Transactional(readOnly = true)
    public Set<String> existing(UUID sourceId, Collection<String> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(addresses.findExisting(sourceId, candidates));
    }

    @Transactional
    public void mark(UUID sourceId, String address) {
        addresses.insertIgnore(sourceId, address);
    }
}
