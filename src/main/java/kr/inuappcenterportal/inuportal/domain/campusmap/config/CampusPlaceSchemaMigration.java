package kr.inuappcenterportal.inuportal.domain.campusmap.config;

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
 * 신규 CampusType(JEMULPO) 저장이 실패하는 문제를 방지하기 위해 기동 시 1회 VARCHAR(20)으로 전환한다.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class CampusPlaceSchemaMigration implements ApplicationRunner {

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
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campus_place' AND COLUMN_NAME = 'campus'",
                    String.class
            );
            if (types.isEmpty()) {
                return;
            }
            String dataType = types.get(0);
            if ("enum".equalsIgnoreCase(dataType)) {
                jdbcTemplate.execute("SET SESSION lock_wait_timeout = 5");
                jdbcTemplate.execute("ALTER TABLE campus_place MODIFY COLUMN campus VARCHAR(20) NULL");
                log.info("campus_place_schema_migration altered column=campus from=enum to=VARCHAR(20)");
            }
        } catch (Exception e) {
            log.warn("campus_place_schema_migration skipped error={}", e.getMessage());
        }
    }

    private boolean isMySql() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("mysql");
        } catch (Exception e) {
            log.warn("campus_place_schema_migration db_detect_failed error={}", e.getMessage());
            return false;
        }
    }
}
