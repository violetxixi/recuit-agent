package com.recruit.mailsync.event;

import java.util.List;

/**
 * 邮件同步完成事件：由 {@code MailSyncService} 在同步成功后发布。
 * <p>
 * 只携带"事实"（谁、哪个邮箱、是否全量、本轮邮件 id），不引用分类模块的任何类型，
 * 保持同步模块与分类模块的单向依赖（分类模块监听事件，同步模块不感知分类）。
 */
public class MailSyncedEvent {

    private final Long userId;
    private final Long mailboxId;
    /** true=全量重扫（本地副本已清空，旧分类记录需一并清理） */
    private final boolean reset;
    /** 本轮新增/更新的本地邮件 id */
    private final List<Long> mailIds;

    public MailSyncedEvent(Long userId, Long mailboxId, boolean reset, List<Long> mailIds) {
        this.userId = userId;
        this.mailboxId = mailboxId;
        this.reset = reset;
        this.mailIds = mailIds;
    }

    public Long getUserId() { return userId; }

    public Long getMailboxId() { return mailboxId; }

    public boolean isReset() { return reset; }

    public List<Long> getMailIds() { return mailIds; }
}
