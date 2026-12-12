package whaa.video.source;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Reads one HTTP page and keeps the article title and body. */
@Component
public class ArticlePages {

    private static final Logger log = LoggerFactory.getLogger(ArticlePages.class);
    private static final int MAX_BYTES = 2_000_000;
    /** Safety cap so a huge page cannot become an unbounded document. */
    private static final int MAX_TEXT = 100_000;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public ArticlePage read(String address) {
        URI uri = parse(address);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (compatible; WhaaVideo/0.1)")
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,text/plain;q=0.5,*/*;q=0.1")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ArticleIngestException("读取页面被中断");
        } catch (IOException ex) {
            log.warn("Could not read article page {}", address);
            throw new ArticleIngestException("打不开这个页面");
        }
        try (InputStream body = response.body()) {
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn("Article page {} returned {}", address, status);
                throw new ArticleIngestException("页面返回 " + status);
            }
            String type = contentType(response);
            if (isBinary(type)) {
                throw new ArticleIngestException("这个地址不是网页");
            }
            byte[] bytes = readLimited(body);
            return extract(address, bytes);
        } catch (IOException ex) {
            log.warn("Could not read article page {}", address);
            throw new ArticleIngestException("打不开这个页面");
        }
    }

    static ArticlePage extract(String address, String html) {
        return extract(address, html.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static ArticlePage extract(String address, byte[] html) {
        Document doc;
        try {
            doc = Jsoup.parse(new ByteArrayInputStream(html), null, address);
        } catch (IOException ex) {
            throw new ArticleIngestException("页面不是可读的网页");
        }
        doc.select("script, style, noscript, svg, canvas, iframe, form, nav, footer, header, aside, button").remove();
        String title = titleOf(doc);
        String text = textOf(doc);
        if (text.length() < 40) {
            throw new ArticleIngestException("页面里没有读到文章正文");
        }
        return new ArticlePage(title, address, text);
    }

    private static String titleOf(Document doc) {
        Element article = doc.selectFirst("article");
        String heading = text(article == null ? null : article.selectFirst("h1"));
        if (heading.isBlank()) {
            heading = text(doc.selectFirst("h1"));
        }
        String social = attr(doc.selectFirst("meta[property=og:title]"), "content");
        if (social.isBlank()) {
            social = attr(doc.selectFirst("meta[name=twitter:title]"), "content");
        }
        String titled = doc.title() == null ? "" : doc.title().trim();
        String chosen = first(heading, social, titled, "未命名文章");
        return chosen.length() > 200 ? chosen.substring(0, 200).trim() : chosen;
    }

    private static String textOf(Document doc) {
        Element body = doc.body();
        if (body == null) {
            return "";
        }
        Element root = densest(body);
        List<String> blocks = new ArrayList<>();
        for (Element block : root.select("h2, h3, p, li")) {
            if (block.parents().stream().anyMatch(parent -> "li".equals(parent.normalName()) && parent != block)) {
                continue;
            }
            String value = block.text().replace('\u00a0', ' ').trim();
            if (value.isBlank() || boilerplate(value)) {
                continue;
            }
            int minimum = block.normalName().startsWith("h") ? 2 : 12;
            if (value.length() < minimum) {
                continue;
            }
            if (!blocks.isEmpty() && blocks.get(blocks.size() - 1).equals(value)) {
                continue;
            }
            blocks.add(value);
            if (joinedLength(blocks) >= MAX_TEXT) {
                break;
            }
        }
        if (blocks.isEmpty()) {
            String plain = body.text().replace('\u00a0', ' ').trim();
            return plain.length() > MAX_TEXT ? plain.substring(0, MAX_TEXT) : plain;
        }
        String joined = String.join("\n", blocks);
        return joined.length() > MAX_TEXT ? joined.substring(0, MAX_TEXT) : joined;
    }

    private static Element densest(Element body) {
        Element best = body;
        int bestScore = score(body);
        int bestSize = body.html().length();
        for (Element candidate : body.select("article, main, section, div")) {
            int value = score(candidate);
            if (value < 80) {
                continue;
            }
            int size = candidate.html().length();
            boolean richer = value > bestScore + 40;
            boolean tighter = value >= bestScore - 40 && size < bestSize;
            if (richer || tighter) {
                best = candidate;
                bestScore = value;
                bestSize = size;
            }
        }
        return best;
    }

    private static int score(Element element) {
        String hint = (element.id() + " " + element.className()).toLowerCase(Locale.ROOT);
        if (hint.matches(".*(nav|menu|footer|header|comment|sidebar|related|recommend|share|breadcrumb).*")) {
            return 0;
        }
        int text = 0;
        for (Element paragraph : element.select("p")) {
            text += paragraph.text().length();
        }
        return text;
    }

    private static boolean boilerplate(String value) {
        String folded = value.toLowerCase(Locale.ROOT);
        return folded.equals("首页")
                || folded.equals("登录")
                || folded.equals("注册")
                || folded.contains("all rights reserved")
                || folded.contains("版权所有")
                || folded.startsWith("责任编辑")
                || folded.startsWith("分享到");
    }

    private static int joinedLength(List<String> blocks) {
        int length = 0;
        for (String block : blocks) {
            length += block.length() + 1;
        }
        return length;
    }

    private static String text(Element element) {
        return element == null ? "" : element.text().replace('\u00a0', ' ').trim();
    }

    private static String attr(Element element, String name) {
        return element == null ? "" : element.attr(name).trim();
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private static URI parse(String address) {
        try {
            URI uri = URI.create(address);
            String scheme = uri.getScheme();
            if (uri.getHost() == null
                    || uri.getUserInfo() != null
                    || scheme == null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                throw new ArticleIngestException("地址只能是 http 或 https");
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            throw new ArticleIngestException("地址只能是 http 或 https");
        }
    }

    private static String contentType(HttpResponse<?> response) {
        return response.headers().firstValue("Content-Type").orElse("");
    }

    private static boolean isBinary(String contentType) {
        String type = contentType.toLowerCase(Locale.ROOT);
        return type.startsWith("image/")
                || type.startsWith("video/")
                || type.startsWith("audio/")
                || type.contains("application/pdf")
                || type.contains("application/octet-stream")
                || type.contains("application/zip");
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int read;
        while ((read = in.read(buffer)) >= 0) {
            total += read;
            if (total > MAX_BYTES) {
                throw new ArticleIngestException("页面太大，超过 2 MB");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
