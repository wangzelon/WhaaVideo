package whaa.video.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Keeps the article text as read. When a summary endpoint is configured, that
 * endpoint writes the shorter text instead.
 */
@Component
public class ArticleSummaries {

    private static final Logger log = LoggerFactory.getLogger(ArticleSummaries.class);
    private static final int PROMPT_LIMIT = 12_000;

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public ArticleSummaries(
            @Value("${whaa.article.summary-base-url:}") String baseUrl,
            @Value("${whaa.article.summary-api-key:}") String apiKey,
            @Value("${whaa.article.summary-model:gpt-4o-mini}") String model,
            ObjectMapper json) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "gpt-4o-mini" : model.trim();
        this.json = json;
    }

    /** True when a summary endpoint will replace the article text. */
    public boolean summarizes() {
        return !baseUrl.isBlank();
    }

    public String summarize(String title, String text) {
        String body = text == null ? "" : text.trim();
        if (body.isBlank()) {
            throw new ArticleIngestException("页面里没有读到文章正文");
        }
        if (!summarizes()) {
            return body;
        }
        return abstractive(title, body);
    }

    private String abstractive(String title, String text) {
        String endpoint = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (!endpoint.endsWith("/chat/completions")) {
            endpoint = endpoint + "/chat/completions";
        }
        ObjectNode body = json.createObjectNode();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("max_tokens", 800);
        var messages = body.putArray("messages");
        messages.addObject()
                .put("role", "system")
                .put("content", "你只输出摘要正文。保留关键事实、时间和数字，不要编造，不要加标题。使用文章所用的语言。");
        messages.addObject()
                .put("role", "user")
                .put("content", "标题：" + (title == null ? "" : title) + "\n\n正文：\n" + clip(text, PROMPT_LIMIT));
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (!apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ArticleIngestException("文章总结被中断");
        } catch (IOException | IllegalArgumentException ex) {
            log.warn("Article summary endpoint could not be reached");
            throw new ArticleIngestException("文章总结服务没有连上");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("Article summary endpoint returned {}", response.statusCode());
            throw new ArticleIngestException("文章总结服务返回 " + response.statusCode());
        }
        try {
            JsonNode root = json.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            String summary = content.isMissingNode() || content.isNull() ? "" : content.asText().trim();
            if (summary.isBlank()) {
                throw new ArticleIngestException("文章总结是空的");
            }
            return summary;
        } catch (IOException ex) {
            throw new ArticleIngestException("文章总结结果无法读取");
        }
    }

    private static String clip(String text, int limit) {
        if (text.length() <= limit) {
            return text;
        }
        return text.substring(0, limit).trim();
    }
}
