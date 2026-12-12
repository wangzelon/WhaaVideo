package whaa.video.source;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Reads one article address and builds the PDF or Word bytes to ingest. */
@Component
public class ArticleIngest {

    private static final Logger log = LoggerFactory.getLogger(ArticleIngest.class);

    private final ArticlePages pages;
    private final ArticleSummaries summaries;
    private final ArticleDocuments documents;

    public ArticleIngest(ArticlePages pages, ArticleSummaries summaries, ArticleDocuments documents) {
        this.pages = pages;
        this.summaries = summaries;
        this.documents = documents;
    }

    public boolean summarizes() {
        return summaries.summarizes();
    }

    public PreparedArticle prepare(String address, String documentFormat) {
        ArticlePage page = pages.read(address);
        boolean summarized = summaries.summarizes();
        String text = summaries.summarize(page.title(), page.text());
        byte[] body = documents.write(documentFormat, page, text, summarized);
        String name = ArticleDocuments.fileName(page.title(), documentFormat);
        log.info("Prepared article file {} from {}", name, address);
        return new PreparedArticle(name, body);
    }

    public record PreparedArticle(String fileName, byte[] body) {}
}
