package whaa.video.file;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class OnlyOfficeSourceAuthorizer {

    private final ObjectMapper json;
    private final String jwtSecret;

    OnlyOfficeSourceAuthorizer(
            ObjectMapper json, @Value("${whaa.onlyoffice.jwt-secret:}") String jwtSecret) {
        this.json = json;
        this.jwtSecret = jwtSecret;
    }

    boolean permits(String authorization, String requestUrl) {
        if (jwtSecret.isBlank() || authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        String[] parts = authorization.substring("Bearer ".length()).trim().split("\\.", -1);
        if (parts.length != 3) {
            return false;
        }
        try {
            Base64.Decoder decoder = Base64.getUrlDecoder();
            JsonNode header = json.readTree(decoder.decode(parts[0]));
            if (!"HS256".equals(header.path("alg").asText())) {
                return false;
            }
            String unsigned = parts[0] + "." + parts[1];
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = hmac.doFinal(unsigned.getBytes(StandardCharsets.UTF_8));
            byte[] actual = decoder.decode(parts[2]);
            if (!MessageDigest.isEqual(expected, actual)) {
                return false;
            }

            JsonNode claims = json.readTree(decoder.decode(parts[1]));
            String operation = claims.path("operation").asText("");
            return requestUrl.equals(claims.path("payload").path("url").asText())
                    && (operation.isEmpty() || "download".equals(operation));
        } catch (Exception ex) {
            return false;
        }
    }
}
