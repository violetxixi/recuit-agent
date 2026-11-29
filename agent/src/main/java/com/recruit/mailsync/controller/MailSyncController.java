package com.recruit.mailsync.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.mailsync.dto.MailMessageDetailVO;
import com.recruit.mailsync.dto.MailMessageVO;
import com.recruit.mailsync.dto.SyncAccountVO;
import com.recruit.mailsync.dto.SyncResult;
import com.recruit.mailsync.service.MailSyncService;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 独立邮件同步接口（用户专属，Agent 不调用）。
 * 路径前缀（含 context-path）：/recruit/mail-sync
 * <p>
 * 全部需要登录（SecurityConfig 仅放行 /auth/** 与 /health）；
 * 用户身份统一从 JWT 解析（CurrentUserHolder），路径与请求体中都不接收 userId，
 * Service 层再做行级校验，确保只能访问自己的邮箱与邮件。
 */
@RestController
@RequestMapping("/mail-sync")
public class MailSyncController {

    private final MailSyncService service;
    private final AsyncTaskService taskService;

    public MailSyncController(MailSyncService service, AsyncTaskService taskService) {
        this.service = service;
        this.taskService = taskService;
    }

    /** 当前用户全部邮箱的同步状态（含本地邮件数），前端左侧列表使用 */
    @GetMapping("/accounts")
    public Result<List<SyncAccountVO>> accounts() {
        return Result.success(service.accounts());
    }

    /**
     * 手动同步指定邮箱。
     *
     * @param full true=全量重扫（清空本地副本后从 UID 1 重拉）；false（默认）=增量
     */
    @PostMapping("/accounts/{mailboxId}/sync")
    public Result<SyncResult> sync(@PathVariable Long mailboxId,
                                   @RequestParam(defaultValue = "false") boolean full) {
        return Result.success(service.sync(mailboxId, full));
    }

    /**
     * 手动同步（异步）：立即返回 taskId，用 GET /tasks/{id} 查询进度与结果。
     * 全量同步可能持续数十秒，推荐使用本接口避免 HTTP 超时。
     */
    @PostMapping("/accounts/{mailboxId}/sync-task")
    public Result<AsyncTaskVO> syncTask(@PathVariable Long mailboxId,
                                        @RequestParam(defaultValue = "false") boolean full) {
        return Result.success(taskService.submit(AsyncTaskType.MAIL_SYNC, mailboxId,
                full ? "邮箱全量同步" : "邮箱增量同步",
                () -> service.sync(mailboxId, full)));
    }

    /** 按邮箱分页查询本地邮件（关键词模糊匹配主题/摘要/发件人） */
    @GetMapping("/accounts/{mailboxId}/messages")
    public Result<PageResult<MailMessageVO>> messages(@PathVariable Long mailboxId,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.messages(mailboxId, keyword, page, size));
    }

    /** 邮件详情（正文解密返回），仅本人可见 */
    @GetMapping("/messages/{id}")
    public Result<MailMessageDetailVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 删除本地副本（不影响服务端邮件） */
    @DeleteMapping("/messages/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.deleteLocal(id);
        return Result.success();
    }
}
