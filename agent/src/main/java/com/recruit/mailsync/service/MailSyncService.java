package com.recruit.mailsync.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import com.recruit.mailsync.dto.MailMessageDetailVO;
import com.recruit.mailsync.dto.MailMessageVO;
import com.recruit.mailsync.dto.SyncAccountVO;
import com.recruit.mailsync.dto.SyncResult;
import com.recruit.mailsync.entity.MailMessage;
import com.recruit.mailsync.event.MailSyncedEvent;
import com.recruit.mailsync.mapper.MailMessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 独立邮件同步服务（仅面向普通用户的"邮件同步"页面，Agent 不可访问）。
 * <p>
 * 与 Agent 的实时 IMAP 读取是两条完全独立的链路：
 * <ul>
 *   <li>Agent：{@code MailboxTools} 每次实时连 IMAP，只读默认邮箱；</li>
 *   <li>本模块：把每个绑定邮箱的 INBOX 增量镜像到本地 mail_message 表，供页面检索与管理。</li>
 * </ul>
 * {@code com.recruit.agent} 包不得引用本模块任何类（有架构单测守护）。
 * <p>
 * 同步算法（UID 增量）：
 * <ol>
 *   <li>读取服务端 UIDVALIDITY；与本地记录不同（或首次同步 / 手动全量）→ 清空该邮箱本地副本，从 UID 1 重扫；</li>
 *   <li>否则从 lastUid + 1 开始拉取，按 200 封一批推进，直到拉空；</li>
 *   <li>(mailbox_id, folder, uid) 唯一索引 + upsert，保证中断重跑不产生重复数据；</li>
 *   <li>正文用 AES/GCM 加密存 body_cipher，主题/摘要明文保存以支持模糊搜索。</li>
 * </ol>
 * 同一邮箱同一时刻只允许一个同步任务（ConcurrentHashMap 互斥），手动与定时不会互相踩踏。
 */
@Service
public class MailSyncService {

    private static final Logger log = LoggerFactory.getLogger(MailSyncService.class);

    /** 每批拉取条数：分批推进，避免一次性拉全量导致内存与超时问题 */
    private static final int BATCH_SIZE = 200;
    /** 当前只同步收件箱 */
    private static final String FOLDER = "INBOX";
    private static final String STATUS_SYNCING = "SYNCING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_FAILED = "FAILED";
    /** 与 user_mailbox.sync_error 列宽一致 */
    private static final int MAX_ERROR_LENGTH = 500;
    private static final int MAX_PAGE_SIZE = 100;

    private final UserMailboxMapper mailboxMapper;
    private final MailMessageMapper messageMapper;
    private final AesEncryptor encryptor;
    private final ImapMailClient imapClient;
    /** 同步完成事件发布器：由邮件分类模块监听，同步模块不直接依赖分类模块 */
    private final ApplicationEventPublisher eventPublisher;

    /** 每个邮箱一把锁：手动同步与定时同步并发时串行化，避免重复拉取同批 UID */
    private final ConcurrentHashMap<Long, Object> syncLocks = new ConcurrentHashMap<>();

    public MailSyncService(UserMailboxMapper mailboxMapper, MailMessageMapper messageMapper,
                           AesEncryptor encryptor, ImapMailClient imapClient,
                           ApplicationEventPublisher eventPublisher) {
        this.mailboxMapper = mailboxMapper;
        this.messageMapper = messageMapper;
        this.encryptor = encryptor;
        this.imapClient = imapClient;
        this.eventPublisher = eventPublisher;
    }

    // ==================== 账户概览 ====================

    /** 当前用户全部绑定邮箱的同步状态（默认邮箱排最前） */
    public List<SyncAccountVO> accounts() {
        Long me = currentUserId();
        List<UserMailbox> boxes = mailboxMapper.selectList(new QueryWrapper<UserMailbox>()
                .eq("user_id", me)
                .orderByDesc("is_default")
                .orderByAsc("id"));
        return boxes.stream().map(box -> {
            SyncAccountVO vo = new SyncAccountVO();
            vo.setMailboxId(box.getId());
            vo.setEmail(box.getEmail());
            vo.setIsDefault(box.getIsDefault());
            vo.setImapConfigured(isImapConfigured(box));
            vo.setSyncStatus(box.getSyncStatus() == null ? "IDLE" : box.getSyncStatus());
            vo.setLastSyncAt(box.getLastSyncAt());
            vo.setLastUid(box.getLastUid());
            vo.setSyncError(box.getSyncError());
            vo.setMessageCount(countMessages(me, box.getId()));
            return vo;
        }).collect(Collectors.toList());
    }

