package com.recruit.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.app.service.MailSyncService;
import com.recruit.domain.entity.MailAccount;
import com.recruit.infra.mapper.MailAccountMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 邮件定时同步：每 5 分钟拉取启用账户，单账户失败隔离。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MailSyncJob {

    private final MailAccountMapper mailAccountMapper;
    private final MailSyncService mailSyncService;

    @Scheduled(cron = "0 */5 * * * ?")
    public void run() {
        List<MailAccount> accounts = mailAccountMapper.selectList(new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getDelFlag, "0")
                .eq(MailAccount::getStatus, "ENABLED")
                .orderByAsc(MailAccount::getId)
                .last("LIMIT 20"));
        for (MailAccount account : accounts) {
            try {
                int fetched = mailSyncService.syncNow(account.getId());
                if (fetched > 0) {
                    log.info("定时同步账户 {} 新增 {} 封邮件", account.getId(), fetched);
                }
            } catch (Exception e) {
                log.warn("定时同步账户 {} 失败: {}", account.getId(), e.getMessage());
            }
        }
    }
}
