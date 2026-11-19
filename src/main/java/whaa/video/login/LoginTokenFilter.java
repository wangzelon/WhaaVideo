package whaa.video.login;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import whaa.video.account.AccountKind;

@Component
public class LoginTokenFilter extends OncePerRequestFilter {

    public static final String CURRENT_LOGIN = "whaa.currentLogin";

    private static final UrlPathHelper PATHS = new UrlPathHelper();

    private final LoginTokenRepository tokens;
    private final LoginDeadline deadline;

    public LoginTokenFilter(LoginTokenRepository tokens, LoginDeadline deadline) {
        this.tokens = tokens;
        this.deadline = deadline;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        LoginToken token = currentLogin(request);
        if (token != null && !token.account().enabled()) {
            tokens.delete(token);
            token = null;
        }
        boolean open = token != null && deadline.stillOpen(token.expiresAt());
        if (requiresLogin(request) && !open) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if (open) {
            request.setAttribute(CURRENT_LOGIN, token);
            if (!endsCurrentLogin(request)) {
                Instant expiresAt = deadline.fromNow();
                token.renew(expiresAt);
                tokens.save(token);
                response.setHeader("X-Login-Expires-At", expiresAt.toString());
            }
        }
        if (open && requiresAdministrator(request) && token.account().kind() != AccountKind.ADMINISTRATOR) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean endsCurrentLogin(HttpServletRequest request) {
        return "/logins/current".equals(path(request)) && "DELETE".equals(request.getMethod());
    }

    private static boolean requiresLogin(HttpServletRequest request) {
        String path = path(request);
        if ("/home".equals(path)
                || "/search".equals(path)
                || "/tags".equals(path)
                || path.startsWith("/directories")
                || path.startsWith("/files")) {
            return true;
        }
        if (requiresAdministrator(request)) {
            return true;
        }
        return endsCurrentLogin(request);
    }

    private static boolean requiresAdministrator(HttpServletRequest request) {
        String method = request.getMethod();
        String path = path(request);
        if ("GET".equals(method) && ("/sources".equals(path) || "/share-hosts".equals(path))) {
            return true;
        }
        if ("GET".equals(method) && "/accounts".equals(path)) return true;
        if ("GET".equals(method) && path.matches("/files/[^/]+/original")) return true;
        if ("POST".equals(method)) {
            return "/accounts".equals(path)
                    || "/directories".equals(path)
                    || "/files".equals(path)
                    || "/sources".equals(path)
                    || path.startsWith("/sources/")
                    || "/share-hosts".equals(path)
                    || path.matches("/files/[^/]+/playback/retry");
        }
        if ("PUT".equals(method)
                && (path.startsWith("/files/")
                        || path.startsWith("/sources/")
                        || path.startsWith("/share-hosts/"))) {
            return true;
        }
        if ("PATCH".equals(method) && path.startsWith("/accounts/")) return true;
        if ("PATCH".equals(method) || "DELETE".equals(method)) {
            return path.startsWith("/directories/")
                    || path.startsWith("/files/")
                    || path.startsWith("/sources/")
                    || path.startsWith("/share-hosts/");
        }
        return false;
    }

    private static String path(HttpServletRequest request) {
        return PATHS.getPathWithinApplication(request);
    }

    private LoginToken currentLogin(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        UUID tokenId;
        try {
            tokenId = UUID.fromString(header.substring("Bearer ".length()).trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
        return tokens.findById(tokenId).orElse(null);
    }
}
