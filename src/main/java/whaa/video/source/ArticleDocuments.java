package whaa.video.source;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Writes a summary as a PDF or a Word file. */
@Component
public class ArticleDocuments {

    private static final Logger log = LoggerFactory.getLogger(ArticleDocuments.class);
    private static final List<Path> SYSTEM_FONTS = List.of(
            Path.of("/usr/share/fonts/truetype/wqy/wqy-microhei.ttc"),
            Path.of("/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"),
            Path.of("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"),
            Path.of("/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc"),
            Path.of("/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc"));

    private final String configuredFont;

    public ArticleDocuments(@Value("${whaa.article.font-path:}") String configuredFont) {
        this.configuredFont = configuredFont == null ? "" : configuredFont.trim();
    }

    public byte[] write(String format, ArticlePage page, String body) {
        return write(format, page, body, false);
    }

    public byte[] write(String format, ArticlePage page, String body, boolean summarized) {
        return render(format, page, body, true, summarized);
    }

    byte[] render(String format, ArticlePage page, String body, boolean systemFonts) {
        return render(format, page, body, systemFonts, false);
    }

    private byte[] render(String format, ArticlePage page, String text, boolean systemFonts, boolean summarized) {
        String extension = normalize(format);
        String body = text == null ? "" : text.trim();
        if (body.isBlank()) {
            throw new ArticleIngestException(summarized ? "文章总结是空的" : "页面里没有读到文章正文");
        }
        return "pdf".equals(extension) ? pdf(page, body, systemFonts, summarized) : docx(page, body, summarized);
    }

    public static String fileName(String title, String format) {
        String extension = normalize(format);
        String cleaned = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", " ").trim();
        cleaned = cleaned.replaceAll("\\s+", " ");
        if (cleaned.isBlank() || "未命名文章".equals(cleaned)) {
            cleaned = "文章";
        }
        if (cleaned.length() > 80) {
            cleaned = cleaned.substring(0, 80).trim();
        }
        return cleaned + "." + extension;
    }

