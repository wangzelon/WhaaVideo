package whaa.video.login;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;
import whaa.video.account.Account;

@Entity
@Table(name = "login_token")
public class LoginToken {

    @Id
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    protected LoginToken() {}

    public LoginToken(UUID id, Account account) {
        this.id = id;
        this.account = account;
    }

    public UUID id() {
        return id;
    }
}
