-- P6: 공식/이벤트 자동참여 채팅방 입학년도 교집합 조건(target_admission_year) 컬럼 추가 (멱등)
-- 실행 대상: MySQL 8.0 (dev DB 선검증 후 prod 적용)

SET @col_exists := (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'chat_room_auto_join_rule'
      AND COLUMN_NAME = 'target_admission_year'
);

SET @sql := IF(
    @col_exists = 0,
    'ALTER TABLE chat_room_auto_join_rule ADD COLUMN target_admission_year VARCHAR(10) NULL',
    'SELECT ''target_admission_year column already exists'' AS info'
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
