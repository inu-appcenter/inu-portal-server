-- 채팅 알림 3단계 모드(NORMAL / SILENT / OFF) 도입 마이그레이션
-- 배포 순서: 본 SQL 실행 후 서버 배포

ALTER TABLE member
    ADD COLUMN chat_notification_mode VARCHAR(16) NULL;

ALTER TABLE chat_room_member
    ADD COLUMN notification_mode VARCHAR(16) NULL;

-- 기존 데이터 백필
-- 전역 chat_push_enabled = false -> OFF, 나머지 -> NORMAL
UPDATE member
SET chat_notification_mode = CASE
    WHEN chat_push_enabled = false THEN 'OFF'
    ELSE 'NORMAL'
END
WHERE chat_notification_mode IS NULL;

-- 채팅방별 push_enabled = false -> SILENT (기존 Android 무음 동작 유지), 나머지 -> NORMAL
UPDATE chat_room_member
SET notification_mode = CASE
    WHEN push_enabled = false THEN 'SILENT'
    ELSE 'NORMAL'
END
WHERE notification_mode IS NULL;
