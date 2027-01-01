-- P2: 운영자 이벤트성·소속별 자동참여 채팅방 규칙 테이블 생성
CREATE TABLE IF NOT EXISTS chat_room_auto_join_rule (
    id BIGINT NOT NULL AUTO_INCREMENT,
    create_date DATETIME(6) NULL,
    modified_date DATETIME(6) NULL,
    chat_room_id BIGINT NOT NULL,
    target_type VARCHAR(30) NOT NULL,
    target_value VARCHAR(64) NULL,
    auto_join_enabled BIT(1) NOT NULL DEFAULT b'1',
    discoverable BIT(1) NOT NULL DEFAULT b'0',
    starts_at DATETIME(6) NULL,
    ends_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_room_auto_join_rule_room (chat_room_id),
    KEY idx_chat_room_auto_join_enabled_target (auto_join_enabled, target_type, target_value),
    CONSTRAINT fk_chat_room_auto_join_rule_room
        FOREIGN KEY (chat_room_id) REFERENCES chat_room (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
