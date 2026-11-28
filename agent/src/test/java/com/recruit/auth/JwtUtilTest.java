package com.recruit.auth;

import com.recruit.auth.config.JwtProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * JwtUtil 核心逻辑单元测试（不依赖 DB/Spring 上下文）。
 * 覆盖：签发 access/refresh、解析、过期判定、黑名单、refresh 重放防御。
 */
class JwtUtilTest {

    private JwtUtil jwtUtil;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        JwtProperties props = new JwtProperties();
        props.setSecret("recruit-agent-jwt-secret-key-must-be-at-least-32-bytes-long-2026");
        props.setAccessTtl(3600);
        props.setRefreshTtl(86400);
        props.setRefreshRotate(true);
        jwtUtil = new JwtUtil(props, redisTemplate);
    }

    // ======= 签发 =======

    @Test
    @DisplayName("access token 签发后可被解析，claims 正确")
    void issueAccess_parsedCorrectly() {
        String access = jwtUtil.issueAccess(1L, "alice", "USER");
        var claims = jwtUtil.parse(access);

        assertThat(claims).isNotNull();
        assertThat(claims.get(JwtUtil.CLAIM_USER_ID, Long.class)).isEqualTo(1L);
        assertThat(claims.get(JwtUtil.CLAIM_USERNAME, String.class)).isEqualTo("alice");
        assertThat(claims.get(JwtUtil.CLAIM_ROLE, String.class)).isEqualTo("USER");
        assertThat(claims.get(JwtUtil.CLAIM_TYPE, String.class)).isEqualTo(JwtUtil.TYPE_ACCESS);
        assertThat(claims.getId()).isNotBlank();
    }

    @Test
    @DisplayName("refresh token 签发后，Redis 记录当前 jti")
    void issueRefresh_setsCurrentInRedis() {
        String refresh = jwtUtil.issueRefresh(1L, "alice", "USER");
        var claims = jwtUtil.parse(refresh);

        assertThat(claims).isNotNull();
        assertThat(claims.get(JwtUtil.CLAIM_TYPE, String.class)).isEqualTo(JwtUtil.TYPE_REFRESH);
        verify(valueOps).set(eq("recruit:jwt:rf:cur:1"), eq(claims.getId()), anyLong(), any());
    }

    // ======= 过期 & 非法 =======

    @Test
    @DisplayName("过期 access 解析返回 null，isExpired=true")
    void expiredAccess_parseNull_isExpiredTrue() {
        // 签发一个 ttl=1 的 access
        JwtProperties shortProps = new JwtProperties();
        shortProps.setSecret("recruit-agent-jwt-secret-key-must-be-at-least-32-bytes-long-2026");
        shortProps.setAccessTtl(1);
        JwtUtil shortUtil = new JwtUtil(shortProps, redisTemplate);
        String token = shortUtil.issueAccess(1L, "alice", "USER");

        // 等 1.1 秒让它过期
        try { Thread.sleep(1100); } catch (InterruptedException ignored) {}

        assertThat(jwtUtil.parse(token)).isNull();
        assertThat(jwtUtil.isExpired(token)).isTrue();
        assertThat(jwtUtil.isValidNotExpired(token)).isFalse();
    }

    @Test
    @DisplayName("篡改 token 签名后 parse 返回 null")
    void tamperedToken_parseReturnsNull() {
        // 直接硬造一个"看起来像 JWT 但签名完全不对"的字符串
        String tampered = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJiZHYiLCJ0eXBlIjoiYWNjZXNzIiwidXNlcklkIjoxfQ.INVALID_SIGNATURE_HERE";

        assertThat(jwtUtil.parse(tampered)).isNull();
        assertThat(jwtUtil.isExpired(tampered)).isFalse(); // 非法签名不是"过期"
    }

    @Test
    @DisplayName("refresh 当作 access 用 → type 不匹配 filter 会拒绝")
    void refreshUsedAsAccess_parseSucceeds_butTypeMismatch() {
        // parse 本身不校验 type（Filter/业务层会），所以这里只验证 parse 能成功
        String refresh = jwtUtil.issueRefresh(1L, "alice", "USER");
        var claims = jwtUtil.parse(refresh);
        assertThat(claims).isNotNull();
        assertThat(claims.get(JwtUtil.CLAIM_TYPE, String.class)).isEqualTo(JwtUtil.TYPE_REFRESH);
    }

    // ======= 黑名单 =======

    @Test
    @DisplayName("黑名单中的 token 解析返回 null")
    void blacklistedToken_parseReturnsNull() {
        String access = jwtUtil.issueAccess(1L, "alice", "USER");
        var claims = jwtUtil.parseIgnoreBlacklist(access);
        String jti = claims.getId();

        // Redis 黑名单查询返回 true
        when(redisTemplate.hasKey("recruit:jwt:bl:" + jti)).thenReturn(true);

        assertThat(jwtUtil.parse(access)).isNull();
    }

    // ======= 重放防御 =======

    @Test
    @DisplayName("当前生效的 refresh → isCurrentRefresh=true；其他 jti → false")
    void refreshReplayCheck_currentTrue_othersFalse() {
        when(valueOps.get("recruit:jwt:rf:cur:1")).thenReturn("jti-aaa");

        assertThat(jwtUtil.isCurrentRefresh(1L, "jti-aaa")).isTrue();
        assertThat(jwtUtil.isCurrentRefresh(1L, "jti-zzz")).isFalse();
        assertThat(jwtUtil.isCurrentRefresh(2L, "jti-aaa")).isFalse(); // 不同 userId
    }

    @Test
    @DisplayName("setCurrentRefresh + clearCurrentRefresh 正确操作 Redis")
    void setAndClearCurrentRefresh() {
        jwtUtil.setCurrentRefresh(1L, "jti-new");
        verify(valueOps).set(eq("recruit:jwt:rf:cur:1"), eq("jti-new"), anyLong(), any());

        jwtUtil.clearCurrentRefresh(1L);
        verify(redisTemplate).delete("recruit:jwt:rf:cur:1");
    }
}