    // ==================== 同步 ====================

    /**
     * 手动同步当前用户的指定邮箱。
     *
     * @param mailboxId 绑定邮箱 id（必须属于当前用户）
     * @param full      true=全量重扫（清空本地副本后从 UID 1 开始）；false=增量
     */
    public SyncResult sync(Long mailboxId, boolean full) {
        Long me = currentUserId();
        UserMailbox box = requireOwnedMailbox(me, mailboxId);
        if (!isImapConfigured(box)) {
            throw new BusinessException("该邮箱尚未配置 IMAP 连接信息，请先到邮箱绑定页完成配置");
        }
        return doSync(box, full);
    }

    /**
     * 供定时调度器调用：不校验当前登录用户，失败只记录状态不抛异常。
     * <p>
     * 只做增量；邮箱不存在或未配置 IMAP 时静默跳过。
     */
    public void syncForScheduler(Long mailboxId) {
        UserMailbox box = mailboxMapper.selectById(mailboxId);
        if (box == null || !isImapConfigured(box)) {
            return;
        }
        try {
            doSync(box, false);
        } catch (Exception e) {
            // doSync 内部已把失败原因写入 sync_status/sync_error，这里仅记录日志
            log.warn("定时同步邮箱失败 mailboxId={}, error={}", mailboxId, e.getMessage());
        }
    }

