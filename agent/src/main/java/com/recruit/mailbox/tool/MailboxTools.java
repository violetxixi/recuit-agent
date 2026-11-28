package com.recruit.mailbox.tool;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.llm.service.AesEncryptor;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.mailbox.service.ImapMailClient;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供 Agent 调用的邮箱工具集（LangChain4j {@link Tool} 规范）。
 * <p>
 * 工具使用的邮箱账号 = <b>当前登录用户</b>的绑定邮箱 + IMAP 配置（不接收 userId 参数，避免越权）。
 * 所有工具方法统一返回 JSON 字符串：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 异常不会抛给模型：未绑定邮箱、未配置 IMAP、认证失败、网络超时等都会转成结构化错误，
 * 便于模型向用户解释原因而不是直接崩溃。
 * <p>
 * tool_code（方法名）与数据库 agent_tool 表、工具分类页面保持严格一致：
 * listMails / searchMails / getMailDetail / markMailRead / markMailUnread。
 */
@Component
public class MailboxTools {

    private static final Logger log = LoggerFactory.getLogger(MailboxTools.class);

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;

    private final UserMailboxMapper mailboxMapper;
    private final AesEncryptor encryptor;
    private final ImapMailClient imapClient;
    private final ObjectMapper objectMapper;

    public MailboxTools(UserMailboxMapper mailboxMapper, AesEncryptor encryptor,
                        ImapMailClient imapClient, ObjectMapper objectMapper) {
        this.mailboxMapper = mailboxMapper;
        this.encryptor = encryptor;
        this.imapClient = imapClient;
        this.objectMapper = objectMapper;
    }

    // ==================== Agent 工具方法 ====================

    /**
     * 查询收件箱邮件列表（按时间倒序）。
     */
    @Tool(name = "listMails", value = "查询当前登录用户邮箱收件箱中的邮件列表，按时间倒序返回邮件摘要"
            + "（序号、主题、发件人、时间、是否已读）；支持分页。")
    public String listMails(
            @P("最多返回的邮件数量，默认 10，最大 50") Integer limit,
            @P("跳过最新邮件的条数，用于分页，默认 0") Integer offset) {
        return execute(() -> {
            ImapMailClient.MailConfig config = resolveConfig();
            List<ImapMailClient.MailSummary> mails = imapClient.list(
                    config, null, null, null, null, normalizeLimit(limit), normalizeOffset(offset));
            return page(mails);
        });
    }

    /**
     * 按关键词 / 发件人 / 时间范围筛选邮件。
     */
    @Tool(name = "searchMails", value = "按关键词（匹配主题或正文）、发件人关键字、起始日期和结束日期筛选邮件，"
            + "日期格式 yyyy-MM-dd，所有条件可组合使用，返回时间倒序的邮件摘要。")
    public String searchMails(
            @P("关键词，匹配邮件主题或正文；可为空") String keyword,
            @P("发件人关键字（姓名或邮箱的一部分）；可为空") String from,
            @P("起始日期，格式 yyyy-MM-dd，按收件时间筛选；可为空") String startDate,
            @P("结束日期，格式 yyyy-MM-dd（含当天）；可为空") String endDate,
            @P("最多返回的邮件数量，默认 10，最大 50") Integer limit) {
        return execute(() -> {
            // 先校验入参（日期），再做 IO，避免无谓的 IMAP 连接
            LocalDate start = parseDate(startDate, "起始日期");
            LocalDate end = parseDate(endDate, "结束日期");
            if (start != null && end != null && start.isAfter(end)) {
                throw new BusinessException("起始日期不能晚于结束日期");
            }
            ImapMailClient.MailConfig config = resolveConfig();
            List<ImapMailClient.MailSummary> mails = imapClient.list(
                    config, keyword, from, start, end, normalizeLimit(limit), 0);
            return page(mails);
        });
    }

    /**
     * 查看指定邮件完整内容。
     */
    @Tool(name = "getMailDetail", value = "查看收件箱中指定序号邮件的完整内容，包括主题、收发件人、时间、正文和附件名。")
    public String getMailDetail(
            @P("邮件序号（来自 listMails/searchMails 返回的 messageNumber）") Integer messageNumber) {
        return execute(() -> {
            int number = requireMessageNumber(messageNumber);
            ImapMailClient.MailConfig config = resolveConfig();
            return imapClient.detail(config, number);
        });
    }

    /**
     * 标记邮件为已读。
     */
    @Tool(name = "markMailRead", value = "将收件箱中指定序号的邮件标记为已读。")
    public String markMailRead(
            @P("邮件序号（来自 listMails/searchMails 返回的 messageNumber）") Integer messageNumber) {
        return mark(messageNumber, true);
    }

