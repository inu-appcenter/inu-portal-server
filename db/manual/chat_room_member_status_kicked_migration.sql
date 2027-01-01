-- 강퇴 기능(KICKED 상태) 지원을 위해 chat_room_member.status ENUM 확장
-- 기존 dev/prod 스키마가 ENUM('JOINED','LEFT')로 생성되어 있어 강퇴 시 Data truncated 500 오류 발생 방지
ALTER TABLE chat_room_member
    MODIFY COLUMN status ENUM('JOINED', 'LEFT', 'KICKED') NOT NULL;
