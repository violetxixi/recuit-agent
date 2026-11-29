package com.recruit.resume.tool;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.mailclassify.service.MailResumeImportService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「邮件附件简历入库」工具（LangChain4j {@link Tool} 规范）。
 * <p>
 * 与自动入库链路的关系：
 * <ul>
 *   <li>自动：分类判定为简历后由 {@link MailResumeImportService#triggerAsync} 异步触发；</li>
 *   <li>手动：用户/Agent 通过本工具对已判定为简历的邮件重新触发一次导入，用于补录与回溯。</li>
 * </ul>
 * 写操作：会落盘附件并生成简历记录，因此超时 120 秒、只尝试 1 次（避免重复落盘）。
 * 数据严格按当前登录用户隔离，不接收 userId 参数。
 */
@Component
public class ResumeImportTools {

    /** IMAP 回源下载 + 解析：单文件通常数秒，超时放宽到 120s */
    private static final int IMPORT_TIMEOUT_SECONDS = 120;
    /** 写操作不重试：超时后无法确认是否已入库，重试可能重复落盘 */
    private static final int WRITE_ATTEMPTS = 1;

    private final MailResumeImportService importService;
    private final AgentToolExecutor executor;

    public ResumeImportTools(MailResumeImportService importService, AgentToolExecutor executor) {
        this.importService = importService;
        this.executor = executor;
    }

    /**
     * 把指定邮件的简历附件导入简历库。
     * <p>
     * 使用示例：「把第 3 封邮件的简历附件入库」→ mailId 来自 listMailboxMails。
     */
    @Tool(name = "importResumeFromMail", value = "把指定邮件的简历附件导入简历库（下载附件 → 落盘 → 解析 → 生成简历记录），"
            + "返回导入状态（IMPORTED/SKIPPED/FAILED）与生成的简历 id。仅对已被分类判定为简历的邮件生效；"
            + "同一封邮件重复导入是幂等的，不会重复生成简历。这是写操作：调用前必须先向用户确认邮件 mailId。")
    public String importResumeFromMail(
            @P("邮件 id（来自 listMailboxMails 返回的 mailId）") Long mailId) {
        return executor.execute("importResumeFromMail", "importResumeFromMail:" + mailId,
                IMPORT_TIMEOUT_SECONDS, WRITE_ATTEMPTS, () -> {
            if (mailId == null || mailId < 1) {
                throw new BusinessException("邮件 id 必须为正整数，可先调用 listMailboxMails 获取");
            }
            String status = importService.importForMail(CurrentUserHolder.getUserId(), mailId);
            if (status == null) {
                throw new BusinessException("该邮件尚未被判定为简历或不属于当前用户，请先调用 classifyMail 完成分类");
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("mailId", mailId);
            data.put("importStatus", status);
            data.put("imported", MailResumeImportService.STATUS_IMPORTED.equals(status));
            return data;
        });
    }
}
