-- P4: 오픈채팅 신규 참여 마감(join_closed) 컬럼 추가 (멱등 마이그레이션)
-- 실행 대상: MySQL 8.0 (운영 적용 전 반드시 dev DB 먼저 검증)

SET @col_exists := (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'chat_room'
      AND COLUMN_NAME = 'join_closed'
);

SET @sql := IF(
    @col_exists = 0,
    'ALTER TABLE chat_room ADD COLUMN join_closed BIT(1) NOT NULL DEFAULT b''0''',
    'SELECT ''join_closed column already exists'' AS info'
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
