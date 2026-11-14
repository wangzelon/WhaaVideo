package whaa.video.login;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import whaa.video.account.AccountRepository;

@RestController
public class LoginController {

    private final AccountRepository accounts;
    private final LoginTokenRepository tokens;
    private final PasswordEncoder passwords;

    public LoginController(AccountRepository accounts, LoginTokenRepository tokens, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwords = passwords;
    }

    @PostMapping("/logins")
    public Map<String, String> login(@Valid @RequestBody LoginRequest request) {
        var account = accounts
                .findByLoginName(request.loginName())
                .filter(found -> passwords.matches(request.password(), found.passwordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        UUID token = UUID.randomUUID();
        tokens.save(new LoginToken(token, account));
        return Map.of("token", token.toString());
    }

    public record LoginRequest(@NotBlank String loginName, @NotBlank String password) {}
}
