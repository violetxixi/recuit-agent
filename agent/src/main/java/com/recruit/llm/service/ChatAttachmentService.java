package com.recruit.llm.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.llm.dto.ChatAttachmentVO;
import com.recruit.llm.entity.ChatAttachment;
import com.recruit.llm.mapper.ChatAttachmentMapper;
import com.recruit.resume.service.ResumeFileStorage;
import com.recruit.resume.support.DocumentTextExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 聊天附件：文件文本抽取、存储，以及注入对话上下文。
 */
@Service
public class ChatAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(ChatAttachmentService.class);

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final int MAX_STORED_CHARS = 100_000;
    private static final int MAX_PER_FILE_CHARS = 8_000;
    private static final int MAX_TOTAL_CHARS = 20_000;
    private static final List<String> SUPPORTED_EXTENSIONS = List.of("pdf", "doc", "docx", "txt", "md");

    private final ChatAttachmentMapper mapper;
    private final DocumentTextExtractor textExtractor;

    public ChatAttachmentService(ChatAttachmentMapper mapper, DocumentTextExtractor textExtractor) {
        this.mapper = mapper;
        this.textExtractor = textExtractor;
    }

    public ChatAttachmentVO upload(MultipartFile file) {
        Long userId = requireUserId();
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的附件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException("附件不能超过 10MB");
        }
        String fileName = StringUtils.hasText(file.getOriginalFilename())
                ? file.getOriginalFilename().trim() : "附件";
        String ext = ResumeFileStorage.extensionOf(fileName).toLowerCase(Locale.ROOT);
        if (!SUPPORTED_EXTENSIONS.contains(ext)) {
            throw new BusinessException("附件仅支持 pdf / doc / docx / txt / md");
        }
        String text;
        try {
            text = textExtractor.extract(ext, file.getBytes()).trim();
        } catch (IOException e) {
            throw new BusinessException("附件读取失败，请重新上传");
        } catch (DocumentTextExtractor.DocumentExtractException e) {
            throw new BusinessException(e.getMessage());
        }
        if (!StringUtils.hasText(text)) {
            throw new BusinessException("附件未提取到可读文本");
        }
        if (text.length() > MAX_STORED_CHARS) {
            text = text.substring(0, MAX_STORED_CHARS);
        }

        ChatAttachment attachment = new ChatAttachment();
        attachment.setUserId(userId);
        attachment.setFileName(fileName);
        attachment.setFileType(ext);
        attachment.setFileSize(file.getSize());
        attachment.setContentText(text);
        attachment.setCreateTime(LocalDateTime.now());
        mapper.insert(attachment);
        log.info("聊天附件上传 userId={}, id={}, name={}, size={}", userId, attachment.getId(), fileName, file.getSize());

        ChatAttachmentVO vo = new ChatAttachmentVO();
        vo.setId(attachment.getId());
        vo.setFileName(fileName);
        vo.setFileType(ext);
        vo.setFileSize(file.getSize());
        vo.setPreview(preview(text));
        return vo;
    }

    public void delete(Long id) {
        Long userId = requireUserId();
        mapper.delete(new QueryWrapper<ChatAttachment>().eq("id", id).eq("user_id", userId));
    }

    /**
     * 查询当前用户最近的聊天附件（按上传时间倒序）。
     * <p>
     * 供 Agent「附件读取」工具使用：只返回附件元信息，正文按需再读，避免把大段文本
     * 一次性塞进模型上下文。
     *
     * @param keyword 文件名关键词，空表示不过滤
     * @param limit   最多返回条数，内部收敛到 1~50
     */
    public List<ChatAttachment> listRecent(String keyword, int limit) {
        Long userId = requireUserId();
        int size = Math.max(1, Math.min(limit, 50));
        QueryWrapper<ChatAttachment> wrapper = new QueryWrapper<ChatAttachment>()
                .eq("user_id", userId)
                .orderByDesc("create_time")
                .orderByDesc("id")
                .last("LIMIT " + size);
        if (StringUtils.hasText(keyword)) {
            wrapper.like("file_name", keyword.trim());
        }
        return mapper.selectList(wrapper);
    }

    /**
     * 按 id 读取当前用户的附件实体。
     * <p>
     * 附件按用户严格隔离：不存在或属于他人时统一返回可读业务异常，不泄露附件是否存在。
     */
    public ChatAttachment getOwned(Long id) {
        if (id == null || id < 1) {
            throw new BusinessException("附件 id 必须为正整数，可先调用 listChatAttachments 获取");
        }
        Long userId = requireUserId();
        ChatAttachment attachment = mapper.selectOne(new QueryWrapper<ChatAttachment>()
                .eq("id", id).eq("user_id", userId));
        if (attachment == null) {
            throw new BusinessException("附件不存在或无权访问");
        }
        return attachment;
    }

    /** 内容摘要（列表展示用）：压缩空白并截断 120 字 */
    public String summary(String text) {
        return text == null ? "" : preview(text);
    }

    /**
     * 构建注入提示词：displaySuffix 用于落库的用户消息展示，effectivePrefix 用于模型。
     */
    public AttachmentContext buildContext(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return AttachmentContext.empty();
        }
        Long userId = requireUserId();
        List<ChatAttachment> attachments = mapper.selectList(new QueryWrapper<ChatAttachment>()
                .in("id", ids).eq("user_id", userId));
        if (attachments.isEmpty()) {
            return AttachmentContext.empty();
        }
        Map<Long, ChatAttachment> byId = new HashMap<>();
        for (ChatAttachment item : attachments) {
            byId.put(item.getId(), item);
        }
        List<String> names = new ArrayList<>();
        StringBuilder prefix = new StringBuilder();
        int total = 0;
        for (Long id : ids) {
            ChatAttachment item = byId.get(id);
            if (item == null) {
                continue;
            }
            names.add(item.getFileName());
            if (total >= MAX_TOTAL_CHARS) {
                continue;
            }
            String text = item.getContentText() == null ? "" : item.getContentText().trim();
            if (text.length() > MAX_PER_FILE_CHARS) {
                text = text.substring(0, MAX_PER_FILE_CHARS);
            }
            int remain = MAX_TOTAL_CHARS - total;
            if (text.length() > remain) {
                text = text.substring(0, remain);
            }
            prefix.append("【附件：").append(item.getFileName()).append("】\n")
                    .append(text).append("\n\n");
            total += text.length();
        }
        if (names.isEmpty()) {
            return AttachmentContext.empty();
        }
        String displaySuffix = "\n\n[附件：" + String.join("、", names) + "]";
        String effectivePrefix = "以下是用户上传的附件内容，请结合附件回答用户问题：\n\n"
                + prefix + "用户问题：";
        return new AttachmentContext(displaySuffix, effectivePrefix, names.size());
    }

    private Long requireUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }

    private String preview(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
    }

    public record AttachmentContext(String displaySuffix, String effectivePrefix, int count) {
        static AttachmentContext empty() {
            return new AttachmentContext("", "", 0);
        }
    }
}
