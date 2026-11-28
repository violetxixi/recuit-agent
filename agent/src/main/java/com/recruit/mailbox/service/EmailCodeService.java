package com.recruit.mailbox.service;

import com.recruit.common.BusinessException;
import com.recruit.mailbox.config.EmailProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

/**
 * 邮箱验证码服务：生成、存储（Redis）、校验、防刷。
 * <p>
 * Redis key 规范（与 JwtUtil 一致，统一 recruit: 前缀便于后续集群化）：
 * <ul>
 *   <li>{@code recruit:mail:code:{purpose}:{userId}} —— 验证码，值为 {@code email|code}；</li>
 *   <li>{@code recruit:mail:limit:{purpose}:{userId}} —— 该用途的发送频率限制。</li>
 * </ul>
 * 用途（BIND/UNBIND/DEFAULT）参与 key：绑定验证码无法用于解绑，避免"用绑定验证码解绑他人邮箱"之类的越权。
 * 值里带上 email，保证"申请 A 邮箱的验证码却拿 B 邮箱来操作"必然失败。
 */
@Service
public class EmailCodeService {

    /** 绑定新邮箱 */
    public static final String PURPOSE_BIND = "BIND";
    /** 解绑已有邮箱 */
    public static final String PURPOSE_UNBIND = "UNBIND";
    /** 设为默认邮箱 */
    public static final String PURPOSE_DEFAULT = "DEFAULT";

    private static final String CODE_KEY_PREFIX = "recruit:mail:code:";
    private static final String LIMIT_KEY_PREFIX = "recruit:mail:limit:";
    private static final String SEPARATOR = "|";

    private final StringRedisTemplate redisTemplate;
    private final EmailProperties properties;
    private final SecureRandom random = new SecureRandom();

    public EmailCodeService(StringRedisTemplate redisTemplate, EmailProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    /** 用途归一化：空值默认 BIND；非法值直接 400，避免拼出脏 key */
    public static String normalizePurpose(String purpose) {
        if (purpose == null || purpose.isBlank()) {
            return PURPOSE_BIND;
        }
        String upper = purpose.trim().toUpperCase();
        if (PURPOSE_BIND.equals(upper) || PURPOSE_UNBIND.equals(upper) || PURPOSE_DEFAULT.equals(upper)) {
            return upper;
        }
        throw new BusinessException(400, "非法的验证码用途：" + purpose);
    }

    /**
     * 生成并存储验证码。若该用途处于重发间隔内则直接抛业务异常。
     *
     * @param userId  用户 id
     * @param email   已归一化（trim + 小写）的邮箱
     * @param purpose 用途，见 {@link #normalizePurpose(String)}
     * @return 6 位数字验证码
     */
    public String generateAndStore(Long userId, String email, String purpose) {
        String p = normalizePurpose(purpose);
        // SET NX：并发下也只有一个请求能成功，天然防刷（按用途独立限流）
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                LIMIT_KEY_PREFIX + p + ":" + userId, "1",
                properties.getResendIntervalSeconds(), TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException("验证码发送过于频繁，请 " + properties.getResendIntervalSeconds() + " 秒后再试");
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        redisTemplate.opsForValue().set(
                CODE_KEY_PREFIX + p + ":" + userId, email + SEPARATOR + code,
                properties.getCodeTtlSeconds(), TimeUnit.SECONDS);
        return code;
    }

    /**
     * 校验指定用途的验证码；校验通过后立即删除（一次性使用）。
     *
     * @return true=验证码正确且已消费
     */
    public boolean verifyAndConsume(Long userId, String email, String code, String purpose) {
        String p = normalizePurpose(purpose);
        String key = CODE_KEY_PREFIX + p + ":" + userId;
        String stored = redisTemplate.opsForValue().get(key);
        if (stored == null) {
            return false;
        }
        boolean matched = stored.equals(email + SEPARATOR + code);
        if (matched) {
            redisTemplate.delete(key);
        }
        return matched;
    }

    /** 发送失败时释放频率限制，允许用户立刻重试 */
    public void releaseSendLimit(Long userId, String purpose) {
        redisTemplate.delete(LIMIT_KEY_PREFIX + normalizePurpose(purpose) + ":" + userId);
    }

    /** 清理未使用的验证码（发送失败等异常场景） */
    public void clearCode(Long userId, String purpose) {
        redisTemplate.delete(CODE_KEY_PREFIX + normalizePurpose(purpose) + ":" + userId);
    }
}
