package whaa.video.source;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShareHostRepository extends JpaRepository<ShareHost, UUID> {
    List<ShareHost> findAllByOrderByHostAsc();

    List<ShareHost> findAllByEnabledTrueOrderByHostAsc();

    Optional<ShareHost> findByHost(String host);

    boolean existsByHost(String host);
}
