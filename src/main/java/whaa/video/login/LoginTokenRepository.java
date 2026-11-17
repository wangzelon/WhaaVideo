package whaa.video.login;

import java.util.UUID;
import whaa.video.account.Account;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoginTokenRepository extends JpaRepository<LoginToken, UUID> {
    long deleteAllByAccount(Account account);
}
