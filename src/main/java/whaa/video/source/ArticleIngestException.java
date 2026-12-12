package whaa.video.source;

/** A page could not be turned into an article file. */
public class ArticleIngestException extends RuntimeException {

    public ArticleIngestException(String message) {
        super(message);
    }

    public ArticleIngestException(String message, Throwable cause) {
        super(message, cause);
    }
}
