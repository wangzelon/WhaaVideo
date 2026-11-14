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

@Component
public class LoginTokenFilter extends OncePerRequestFilter {

    static final String CURRENT_LOGIN = "whaa.currentLogin";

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
        chain.doFilter(request, response);
    }

    private static boolean endsCurrentLogin(HttpServletRequest request) {
        return "/logins/current".equals(request.getRequestURI()) && "DELETE".equals(request.getMethod());
    }

    private static boolean requiresLogin(HttpServletRequest request) {
        if ("/home".equals(request.getRequestURI())) {
            return true;
        }
        return "/logins/current".equals(request.getRequestURI()) && "DELETE".equals(request.getMethod());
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