    /**
     * 同步核心：互斥执行，成功写 SUCCESS，失败写 FAILED 并保留原因。
     */
    private SyncResult doSync(UserMailbox box, boolean full) {
        Long mailboxId = box.getId();
        Object lock = syncLocks.computeIfAbsent(mailboxId, key -> new Object());
        synchronized (lock) {
            try {
                // 锁内重新读取邮箱状态：调用方（手动/定时）可能在拿到锁之前就读取过邮箱实体，
                // 等待锁期间 uid_validity/last_uid 已被另一轮同步更新；若继续用旧值，
                // 会误判为"首次同步"从而触发不必要的全量重扫（清空本地副本 → 页面短暂无数据）。
                UserMailbox latest = mailboxMapper.selectById(mailboxId);
                if (latest == null) {
                    throw new BusinessException("邮箱不存在或已解绑");
                }
                box = latest;
                if (!isImapConfigured(box)) {
                    throw new BusinessException("该邮箱尚未配置 IMAP 连接信息，请先到邮箱绑定页完成配置");
                }

                markStatus(mailboxId, STATUS_SYNCING, null);

                ImapMailClient.MailConfig config = toConfig(box);
                long uidValidity = imapClient.uidValidity(config);
                // UIDVALIDITY 变化说明服务端 UID 已重新编号，历史 UID 全部失效 → 必须全量重扫
                boolean reset = full || box.getUidValidity() == null || box.getUidValidity() != uidValidity;
                if (reset) {
                    messageMapper.delete(new QueryWrapper<MailMessage>()
                            .eq("mailbox_id", mailboxId)
                            .eq("folder", FOLDER));
                    log.info("邮箱全量同步，清空本地副本 mailboxId={}, full={}, uidValidityChanged={}",
                            mailboxId, full, box.getUidValidity() != null && box.getUidValidity() != uidValidity);
                }

                long lastUid = box.getLastUid() == null ? 0L : box.getLastUid();
                long cursor = reset ? 1L : lastUid + 1;
                long maxUid = reset ? 0L : lastUid;
                int fetched = 0;
                // 本轮新增/更新的本地邮件 id：同步完成后交给分类模块异步处理
                List<Long> touchedMailIds = new ArrayList<>();

                while (true) {
                    List<ImapMailClient.SyncedMail> batch = imapClient.fetchSince(config, cursor, BATCH_SIZE);
                    if (batch.isEmpty()) {
                        break;
                    }
                    for (ImapMailClient.SyncedMail mail : batch) {
                        Long mailId = upsert(box, mail);
                        if (mailId != null) {
                            touchedMailIds.add(mailId);
                        }
                        fetched++;
                        if (mail.uid() > maxUid) {
                            maxUid = mail.uid();
                        }
                    }
                    if (batch.size() < BATCH_SIZE) {
                        break;
                    }
                    // 防御：若本批没有推进游标（理论上不会发生），直接结束，避免死循环
                    long nextCursor = maxUid + 1;
                    if (nextCursor <= cursor) {
                        break;
                    }
                    cursor = nextCursor;
                }

                LocalDateTime now = LocalDateTime.now();
                UpdateWrapper<UserMailbox> update = new UpdateWrapper<>();
                update.eq("id", mailboxId)
                        .set("uid_validity", uidValidity)
                        .set("last_uid", maxUid)
                        .set("sync_status", STATUS_SUCCESS)
                        .set("sync_error", null)
                        .set("last_sync_at", now)
                        .set("update_time", now);
                mailboxMapper.update(null, update);

                String mode = reset ? "FULL" : "INCREMENTAL";
                log.info("邮箱同步完成 mailboxId={}, mode={}, fetched={}, lastUid={}", mailboxId, mode, fetched, maxUid);

                // 同步成功后再触发分类（异步执行）：分类异常绝不能影响同步结果
                try {
                    eventPublisher.publishEvent(
                            new MailSyncedEvent(box.getUserId(), mailboxId, reset, touchedMailIds));
                } catch (Exception e) {
                    log.warn("发布邮件同步完成事件失败 mailboxId={}, error={}", mailboxId, e.getMessage());
                }

                return new SyncResult(mode, fetched, maxUid,
                        (reset ? "全量" : "增量") + "同步完成，本次入库 " + fetched + " 封邮件");
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                String message = friendlyMessage(e);
                markStatus(mailboxId, STATUS_FAILED, message);
                log.warn("邮箱同步失败 mailboxId={}, error={}", mailboxId, message);
                throw new BusinessException("邮件同步失败：" + message);
            }
            // 注意：不要在 finally 里移除锁对象——若移除时仍有线程在等这把锁，
            // 新来的线程会拿到一把新锁从而与等待者并发执行。锁对象数量上限即邮箱数量，常驻代价可忽略。
        }
    }

    /**
     * 幂等写入：按 (mailbox_id, folder, uid) 判断已存在则更新，否则插入。
     * <p>
     * 插入时若命中唯一索引（并发或上一轮中断重跑），回退为更新，保证不抛错也不重复。
     *
     * @return 本地邮件 id（写入失败返回 null）
     */
    private Long upsert(UserMailbox box, ImapMailClient.SyncedMail mail) {
        MailMessage existing = selectByUid(box.getId(), mail.uid());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime receivedAt = mail.sentAt() != null ? mail.sentAt() : now;
        // 正文加密存储；主题/摘要保持明文以支持搜索
        String bodyCipher = encryptor.encrypt(mail.body() == null ? "" : mail.body());

        if (existing == null) {
            MailMessage entity = new MailMessage();
            entity.setUserId(box.getUserId());
            entity.setMailboxId(box.getId());
            entity.setFolder(FOLDER);
            entity.setUid(mail.uid());
            entity.setSubject(cut(mail.subject(), 512));
            entity.setFromName(cut(mail.fromName(), 128));
            entity.setFromAddr(cut(mail.fromAddress(), 255));
            entity.setToAddr(cut(mail.to(), 1024));
            entity.setSentAt(mail.sentAt());
            entity.setReceivedAt(receivedAt);
            entity.setSnippet(cut(mail.snippet(), 500));
            entity.setBodyCipher(bodyCipher);
            entity.setHasAttachment(mail.hasAttachment() ? 1 : 0);
            entity.setAttachmentNames(cut(mail.attachmentNames(), 1024));
            entity.setSizeBytes(mail.size());
            entity.setIsRead(mail.seen() ? 1 : 0);
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            try {
                messageMapper.insert(entity);
                return entity.getId();
            } catch (DuplicateKeyException e) {
                existing = selectByUid(box.getId(), mail.uid());
                if (existing == null) {
                    throw e;
                }
            }
        }

        UpdateWrapper<MailMessage> update = new UpdateWrapper<>();
        update.eq("id", existing.getId())
                .set("subject", cut(mail.subject(), 512))
                .set("from_name", cut(mail.fromName(), 128))
                .set("from_addr", cut(mail.fromAddress(), 255))
                .set("to_addr", cut(mail.to(), 1024))
                .set("sent_at", mail.sentAt())
                .set("snippet", cut(mail.snippet(), 500))
                .set("body_cipher", bodyCipher)
                .set("has_attachment", mail.hasAttachment() ? 1 : 0)
                .set("attachment_names", cut(mail.attachmentNames(), 1024))
                .set("size_bytes", mail.size())
                .set("update_time", now);
        messageMapper.update(null, update);
        return existing.getId();
    }

