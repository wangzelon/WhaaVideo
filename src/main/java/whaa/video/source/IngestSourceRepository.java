package whaa.video.source;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngestSourceRepository extends JpaRepository<IngestSource, UUID> {
    List<IngestSource> findAllByOrderByNameAsc();
    boolean existsByDirectoryId(UUID directoryId);
    List<IngestSource> findAllByCycleMinutesIsNotNullAndNextRunAtLessThanEqual(Instant now);
    List<IngestSource> findAllByLastStartedAtNotNullAndLastFinishedAtNull();
}
