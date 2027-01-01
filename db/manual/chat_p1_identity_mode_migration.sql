-- P1: 오픈채팅 3모드(익명/닉네임/실명) 및 익명 닉네임 DB 영속화 마이그레이션
-- 배포 전 대상 DB(inu_portal_dev 등)에 적용하세요.

-- 1. chat_room.identity_mode 컬럼 추가
ALTER TABLE chat_room
    ADD COLUMN identity_mode VARCHAR(20) NOT NULL DEFAULT 'NICKNAME';

-- 2. 기존 데이터 백필 (실제 DB 컬럼명: isAnonymous, bit(1))
UPDATE chat_room
SET identity_mode = 'ANONYMOUS'
WHERE isAnonymous = b'1';

UPDATE chat_room
SET identity_mode = 'REAL_NAME'
WHERE type = 'PERSONAL' AND isAnonymous = b'0';

UPDATE chat_room
SET identity_mode = 'NICKNAME'
WHERE type = 'OPEN' AND isAnonymous = b'0';

-- 3. chat_room_member.anonymous_nickname 컬럼 추가
ALTER TABLE chat_room_member
    ADD COLUMN anonymous_nickname VARCHAR(30) NULL;

-- 4. 친구추가 초대 코드 7일 유효기간 컬럼 추가 및 기존 활성 코드 백필
ALTER TABLE friend_invite_code
    ADD COLUMN expires_at DATETIME(6) NULL;

UPDATE friend_invite_code
SET expires_at = DATE_ADD(NOW(), INTERVAL 7 DAY)
WHERE revoked_at IS NULL AND expires_at IS NULL;

-- 5. 결과 확인
-- SELECT type, isAnonymous, identity_mode, COUNT(*) FROM chat_room GROUP BY type, isAnonymous, identity_mode;
-- SELECT COUNT(*) FROM friend_invite_code WHERE revoked_at IS NULL AND expires_at IS NOT NULL;
