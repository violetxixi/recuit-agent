package com.recruit.llm.tool;

import com.recruit.llm.entity.ChatAttachment;
import com.recruit.llm.service.ChatAttachmentService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供聊天 Agent 调用的「聊天附件读取」工具集（LangChain4j {@link Tool} 规范）。
 * <p>
 * 解决的问题：附件上传后，正文只会在当轮消息里拼进提示词（{@code ChatAttachmentService#buildContext}），
 * 模型手里没有任何可调用的文件工具，因此无法主动读取、无法再次引用历史附件，也读不完超长文档。
 * 本工具把附件能力补成"列表 → 按需分段读取"两个只读工具：
 * <ul>
 *   <li>{@code listChatAttachments}：查当前用户最近上传的附件，返回 id/文件名/类型/大小/时间/摘要；</li>
 *   <li>{@code readChatAttachment}：按 id 读取抽取文本，支持 offset/maxChars 分段，返回 nextOffset
 *       便于模型继续读取长文档。</li>
 * </ul>
 * 附件数据由 {@link ChatAttachmentService} 按当前登录用户隔离，工具不接收 userId，避免越权。
 * 返回值协议与其他工具一致：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * tool_code（方法名）与 agent_tool 表播种数据严格一致：
 * listChatAttachments / readChatAttachment。
 */
@Component
public class ChatAttachmentTools {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;
    /** 单次读取默认/最大字符数：控制单轮上下文体积，长文档由模型分段读取 */
    private static final int DEFAULT_READ_CHARS = 8_000;
    private static final int MAX_READ_CHARS = 12_000;

    private static final int READ_TIMEOUT_SECONDS = 10;
    private static final int READ_ATTEMPTS = 2;

    private final ChatAttachmentService attachmentService;
    private final AgentToolExecutor executor;

    public ChatAttachmentTools(ChatAttachmentService attachmentService, AgentToolExecutor executor) {
        this.attachmentService = attachmentService;
        this.executor = executor;
    }

    /**
     * 查询当前用户在会话中上传过的附件列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「我刚才上传了哪些附件？」→ keyword=null</li>
     *   <li>「我上传的那个 PDF 叫什么？」→ keyword=pdf</li>
     * </ul>
     */
    @Tool(name = "listChatAttachments", value = "查询当前用户在会话中上传过的聊天附件（按上传时间倒序），"
            + "返回附件 id、文件名、类型、大小、上传时间与内容摘要。需要附件 id 才能读取正文，"
            + "用户提到附件但没给 id 时先调用本工具。")
    public String listChatAttachments(
            @P("按文件名过滤的关键词；留空表示不过滤") String keyword,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listChatAttachments", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            List<ChatAttachment> items = attachmentService.listRecent(keyword, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (ChatAttachment item : items) {
                records.add(brief(item));
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 按附件 id 读取抽取后的文本。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「总结一下附件 12 的内容」→ attachmentId=12</li>
     *   <li>长文档分段：「继续读剩下的部分」→ 用上次返回的 nextOffset 作为 offset</li>
     * </ul>
     */
    @Tool(name = "readChatAttachment", value = "按附件 id 读取聊天附件的抽取文本（只读）。支持 offset/maxChars 分段读取："
            + "返回 totalChars、returnedChars、hasMore、nextOffset 与 content；"
            + "hasMore=true 时可用 nextOffset 继续读取后续内容。")
    public String readChatAttachment(
            @P("附件 id（来自 listChatAttachments 返回的 id）") Long attachmentId,
            @P("起始字符位置，从 0 开始；留空表示从头读取") Integer offset,
            @P("本次最多返回字符数，默认 8000，最大 12000") Integer maxChars) {
        return executor.execute("readChatAttachment", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            ChatAttachment item = attachmentService.getOwned(attachmentId);
            String text = item.getContentText() == null ? "" : item.getContentText();
            int total = text.length();
            int start = offset == null || offset < 0 ? 0 : Math.min(offset, total);
            int size = maxChars == null || maxChars <= 0
                    ? DEFAULT_READ_CHARS : Math.min(maxChars, MAX_READ_CHARS);
            int end = Math.min(total, start + size);

            Map<String, Object> data = brief(item);
            data.put("totalChars", total);
            data.put("offset", start);
            data.put("returnedChars", end - start);
            data.put("hasMore", end < total);
            data.put("nextOffset", end < total ? end : null);
            data.put("content", text.substring(start, end));
            return data;
        });
    }

    // ==================== 内部辅助 ====================

    /** 列表/读取共用的元信息：不返回完整正文，避免列表响应过大 */
    private Map<String, Object> brief(ChatAttachment item) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", item.getId());
        data.put("fileName", item.getFileName());
        data.put("fileType", item.getFileType());
        data.put("fileSize", item.getFileSize());
        data.put("createTime", text(item.getCreateTime()));
        data.put("summary", attachmentService.summary(item.getContentText()));
        return data;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
