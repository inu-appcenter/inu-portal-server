package kr.inuappcenterportal.inuportal.domain.member.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

/**
 * signup_source 컬럼이 MySQL ENUM으로 생성되는 문제를 방지하고,
 * 기존 회원을 보수적으로 INTIP 정식 회원으로 1차 백필한다(SUGANG 행은 건드리지 않아 멱등).
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class MemberSignupSourceSchemaMigration implements ApplicationRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        if (!isMySql()) {
            return;
        }
        try {
            jdbcTemplate.execute("SET SESSION lock_wait_timeout = 5");
            List<String> types = jdbcTemplate.queryForList(
                    "SELECT DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'member' AND COLUMN_NAME = 'signup_source'",
                    String.class
            );
            if (!types.isEmpty() && "enum".equalsIgnoreCase(types.get(0))) {
                jdbcTemplate.execute(
                        "ALTER TABLE member MODIFY COLUMN signup_source VARCHAR(20) NOT NULL DEFAULT 'INTIP'"
                );
                log.info("member_signup_source_migration altered column=signup_source from=enum to=VARCHAR(20)");
            }
            int updatedSource = jdbcTemplate.update(
                    "UPDATE member SET signup_source = 'INTIP' WHERE signup_source IS NULL"
            );
            int updatedJoinedAt = jdbcTemplate.update(
                    "UPDATE member SET intip_joined_at = COALESCE(joined_at, NOW()) "
                            + "WHERE signup_source = 'INTIP' AND intip_joined_at IS NULL"
            );
            if (updatedSource > 0 || updatedJoinedAt > 0) {
                log.info("member_signup_source_migration backfill source={} intip_joined_at={}",
                        updatedSource, updatedJoinedAt);
            }
        } catch (Exception e) {
            log.warn("member_signup_source_migration skipped error={}", e.getMessage());
        }
    }

    private boolean isMySql() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("mysql");
        } catch (Exception e) {
            log.warn("member_signup_source_migration db_detect_failed error={}", e.getMessage());
            return false;
        }
    }
}