    private MailMessage selectByUid(Long mailboxId, long uid) {
        QueryWrapper<MailMessage> wrapper = new QueryWrapper<>();
        wrapper.eq("mailbox_id", mailboxId).eq("folder", FOLDER).eq("uid", uid).last("limit 1");
        return messageMapper.selectOne(wrapper);
    }

    // ==================== 邮件查询 / 详情 / 删除 ====================

    /** 按邮箱分页查询本地邮件（关键词模糊匹配主题/摘要/发件人） */
    public PageResult<MailMessageVO> messages(Long mailboxId, String keyword, int page, int size) {
        Long me = currentUserId();
        requireOwnedMailbox(me, mailboxId);
        int pageNo = Math.max(page, 1);
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        QueryWrapper<MailMessage> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", me).eq("mailbox_id", mailboxId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("subject", kw)
                    .or().like("snippet", kw)
                    .or().like("from_addr", kw)
                    .or().like("from_name", kw));
        }
        wrapper.orderByDesc("received_at").orderByDesc("id");

        Page<MailMessage> result = messageMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
        List<MailMessageVO> records = result.getRecords().stream()
                .map(this::toListVO)
                .collect(Collectors.toList());
        return new PageResult<>(pageNo, pageSize, result.getTotal(), records);
    }

    /** 邮件详情：仅本人可看；正文出库解密；查看后标记本地已读（不回写服务端） */
    public MailMessageDetailVO detail(Long id) {
        Long me = currentUserId();
        MailMessage message = requireOwnedMessage(me, id);

        MailMessageDetailVO vo = new MailMessageDetailVO();
        vo.setId(message.getId());
        vo.setSubject(message.getSubject());
        vo.setFromName(message.getFromName());
        vo.setFromAddr(message.getFromAddr());
        vo.setToAddr(message.getToAddr());
        vo.setSentAt(message.getSentAt());
        vo.setReceivedAt(message.getReceivedAt());
        vo.setHasAttachment(message.getHasAttachment());
        vo.setIsRead(message.getIsRead());
        vo.setSizeBytes(message.getSizeBytes());
        vo.setBody(decryptBody(message.getBodyCipher()));
        vo.setAttachments(splitAttachmentNames(message.getAttachmentNames()));

        UserMailbox box = mailboxMapper.selectById(message.getMailboxId());
        vo.setMailboxEmail(box == null ? null : box.getEmail());

        if (!Integer.valueOf(1).equals(message.getIsRead())) {
            UpdateWrapper<MailMessage> update = new UpdateWrapper<>();
            update.eq("id", id).set("is_read", 1).set("update_time", LocalDateTime.now());
            messageMapper.update(null, update);
            vo.setIsRead(1);
        }
        return vo;
    }

    /** 附件文件名入库时按逗号拼接，详情接口拆回列表；空值返回空列表 */
    private List<String> splitAttachmentNames(String attachmentNames) {
        if (attachmentNames == null || attachmentNames.isBlank()) {
            return List.of();
        }
        return Arrays.stream(attachmentNames.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .collect(Collectors.toList());
    }

    /** 删除本地副本（不影响服务端邮件；下次全量同步会重新拉回） */
    public void deleteLocal(Long id) {
        Long me = currentUserId();
        requireOwnedMessage(me, id);
        messageMapper.deleteById(id);
    }

    // ==================== 私有辅助 ====================

    private Long currentUserId() {
        Long id = CurrentUserHolder.getUserId();
        if (id == null) {
            throw new BusinessException(401, "未登录");
        }
        return id;
    }

    /** 行级权限：邮箱必须属于当前用户，否则 403 */
    private UserMailbox requireOwnedMailbox(Long userId, Long mailboxId) {
        if (mailboxId == null) {
            throw new BusinessException("缺少邮箱标识");
        }
        UserMailbox box = mailboxMapper.selectById(mailboxId);
        if (box == null || !userId.equals(box.getUserId())) {
            throw new BusinessException(403, "无权访问该邮箱");
        }
        return box;
    }

    /** 行级权限：邮件必须属于当前用户，否则 403 */
    private MailMessage requireOwnedMessage(Long userId, Long id) {
        MailMessage message = id == null ? null : messageMapper.selectById(id);
        if (message == null || !userId.equals(message.getUserId())) {
            throw new BusinessException(403, "无权访问该邮件");
        }
        return message;
    }

    /** 是否已配置完整的 IMAP 连接信息（地址 + 密码） */
    private boolean isImapConfigured(UserMailbox box) {
        return !isBlank(box.getImapHost()) && !isBlank(box.getImapPasswordCipher());
    }

    /**
     * 用已保存的 IMAP 配置构造连接参数：密码从密文解密，仅在内存中使用。
     */
    private ImapMailClient.MailConfig toConfig(UserMailbox box) {
        String password = isBlank(box.getImapPasswordCipher()) ? "" : encryptor.decrypt(box.getImapPasswordCipher());
        String username = isBlank(box.getImapUsername()) ? box.getEmail() : box.getImapUsername();
        boolean ssl = box.getImapSsl() == null || box.getImapSsl() == 1;
        // 存量数据可能没有端口：按 SSL 开关回退到标准端口，避免 NPE
        int port = box.getImapPort() != null ? box.getImapPort() : (ssl ? 993 : 143);
        return new ImapMailClient.MailConfig(box.getImapHost(), port, ssl, username, password);
    }

    private long countMessages(Long userId, Long mailboxId) {
        Long count = messageMapper.selectCount(new QueryWrapper<MailMessage>()
                .eq("user_id", userId)
                .eq("mailbox_id", mailboxId));
        return count == null ? 0L : count;
    }

    private void markStatus(Long mailboxId, String status, String error) {
        UpdateWrapper<UserMailbox> update = new UpdateWrapper<>();
        update.eq("id", mailboxId)
                .set("sync_status", status)
                .set("sync_error", error == null ? null : cut(error, MAX_ERROR_LENGTH))
                .set("update_time", LocalDateTime.now());
        mailboxMapper.update(null, update);
    }

    private MailMessageVO toListVO(MailMessage message) {
        MailMessageVO vo = new MailMessageVO();
        vo.setId(message.getId());
        vo.setSubject(message.getSubject());
        vo.setFromName(message.getFromName());
        vo.setFromAddr(message.getFromAddr());
        vo.setSentAt(message.getSentAt());
        vo.setReceivedAt(message.getReceivedAt());
        vo.setSnippet(message.getSnippet());
        vo.setHasAttachment(message.getHasAttachment());
        vo.setIsRead(message.getIsRead());
        vo.setSizeBytes(message.getSizeBytes());
        return vo;
    }

    /** 正文解密：密钥被更换等异常时降级为提示文案，不影响详情其它字段 */
    private String decryptBody(String cipher) {
        if (cipher == null || cipher.isEmpty()) {
            return "";
        }
        try {
            return encryptor.decrypt(cipher);
        } catch (Exception e) {
            log.warn("邮件正文解密失败: {}", e.getMessage());
            return "（正文解密失败，可能是加密密钥已变更）";
        }
    }

    /** 按列宽截断，避免超长字段导致数据库报错 */
    private String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String friendlyMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
