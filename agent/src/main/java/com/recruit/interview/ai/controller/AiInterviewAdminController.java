package com.recruit.interview.ai.controller;

import com.recruit.common.Result;
import com.recruit.interview.ai.dto.AiInterviewVO;
import com.recruit.interview.ai.service.AiInterviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 面试管理接口（需登录，招聘方使用）。
 * <p>
 * 路径前缀（含 context-path）：/recruit/interviews/{invitationId}/ai-interview
 * 所有接口身份取自 JWT，服务层按 user_id 做行级校验，ROOT 也不能跨用户访问。
 * 候选人的免登录面试接口见 {@link AiInterviewPublicController}。
 */
@RestController
@RequestMapping("/interviews/{invitationId}/ai-interview")
public class AiInterviewAdminController {

    private final AiInterviewService aiInterviewService;

    public AiInterviewAdminController(AiInterviewService aiInterviewService) {
        this.aiInterviewService = aiInterviewService;
    }

    /**
     * 为指定面试邀约创建（或复用）AI 面试场次，返回候选人免登录链接。
     */
    @PostMapping
    public Result<AiInterviewVO> create(@PathVariable Long invitationId) {
        return Result.success(aiInterviewService.createOrReuse(invitationId));
    }

    /**
     * 查询指定邀约的 AI 面试详情（含问答与报告）；尚未创建时 data 为 null。
     */
    @GetMapping
    public Result<AiInterviewVO> detail(@PathVariable Long invitationId) {
        return Result.success(aiInterviewService.detail(invitationId));
    }

    /**
     * 取消 AI 面试：候选人链接随即失效，已产生的问答记录保留可追溯。
     */
    @PostMapping("/cancel")
    public Result<AiInterviewVO> cancel(@PathVariable Long invitationId) {
        return Result.success(aiInterviewService.cancel(invitationId));
    }
}
