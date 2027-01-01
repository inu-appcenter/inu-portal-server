package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRedisServiceActiveSessionTest {

    @Mock private RedisTemplate<String, String> redisTemplate;
    @Mock private ZSetOperations<String, String> zSetOperations;
    @Mock private SetOperations<String, String> setOperations;

    private ChatRedisService chatRedisService;

    @BeforeEach
    void setUp() {
        chatRedisService = new ChatRedisService(redisTemplate);
        lenient().when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        lenient().when(redisTemplate.opsForSet()).thenReturn(setOperations);
    }

    @Test
    @DisplayName("세션 추가 시 ZSet에 memberId:sessionId와 만료시각을 저장하고 키 TTL을 부여한다")
    void addUserSessionToRoom_setsZSetAndKeyTtl() {
        chatRedisService.addUserSessionToRoom(10L, 100L, "sess-a");

        verify(zSetOperations).add(eq("room:10:active"), eq("100:sess-a"), anyDouble());
        verify(redisTemplate).expire("room:10:active", Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("멀티 세션 중 한 세션만 제거되어도 다른 세션이 남아있으면 memberId는 유지된다")
    void getRoomUserIds_evictsExpiredAndDeduplicatesMemberIds() {
        Set<String> remaining = new LinkedHashSet<>();
        remaining.add("100:sess-b");
        remaining.add("200:sess-c");
        remaining.add("200:sess-d");
        when(zSetOperations.range("room:10:active", 0, -1)).thenReturn(remaining);

        chatRedisService.removeUserSessionFromRoom(10L, 100L, "sess-a");
        Set<String> activeUsers = chatRedisService.getRoomUserIds(10L);

        verify(zSetOperations).remove("room:10:active", "100:sess-a");
        verify(zSetOperations).removeRangeByScore(eq("room:10:active"), eq(Double.NEGATIVE_INFINITY), anyDouble());
        assertThat(activeUsers).containsExactly("100", "200");
    }

    @Test
    @DisplayName("회원 전체 세션 제거 시 해당 memberId로 시작하는 모든 ZSet 항목과 레거시 Set 항목을 지운다")
    void removeAllUserSessionsFromRoom_removesAllSessionsForMember() {
        Set<String> entries = new LinkedHashSet<>();
        entries.add("100:sess-a");
        entries.add("100:sess-b");
        entries.add("1000:sess-x");
        entries.add("200:sess-c");
        when(zSetOperations.range("room:10:active", 0, -1)).thenReturn(entries);

        chatRedisService.removeAllUserSessionsFromRoom(10L, 100L);

        verify(zSetOperations).remove("room:10:active", new Object[]{"100:sess-a", "100:sess-b"});
        verify(setOperations).remove("room:10:users", "100");
    }
}
