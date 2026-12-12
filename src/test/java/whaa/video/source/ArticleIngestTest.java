package whaa.video.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArticleIngestTest {

    private static final String PAGE = """
            <!DOCTYPE html>
            <html><head><title>站点名</title>
            <meta property="og:title" content="春季培训通知">
            </head><body>
            <nav><p>首页和登录入口</p></nav>
            <article>
            <h1>春季培训通知</h1>
            <p>本周五下午三点在一号会议室举行春季培训，请各部门按时参加。</p>
            <p>培训内容包括新设备操作、安全规范和考勤说明，缺席需要提前请假。</p>
            <p>结束后将发放讲义，并在下周一开始执行新的考勤规则。</p>
            </article>
            <footer><p>版权所有 保留所有权利</p></footer>
            </body></html>
            """;

    @Test
    @DisplayName("读文章时用标题和正文，导航和页脚不进入正文")
    void readingKeepsTheArticleAndDropsTheChrome() {
        ArticlePage page = ArticlePages.extract("https://example.com/train", PAGE);

        assertThat(page.title()).isEqualTo("春季培训通知");
        assertThat(page.text()).contains("一号会议室", "考勤规则");
        assertThat(page.text()).doesNotContain("首页和登录入口", "版权所有");
    }

    @Test
    @DisplayName("没有总结接口时保存读到的全文，不按字数截断")
    void withoutASummaryEndpointTheFullTextIsKept() {
        ArticlePage page = ArticlePages.extract("https://example.com/train", PAGE);
        String full = page.text() + "\n" + "后文继续说明考勤和设备。".repeat(40);
        ArticleSummaries summaries =
                new ArticleSummaries("", "", "gpt-4o-mini", new com.fasterxml.jackson.databind.ObjectMapper());

        assertThat(summaries.summarizes()).isFalse();
        assertThat(summaries.summarize(page.title(), full)).isEqualTo(full);
    }

    @Test
    @DisplayName("Word 文件带上标题和总结")
    void aWordFileContainsTheTitleAndSummary() throws Exception {
        ArticlePage page = ArticlePages.extract("https://example.com/train", PAGE);
        byte[] docx = new ArticleDocuments("").write("docx", page, page.text());

        assertThat(ArticleDocuments.fileName(page.title(), "docx")).isEqualTo("春季培训通知.docx");
        assertThat(new String(unzip(docx, "word/document.xml"), StandardCharsets.UTF_8))
                .contains("春季培训通知", "一号会议室", "本文保存的是读取到的网页正文。")
                .doesNotContain("不是原文全文");
    }

    @Test
    @DisplayName("英文 PDF 不需要中文字体")
    void anEnglishPdfDoesNotNeedACjkFont() {
        ArticlePage page = new ArticlePage(
                "Spring Training",
                "https://example.com/train",
                "This Friday at three the team meets in room one for the spring training session.");

        byte[] pdf = new ArticleDocuments("").render("pdf", page, page.text(), false);

        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("没有中文字体时，中文 PDF 会说明缺字体")
    void aChinesePdfExplainsAMissingFont() {
        ArticlePage page = new ArticlePage("标题", "https://example.com/a", "这是一段足够长的中文摘要，用来生成文件。");

        assertThatThrownBy(() -> new ArticleDocuments("").render("pdf", page, page.text(), false))
                .isInstanceOf(ArticleIngestException.class)
                .hasMessageContaining("字体");
    }

    private static byte[] unzip(byte[] zip, String name) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            java.util.zip.ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (name.equals(entry.getName())) {
                    return in.readAllBytes();
                }
            }
        }
        throw new AssertionError("压缩包里没有 " + name);
    }
}
