package com.recruit.tool.controller;

import com.recruit.common.Result;
import com.recruit.tool.support.PendingActionView;
import com.recruit.tool.support.ToolConfirmationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Agent 写操作确认接口（P2）。
 * <p>
 * 路径前缀（含 context-path）：/recruit/agent/confirmations
 * <ul>
 *   <li>GET  ?sessionId=        当前会话待确认动作（刷新页面后恢复卡片）</li>
 *   <li>POST /{id}/approve      确认并执行</li>
 *   <li>POST /{id}/reject       取消</li>
 * </ul>
 * 全部要求 JWT 登录，并按当前用户校验归属。
 */
@RestController
@RequestMapping("/agent/confirmations")
public class AgentConfirmationController {

    private final ToolConfirmationService confirmationService;

    public AgentConfirmationController(ToolConfirmationService confirmationService) {
        this.confirmationService = confirmationService;
    }

    @GetMapping
    public Result<List<PendingActionView>> list(@RequestParam(required = false) Long sessionId) {
        return Result.success(confirmationService.list(sessionId));
    }

    @PostMapping("/{id}/approve")
    public Result<Map<String, Object>> approve(@PathVariable String id) {
        return Result.success(confirmationService.approve(id));
    }

    @PostMapping("/{id}/reject")
    public Result<Void> reject(@PathVariable String id) {
        confirmationService.reject(id);
        return Result.success(null);
    }
}
