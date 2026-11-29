package com.recruit.mailbox.controller;

import com.recruit.common.Result;
import com.recruit.mailbox.service.ImapMailClient;
import com.recruit.mailbox.tool.MailboxTools;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 聊天页邮件卡片使用的只读 IMAP 接口。
 * <p>
 * 与「邮件同步」模块（/mail-sync，读本地缓存）不同，这里直接读取当前用户默认邮箱的实时邮件，
 * 用于：
 * <ul>
 *   <li>批量补齐卡片摘要（正文片段）；</li>
 *   <li>点击卡片时查看邮件详情。</li>
 * </ul>
 * 全程 IMAP READ_ONLY，不会把邮件标记为已读；邮箱身份取自 JWT，不接收 userId。
 */
@RestController
@RequestMapping("/mailbox/mails")
public class MailboxMailController {

    /** 单次最多补齐的摘要数量，避免一次请求打开过多邮件 */
    private static final int MAX_BRIEF_COUNT = 50;

    private final MailboxTools mailboxTools;

    public MailboxMailController(MailboxTools mailboxTools) {
        this.mailboxTools = mailboxTools;
    }

    /**
     * 批量获取邮件摘要（含正文片段）。
     *
     * @param numbers 逗号分隔的邮件序号，如 {@code 107,106,105}
     */
    @GetMapping("/briefs")
    public Result<List<ImapMailClient.MailBrief>> briefs(@RequestParam(required = false) String numbers) {
        List<Integer> parsed = parseNumbers(numbers);
        if (parsed.isEmpty()) {
            return Result.success(List.of());
        }
        return Result.success(mailboxTools.briefs(parsed));
    }

    /** 查看指定序号的邮件详情（正文 + 附件名） */
    @GetMapping("/{messageNumber}")
    public Result<ImapMailClient.MailDetail> detail(@PathVariable int messageNumber) {
        return Result.success(mailboxTools.detail(messageNumber));
    }

    /** 解析逗号分隔序号：去重、忽略非法值、限制单次数量 */
    private List<Integer> parseNumbers(String numbers) {
        if (numbers == null || numbers.isBlank()) {
            return List.of();
        }
        LinkedHashSet<Integer> unique = new LinkedHashSet<>();
        for (String part : numbers.split(",")) {
            try {
                int value = Integer.parseInt(part.trim());
                if (value > 0) {
                    unique.add(value);
                }
            } catch (NumberFormatException ignored) {
                // 非法序号直接跳过
            }
            if (unique.size() >= MAX_BRIEF_COUNT) {
                break;
            }
        }
        return new ArrayList<>(unique);
    }
}
