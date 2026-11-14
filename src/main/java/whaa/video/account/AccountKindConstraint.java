package whaa.video.account;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class AccountKindConstraint {

    private static final Logger log = LoggerFactory.getLogger(AccountKindConstraint.class);

    private final JdbcTemplate jdbc;

    AccountKindConstraint(JdbcTemplate jdbc, EntityManagerFactory schema) {
        this.jdbc = jdbc;
        schema.getMetamodel();
    }

    @PostConstruct
    void allowBothKinds() {
        jdbc.execute("alter table account drop constraint if exists account_kind_check");
        jdbc.execute(
                "alter table account add constraint account_kind_check check (kind in ('ORDINARY', 'ADMINISTRATOR'))");
        log.info("Account kind accepts ORDINARY and ADMINISTRATOR");
    }
}
