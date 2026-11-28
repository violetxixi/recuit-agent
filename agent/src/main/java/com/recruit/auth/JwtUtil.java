package com.recruit.auth;

import com.recruit.auth.config.JwtProperties;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * JWT 双 token 签发/解析/校验工具。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>所有 token 都是 HS256 算法，claims 包含 userId/username/role/jti/type（access 或 refresh）。</li>
 *   <li>access token 由 {@link com.recruit.auth.JwtAuthFilter} 校验；refresh token 只在 {@link UserServiceImpl} 中校验，不走 Filter。</li>
 *   <li>黑名单与 refresh 校验全部基于 jti（不存 token 全文），避免 Redis 存储浪费。</li>
 * </ul>
 *
 * Redis key 规范（统一前缀，便于后续集群化迁移）：
 * <ul>
 *   <li>{@code recruit:jwt:bl:{jti}} — 黑名单，登出/刷新轮换时写入，ttl = 剩余有效期</li>
 *   <li>{@code recruit:jwt:rf:cur:{userId}} — 当前生效的 refresh jti，用于防重放，ttl = refresh 有效期</li>
 * </ul>
 */
@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_USERNAME = "username";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_TYPE = "type";   // "access" | "refresh"

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private static final String KEY_BL_PREFIX = "recruit:jwt:bl:";
    private static final String KEY_RF_CUR_PREFIX = "recruit:jwt:rf:cur:";

    private final JwtProperties props;
    private final SecretKey signingKey;
    private final StringRedisTemplate redisTemplate;

    public JwtUtil(JwtProperties props, StringRedisTemplate redisTemplate) {
        this.props = props;
        byte[] raw = props.getSecret().getBytes(StandardCharsets.UTF_8);
        // HS256 要求密钥至少 256 bit = 32 字节；短于 32 会抛 IllegalArgumentException
        if (raw.length < 32) {
            throw new IllegalStateException("JWT secret 至少需要 32 字节（当前 " + raw.length + "），请修改 jwt.secret 配置");
        }
        this.signingKey = Keys.hmacShaKeyFor(raw);
        this.redisTemplate = redisTemplate;
    }

    // ==================== 签发 ====================

    /** 签发 Access Token（有效期由 jwt.access-ttl 配置） */
    public String issueAccess(Long userId, String username, String role) {
        return issue(userId, username, role, TYPE_ACCESS, props.getAccessTtl());
    }

    /** 签发 Refresh Token（有效期由 jwt.refresh-ttl 配置；jti 会在 Redis 记录为该用户当前生效的 refresh） */
    public String issueRefresh(Long userId, String username, String role) {
        String jti = UUID.randomUUID().toString();
        String token = Jwts.builder()
                .id(jti)
                .issuer("recruit-agent")
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_USERNAME, username)
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_TYPE, TYPE_REFRESH)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + props.getRefreshTtl() * 1000))
                .signWith(signingKey)
                .compact();
        // 记录为当前生效的 refresh jti（ttl = refresh 有效期）
        redisTemplate.opsForValue().set(KEY_RF_CUR_PREFIX + userId, jti, props.getRefreshTtl(), TimeUnit.SECONDS);
        return token;
    }

    private String issue(Long userId, String username, String role, String type, long ttlSec) {
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("recruit-agent")
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_USERNAME, username)
                .claim(CLAIM_ROLE, role)
                .claim(CLAIM_TYPE, type)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + ttlSec * 1000))
                .signWith(signingKey)
                .compact();
    }

    // ==================== 解析 ====================

    /**
     * 解析并校验 access token。
     *
     * @return 成功返回 Claims；失败返回 null（调用方负责区分过期/非法/黑名单）
     */
    public Claims parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer("recruit-agent")
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            // 黑名单检查（登出/轮换后应失效）
            String jti = claims.getId();
            if (Boolean.TRUE.equals(redisTemplate.hasKey(KEY_BL_PREFIX + jti))) {
                log.debug("JWT 在黑名单中: jti={}", jti);
                return null;
            }
            return claims;
        } catch (ExpiredJwtException e) {
            log.debug("JWT 过期: jti={}", e.getClaims().getId());
            return null;
        } catch (SignatureException | MalformedJwtException | UnsupportedJwtException | IllegalArgumentException e) {
            log.debug("JWT 非法: {}", e.getMessage());
            return null;
        }
    }

    /** 仅解析不校验黑名单（给 filter 内过期精确判定用，一般业务请勿调用） */
    public Claims parseIgnoreBlacklist(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer("recruit-agent")
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException e) {
            return e.getClaims();
        } catch (Exception e) {
            log.debug("JWT 解析失败: {}", e.getMessage());
            return null;
        }
    }

    // ==================== 过期精确判定（给 Filter 用） ====================

    /** 仅判断"签名合法 + 未过期"，不查黑名单。null 或非法签名时返回 false */
    public boolean isValidNotExpired(String token) {
        try {
            Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer("recruit-agent")
                    .build()
                    .parseSignedClaims(token);
            return true;
        } catch (ExpiredJwtException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** 是否显式过期（签名合法但 exp 已过）；签名非法返回 false */
    public boolean isExpired(String token) {
        try {
            Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer("recruit-agent")
                    .build()
                    .parseSignedClaims(token);
            return false;
        } catch (ExpiredJwtException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 黑名单 & refresh 重放 ====================

    /** 把 jti 加入黑名单（ttl = 其剩余有效期；用 exp 计算） */
    public void blacklist(String jti, long remainingSec) {
        long ttl = Math.max(remainingSec, 5); // 至少 5 秒，避免 0 ttl 立即失效
        redisTemplate.opsForValue().set(KEY_BL_PREFIX + jti, "1", ttl, TimeUnit.SECONDS);
    }

    /** 判断 refresh 是否是当前生效的那个（防重放）；不在当前生效 → 可能是旧 refresh 重放 */
    public boolean isCurrentRefresh(Long userId, String jti) {
        String current = redisTemplate.opsForValue().get(KEY_RF_CUR_PREFIX + userId);
        return current != null && current.equals(jti);
    }

    /** 手动刷新"当前生效 refresh jti"（UserServiceImpl 轮换时调用） */
    public void setCurrentRefresh(Long userId, String jti) {
        redisTemplate.opsForValue().set(KEY_RF_CUR_PREFIX + userId, jti,
                props.getRefreshTtl(), TimeUnit.SECONDS);
    }

    /** 当前生效的 refresh jti（给重放防御用），可能返回 null */
    public String getCurrentRefreshJti(Long userId) {
        return redisTemplate.opsForValue().get(KEY_RF_CUR_PREFIX + userId);
    }

    /** 登出时清除 refresh 当前生效标记 */
    public void clearCurrentRefresh(Long userId) {
        redisTemplate.delete(KEY_RF_CUR_PREFIX + userId);
    }
}
