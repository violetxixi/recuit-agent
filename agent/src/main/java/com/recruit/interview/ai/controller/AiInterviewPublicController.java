package com.recruit.interview.ai.controller;

import com.recruit.common.Result;
import com.recruit.interview.ai.dto.AiInterviewAnswerRequest;
import com.recruit.interview.ai.dto.AiInterviewPublicVO;
import com.recruit.interview.ai.service.AiInterviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 候选人 AI 面试接口（匿名，仅凭 token 鉴权）。
 * <p>
 * 路径前缀（含 context-path）：/recruit/interviews/public/ai
 * 已在 SecurityConfig 中 permitAll：候选人无需登录、无需 JWT。
 * 服务端只返回面试进行所需的最小信息，绝不暴露简历/岗位正文与候选人邮箱。
 */
@RestController
@RequestMapping("/interviews/public/ai")
public class AiInterviewPublicController {

    private final AiInterviewService aiInterviewService;

    public AiInterviewPublicController(AiInterviewService aiInterviewService) {
        this.aiInterviewService = aiInterviewService;
    }

    /** 查询面试状态（欢迎页 / 进行中 / 报告 / 已关闭） */
    @GetMapping("/{token}")
    public Result<AiInterviewPublicVO> state(@PathVariable String token) {
        return Result.success(aiInterviewService.publicState(token));
    }

    /** 开始面试：生成第 1 个问题（幂等，重复调用不会重复出题） */
    @PostMapping("/{token}/start")
    public Result<AiInterviewPublicVO> start(@PathVariable String token) {
        return Result.success(aiInterviewService.start(token));
    }

    /** 提交当前轮回答：未答满时返回下一题，答满时返回评分报告 */
    @PostMapping("/{token}/answer")
    public Result<AiInterviewPublicVO> answer(@PathVariable String token,
                                              @RequestBody AiInterviewAnswerRequest request) {
        String answer = request == null ? null : request.getAnswer();
        return Result.success(aiInterviewService.answer(token, answer));
    }

    /** 提前结束面试并生成评分报告（幂等） */
    @PostMapping("/{token}/finish")
    public Result<AiInterviewPublicVO> finish(@PathVariable String token) {
        return Result.success(aiInterviewService.finish(token));
    }
}
