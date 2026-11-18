package whaa.video.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves public Weibo status / detail pages to concrete video file URLs the same way
 * browser downloaders do: call {@code m.weibo.cn/statuses/show} and pick the highest
 * {@code page_info.urls} entry (fallback {@code media_info.stream_url}).
 */
final class WeiboStatusVideos {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern TEMPLATE =
            Pattern.compile("template=(\\d+)x(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DETAIL_ID =
            Pattern.compile("(?i)/(?:detail|status|statuses)/(\\d{5,})(?:[/?#]|$)");
    private static final Pattern PATH_TAIL_ID =
            Pattern.compile("(?i)/(\\d{5,})(?:[/?#]|$)");

    private WeiboStatusVideos() {}

    static boolean matches(URI page) {
        String host = page.getHost();
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("weibo.com")
                || h.equals("www.weibo.com")
                || h.equals("m.weibo.cn")
                || h.equals("weibo.cn")
                || h.endsWith(".weibo.com")
                || h.endsWith(".weibo.cn");
    }

    static Optional<String> statusId(URI page) {
        if (!matches(page)) return Optional.empty();
        String query = page.getRawQuery();
        if (query != null) {
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq <= 0) continue;
                String key = part.substring(0, eq);
                String value = part.substring(eq + 1);
                if ("fid".equalsIgnoreCase(key) && !value.isBlank()) {
                    // oid form 1034:xxxx needs the H5 play API; statuses/show wants a mid.
                    if (!value.contains("%3A") && !value.contains(":")) return Optional.of(value);
                    return Optional.empty();
                }
            }
        }
        String path = page.getPath() == null ? "" : page.getPath();
        Matcher detail = DETAIL_ID.matcher(path);
        if (detail.find()) return Optional.of(detail.group(1));
        Matcher tail = PATH_TAIL_ID.matcher(path);
        if (tail.find()) return Optional.of(tail.group(1));
        return Optional.empty();
    }

    static URI statusApi(String statusId) {
        return URI.create("https://m.weibo.cn/statuses/show?id=" + statusId);
    }

    static String canonicalAddress(String statusId) {
        return "https://m.weibo.cn/detail/" + statusId;
    }

    static List<ResolvedVideo> parseStatusJson(String body, String statusId) throws Exception {
        JsonNode root = JSON.readTree(body);
        if (root.path("ok").asInt(-1) != 1) return List.of();
        JsonNode data = root.path("data");
        List<ResolvedVideo> found = new ArrayList<>();
        addFromPageInfo(found, data.path("page_info"), statusId);
        JsonNode mix = data.path("mix_media_info").path("items");
        if (mix.isArray()) {
            int index = 0;
            for (JsonNode item : mix) {
                JsonNode pageInfo = item.path("data").path("page_info");
                if (pageInfo.isMissingNode() || pageInfo.isNull()) {
                    pageInfo = item.path("page_info");
                }
                addFromPageInfo(found, pageInfo, statusId + "-" + (++index));
            }
        }
        JsonNode retweeted = data.path("retweeted_status");
        if (!retweeted.isMissingNode() && !retweeted.isNull()) {
            addFromPageInfo(found, retweeted.path("page_info"), statusId + "-rt");
        }
        return found;
    }

    private static void addFromPageInfo(List<ResolvedVideo> found, JsonNode pageInfo, String nameStem) {
        if (pageInfo == null || pageInfo.isMissingNode() || pageInfo.isNull()) return;
        Optional<String> url = bestDownloadUrl(pageInfo);
        if (url.isEmpty()) return;
        String title = firstNonBlank(
                pageInfo.path("title").asText(""),
                pageInfo.path("page_title").asText(""),
                nameStem);
        found.add(new ResolvedVideo(url.get(), sanitizeFileName(title) + ".mp4"));
    }

    static Optional<String> bestDownloadUrl(JsonNode pageInfo) {
        List<ScoredUrl> scored = new ArrayList<>();
        JsonNode urls = pageInfo.path("urls");
        if (urls.isObject()) {
            urls.fields().forEachRemaining(entry -> {
                String value = absoluteUrl(entry.getValue().asText(""));
                if (!value.isBlank()) scored.add(new ScoredUrl(value, resolutionScore(value), keyRank(entry.getKey())));
            });
        }
        scored.sort(Comparator.comparingInt(ScoredUrl::pixels)
                .thenComparingInt(ScoredUrl::keyRank)
                .reversed());
        if (!scored.isEmpty()) return Optional.of(scored.get(0).url());

        JsonNode media = pageInfo.path("media_info");
        String hd = absoluteUrl(media.path("stream_url_hd").asText(""));
        if (!hd.isBlank()) return Optional.of(hd);
        String sd = absoluteUrl(media.path("stream_url").asText(""));
        if (!sd.isBlank()) return Optional.of(sd);
        return Optional.empty();
    }

    private static int resolutionScore(String url) {
        Matcher matcher = TEMPLATE.matcher(url);
        if (!matcher.find()) return 0;
        try {
            return Integer.parseInt(matcher.group(1)) * Integer.parseInt(matcher.group(2));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static int keyRank(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        if (k.contains("1080")) return 1080;
        if (k.contains("720")) return 720;
        if (k.contains("hd")) return 540;
        if (k.contains("ld") || k.contains("360")) return 360;
        return 1;
    }

    private static String absoluteUrl(String value) {
        if (value == null || value.isBlank()) return "";
        if (value.startsWith("//")) return "https:" + value;
        return value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "weibo";
    }

    private static String sanitizeFileName(String title) {
        String cleaned = title.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_").trim();
        if (cleaned.isBlank()) cleaned = "weibo";
        return cleaned.length() > 180 ? cleaned.substring(0, 180) : cleaned;
    }

    record ResolvedVideo(String downloadUrl, String fileName) {}

    private record ScoredUrl(String url, int pixels, int keyRank) {}
}
