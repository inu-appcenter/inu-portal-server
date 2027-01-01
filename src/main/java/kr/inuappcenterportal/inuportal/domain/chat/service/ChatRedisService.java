package kr.inuappcenterportal.inuportal.domain.chat.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRedisService {

    private final RedisTemplate<String, String> redisTemplate;

    private static final String ROOM_USERS_KEY_PREFIX = "room:%d:users"; // 레거시 정리용
    private static final String ROOM_ACTIVE_SESSIONS_KEY_PREFIX = "room:%d:active"; // ZSet: memberId:sessionId -> expireAtMs
    private static final long ACTIVE_SESSION_TTL_MS = 120_000L;
    private static final Duration ACTIVE_SESSION_KEY_TTL = Duration.ofMinutes(5);
    private static final String DEFAULT_SESSION_ID = "legacy";
    private static final String ROOM_ANON_MAP_KEY_PREFIX = "room:%d:anon_map"; // memberId -> anonNum
    private static final String ROOM_ANON_NUMBERS_KEY_PREFIX = "room:%d:anon_numbers"; // 사용된 익명 번호 Set
    private static final String ROOM_ADMIN_MAP_KEY_PREFIX = "room:%d:admin_map"; // memberId -> adminNum
    private static final String ROOM_MESSAGES_KEY_PREFIX = "room:%d:messages:v2";
    private static final Duration MESSAGE_CACHE_TTL = Duration.ofHours(24);
    private static final int MAX_ANON_NUMBER = 9999;
    private static final int MAX_RETRY_COUNT = 10; // 무한 루프 방지

    /**
     * 익명 닉네임 조회 및 할당 (랜덤 번호 방식)
     */
    public String getOrAssignAnonymousNickname(Long roomId, Long memberId) {
        String mapKey = String.format(ROOM_ANON_MAP_KEY_PREFIX, roomId);
        String memberIdStr = String.valueOf(memberId);

        // 기존에 할당된 번호가 있는지 확인
        Object assignedNum = redisTemplate.opsForHash().get(mapKey, memberIdStr);
        if (assignedNum != null) {
            return "익명" + assignedNum;
        }

        // 새로운 랜덤 번호 할당
        String numbersKey = String.format(ROOM_ANON_NUMBERS_KEY_PREFIX, roomId);
        int retryCount = 0;

        while (retryCount < MAX_RETRY_COUNT) {
            int randomNum = ThreadLocalRandom.current().nextInt(1, MAX_ANON_NUMBER + 1);
            String randomNumStr = String.valueOf(randomNum);

            if (redisTemplate.opsForSet().add(numbersKey, randomNumStr) == 1) {
                // 사용자에게 번호 할당 정보 저장
                redisTemplate.opsForHash().put(mapKey, memberIdStr, randomNumStr);
                return "익명" + randomNumStr;
            }
            retryCount++;
        }

        // 재시도 후에도 고유 번호를 찾지 못한 경우 예외 처리
        long fallbackNum = System.currentTimeMillis() % 10000;
        redisTemplate.opsForHash().put(mapKey, memberIdStr, String.valueOf(fallbackNum));
        log.warn("채팅방 {}에서 랜덤 익명 번호 할당에 실패하여 폴백 로직을 사용합니다.", roomId);
        return "익명" + fallbackNum;
    }

    /**
     * DB에 영속 저장된 익명 닉네임을 Redis 캐시에 동기화 (Redis 재시작 시 번호 충돌 방지)
     */
    public void cacheAnonymousNickname(Long roomId, Long memberId, String anonymousNickname) {
        if (anonymousNickname == null || anonymousNickname.isBlank()) {
            return;
        }
        String suffix = anonymousNickname.startsWith("익명")
                ? anonymousNickname.substring("익명".length()).trim()
                : anonymousNickname.trim();
        if (suffix.isEmpty()) {
            return;
        }
        String mapKey = String.format(ROOM_ANON_MAP_KEY_PREFIX, roomId);
        String numbersKey = String.format(ROOM_ANON_NUMBERS_KEY_PREFIX, roomId);
        redisTemplate.opsForSet().add(numbersKey, suffix);
        redisTemplate.opsForHash().put(mapKey, String.valueOf(memberId), suffix);
    }

    /**
     * 익명 닉네임 복사/연동
     */
    public void copyAnonymousNickname(Long sourceRoomId, Long targetRoomId, Long memberId) {
        String sourceMapKey = String.format(ROOM_ANON_MAP_KEY_PREFIX, sourceRoomId);
        String targetMapKey = String.format(ROOM_ANON_MAP_KEY_PREFIX, targetRoomId);
        String memberIdStr = String.valueOf(memberId);

        Object assignedNum = redisTemplate.opsForHash().get(sourceMapKey, memberIdStr);
        if (assignedNum != null) {
            String randomNumStr = String.valueOf(assignedNum);
            String targetNumbersKey = String.format(ROOM_ANON_NUMBERS_KEY_PREFIX, targetRoomId);
            redisTemplate.opsForSet().add(targetNumbersKey, randomNumStr);
            redisTemplate.opsForHash().put(targetMapKey, memberIdStr, randomNumStr);
        }
    }

    /**
     * 운영자 닉네임 조회 및 할당 (순차 번호 방식)
     */
    public String getOrAssignAdminNickname(Long roomId, Long memberId) {
        String mapKey = String.format(ROOM_ADMIN_MAP_KEY_PREFIX, roomId);
        String memberIdStr = String.valueOf(memberId);

        // 기존에 할당된 번호가 있는지 확인
        Object assignedNum = redisTemplate.opsForHash().get(mapKey, memberIdStr);
        if (assignedNum != null) {
            return "운영자" + assignedNum;
        }

        // 새로운 순차 번호 할당 (현재 매핑된 수 + 1)
        Long nextNum = redisTemplate.opsForHash().size(mapKey) + 1;
        String nextNumStr = String.valueOf(nextNum);

        redisTemplate.opsForHash().put(mapKey, memberIdStr, nextNumStr);
        return "운영자" + nextNumStr;
    }

    /**
     * 채팅방 활성 세션 추가/갱신 (ZSet, score = 만료 시각 epoch ms)
     */
    public void addUserSessionToRoom(Long roomId, Long memberId, String sessionId) {
        String key = activeSessionsKey(roomId);
        String memberValue = formatSessionMember(memberId, sessionId);
        double expireAt = System.currentTimeMillis() + ACTIVE_SESSION_TTL_MS;
        redisTemplate.opsForZSet().add(key, memberValue, expireAt);
        redisTemplate.expire(key, ACTIVE_SESSION_KEY_TTL);
    }

    /**
     * 채팅방 활성 세션 TTL 연장 (하트비트/메시지 전송 시 호출)
     */
    public void refreshUserSession(Long roomId, Long memberId, String sessionId) {
        addUserSessionToRoom(roomId, memberId, sessionId);
    }

    /**
     * 특정 기기/탭의 채팅방 활성 세션 제거
     */
    public void removeUserSessionFromRoom(Long roomId, Long memberId, String sessionId) {
        String key = activeSessionsKey(roomId);
        redisTemplate.opsForZSet().remove(key, formatSessionMember(memberId, sessionId));
    }

    /**
     * 특정 회원의 모든 활성 세션 제거 (퇴장·강퇴·탈퇴 시 호출)
     */
    public void removeAllUserSessionsFromRoom(Long roomId, Long memberId) {
        String key = activeSessionsKey(roomId);
        Set<String> members = redisTemplate.opsForZSet().range(key, 0, -1);
        if (members != null && !members.isEmpty()) {
            String prefix = memberId + ":";
            List<String> toRemove = new ArrayList<>();
            for (String entry : members) {
                if (entry != null && entry.startsWith(prefix)) {
                    toRemove.add(entry);
                }
            }
            if (!toRemove.isEmpty()) {
                redisTemplate.opsForZSet().remove(key, toRemove.toArray());
            }
        }
        // 레거시 Set 키에 남아있을 수 있는 항목도 함께 정리
        String legacyKey = String.format(ROOM_USERS_KEY_PREFIX, roomId);
        redisTemplate.opsForSet().remove(legacyKey, String.valueOf(memberId));
    }

    /**
     * 채팅방 접속자 추가 (레거시 호환)
     */
    public void addUserToRoom(Long roomId, Long memberId) {
        addUserSessionToRoom(roomId, memberId, DEFAULT_SESSION_ID);
    }

    /**
     * 채팅방 접속자 제거 (레거시 호환)
     */
    public void removeUserFromRoom(Long roomId, Long memberId) {
        removeAllUserSessionsFromRoom(roomId, memberId);
    }

    /**
     * 현재 채팅방 접속자 수 조회 (만료 세션 제외)
     */
    public Long getRoomUserCount(Long roomId) {
        return (long) getRoomUserIds(roomId).size();
    }

    /**
     * 현재 채팅방 접속자 ID 목록 조회 (만료 세션 선제 정리 후 memberId 중복 제거)
     */
    public Set<String> getRoomUserIds(Long roomId) {
        String key = activeSessionsKey(roomId);
        long now = System.currentTimeMillis();
        redisTemplate.opsForZSet().removeRangeByScore(key, Double.NEGATIVE_INFINITY, now);

        Set<String> members = redisTemplate.opsForZSet().range(key, 0, -1);
        if (members == null || members.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> userIds = new LinkedHashSet<>();
        for (String entry : members) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            int sepIdx = entry.indexOf(':');
            String memberIdStr = sepIdx > 0 ? entry.substring(0, sepIdx) : entry;
            if (!memberIdStr.isBlank()) {
                userIds.add(memberIdStr);
            }
        }
        return userIds;
    }

    private String activeSessionsKey(Long roomId) {
        return String.format(ROOM_ACTIVE_SESSIONS_KEY_PREFIX, roomId);
    }

    private String formatSessionMember(Long memberId, String sessionId) {
        String normalizedSession = (sessionId == null || sessionId.isBlank()) ? DEFAULT_SESSION_ID : sessionId.trim();
        return memberId + ":" + normalizedSession;
    }

    /**
     * 최근 메시지 캐싱 (최대 50개 유지)
     */
    public void saveMessageToCache(Long roomId, String messageJson) {
        String key = String.format(ROOM_MESSAGES_KEY_PREFIX, roomId);
        redisTemplate.opsForList().rightPush(key, messageJson);
        redisTemplate.opsForList().trim(key, -50, -1); // 최근 50개만 남김
        redisTemplate.expire(key, MESSAGE_CACHE_TTL);
    }

    /**
     * 최근 메시지 목록 조회
     */
    public List<String> getRecentMessages(Long roomId) {
        String key = String.format(ROOM_MESSAGES_KEY_PREFIX, roomId);
        return redisTemplate.opsForList().range(key, 0, -1);
    }
}
