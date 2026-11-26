package com.recruit.infra.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;

/**
 * JWT 签发与解析。载荷仅包含 userId / username / type，权限每次从数据库快照读取。
 */
@Component
public class JwtTokenProvider {

    private final SecretKey key;
    private final long accessMillis;
    private final long refreshMillis;

    public JwtTokenProvider(@Value("${recruit.jwt.secret}") String secret,
                            @Value("${recruit.jwt.access-minutes:30}") long accessMinutes,
                            @Value("${recruit.jwt.refresh-days:7}") long refreshDays) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
            this.key = Keys.hmacShaKeyFor(digest);
        } catch (Exception e) {
            throw new IllegalStateException("初始化 JWT 密钥失败", e);
        }
        this.accessMillis = accessMinutes * 60_000L;
        this.refreshMillis = refreshDays * 24 * 60 * 60_000L;
    }

    public String createAccessToken(Long userId, String username) {
        return build(userId, username, "access", accessMillis);
    }

    public String createRefreshToken(Long userId, String username) {
        return build(userId, username, "refresh", refreshMillis);
    }

    public long accessExpiresInSeconds() {
        return accessMillis / 1000;
    }

    private String build(Long userId, String username, String type, long ttl) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("type", type)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttl))
                .signWith(key)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public Long userId(String token) {
        return Long.valueOf(parse(token).getSubject());
    }

    public boolean isRefreshToken(String token) {
        return "refresh".equals(parse(token).get("type", String.class));
    }
}
