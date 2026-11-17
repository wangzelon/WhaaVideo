package whaa.video.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import whaa.video.login.LoginToken;
import whaa.video.login.LoginTokenFilter;
import whaa.video.login.LoginTokenRepository;

@RestController
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final LoginTokenRepository tokens;

    public AccountController(AccountRepository accounts, PasswordEncoder passwords, LoginTokenRepository tokens) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CreateAccount request) {
        String loginName = request.loginName().trim();
        if (loginName.isEmpty() || loginName.length() > 255 || request.password().length() > 512) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (accounts.findByLoginNameIgnoreCase(loginName).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        Account account = accounts.save(new Account(loginName, passwords.encode(request.password()), request.kind()));
        log.info("Created account {} as {}", loginName, request.kind());
        return view(account);
    }

    @GetMapping("/accounts")
    public Map<String, Object> list() {
        List<Map<String, Object>> listed = accounts.findAll().stream().map(AccountController::view).toList();
        return Map.of("accounts", listed);
    }

    @PatchMapping("/accounts/{id}")
    @Transactional
    public synchronized Map<String, Object> update(
            @PathVariable UUID id, @RequestBody UpdateAccount request, HttpServletRequest httpRequest) {
        Account account = accounts.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        LoginToken actor = (LoginToken) httpRequest.getAttribute(LoginTokenFilter.CURRENT_LOGIN);
        boolean self = actor != null && actor.account().id().equals(account.id());
        if (request.loginName() == null && request.password() == null && request.kind() == null && request.enabled() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        boolean invalidate = false;
        if (request.loginName() != null) {
            String next = request.loginName().trim();
            if (next.isEmpty() || next.length() > 255) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (!next.equals(account.loginName())) {
                if (accounts.existsByLoginNameIgnoreCaseAndIdNot(next, id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
                account.changeLoginName(next);
                invalidate = true;
            }
        }
        if (request.password() != null) {
            if (request.password().isBlank() || request.password().length() > 512) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            account.changePasswordHash(passwords.encode(request.password()));
            invalidate = true;
        }
        if (request.kind() != null && request.kind() != account.kind()) {
            if (self) throw new ResponseStatusException(HttpStatus.CONFLICT);
            if (account.enabled() && account.kind() == AccountKind.ADMINISTRATOR
                    && request.kind() != AccountKind.ADMINISTRATOR
                    && accounts.countEnabledByKind(AccountKind.ADMINISTRATOR) <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            account.changeKind(request.kind());
        }
        if (request.enabled() != null && request.enabled() != account.enabled()) {
            if (self && !request.enabled()) throw new ResponseStatusException(HttpStatus.CONFLICT);
            if (!request.enabled() && account.enabled() && account.kind() == AccountKind.ADMINISTRATOR
                    && accounts.countEnabledByKind(AccountKind.ADMINISTRATOR) <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            account.setEnabled(request.enabled());
            if (!request.enabled()) invalidate = true;
        }
        Account saved = accounts.save(account);
        if (invalidate) tokens.deleteAllByAccount(saved);
        log.info("Updated account {}", saved.loginName());
        Map<String, Object> result = view(saved);
        result.put("currentLoginInvalidated", self && invalidate);
        return result;
    }

    private static Map<String, Object> view(Account account) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("id", account.id().toString());
        result.put("loginName", account.loginName());
        result.put("kind", account.kind().name());
        result.put("enabled", account.enabled());
        return result;
    }

    public record CreateAccount(@NotBlank String loginName, @NotBlank String password, @NotNull AccountKind kind) {}
    public record UpdateAccount(String loginName, String password, AccountKind kind, Boolean enabled) {}
}
