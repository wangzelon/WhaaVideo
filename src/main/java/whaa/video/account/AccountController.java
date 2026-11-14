package whaa.video.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;

    public AccountController(AccountRepository accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> create(@Valid @RequestBody CreateAccount request) {
        if (accounts.findByLoginName(request.loginName()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        Account account = new Account(request.loginName(), passwords.encode(request.password()), request.kind());
        accounts.save(account);
        log.info("Created account {} as {}", request.loginName(), request.kind());
        return Map.of("loginName", request.loginName(), "kind", request.kind().name());
    }

    public record CreateAccount(@NotBlank String loginName, @NotBlank String password, @NotNull AccountKind kind) {}
}
