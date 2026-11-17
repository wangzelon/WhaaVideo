package whaa.video.login;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.account.AccountRepository;

@RestController
public class LoginController {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final AccountRepository accounts;
    private final LoginTokenRepository tokens;
    private final PasswordEncoder passwords;
    private final LoginDeadline deadline;

    public LoginController(
            AccountRepository accounts,
            LoginTokenRepository tokens,
            PasswordEncoder passwords,
            LoginDeadline deadline) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwords = passwords;
        this.deadline = deadline;
    }

    @PostMapping("/logins")
    public Map<String, String> login(@Valid @RequestBody LoginRequest request) {
        var account = accounts
                .findByLoginName(request.loginName())
                .filter(found -> found.enabled())
                .filter(found -> passwords.matches(request.password(), found.passwordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        UUID token = UUID.randomUUID();
        Instant expiresAt = deadline.fromNow();
        tokens.save(new LoginToken(token, account, expiresAt));
        log.info("Opened a login for {}", request.loginName());
        return Map.of("token", token.toString(), "expiresAt", expiresAt.toString());
    }

    @DeleteMapping("/logins/current")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        LoginToken token = (LoginToken) request.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        if (token == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        tokens.delete(token);
        log.info("Ended the current login");
        return ResponseEntity.noContent().build();
    }

    public record LoginRequest(@NotBlank String loginName, @NotBlank String password) {}
}
