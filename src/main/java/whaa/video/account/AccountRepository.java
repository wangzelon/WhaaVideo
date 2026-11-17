package whaa.video.account;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByLoginName(String loginName);

    Optional<Account> findByLoginNameIgnoreCase(String loginName);

    boolean existsByLoginNameIgnoreCaseAndIdNot(String loginName, UUID id);

    @Query("select count(a) from Account a where a.kind = :kind and coalesce(a.enabled, true) = true")
    long countEnabledByKind(@Param("kind") AccountKind kind);
}