    /**
     * 标记邮件为未读。
     */
    @Tool(name = "markMailUnread", value = "将收件箱中指定序号的邮件标记为未读。")
    public String markMailUnread(
            @P("邮件序号（来自 listMails/searchMails 返回的 messageNumber）") Integer messageNumber) {
        return mark(messageNumber, false);
    }

    // ==================== 内部实现 ====================

    /** 标记已读/未读的共用逻辑 */
    private String mark(Integer messageNumber, boolean seen) {
        return execute(() -> {
            int number = requireMessageNumber(messageNumber);
            ImapMailClient.MailConfig config = resolveConfig();
            imapClient.markSeen(config, number, seen);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("messageNumber", number);
            data.put("seen", seen);
            return data;
        });
    }

    /** 解析当前用户 IMAP 配置；缺失项直接抛业务异常（由 execute 转成结构化错误） */
    private ImapMailClient.MailConfig resolveConfig() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录，无法访问用户邮箱");
        }
        QueryWrapper<UserMailbox> wrapper = new QueryWrapper<>();
        // 多邮箱：只使用默认邮箱；无默认（历史数据/未设置）时回退最早绑定的一条
        wrapper.eq("user_id", userId).orderByDesc("is_default").orderByAsc("id").last("limit 1");
        UserMailbox box = mailboxMapper.selectOne(wrapper);
        if (box == null) {
            throw new BusinessException("当前用户尚未绑定邮箱，请先在「邮箱绑定」页面完成绑定");
        }
        if (box.getImapHost() == null || box.getImapHost().isBlank()) {
            throw new BusinessException("当前用户尚未配置 IMAP 连接信息，请先在「邮箱绑定」页面完善 IMAP 配置");
        }
        String password = encryptor.decrypt(box.getImapPasswordCipher());
        if (password == null || password.isBlank()) {
            throw new BusinessException("IMAP 密码/授权码未配置，请先在「邮箱绑定」页面重新保存 IMAP 配置");
        }
        boolean ssl = box.getImapSsl() == null || box.getImapSsl() == 1;
        int port = box.getImapPort() == null ? (ssl ? 993 : 143) : box.getImapPort();
        String username = box.getImapUsername() == null || box.getImapUsername().isBlank()
                ? box.getEmail() : box.getImapUsername();
        return new ImapMailClient.MailConfig(box.getImapHost(), port, ssl, username, password);
    }

    private Map<String, Object> page(List<ImapMailClient.MailSummary> mails) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("count", mails.size());
        data.put("mails", mails);
        return data;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) return DEFAULT_LIMIT;
        return Math.min(limit, MAX_LIMIT);
    }

    private int normalizeOffset(Integer offset) {
        return offset == null || offset < 0 ? 0 : offset;
    }

    private int requireMessageNumber(Integer messageNumber) {
        if (messageNumber == null || messageNumber < 1) {
            throw new BusinessException("邮件序号必须为正整数，可先调用 listMails / searchMails 获取");
        }
        return messageNumber;
    }

    private LocalDate parseDate(String value, String fieldName) {
        if (value == null || value.isBlank()) return null;
        String text = value.trim();
        // 兼容 yyyy-MM-ddTHH:mm:ss / yyyy-MM-dd HH:mm:ss，统一取日期部分
        if (text.length() > 10) {
            text = text.substring(0, 10);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException(fieldName + "格式不正确，应为 yyyy-MM-dd");
        }
    }

    /** 统一的异常 → 结构化 JSON 包装 */
    private String execute(MailAction action) {
        try {
            return toJson(true, action.run(), null);
        } catch (BusinessException e) {
            return toJson(false, null, e.getMessage());
        } catch (AuthenticationFailedException e) {
            return toJson(false, null, "IMAP 认证失败：请检查邮箱账号/授权码，并确认邮箱已开启 IMAP 服务");
        } catch (MessagingException e) {
            log.warn("邮箱工具 IMAP 调用失败: {}", e.getMessage());
            return toJson(false, null, "IMAP 操作失败：" + friendlyMessage(e));
        } catch (Exception e) {
            log.error("邮箱工具执行异常", e);
            return toJson(false, null, "邮件操作失败：" + friendlyMessage(e));
        }
    }

    private String toJson(boolean success, Object data, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", success);
        if (success) {
            body.put("data", data);
        } else {
            body.put("message", message);
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            log.error("邮箱工具结果序列化失败", e);
            return "{\"success\":false,\"message\":\"结果序列化失败\"}";
        }
    }

    private String friendlyMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    /** 允许抛受检异常的 Supplier，供 execute 统一包裹 */
    @FunctionalInterface
    private interface MailAction {
        Object run() throws Exception;
    }
}
