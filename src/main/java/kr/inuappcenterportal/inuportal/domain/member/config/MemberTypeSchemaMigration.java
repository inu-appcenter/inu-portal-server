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
 * Hibernate 6 + MySQL 8 환경에서 @Enumerated(EnumType.STRING) 컬럼이 ENUM으로 생성되어
 * 신규 MemberType(BOT) 저장이 실패하는 문제를 방지하기 위해 기동 시 1회 VARCHAR(20)으로 전환한다.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class MemberTypeSchemaMigration implements ApplicationRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        if (!isMySql()) {
            return;
        }
        try {
            List<String> types = jdbcTemplate.queryForList(
                    "SELECT DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'member' AND COLUMN_NAME = 'member_type'",
                    String.class
            );
            if (types.isEmpty()) {
                return;
            }
            String dataType = types.get(0);
            if ("enum".equalsIgnoreCase(dataType)) {
                jdbcTemplate.execute("SET SESSION lock_wait_timeout = 5");
                jdbcTemplate.execute(
                        "ALTER TABLE member MODIFY COLUMN member_type VARCHAR(20) NOT NULL DEFAULT 'STUDENT'"
                );
                log.info("member_type_schema_migration altered column=member_type from=enum to=VARCHAR(20)");
            }
        } catch (Exception e) {
            log.warn("member_type_schema_migration skipped error={}", e.getMessage());
        }
    }

    private boolean isMySql() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("mysql");
        } catch (Exception e) {
            log.warn("member_type_schema_migration db_detect_failed error={}", e.getMessage());
            return false;
        }
    }
}
