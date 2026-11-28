package com.recruit.conversation.controller;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import com.recruit.conversation.dto.ConversationCreateRequest;
import com.recruit.conversation.dto.ConversationUpdateRequest;
import com.recruit.conversation.dto.MessageAppendRequest;
import com.recruit.conversation.dto.MessageUpdateRequest;
import com.recruit.conversation.dto.MessageVO;
import com.recruit.conversation.dto.PageResult;
import com.recruit.conversation.dto.SessionDetailVO;
import com.recruit.conversation.dto.SessionVO;
import com.recruit.conversation.service.ConversationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对话数据接口。
 * 路径前缀（含 context-path）：/recruit/conversations
 * <p>
 * 权限：全部需要登录；用户 id 一律取 JWT，不接受前端传入，避免越权查询他人对话。
 * 所有写操作最终都经由 {@link ConversationService}，Controller 不直接接触 Mapper。
 */
@RestController
@RequestMapping("/conversations")
public class ConversationController {

    private final ConversationService service;

    public ConversationController(ConversationService service) {
        this.service = service;
    }

    /** 新增会话（可附带第一条用户消息） */
    @PostMapping
    public Result<SessionVO> create(@Valid @RequestBody ConversationCreateRequest request) {
        return Result.success(service.create(request));
    }

    /**
     * 分页查询当前用户的会话列表。
     *
     * @param startTime/endTime 支持 yyyy-MM-dd 或 yyyy-MM-dd HH:mm:ss
     */
    @GetMapping
    public Result<PageResult<SessionVO>> list(
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return Result.success(service.listByUser(userId, page, size, status, startTime, endTime));
    }

    /** 会话详情（含全部消息） */
    @GetMapping("/{id}")
    public Result<SessionDetailVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 更新会话标题/状态 */
    @PutMapping("/{id}")
    public Result<SessionVO> update(@PathVariable Long id,
                                    @Valid @RequestBody ConversationUpdateRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除会话及其消息 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** 分页查询会话内消息 */
    @GetMapping("/{id}/messages")
    public Result<PageResult<MessageVO>> listMessages(
            @PathVariable Long id,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "20") int size) {
        return Result.success(service.listMessages(id, page, size));
    }

    /** 追加消息 */
    @PostMapping("/{id}/messages")
    public Result<MessageVO> appendMessage(@PathVariable Long id,
                                           @Valid @RequestBody MessageAppendRequest request) {
        return Result.success(service.appendMessage(id, request));
    }

    /** 更新消息内容 */
    @PutMapping("/{id}/messages/{messageId}")
    public Result<MessageVO> updateMessage(@PathVariable Long id,
                                           @PathVariable Long messageId,
                                           @Valid @RequestBody MessageUpdateRequest request) {
        return Result.success(service.updateMessage(id, messageId, request));
    }

    /** 删除单条消息 */
    @DeleteMapping("/{id}/messages/{messageId}")
    public Result<Void> deleteMessage(@PathVariable Long id, @PathVariable Long messageId) {
        service.deleteMessage(id, messageId);
        return Result.success();
    }
}
