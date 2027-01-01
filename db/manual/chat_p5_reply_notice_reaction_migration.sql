-- P5: 채팅 메시지 답장(Reply) · 방 공지(Pinned Notice) · 다중 이모지 리액션(Reaction) 마이그레이션
-- 실행 대상: MySQL 8.0 (운영 적용 전 dev DB 선검증 필수)

-- 1. chat_message 답장 스냅샷 컬럼 추가 (멱등)
SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_message' AND COLUMN_NAME = 'reply_to_message_id') = 0,
    'ALTER TABLE chat_message ADD COLUMN reply_to_message_id BIGINT NULL',
    'SELECT ''reply_to_message_id already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_message' AND COLUMN_NAME = 'reply_to_sender_nickname') = 0,
    'ALTER TABLE chat_message ADD COLUMN reply_to_sender_nickname VARCHAR(50) NULL',
    'SELECT ''reply_to_sender_nickname already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_message' AND COLUMN_NAME = 'reply_to_content') = 0,
    'ALTER TABLE chat_message ADD COLUMN reply_to_content VARCHAR(200) NULL',
    'SELECT ''reply_to_content already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. chat_room 고정 공지 컬럼 추가 (멱등)
SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_room' AND COLUMN_NAME = 'pinned_message_id') = 0,
    'ALTER TABLE chat_room ADD COLUMN pinned_message_id BIGINT NULL',
    'SELECT ''pinned_message_id already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_room' AND COLUMN_NAME = 'pinned_message_content') = 0,
    'ALTER TABLE chat_room ADD COLUMN pinned_message_content VARCHAR(500) NULL',
    'SELECT ''pinned_message_content already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_room' AND COLUMN_NAME = 'pinned_message_sender') = 0,
    'ALTER TABLE chat_room ADD COLUMN pinned_message_sender VARCHAR(50) NULL',
    'SELECT ''pinned_message_sender already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_room' AND COLUMN_NAME = 'pinned_at') = 0,
    'ALTER TABLE chat_room ADD COLUMN pinned_at DATETIME(6) NULL',
    'SELECT ''pinned_at already exists'' AS info'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. chat_message_reaction 테이블 생성 (1인당 메시지 1개에 여러 이모지 중복 선택 허용)
CREATE TABLE IF NOT EXISTS chat_message_reaction (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    chat_message_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    emoji VARCHAR(16) NOT NULL,
    create_date DATETIME(6) NULL,
    modified_date DATETIME(6) NULL,
    UNIQUE KEY uk_chat_msg_reaction_msg_member_emoji (chat_message_id, member_id, emoji),
    KEY idx_chat_msg_reaction_msg (chat_message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
