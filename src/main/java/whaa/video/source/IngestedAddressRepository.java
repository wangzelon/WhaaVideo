package whaa.video.source;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface IngestedAddressRepository extends JpaRepository<IngestedAddress, IngestedAddress.Key> {

    @Modifying
    @Transactional
    @Query(
            value = """
                    insert into ingest_source_address (source_id, address)
                    values (:sourceId, :address)
                    on conflict do nothing
                    """,
            nativeQuery = true)
    void insertIgnore(@Param("sourceId") UUID sourceId, @Param("address") String address);

    @Query("select a.address from IngestedAddress a where a.sourceId = :sourceId and a.address in :addresses")
    List<String> findExisting(@Param("sourceId") UUID sourceId, @Param("addresses") Collection<String> addresses);
}
