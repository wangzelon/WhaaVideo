package whaa.video.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Resolves click-to-unlock play pages that hide the m3u8 behind a POST (countdown button →
 * {@code /static/count.php} → base64 stream URL). When the page does not match this pattern,
 * returns empty so callers fall back to yt-dlp.
 */
@Component
public class UnlockPlayStreamResolver {

    private static final Logger log = LoggerFactory.getLogger(UnlockPlayStreamResolver.class);

    static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko)"
                    + " Chrome/120.0.0.0 Safari/537.36";

    private static final Pattern UNLOCK_VARS = Pattern.compile(
            "var\\s+AID\\s*=\\s*'([^']+)'\\s*,\\s*ASID\\s*=\\s*'([^']+)'\\s*,\\s*ANID\\s*=\\s*'([^']+)'\\s*,\\s*AK\\s*=\\s*'([^']+)'",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern COUNT_PHP_JOINED = Pattern.compile(
            "\\[\\s*'st'\\s*,\\s*'atic'\\s*,\\s*'/'\\s*,\\s*'count'\\s*,\\s*'\\.php'\\s*\\]",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern COUNT_PHP_LITERAL =
            Pattern.compile("/static/count\\.php", Pattern.CASE_INSENSITIVE);

    private static final Pattern HTML_TITLE = Pattern.compile(
            "<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern PANEL_TITLE = Pattern.compile(
            "<div[^>]*class=\"[^\"]*stui-pannel__head[^\"]*\"[^>]*>\\s*<h3[^>]*class=\"[^\"]*title[^\"]*\"[^>]*>(.*?)</h3>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final HttpClient http;
    private final ObjectMapper json;

    @Autowired
    public UnlockPlayStreamResolver(ObjectMapper json) {
        this(
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(15))
                        .build(),
                json);
    }

    /** Test-only: inject a custom {@link HttpClient}. */
    UnlockPlayStreamResolver(HttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    public Optional<ResolvedStream> resolve(URI page) {
        if (page == null || page.getScheme() == null || page.getHost() == null) {
            return Optional.empty();
        }
        String scheme = page.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return Optional.empty();
        }
        try {
            String html = fetchHtml(page);
            UnlockParams params = parseUnlockParams(html);
            if (params == null) return Optional.empty();
            URI stream = requestStream(page, params);
            if (stream == null) return Optional.empty();
            return Optional.of(new ResolvedStream(stream, page, parsePageTitle(html)));
        } catch (Exception ex) {
            log.debug("Unlock play resolve failed for {}: {}", page, ex.toString());
            return Optional.empty();
        }
    }

    static UnlockParams parseUnlockParams(String html) {
        if (html == null || html.isBlank()) return null;
        if (!html.contains("mountPlayer") || !html.contains("atob")) return null;
        if (!COUNT_PHP_JOINED.matcher(html).find() && !COUNT_PHP_LITERAL.matcher(html).find()) {
            return null;
        }
        Matcher matcher = UNLOCK_VARS.matcher(html);
        if (!matcher.find()) return null;
        return new UnlockParams(matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4));
    }

    /**
     * Page display name for ingest: prefer MacCMS panel {@code h3.title}, else {@code <title>}
     * with a trailing site brand ({@code " - site"}) stripped.
     */
    static String parsePageTitle(String html) {
        if (html == null || html.isBlank()) return "";
        Matcher panel = PANEL_TITLE.matcher(html);
        if (panel.find()) {
            String fromPanel = cleanTitleText(panel.group(1));
            if (!fromPanel.isBlank()) return fromPanel;
        }
        Matcher title = HTML_TITLE.matcher(html);
        if (!title.find()) return "";
        String raw = cleanTitleText(title.group(1));
        if (raw.isBlank()) return "";
        int sep = raw.lastIndexOf(" - ");
        if (sep > 0) {
            String withoutSite = raw.substring(0, sep).trim();
            if (!withoutSite.isBlank()) return withoutSite;
        }
        return raw;
    }

    private static String cleanTitleText(String raw) {
        if (raw == null) return "";
        String text = raw.replaceAll("(?is)<[^>]+>", " ");
        text = text.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        return text.replaceAll("\\s+", " ").trim();
    }

    private String fetchHtml(URI page) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(page)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("page HTTP " + response.statusCode());
        }
        return response.body();
    }

    private URI requestStream(URI page, UnlockParams params) throws Exception {
        URI endpoint = page.resolve("/static/count.php");
        long now = System.currentTimeMillis();
        String body = form(
                "id", params.aid(),
                "sid", params.asid(),
                "nid", params.anid(),
                "tk", params.ak(),
                "g", "1",
                "x", "120",
                "y", "80",
                "dt", "250",
                "sw", "1920",
                "sh", "1080",
                "tz", String.valueOf(-java.util.TimeZone.getDefault().getOffset(now) / 60000),
                "t", String.valueOf(now));
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", page.toString())
                .header("Origin", originOf(page))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("unlock HTTP " + response.statusCode());
        }
        return decodeStreamUrl(response.body());
    }

    URI decodeStreamUrl(String responseBody) throws Exception {
        JsonNode root = json.readTree(responseBody == null ? "" : responseBody);
        if (root == null || !root.path("ok").asBoolean(false)) return null;
        String encoded = root.path("u").asText(null);
        if (encoded == null || encoded.isBlank()) return null;
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8).trim();
        if (!(decoded.startsWith("http://") || decoded.startsWith("https://"))) return null;
        URI stream = URI.create(decoded);
        if (stream.getHost() == null) return null;
        return stream;
    }

    private static String originOf(URI page) {
        String scheme = page.getScheme();
        String host = page.getHost();
        int port = page.getPort();
        if (port < 0) return scheme + "://" + host;
        return scheme + "://" + host + ":" + port;
    }

    private static String form(String... keyValues) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (out.length() > 0) out.append('&');
            out.append(URLEncoder.encode(keyValues[i], StandardCharsets.UTF_8));
            out.append('=');
            out.append(URLEncoder.encode(keyValues[i + 1], StandardCharsets.UTF_8));
        }
        return out.toString();
    }

    record UnlockParams(String aid, String asid, String anid, String ak) {}

    public record ResolvedStream(URI stream, URI referer, String pageTitle) {}
}
