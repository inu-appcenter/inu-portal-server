-- P0: 채팅·차단 인덱스 및 유니크 제약조건 추가 마이그레이션
-- 주의: 적용 전에 중복 데이터 확인 쿼리를 먼저 실행해 건수를 점검하세요.

-- ============================================================
-- 1. 중복 데이터 사전 확인 (필요 시 주석 해제 후 조회)
-- ============================================================
-- SELECT chat_room_id, member_id, COUNT(*) AS cnt
-- FROM chat_room_member
-- GROUP BY chat_room_id, member_id
-- HAVING COUNT(*) > 1;
--
-- SELECT blocker_id, blocked_id, COUNT(*) AS cnt
-- FROM block
-- GROUP BY blocker_id, blocked_id
-- HAVING COUNT(*) > 1;

-- ============================================================
-- 2. 중복 데이터 정리
-- ============================================================
-- chat_room_member: 같은 (chat_room_id, member_id) 중복 시 JOINED 우선, 동일 상태면 최신 id 보존
DELETE crm1 FROM chat_room_member crm1
INNER JOIN chat_room_member crm2
    ON crm1.chat_room_id = crm2.chat_room_id
   AND crm1.member_id = crm2.member_id
   AND crm1.id <> crm2.id
WHERE (
    (crm1.status <> 'JOINED' AND crm2.status = 'JOINED')
    OR (crm1.status = crm2.status AND crm1.id < crm2.id)
);

-- block: 같은 (blocker_id, blocked_id) 중복 시 최신 id 보존
DELETE b1 FROM block b1
INNER JOIN block b2
    ON b1.blocker_id = b2.blocker_id
   AND b1.blocked_id = b2.blocked_id
   AND b1.id < b2.id;

-- ============================================================
-- 3. 유니크 제약조건 및 복합 인덱스 생성
-- ============================================================
-- chat_room_member
CREATE UNIQUE INDEX uk_chat_room_member_room_member
    ON chat_room_member (chat_room_id, member_id);

CREATE INDEX idx_chat_room_member_member_status
    ON chat_room_member (member_id, status);

CREATE INDEX idx_chat_room_member_room_status_read
    ON chat_room_member (chat_room_id, status, last_read_message_id);

-- chat_message
CREATE INDEX idx_chat_message_room_id
    ON chat_message (chat_room_id, id DESC);

CREATE INDEX idx_chat_message_room_create_date
    ON chat_message (chat_room_id, create_date DESC);

-- block
CREATE UNIQUE INDEX uk_block_blocker_blocked
    ON block (blocker_id, blocked_id);
