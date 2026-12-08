package com.recruit.mailbox.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.dto.ImapConfigRequest;
import com.recruit.mailbox.dto.ImapTestResult;
import com.recruit.mailbox.dto.MailboxInfoResponse;
import com.recruit.mailbox.dto.SendCodeResponse;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import jakarta.mail.AuthenticationFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 用户邮箱绑定服务（多邮箱）：发送验证码 → 校验归属 → 持久化绑定；支持解绑、设为默认、IMAP 配置维护。
 * <p>
 * 关键规则：
 * <ol>
 *   <li>一个用户最多绑定 {@value #MAX_MAILBOX_PER_USER} 个邮箱；一个邮箱只能被一个账号绑定（唯一索引兜底）；</li>
 *   <li>绑定 / 解绑 / 设为默认 都必须携带发往目标邮箱的验证码（用途分离，互不通用）；</li>
 *   <li>每个用户最多一个默认邮箱：Agent 邮件工具与 IMAP 配置只针对默认邮箱；</li>
 *   <li>解绑默认邮箱不设硬性限制：解绑后自动把最早绑定的剩余邮箱提升为默认；一个都不剩时仅 Agent 邮件功能不可用；</li>
 *   <li>IMAP 密码复用 {@code AesEncryptor} 加密存储，对外一律脱敏为 ****。</li>
 * </ol>
 */
@Service
public class EmailBindService {

    private static final Logger log = LoggerFactory.getLogger(EmailBindService.class);

    /** 单用户邮箱数量上限 */
    public static final int MAX_MAILBOX_PER_USER = 5;

    /** 密码脱敏占位符：前端原样回传时表示不修改 */
    private static final String MASKED = "****";

    private final UserMailboxMapper mapper;
    private final EmailCodeService codeService;
    private final MailSendService mailSendService;
    private final AesEncryptor encryptor;
    private final ImapMailClient imapClient;

    public EmailBindService(UserMailboxMapper mapper, EmailCodeService codeService,
                            MailSendService mailSendService, AesEncryptor encryptor,
                            ImapMailClient imapClient) {
        this.mapper = mapper;
        this.codeService = codeService;
        this.mailSendService = mailSendService;
        this.encryptor = encryptor;
        this.imapClient = imapClient;
    }

    // ==================== 验证码发送 ====================

    /**
     * 发送邮箱验证码。
     * <p>
     * 用途校验：BIND 要求邮箱未被他人绑定且未绑定到自己；UNBIND/DEFAULT 要求邮箱已绑定到当前用户。
     * 未配置 SMTP 时走开发模式：验证码写日志并在响应中返回 devCode。
     */
    public SendCodeResponse sendCode(String email, String purpose) {
        Long me = currentUserId();
        String p = EmailCodeService.normalizePurpose(purpose);
        String normalized = normalizeEmail(email);

        if (EmailCodeService.PURPOSE_BIND.equals(p)) {
            ensureEmailNotBoundByOthers(normalized, me);
            if (findByUserAndEmail(me, normalized) != null) {
                throw new BusinessException("该邮箱已绑定到当前账号，无需重复绑定");
            }
            if (countByUser(me) >= MAX_MAILBOX_PER_USER) {
                throw new BusinessException(400, "最多绑定 " + MAX_MAILBOX_PER_USER + " 个邮箱，请先解绑不需要的邮箱");
            }
        } else {
            requireOwnedVerifiedMailbox(me, normalized, p);
        }

        String code = codeService.generateAndStore(me, normalized, p);
        if (!mailSendService.isConfigured()) {
            log.warn("未配置 SMTP，邮箱验证码走开发模式 userId={}, email={}, purpose={}, code={}",
                    me, maskEmail(normalized), p, code);
            return new SendCodeResponse(false,
                    "当前未配置邮件服务器，验证码已在服务端日志输出（开发模式）", code);
        }
        try {
            mailSendService.sendVerificationCode(normalized, code, purposeText(p));
            return new SendCodeResponse(true, "验证码已发送，请查收邮箱", null);
        } catch (Exception e) {
            // 发送失败：清理频率限制与验证码，用户可以立刻重试
            codeService.releaseSendLimit(me, p);
            codeService.clearCode(me, p);
            log.error("验证码邮件发送失败 userId={}, email={}, purpose={}", me, maskEmail(normalized), p, e);
            throw new BusinessException("验证码邮件发送失败，请检查邮件服务器配置后重试");
        }
    }

    // ==================== 查询 ====================

    /** 当前用户的全部邮箱（默认邮箱排最前，其次按绑定先后） */
    public List<MailboxInfoResponse> listAll() {
        Long me = currentUserId();
        return findAll(me).stream().map(this::toResponse).collect(Collectors.toList());
    }

    /**
     * 当前用户的默认邮箱信息（兼容旧单邮箱接口）：优先 is_default=1，否则取最早绑定的一条；
     * 未绑定任何邮箱返回 null（前端据此展示绑定表单）。
     */
    public MailboxInfoResponse getCurrent() {
        Long me = currentUserId();
        UserMailbox box = findPrimary(me);
        return box == null ? null : toResponse(box);
    }

    // ==================== 绑定 / 解绑 / 设为默认 ====================

    /** 绑定新邮箱：校验数量上限 + 验证码 + 全局唯一；用户首个邮箱自动设为默认 */
    @Transactional(rollbackFor = Exception.class)
    public MailboxInfoResponse bind(String email, String code) {
        Long me = currentUserId();
        String normalized = normalizeEmail(email);

        // 先做不消耗验证码的前置校验，避免用户白白消耗验证码
        if (countByUser(me) >= MAX_MAILBOX_PER_USER) {
            throw new BusinessException(400, "最多绑定 " + MAX_MAILBOX_PER_USER + " 个邮箱，请先解绑不需要的邮箱");
        }
        if (findByUserAndEmail(me, normalized) != null) {
            throw new BusinessException("该邮箱已绑定到当前账号，无需重复绑定");
        }
        ensureEmailNotBoundByOthers(normalized, me);
        if (!codeService.verifyAndConsume(me, normalized, code == null ? "" : code.trim(),
                EmailCodeService.PURPOSE_BIND)) {
            throw new BusinessException("验证码错误或已失效，请重新获取");
        }

        long bound = countByUser(me);
        LocalDateTime now = LocalDateTime.now();
        UserMailbox created = new UserMailbox();
        created.setUserId(me);
        created.setEmail(normalized);
        created.setVerified(1);
        // 首个邮箱直接作为默认邮箱，保证老用户升级后 Agent 功能照常可用
        created.setIsDefault(bound == 0 ? 1 : 0);
        created.setImapSsl(1);
        created.setCreateTime(now);
        created.setUpdateTime(now);
        try {
            mapper.insert(created);
        } catch (DuplicateKeyException e) {
            // 并发绑定同一邮箱时唯一索引兜底
            throw new BusinessException("该邮箱已被其他账号绑定");
        }
        log.info("用户绑定邮箱成功 userId={}, email={}, isDefault={}", me, maskEmail(normalized), created.getIsDefault());
        return toResponse(created);
    }

    /** 解绑邮箱：需验证码；解绑默认邮箱后自动提升最早的剩余邮箱为默认（没有剩余则仅 Agent 功能不可用） */
    @Transactional(rollbackFor = Exception.class)
    public void unbind(String email, String code) {
        Long me = currentUserId();
        String normalized = normalizeEmail(email);
        UserMailbox box = requireOwnedVerifiedMailbox(me, normalized, EmailCodeService.PURPOSE_UNBIND);
        if (!codeService.verifyAndConsume(me, normalized, code == null ? "" : code.trim(),
                EmailCodeService.PURPOSE_UNBIND)) {
            throw new BusinessException("验证码错误或已失效，请重新获取");
        }
        mapper.deleteById(box.getId());
        log.info("用户解绑邮箱成功 userId={}, email={}", me, maskEmail(normalized));

        // 解绑的是默认邮箱时，把最早的剩余邮箱提升为默认，避免 Agent 工具突然不可用
        if (Integer.valueOf(1).equals(box.getIsDefault())) {
            promoteEarliestAsDefault(me);
        }
    }

    /** 设为默认邮箱：需验证码；事务内先把该用户全部置 0 再置 1，保证"最多一个默认" */
    @Transactional(rollbackFor = Exception.class)
    public MailboxInfoResponse setDefault(String email, String code) {
        Long me = currentUserId();
        String normalized = normalizeEmail(email);
        UserMailbox box = requireOwnedVerifiedMailbox(me, normalized, EmailCodeService.PURPOSE_DEFAULT);
        if (!codeService.verifyAndConsume(me, normalized, code == null ? "" : code.trim(),
                EmailCodeService.PURPOSE_DEFAULT)) {
            throw new BusinessException("验证码错误或已失效，请重新获取");
        }

        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<UserMailbox> clear = new UpdateWrapper<>();
        clear.eq("user_id", me).set("is_default", 0);
        mapper.update(null, clear);

        UpdateWrapper<UserMailbox> mark = new UpdateWrapper<>();
        mark.eq("id", box.getId()).set("is_default", 1).set("update_time", now);
        mapper.update(null, mark);

        box.setIsDefault(1);
        box.setUpdateTime(now);
        log.info("用户切换默认邮箱 userId={}, email={}", me, maskEmail(normalized));
        return toResponse(box);
    }

    // ==================== IMAP 配置（作用于默认邮箱） ====================

    /** 保存默认邮箱的 IMAP 配置（密码为空或 **** 时保留原密码） */
    public MailboxInfoResponse saveImapConfig(ImapConfigRequest request) {
        Long me = currentUserId();
        UserMailbox box = requirePrimary(me, "请先绑定邮箱，再配置 IMAP 连接信息");

        boolean ssl = request.getImapSsl() == null || request.getImapSsl();
        box.setImapHost(request.getImapHost().trim());
        box.setImapPort(request.getImapPort());
        box.setImapSsl(ssl ? 1 : 0);
        box.setImapUsername(isBlank(request.getImapUsername())
                ? box.getEmail() : request.getImapUsername().trim());

        String password = request.getImapPassword();
        if (password != null && !password.isBlank() && !MASKED.equals(password)) {
            box.setImapPasswordCipher(encryptor.encrypt(password));
        }
        box.setUpdateTime(LocalDateTime.now());
        mapper.updateById(box);
        log.info("用户更新 IMAP 配置 userId={}, host={}, port={}, ssl={}",
                me, box.getImapHost(), box.getImapPort(), ssl);
        return toResponse(box);
    }

    /**
     * IMAP 连接测试（以默认邮箱为基准）。
     * <p>
     * 入参可只填部分字段：未填的从默认邮箱已保存配置补齐；密码为空或 **** 时使用已保存的密码。
     * 连接/认证失败按业务结果返回（success=false），不抛异常。
     */
    public ImapTestResult testImap(ImapConfigRequest request) {
        Long me = currentUserId();
        UserMailbox box = findPrimary(me);

        String host = firstNonBlank(request.getImapHost(), box == null ? null : box.getImapHost());
        if (host == null) {
            throw new BusinessException("请先填写 IMAP 服务器地址");
        }
        boolean ssl = request.getImapSsl() != null
                ? request.getImapSsl()
                : (box == null || box.getImapSsl() == null || box.getImapSsl() == 1);
        Integer port = request.getImapPort() != null
                ? request.getImapPort()
                : (box == null ? null : box.getImapPort());
        if (port == null) {
            port = ssl ? 993 : 143;
        }
        String username = firstNonBlank(request.getImapUsername(),
                box == null ? null : box.getImapUsername());
        if (username == null && box != null) {
            username = box.getEmail();
        }
        if (username == null || username.isBlank()) {
            throw new BusinessException("请填写 IMAP 登录账号");
        }

        String password = request.getImapPassword();
        if (password == null || password.isBlank() || MASKED.equals(password)) {
            password = box == null || isBlank(box.getImapPasswordCipher())
                    ? "" : encryptor.decrypt(box.getImapPasswordCipher());
        }
        if (password == null || password.isBlank()) {
            throw new BusinessException("请填写 IMAP 密码/授权码");
        }

        try {
            imapClient.testConnection(new ImapMailClient.MailConfig(host, port, ssl, username, password));
            return new ImapTestResult(true, "IMAP 连接成功");
        } catch (AuthenticationFailedException e) {
            log.warn("IMAP 认证失败 userId={}, host={}", me, host);
            return new ImapTestResult(false,
                    "IMAP 认证失败：请检查邮箱账号/授权码，并确认邮箱已开启 IMAP 服务");
        } catch (Exception e) {
            log.warn("IMAP 连接失败 userId={}, host={}, error={}", me, host, e.getMessage());
            String message = friendlyMessage(e);
            if (message != null && message.contains("Unsafe Login")) {
                return new ImapTestResult(false,
                        "163/126 邮箱拒绝登录：请在邮箱网页端开启 IMAP/SMTP 服务，"
                                + "并使用「客户端授权码」作为密码（不是登录密码）");
            }
            return new ImapTestResult(false, "IMAP 连接失败：" + message);
        }
    }

    // ==================== 私有辅助 ====================

    private Long currentUserId() {
        Long id = CurrentUserHolder.getUserId();
        if (id == null) {
            throw new BusinessException(401, "未登录");
        }
        return id;
    }

    /** 当前用户全部邮箱：默认邮箱在前，其余按 id 正序 */
    private List<UserMailbox> findAll(Long userId) {
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).orderByDesc("is_default").orderByAsc("id");
        return mapper.selectList(wrapper);
    }

    /** 默认邮箱；没有默认时回退最早绑定的一条（兼容升级前的存量数据） */
    private UserMailbox findPrimary(Long userId) {
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).orderByDesc("is_default").orderByAsc("id").last("limit 1");
        return mapper.selectOne(wrapper);
    }

    private UserMailbox requirePrimary(Long userId, String message) {
        UserMailbox box = findPrimary(userId);
        if (box == null) {
            throw new BusinessException(message);
        }
        return box;
    }

    private UserMailbox findByUserAndEmail(Long userId, String email) {
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).eq("email", email).last("limit 1");
        return mapper.selectOne(wrapper);
    }

    /** 校验邮箱归属：必须绑定在当前用户名下且已完成验证 */
    private UserMailbox requireOwnedVerifiedMailbox(Long userId, String email, String purpose) {
        UserMailbox box = findByUserAndEmail(userId, email);
        if (box == null) {
            throw new BusinessException("该邮箱未绑定到当前账号");
        }
        if (!Integer.valueOf(1).equals(box.getVerified())) {
            throw new BusinessException("该邮箱尚未完成验证，无法进行" + purposeText(purpose) + "操作");
        }
        return box;
    }

    private long countByUser(Long userId) {
        Long count = mapper.selectCount(new QueryWrapper<UserMailbox>().eq("user_id", userId));
        return count == null ? 0L : count;
    }

    /** 邮箱全局唯一：已被其他账号绑定则 400 */
    private void ensureEmailNotBoundByOthers(String email, Long userId) {
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        wrapper.eq("email", email).last("limit 1");
        UserMailbox other = mapper.selectOne(wrapper);
        if (other != null && !userId.equals(other.getUserId())) {
            throw new BusinessException("该邮箱已被其他账号绑定");
        }
    }

    /** 把最早的剩余邮箱提升为默认（解绑默认邮箱后调用；无剩余邮箱则什么都不做） */
    private void promoteEarliestAsDefault(Long userId) {
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId).orderByAsc("id").last("limit 1");
        UserMailbox next = mapper.selectOne(wrapper);
        if (next == null) {
            log.info("用户已无绑定邮箱，Agent 邮件功能不可用 userId={}", userId);
            return;
        }
        UpdateWrapper<UserMailbox> mark = new UpdateWrapper<>();
        mark.eq("id", next.getId()).set("is_default", 1).set("update_time", LocalDateTime.now());
        mapper.update(null, mark);
        log.info("已自动提升默认邮箱 userId={}, email={}", userId, maskEmail(next.getEmail()));
    }

    private String purposeText(String purpose) {
        return switch (purpose) {
            case EmailCodeService.PURPOSE_UNBIND -> "解绑";
            case EmailCodeService.PURPOSE_DEFAULT -> "设为默认";
            default -> "绑定";
        };
    }

    private MailboxInfoResponse toResponse(UserMailbox box) {
        MailboxInfoResponse resp = new MailboxInfoResponse();
        resp.setEmail(box.getEmail());
        resp.setVerified(box.getVerified());
        resp.setIsDefault(box.getIsDefault());
        resp.setImapHost(box.getImapHost());
        resp.setImapPort(box.getImapPort());
        resp.setImapSsl(box.getImapSsl());
        resp.setImapUsername(box.getImapUsername());
        resp.setImapPassword(isBlank(box.getImapPasswordCipher()) ? null : MASKED);
        resp.setCreateTime(box.getCreateTime());
        resp.setUpdateTime(box.getUpdateTime());
        return resp;
    }

    /** 邮箱归一化：去空格 + 转小写（唯一索引基于小写存储） */
    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first.trim();
        if (second != null && !second.isBlank()) return second.trim();
        return null;
    }

    private String friendlyMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    /** 日志脱敏：ab***@example.com */
    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        int at = email.indexOf('@');
        String name = email.substring(0, at);
        String domain = email.substring(at);
        if (name.length() <= 2) return "***" + domain;
        return name.substring(0, 2) + "***" + domain;
    }
}
