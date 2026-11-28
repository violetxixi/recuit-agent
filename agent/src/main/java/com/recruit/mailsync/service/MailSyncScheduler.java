package com.recruit.mailsync.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 邮件定时增量同步调度器。
 * <p>
 * 默认每 15 分钟（900_000ms）跑一轮：遍历所有已配置 IMAP 且已验证的邮箱，逐个做增量同步。
 * 使用 fixedDelay（上一轮结束后再计时），避免多轮叠加；单邮箱失败不影响其它邮箱。
 * <p>
 * 注意：本调度器只写 mail_message 本地镜像，与 Agent 的实时 IMAP 读取完全隔离。
 */
@Component
public class MailSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(MailSyncScheduler.class);

    /** 启动后延迟 60 秒再跑第一轮，给应用初始化留出时间 */
    private static final long INITIAL_DELAY_MS = 60_000L;

    private final UserMailboxMapper mailboxMapper;
    private final MailSyncService syncService;

    public MailSyncScheduler(UserMailboxMapper mailboxMapper, MailSyncService syncService) {
        this.mailboxMapper = mailboxMapper;
        this.syncService = syncService;
    }

    /** 每 15 分钟执行一次增量同步 */
    @Scheduled(initialDelay = INITIAL_DELAY_MS, fixedDelay = 900_000L)
    public void incrementalSync() {
        List<UserMailbox> boxes;
        try {
            QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
            wrapper.eq("verified", 1).isNotNull("imap_host").ne("imap_host", "");
            boxes = mailboxMapper.selectList(wrapper);
        } catch (Exception e) {
            log.warn("定时同步读取邮箱列表失败: {}", e.getMessage());
            return;
        }
        if (boxes.isEmpty()) {
            return;
        }
        log.debug("开始定时邮件增量同步，待处理邮箱数={}", boxes.size());
        for (UserMailbox box : boxes) {
            try {
                syncService.syncForScheduler(box.getId());
            } catch (Exception e) {
                // syncForScheduler 内部已捕获，这里只是兜底，保证单个邮箱异常不中断整轮
                log.warn("定时同步邮箱异常 mailboxId={}, error={}", box.getId(), e.getMessage());
            }
        }
    }
}
