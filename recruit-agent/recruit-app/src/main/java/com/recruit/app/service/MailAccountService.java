package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.crypto.AesCipher;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.domain.dto.MailDtos;
import com.recruit.domain.entity.MailAccount;
import com.recruit.domain.enums.TaskStatus;
import com.recruit.infra.mail.MailGateway;
import com.recruit.infra.mapper.MailAccountMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 邮箱账户管理：授权、连通性校验、启停、同步触发。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailAccountService {

    private static final Set<String> ALL_SCOPE_ROLES = Set.of("recruit_admin", "sys_admin");

    private final MailAccountMapper mailAccountMapper;
    private final MailGateway mailGateway;
    private final MailSyncService mailSyncService;
    private final AesCipher aesCipher;
    private final TaskService taskService;

    public List<MailDtos.AccountVO> list() {
        LoginUser user = SecurityUtils.requireUser();
        boolean all = user.getRoles().stream().anyMatch(ALL_SCOPE_ROLES::contains);
        LambdaQueryWrapper<MailAccount> wrapper = new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getDelFlag, "0")
                .eq(!all, MailAccount::getOwnerUserId, user.getUserId())
                .orderByDesc(MailAccount::getId);
        return mailAccountMapper.selectList(wrapper).stream().map(this::toVo).toList();
    }

    @Transactional
    public MailDtos.AccountVO create(MailDtos.AccountSaveRequest request, String ip) {
        Long exists = mailAccountMapper.selectCount(new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getAccountEmail, request.accountEmail())
                .eq(MailAccount::getDelFlag, "0"));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.RECRUIT_MAIL_DUPLICATE);
        }
        boolean ssl = request.imapSsl() == null || request.imapSsl();
        if (!mailGateway.verify(request.imapHost(), request.imapPort(), ssl,
                request.accountEmail(), request.password())) {
            throw new BizException(ErrorCode.RECRUIT_MAIL_AUTH_FAILED);
        }
        LoginUser user = SecurityUtils.requireUser();
        MailAccount account = new MailAccount();
        account.setAccountEmail(request.accountEmail());
        account.setDisplayName(StringUtils.hasText(request.displayName())
                ? request.displayName() : request.accountEmail());
        account.setOwnerUserId(user.getUserId());
        account.setDeptId(user.getDeptId());
        account.setAuthType("IMAP");
        account.setImapHost(request.imapHost());
        account.setImapPort(request.imapPort());
        account.setImapSsl(ssl ? "1" : "0");
        account.setFolder(StringUtils.hasText(request.folder()) ? request.folder() : "INBOX");
        account.setPasswordEnc(aesCipher.encrypt(request.password()));
        account.setStatus("ENABLED");
        account.setConsentVersion(StringUtils.hasText(request.consentVersion()) ? request.consentVersion() : "v1.0");
        account.setConsentTime(LocalDateTime.now());
        account.setConsentIp(ip);
        account.setLastSyncStatus("NEVER");
        mailAccountMapper.insert(account);
        return toVo(account);
    }

    @Transactional
    public MailDtos.AccountVO update(Long id, MailDtos.AccountUpdateRequest request) {
        MailAccount account = requireAccount(id);
        checkOwner(account);
        if (StringUtils.hasText(request.displayName())) {
            account.setDisplayName(request.displayName());
        }
        if (StringUtils.hasText(request.folder())) {
            account.setFolder(request.folder());
        }
        if (StringUtils.hasText(request.password())) {
            account.setPasswordEnc(aesCipher.encrypt(request.password()));
        }
        if (StringUtils.hasText(request.status())) {
            account.setStatus(request.status());
        }
        mailAccountMapper.updateById(account);
        return toVo(account);
    }

    @Transactional
    public void delete(Long id) {
        MailAccount account = requireAccount(id);
        checkOwner(account);
        account.setStatus("DISABLED");
        account.setDelFlag("2");
        account.setDeletedSeq(id);
        mailAccountMapper.updateById(account);
    }

    public MailDtos.SyncResult sync(Long id) {
        MailAccount account = requireAccount(id);
        checkOwner(account);
        if (!"ENABLED".equals(account.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "邮箱账户已停用");
        }
        String idempotencyKey = "mail-sync-" + id + "-" + (System.currentTimeMillis() / 60_000);
        var task = taskService.create("MAIL_SYNC", "MAIL_ACCOUNT", id, idempotencyKey,
                java.util.Map.of("accountId", id));
        if (TaskStatus.QUEUED.name().equals(task.getStatus())) {
            mailSyncService.syncAsync(id, task.getId());
        }
        return new MailDtos.SyncResult(task.getId(), task.getTaskNo(), task.getStatus(), 0);
    }

    public MailDtos.SyncStatusVO status(Long id) {
        MailAccount account = requireAccount(id);
        checkOwner(account);
        return new MailDtos.SyncStatusVO(account.getId(), account.getLastUid(), account.getUidValidity(),
                account.getLastSyncTime(), account.getLastSyncStatus(), account.getLastError());
    }

    public MailAccount requireAccount(Long id) {
        MailAccount account = mailAccountMapper.selectById(id);
        if (account == null || !"0".equals(account.getDelFlag())) {
            throw new BizException(ErrorCode.RECRUIT_MAIL_NOT_FOUND);
        }
        return account;
    }

    public void checkOwner(MailAccount account) {
        LoginUser user = SecurityUtils.requireUser();
        boolean all = user.getRoles().stream().anyMatch(ALL_SCOPE_ROLES::contains);
        if (!all && !user.getUserId().equals(account.getOwnerUserId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    public MailDtos.AccountVO toVo(MailAccount account) {
        return new MailDtos.AccountVO(account.getId(), account.getAccountEmail(), account.getDisplayName(),
                account.getOwnerUserId(), account.getAuthType(), account.getImapHost(), account.getImapPort(),
                account.getFolder(), account.getStatus(), account.getLastSyncTime(),
                account.getLastSyncStatus(), account.getLastError(), account.getLastUid(),
                StringUtils.hasText(account.getPasswordEnc()));
    }
}
