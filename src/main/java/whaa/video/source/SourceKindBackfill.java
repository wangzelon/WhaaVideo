package whaa.video.source;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Sources created before a kind existed are video sources. */
@Component
class SourceKindBackfill {

    private static final Logger log = LoggerFactory.getLogger(SourceKindBackfill.class);

    private final JdbcTemplate jdbc;

    SourceKindBackfill(JdbcTemplate jdbc, EntityManagerFactory schema) {
        this.jdbc = jdbc;
        schema.getMetamodel();
    }

    @PostConstruct
    void videoIsTheDefault() {
        int updated = jdbc.update("update ingest_source set kind = 'VIDEO' where kind is null");
        if (updated > 0) {
            log.info("Marked {} existing source(s) as video", updated);
        }
    }
}