    private static byte[] docx(ArticlePage page, String summary, boolean summarized) {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            paragraph(document, page.title(), 18, true, "222222");
            paragraph(document, "来源：" + page.address(), 10, false, "666666");
            for (String block : summary.split("\\R")) {
                if (!block.isBlank()) {
                    paragraph(document, block.trim(), 12, false, "222222");
                }
            }
            paragraph(document, note(true, summarized), 9, false, "888888");
            document.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new ArticleIngestException("Word 文件没有生成");
        }
    }

    private static void paragraph(XWPFDocument document, String text, int size, boolean bold, String color) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingAfter(160);
        XWPFRun run = paragraph.createRun();
        run.setFontSize(size);
        run.setBold(bold);
        run.setColor(color);
        run.setFontFamily("Calibri", XWPFRun.FontCharRange.ascii);
        run.setFontFamily("Calibri", XWPFRun.FontCharRange.hAnsi);
        run.setFontFamily("WenQuanYi Micro Hei", XWPFRun.FontCharRange.eastAsia);
        run.setText(text);
    }

    private byte[] pdf(ArticlePage page, String summary, boolean systemFonts, boolean summarized) {
        String plain = latinPunctuation(page.title() + "\n" + summary);
        boolean cjk = needsCjk(plain);
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            OpenFont bodyFont = openFont(document, cjk, false, systemFonts);
            OpenFont titleFont = cjk ? bodyFont : openFont(document, false, true, systemFonts);
            try {
                String sourceLine = cjk ? "来源：" + page.address() : "Source: " + page.address();
                String note = note(cjk, summarized);
                List<String> blocks = new ArrayList<>();
                blocks.add(page.title());
                blocks.add(sourceLine);
                for (String block : summary.split("\\R")) {
                    if (!block.isBlank()) {
                        blocks.add(block.trim());
                    }
                }
                blocks.add(note);
                writePages(document, blocks, titleFont.font, bodyFont.font);
                document.save(out);
                return out.toByteArray();
            } finally {
                bodyFont.close();
                if (titleFont != bodyFont) {
                    titleFont.close();
                }
            }
        } catch (IOException ex) {
            log.warn("Could not write article PDF");
            throw new ArticleIngestException("PDF 没有生成");
        }
    }

    private static void writePages(PDDocument document, List<String> blocks, PDFont titleFont, PDFont bodyFont)
            throws IOException {
        float margin = 56;
        float width = PDRectangle.A4.getWidth() - margin * 2;
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        PDPageContentStream stream = new PDPageContentStream(document, page);
        float y = page.getMediaBox().getHeight() - margin;
        boolean first = true;
        for (String block : blocks) {
            PDFont font = first ? titleFont : bodyFont;
            float size = first ? 16 : (block.startsWith("来源：") || block.startsWith("Source:") || block.startsWith("本文") || block.startsWith("This file"))
                    ? 9
                    : 11;
            first = false;
            for (String line : wrap(block, font, size, width)) {
                if (y < margin + size) {
                    stream.close();
                    page = new PDPage(PDRectangle.A4);
                    document.addPage(page);
                    stream = new PDPageContentStream(document, page);
                    y = page.getMediaBox().getHeight() - margin;
                }
                stream.beginText();
                stream.setFont(font, size);
                stream.newLineAtOffset(margin, y);
                stream.showText(line);
                stream.endText();
                y -= size * 1.45f;
            }
            y -= 6;
        }
        stream.close();
    }

    private OpenFont openFont(PDDocument document, boolean cjk, boolean bold, boolean systemFonts) throws IOException {
        if (!cjk) {
            Standard14Fonts.FontName name =
                    bold ? Standard14Fonts.FontName.HELVETICA_BOLD : Standard14Fonts.FontName.HELVETICA;
            return new OpenFont(new PDType1Font(name), null);
        }
        Path path = fontFile(systemFonts);
        if (path == null) {
            throw new ArticleIngestException("生成 PDF 需要中文字体。请安装文泉驿微米黑，或设置 ARTICLE_FONT_PATH。也可以改成 Word。");
        }
        String fileName = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (fileName.endsWith(".ttc") || fileName.endsWith(".otc")) {
            TrueTypeCollection collection = new TrueTypeCollection(path.toFile());
            TrueTypeFont[] found = new TrueTypeFont[1];
            collection.processAllFonts(font -> {
                if (found[0] == null) {
                    found[0] = font;
                }
            });
            if (found[0] == null) {
                collection.close();
                throw new ArticleIngestException("中文字体文件里没有可用的字形");
            }
            return new OpenFont(PDType0Font.load(document, found[0], true), collection);
        }
        try (InputStream in = Files.newInputStream(path)) {
            return new OpenFont(PDType0Font.load(document, in, true), null);
        }
    }

    private Path fontFile(boolean systemFonts) {
        if (!configuredFont.isBlank()) {
            Path configured = Path.of(configuredFont);
            if (Files.isRegularFile(configured)) {
                return configured;
            }
            log.warn("Configured article font was not found");
        }
        if (!systemFonts) {
            return null;
        }
        for (Path candidate : SYSTEM_FONTS) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static List<String> wrap(String text, PDFont font, float size, float maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        float width = 0;
        String normalized = latinPunctuation(text);
        for (int i = 0; i < normalized.length(); ) {
            int point = normalized.codePointAt(i);
            int count = Character.charCount(point);
            String character = normalized.substring(i, i + count);
            i += count;
            float advance = font.getStringWidth(character) / 1000f * size;
            if (width + advance > maxWidth && !line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
                width = 0;
            }
            line.append(character);
            width += advance;
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        if (lines.isEmpty()) {
            lines.add("");
        }
        return lines;
    }

    private static String note(boolean cjk, boolean summarized) {
        if (cjk) {
            return summarized
                    ? "本文由文章来源根据网页正文自动总结，不是原文全文。"
                    : "本文保存的是读取到的网页正文。";
        }
        return summarized
                ? "This file is a summary of the page, not the full article."
                : "This file is the article text read from the page.";
    }

    private static boolean needsCjk(String text) {
        return text.codePoints().anyMatch(point -> point > 255);
    }

    private static String latinPunctuation(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\u00a0", " ")
                .replace("\u201c", "\"")
                .replace("\u201d", "\"")
                .replace("\u2018", "'")
                .replace("\u2019", "'")
                .replace("\u2014", "-")
                .replace("\u2013", "-")
                .replace("\u2026", "...");
    }

    private static String normalize(String format) {
        String value = format == null ? "" : format.trim().toLowerCase(java.util.Locale.ROOT);
        if (!"pdf".equals(value) && !"docx".equals(value)) {
            throw new ArticleIngestException("文章来源要指定 PDF 或 Word");
        }
        return value;
    }

    private record OpenFont(PDFont font, TrueTypeCollection collection) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            if (collection != null) {
                collection.close();
            }
        }
    }
}
