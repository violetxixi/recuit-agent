package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.entity.MailAccount;
import com.recruit.infra.mail.MailOAuthClient;
import com.recruit.infra.mapper.MailAccountMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 邮箱 OAuth2 授权：生成授权链接、回调换取令牌、按需刷新 access token。
 * IMAP 授权码方式仍为主路径，OAuth2 用于 Google/M365。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailOAuthService {

    private static final long STATE_TTL_SECONDS = 300;

    private final MailOAuthClient oauthClient;
    private final MailAccountMapper mailAccountMapper;
    private final AesCipher aesCipher;
    private final ConfigService configService;

    private final Map<String, State> states = new ConcurrentHashMap<>();

    public String authorizeUrl() {
        LoginUser user = SecurityUtils.requireUser();
        requireEnabled();
        String state = IdGen.token();
        states.put(state, new State(user.getUserId(), System.currentTimeMillis() + STATE_TTL_SECONDS * 1000));
        return oauthClient.authorizationUrl(state);
    }

    @Transactional
    public CallbackResult callback(String code, String state) {
        requireEnabled();
        if (!StringUtils.hasText(code) || !StringUtils.hasText(state)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "授权回调缺少 code/state");
        }
        State saved = states.remove(state);
        if (saved == null || saved.expireAt() < System.currentTimeMillis()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "授权状态已失效，请重新发起授权");
        }
        MailOAuthClient.TokenResult token;
        try {
            token = oauthClient.exchange(code);
        } catch (IllegalStateException e) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, e.getMessage());
        }
        if (!StringUtils.hasText(token.email())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未能从授权结果获取邮箱地址");
        }
        MailAccount account = mailAccountMapper.selectOne(new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getAccountEmail, token.email())
                .eq(MailAccount::getDelFlag, "0")
                .last("LIMIT 1"));
        boolean created = account == null;
        if (!created && account.getOwnerUserId() != null
                && !account.getOwnerUserId().equals(saved.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "该邮箱已被其他账号绑定");
        }
        if (created) {
            account = new MailAccount();
            account.setAccountEmail(token.email());
            account.setOwnerUserId(saved.userId());
            account.setConsentVersion("v1.0");
            account.setConsentTime(LocalDateTime.now());
            account.setLastSyncStatus("NEVER");
            account.setDelFlag("0");
        }
        account.setDisplayName(StringUtils.hasText(account.getDisplayName())
                ? account.getDisplayName() : token.email());
        account.setAuthType("OAUTH2");
        account.setOauthProvider(oauthClient.provider());
        account.setImapHost(defaultImapHost());
        account.setImapPort(993);
        account.setImapSsl("1");
        account.setFolder("INBOX");
        account.setStatus("ENABLED");
        account.setOauthTokenEnc(aesCipher.encrypt(tokenJson(token.accessToken(), token.refreshToken(),
                token.expiresIn())));
        account.setOauthExpireTime(LocalDateTime.now().plusSeconds(token.expiresIn()));
        if (created) {
            mailAccountMapper.insert(account);
        } else {
            mailAccountMapper.updateById(account);
        }
        return new CallbackResult(account.getId(), account.getAccountEmail(), created);
    }

    /**
     * 获取邮箱凭据：OAuth2 返回 access token（自动刷新），否则返回 IMAP 授权码。
     */
    public String credential(MailAccount account) {
        if (!"OAUTH2".equalsIgnoreCase(account.getAuthType())) {
            return aesCipher.decrypt(account.getPasswordEnc());
        }
        Map<String, Object> token = JsonUtil.toMap(aesCipher.decrypt(account.getOauthTokenEnc()));
        String accessToken = token.get("accessToken") == null ? null : String.valueOf(token.get("accessToken"));
        String refreshToken = token.get("refreshToken") == null ? null : String.valueOf(token.get("refreshToken"));
        long expiresAt = token.get("expiresAt") instanceof Number number ? number.longValue() : 0L;
        if (StringUtils.hasText(accessToken) && expiresAt - System.currentTimeMillis() > 60_000L) {
            return accessToken;
        }
        if (!StringUtils.hasText(refreshToken)) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "OAuth2 令牌已过期，请重新授权邮箱");
        }
        try {
            MailOAuthClient.TokenResult refreshed = oauthClient.refresh(refreshToken);
            String newRefresh = StringUtils.hasText(refreshed.refreshToken())
                    ? refreshed.refreshToken() : refreshToken;
            account.setOauthTokenEnc(aesCipher.encrypt(tokenJson(refreshed.accessToken(), newRefresh,
                    refreshed.expiresIn())));
            account.setOauthExpireTime(LocalDateTime.now().plusSeconds(refreshed.expiresIn()));
            mailAccountMapper.updateById(account);
            return refreshed.accessToken();
        } catch (IllegalStateException e) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE, "OAuth2 令牌刷新失败: " + e.getMessage());
        }
    }

    private void requireEnabled() {
        if (!configService.getBool("mail.oauth.enabled", false) || !oauthClient.enabled()) {
            throw new BizException(ErrorCode.SERVICE_UNAVAILABLE,
                    "OAuth2 邮箱授权未启用，请配置 client-id/client-secret 并开启 mail.oauth.enabled");
        }
    }

    private String defaultImapHost() {
        return "M365".equalsIgnoreCase(oauthClient.provider())
                ? "outlook.office365.com" : "imap.gmail.com";
    }

    private String tokenJson(String accessToken, String refreshToken, long expiresIn) {
        return JsonUtil.safeJson(Map.of(
                "accessToken", accessToken == null ? "" : accessToken,
                "refreshToken", refreshToken == null ? "" : refreshToken,
                "expiresAt", System.currentTimeMillis() + expiresIn * 1000));
    }

    private record State(Long userId, long expireAt) {
    }

    public record CallbackResult(Long accountId, String email, boolean created) {
    }
}
