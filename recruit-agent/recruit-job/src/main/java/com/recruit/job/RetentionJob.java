package com.recruit.job;

import com.recruit.app.service.RetentionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 数据留存清理：每日 03:10 执行一次（按 config 的保留月数）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RetentionJob {

    private final RetentionService retentionService;

    @Scheduled(cron = "0 10 3 * * ?")
    public void run() {
        try {
            var result = retentionService.purge(false);
            log.info("留存清理任务完成: {}", result);
        } catch (Exception e) {
            log.warn("留存清理任务失败: {}", e.getMessage());
        }
    }
}
