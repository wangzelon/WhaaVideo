package whaa.video.file;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class OnlyOfficePreviewConfig {

    private final ObjectMapper json;
    private final PreviewSourceTickets tickets;
    private final String publicUrl;
    private final String sourceBaseUrl;
    private final String jwtSecret;

    OnlyOfficePreviewConfig(
            ObjectMapper json,
            PreviewSourceTickets tickets,
            @Value("${whaa.onlyoffice.public-url:http://localhost:8081}") String publicUrl,
            @Value("${whaa.preview.source-base-url:http://localhost:8080}") String sourceBaseUrl,
            @Value("${whaa.onlyoffice.jwt-secret:}") String jwtSecret) {
        this.json = json;
        this.tickets = tickets;
        this.publicUrl = trimTrailingSlash(publicUrl);
        this.sourceBaseUrl = trimTrailingSlash(sourceBaseUrl);
        this.jwtSecret = jwtSecret;
    }

    Map<String, Object> forFile(LibraryFile file, String loginId) {
        if (!file.previewable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This file type has no preview");
        }
        if (publicUrl.isBlank() || jwtSecret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Office preview is not configured");
        }

        String extension = file.contentExtension();
        String ticket = tickets.issue(file.objectKey(), extension);
        String sourceUrl = sourceBaseUrl + "/internal/office-preview-source/" + ticket;
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("fileType", extension);
        document.put("key", "whaa-" + file.id());
        document.put("title", shortTitle(file.name()));
        document.put("url", sourceUrl);
        document.put("permissions", Map.of(
                "chat", false,
                "comment", false,
                "download", false,
                "edit", false,
                "fillForms", false,
                "modifyContentControl", false,
                "modifyFilter", false,
                "print", false,
                "protect", false,
                "review", false));

        Map<String, Object> editor = new LinkedHashMap<>();
        editor.put("mode", "view");
        editor.put("lang", "zh");
        editor.put("user", Map.of("id", loginId, "name", "查看者"));

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("document", document);
        config.put("documentType", documentType(extension));
        config.put("editorConfig", editor);
        config.put("height", "100%");
        config.put("type", "desktop");
        config.put("width", "100%");
        config.put("token", signedToken(config));

        return Map.of(
                "apiScriptUrl", publicUrl + "/web-apps/apps/api/documents/api.js",
                "config", config);
    }

    private static String documentType(String extension) {
        return switch (extension) {
            case "pdf" -> "pdf";
            case "txt", "docx" -> "word";
            case "xlsx" -> "cell";
            case "pptx" -> "slide";
            default -> throw new IllegalArgumentException("Unsupported preview file type");
        };
    }

    private String signedToken(Map<String, Object> config) {
        try {
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            String header = encoder.encodeToString(json.writeValueAsBytes(Map.of("alg", "HS256", "typ", "JWT")));
            String payload = encoder.encodeToString(json.writeValueAsBytes(config));
            String unsigned = header + "." + payload;
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return unsigned + "." + encoder.encodeToString(hmac.doFinal(unsigned.getBytes(StandardCharsets.UTF_8)));
        } catch (JsonProcessingException | java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("Could not sign ONLYOFFICE preview configuration", ex);
        }
    }

    private static String shortTitle(String title) {
        return title.length() <= 128 ? title : title.substring(0, 128);
    }

    private static String trimTrailingSlash(String value) {
        String result = value == null ? "" : value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
