package whaa.video.source;

/** A page could not be read or turned into a document. The message is shown on the source. */
public class ArticleIngestException extends RuntimeException {

    public ArticleIngestException(String message) {
        super(message);
    }
}
