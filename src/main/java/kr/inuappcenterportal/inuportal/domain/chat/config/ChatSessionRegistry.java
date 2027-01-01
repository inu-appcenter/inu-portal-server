package kr.inuappcenterportal.inuportal.domain.chat.config;

import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ChatSessionRegistry {

    private static final String SUB_ROOM_PREFIX = "/sub/room/";
    private static final String ATTR_SUBSCRIPTIONS = "chatSubscriptions";
    private static final String ATTR_MEMBER_ID = "memberId";

    public record ParsedDestination(Long roomId, boolean readChannel) {
    }

    public record RoomSubscription(Long roomId, boolean readChannel) {
    }

    public record UnregisterResult(Long roomId, Long memberId, boolean shouldExitRoom) {
    }

    public record DrainResult(Long memberId, Set<Long> roomIds) {
    }

    public ParsedDestination parseRoomDestination(String destination) {
        if (destination == null || !destination.startsWith(SUB_ROOM_PREFIX)) {
            return null;
        }
        String remainder = destination.substring(SUB_ROOM_PREFIX.length());
        String[] segments = remainder.split("/");
        if (segments.length == 0 || segments[0].isBlank()) {
            throw new AccessDeniedException("올바르지 않은 구독 경로입니다.");
        }
        Long roomId;
        try {
            roomId = Long.parseLong(segments[0]);
        } catch (NumberFormatException e) {
            throw new AccessDeniedException("올바르지 않은 구독 경로입니다.");
        }
        boolean isReadChannel = segments.length >= 2 && "read".equals(segments[1]);
        return new ParsedDestination(roomId, isReadChannel);
    }

    public void storeMemberId(StompHeaderAccessor accessor, Long memberId) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes != null && memberId != null) {
            sessionAttributes.put(ATTR_MEMBER_ID, memberId);
        }
    }

    public Long getMemberId(StompHeaderAccessor accessor) {
        if (accessor.getUser() != null && accessor.getUser().getName() != null) {
            return Long.parseLong(accessor.getUser().getName());
        }
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes != null) {
            Object stored = sessionAttributes.get(ATTR_MEMBER_ID);
            if (stored instanceof Long memberId) {
                return memberId;
            }
            if (stored instanceof Number number) {
                return number.longValue();
            }
        }
        throw new AccessDeniedException("인증 정보가 유효하지 않습니다.");
    }

    /**
     * 구독을 세션 맵에 기록하고, 해당 세션에서 이 방의 메인 채널 첫 구독인 경우에만 true를 반환한다.
     */
    public boolean registerSubscription(
            StompHeaderAccessor accessor,
            Long memberId,
            String subscriptionId,
            Long roomId,
            boolean readChannel
    ) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            return !readChannel;
        }
        sessionAttributes.put(ATTR_MEMBER_ID, memberId);
        ConcurrentHashMap<String, RoomSubscription> subscriptions = getOrCreateSubscriptions(sessionAttributes);

        String subKey = resolveSubscriptionKey(subscriptionId, roomId, readChannel);
        boolean alreadyHasMainForRoom = !readChannel && hasMainSubscription(subscriptions, roomId);
        subscriptions.put(subKey, new RoomSubscription(roomId, readChannel));

        return !readChannel && !alreadyHasMainForRoom;
    }

    public UnregisterResult unregisterSubscription(StompHeaderAccessor accessor, String subscriptionId) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || subscriptionId == null) {
            return null;
        }
        ConcurrentHashMap<String, RoomSubscription> subscriptions = getExistingSubscriptions(sessionAttributes);
        if (subscriptions == null) {
            return null;
        }
        RoomSubscription removed = subscriptions.remove(subscriptionId);
        if (removed == null) {
            return null;
        }
        Long memberId = extractStoredMemberId(sessionAttributes, accessor);
        boolean shouldExit = !removed.readChannel()
                && !hasMainSubscription(subscriptions, removed.roomId())
                && memberId != null;
        return new UnregisterResult(removed.roomId(), memberId, shouldExit);
    }

    public DrainResult drainAllRooms(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            return new DrainResult(null, Set.of());
        }
        Long memberId = extractStoredMemberId(sessionAttributes, accessor);
        ConcurrentHashMap<String, RoomSubscription> subscriptions = getExistingSubscriptions(sessionAttributes);
        if (subscriptions == null || subscriptions.isEmpty()) {
            return new DrainResult(memberId, Set.of());
        }
        Set<Long> roomIds = new LinkedHashSet<>();
        for (RoomSubscription sub : subscriptions.values()) {
            if (!sub.readChannel()) {
                roomIds.add(sub.roomId());
            }
        }
        subscriptions.clear();
        sessionAttributes.remove(ATTR_SUBSCRIPTIONS);
        return new DrainResult(memberId, roomIds);
    }

    public Set<Long> getActiveRoomIds(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            return Set.of();
        }
        ConcurrentHashMap<String, RoomSubscription> subscriptions = getExistingSubscriptions(sessionAttributes);
        if (subscriptions == null || subscriptions.isEmpty()) {
            return Set.of();
        }
        Set<Long> roomIds = new LinkedHashSet<>();
        for (RoomSubscription sub : subscriptions.values()) {
            if (!sub.readChannel()) {
                roomIds.add(sub.roomId());
            }
        }
        return roomIds;
    }

    public Long getStoredMemberIdOrNull(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            return null;
        }
        return extractStoredMemberId(sessionAttributes, accessor);
    }

    private Long extractStoredMemberId(Map<String, Object> sessionAttributes, StompHeaderAccessor accessor) {
        Object stored = sessionAttributes.get(ATTR_MEMBER_ID);
        if (stored instanceof Long memberId) {
            return memberId;
        }
        if (stored instanceof Number number) {
            return number.longValue();
        }
        if (accessor.getUser() != null && accessor.getUser().getName() != null) {
            try {
                return Long.parseLong(accessor.getUser().getName());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean hasMainSubscription(Map<String, RoomSubscription> subscriptions, Long roomId) {
        for (RoomSubscription sub : subscriptions.values()) {
            if (!sub.readChannel() && roomId.equals(sub.roomId())) {
                return true;
            }
        }
        return false;
    }

    private String resolveSubscriptionKey(String subscriptionId, Long roomId, boolean readChannel) {
        if (subscriptionId != null && !subscriptionId.isBlank()) {
            return subscriptionId;
        }
        return roomId + ":" + (readChannel ? "read" : "main");
    }

    @SuppressWarnings("unchecked")
    private ConcurrentHashMap<String, RoomSubscription> getOrCreateSubscriptions(Map<String, Object> sessionAttributes) {
        Object existing = sessionAttributes.get(ATTR_SUBSCRIPTIONS);
        if (existing instanceof ConcurrentHashMap<?, ?> map) {
            return (ConcurrentHashMap<String, RoomSubscription>) map;
        }
        ConcurrentHashMap<String, RoomSubscription> created = new ConcurrentHashMap<>();
        sessionAttributes.put(ATTR_SUBSCRIPTIONS, created);
        return created;
    }

    @SuppressWarnings("unchecked")
    private ConcurrentHashMap<String, RoomSubscription> getExistingSubscriptions(Map<String, Object> sessionAttributes) {
        Object existing = sessionAttributes.get(ATTR_SUBSCRIPTIONS);
        if (existing instanceof ConcurrentHashMap<?, ?> map) {
            return (ConcurrentHashMap<String, RoomSubscription>) map;
        }
        return null;
    }
}
