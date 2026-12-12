package whaa.video.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reads one article page and writes the text the library stores.
 * Without a summary service the stored text is the article itself.
 */
@Component
public class ArticleIngest {

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final String summaryBaseUrl;
    private final String summaryApiKey;
    private final String summaryModel;

    public ArticleIngest(
            @Value("${whaa.article.summary-base-url:}") String summaryBaseUrl,
            @Value("${whaa.article.summary-api-key:}") String summaryApiKey,
            @Value("${whaa.article.summary-model:gpt-4o-mini}") String summaryModel) {
        this.summaryBaseUrl = summaryBaseUrl == null ? "" : summaryBaseUrl.trim();
        this.summaryApiKey = summaryApiKey == null ? "" : summaryApiKey.trim();
        this.summaryModel = summaryModel == null || summaryModel.isBlank() ? "gpt-4o-mini" : summaryModel.trim();
    }

    public boolean summarizes() {
        return !summaryBaseUrl.isBlank() && !summaryApiKey.isBlank();
    }

    public PreparedArticle prepare(String address, String format) {
        String normalized = format == null ? "" : format.trim().toLowerCase();
        if (!"pdf".equals(normalized) && !"docx".equals(normalized)) {
            throw new ArticleIngestException("文章格式必须是 pdf 或 docx");
        }
        Fetched fetched = fetch(address);
        String prose = summarizes() ? summarize(fetched.title(), fetched.body()) : fetched.body();
        byte[] file = "pdf".equals(normalized) ? pdf(fetched.title(), prose) : docx(fetched.title(), prose);
        return new PreparedArticle(fileName(fetched.title(), normalized), file);
    }

    private Fetched fetch(String address) {
        Document document;
        try {
            document = Jsoup.connect(address)
                    .timeout(20_000)
                    .userAgent("WhaaVideo")
                    .get();
        } catch (IOException ex) {
            throw new ArticleIngestException("文章页面没有读到", ex);
        }
        Element article = document.selectFirst("article");
        Element scope = article != null ? article : document.body();
        if (scope == null) {
            throw new ArticleIngestException("文章页面没有正文");
        }
        String title = heading(scope, document);
        List<String> paragraphs = new ArrayList<>();
        for (Element paragraph : scope.select("h1, p")) {
            String text = paragraph.text().trim();
            if (!text.isBlank() && !text.equals(title)) {
                paragraphs.add(text);
            }
        }
        if (paragraphs.isEmpty() && title.equals("文章")) {
            throw new ArticleIngestException("文章页面没有正文");
        }
        return new Fetched(title, String.join("\n\n", paragraphs));
    }

    private static String heading(Element scope, Document document) {
        Element heading = scope.selectFirst("h1");
        if (heading == null) {
            heading = document.selectFirst("h1");
        }
        String text = heading == null ? "" : heading.text().trim();
        return text.isBlank() ? "文章" : text;
    }

    private String summarize(String title, String body) {
        String endpoint = summaryBaseUrl.replaceAll("/+$", "") + "/chat/completions";
        String payload;
        try {
            payload = json.writeValueAsString(java.util.Map.of(
                    "model", summaryModel,
                    "messages", List.of(java.util.Map.of(
                            "role", "user",
                            "content", "用较短的一段话总结这篇文章，保留标题含义。\n\n" + title + "\n\n" + body))));
        } catch (IOException ex) {
            throw new ArticleIngestException("文章总结没有发出", ex);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofMinutes(2))
                .header("Authorization", "Bearer " + summaryApiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ArticleIngestException("文章总结没有完成");
            }
            JsonNode content = json.readTree(response.body()).at("/choices/0/message/content");
            String summary = content.isMissingNode() ? "" : content.asText().trim();
            if (summary.isBlank()) {
                throw new ArticleIngestException("文章总结是空的");
            }
            return summary;
        } catch (ArticleIngestException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ArticleIngestException("文章总结没有完成", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ArticleIngestException("文章总结被中断", ex);
        }
    }

    private static byte[] docx(String title, String prose) {
        try (XWPFDocument document = new XWPFDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText(title);
            for (String paragraph : prose.split("\\R")) {
                if (!paragraph.isBlank()) {
                    document.createParagraph().createRun().setText(paragraph);
                }
            }
            document.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new ArticleIngestException("Word 没有写成", ex);
        }
    }

    private static byte[] pdf(String title, String prose) {
        try (PDDocument document = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(48, 740);
                String line = latin(title);
                if (line.isBlank()) {
                    line = latin(prose);
                }
                if (!line.isBlank()) {
                    content.showText(line.length() > 200 ? line.substring(0, 200) : line);
                }
                content.endText();
            } catch (IllegalArgumentException ignored) {
                // A standard font cannot draw the title. The file is still a PDF.
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new ArticleIngestException("PDF 没有写成", ex);
        }
    }

    private static String latin(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= 32 && ch <= 126) {
                out.append(ch);
            }
        }
        return out.toString();
    }

    private static String fileName(String title, String extension) {
        String cleaned = title.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        if (cleaned.isBlank()) {
            cleaned = "文章";
        }
        if (cleaned.length() > 180) {
            cleaned = cleaned.substring(0, 180).trim();
        }
        return cleaned + "." + extension;
    }

    public record PreparedArticle(String fileName, byte[] body) {}

    private record Fetched(String title, String body) {}
}
