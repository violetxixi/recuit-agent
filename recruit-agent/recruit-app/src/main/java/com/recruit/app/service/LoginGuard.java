package com.recruit.app.service;

import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.infra.redis.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录防护：IP 限流 + 连续失败锁定（M1.5 加固）。
 */
@Component
@RequiredArgsConstructor
public class LoginGuard {

    private static final int MAX_FAILURES = 5;
    private static final long LOCK_MILLIS = 15 * 60 * 1000L;

    private final RateLimiter rateLimiter;
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    public void check(String username, String ip) {
        if (!rateLimiter.allow("login:ip:" + (ip == null ? "unknown" : ip), 10, 0)) {
            throw new BizException(ErrorCode.RECRUIT_LOGIN_RATE_LIMITED);
        }
        Attempt attempt = attempts.get(key(username));
        if (attempt != null && attempt.lockUntil > System.currentTimeMillis()) {
            throw new BizException(ErrorCode.RECRUIT_LOGIN_LOCKED);
        }
    }

    public void onFailure(String username) {
        Attempt attempt = attempts.computeIfAbsent(key(username), k -> new Attempt());
        synchronized (attempt) {
            attempt.failures++;
            if (attempt.failures >= MAX_FAILURES) {
                attempt.lockUntil = System.currentTimeMillis() + LOCK_MILLIS;
                attempt.failures = 0;
            }
        }
    }

    public void onSuccess(String username) {
        attempts.remove(key(username));
    }

    private String key(String username) {
        return username == null ? "" : username.toLowerCase();
    }

    private static final class Attempt {
        private int failures;
        private long lockUntil;
    }
}
