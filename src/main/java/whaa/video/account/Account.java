package whaa.video.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Column;
import java.util.UUID;

@Entity
@Table(name = "account")
public class Account {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, unique = true)
    private String loginName;

    @Column(nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountKind kind;

    @Column
    private Boolean enabled = true;

    protected Account() {}

    public Account(String loginName, String passwordHash, AccountKind kind) {
        this.loginName = loginName;
        this.passwordHash = passwordHash;
        this.kind = kind;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public UUID id() { return id; }
    public String loginName() { return loginName; }
    public boolean enabled() { return enabled == null || enabled; }

    public AccountKind kind() {
        return kind;
    }

    public void changeLoginName(String loginName) { this.loginName = loginName; }
    public void changePasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public void changeKind(AccountKind kind) { this.kind = kind; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
