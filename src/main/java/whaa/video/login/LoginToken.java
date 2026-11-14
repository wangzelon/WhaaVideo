package whaa.video.login;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import whaa.video.account.Account;

@Entity
@Table(name = "login_token")
public class LoginToken {

    @Id
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Column
    private Instant expiresAt;

    protected LoginToken() {}

    public LoginToken(UUID id, Account account, Instant expiresAt) {
        this.id = id;
        this.account = account;
        this.expiresAt = expiresAt;
    }

    public UUID id() {
        return id;
    }

    public Account account() {
        return account;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public void renew(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
