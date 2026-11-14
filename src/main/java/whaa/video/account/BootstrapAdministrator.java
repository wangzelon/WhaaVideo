package whaa.video.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class BootstrapAdministrator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdministrator.class);

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final String loginName;
    private final String password;

    public BootstrapAdministrator(
            AccountRepository accounts,
            PasswordEncoder passwords,
            @Value("${whaa.bootstrap.login-name:}") String loginName,
            @Value("${whaa.bootstrap.password:}") String password) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.loginName = loginName;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (loginName.isBlank() || password.isBlank()) {
            throw new IllegalStateException("whaa.bootstrap.login-name and whaa.bootstrap.password are required");
        }
        if (accounts.findByLoginName(loginName).isPresent()) {
            return;
        }
        accounts.save(new Account(loginName, passwords.encode(password), AccountKind.ADMINISTRATOR));
        log.info("Created bootstrap administrator {}", loginName);
    }
}
