package com.recruit.web.controller;

import com.recruit.app.service.AgentToolService;
import com.recruit.app.service.ChatService;
import com.recruit.app.service.ToolInvocationService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.AgentDtos;
import com.recruit.infra.sandbox.SandboxExecutor;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * Agent 工具治理、调用审批与对话（SSE）。
 */
@RestController
@RequestMapping("/recruit/agent")
@RequiredArgsConstructor
public class AgentController {

    private final AgentToolService agentToolService;
    private final ToolInvocationService toolInvocationService;
    private final ChatService chatService;
    private final SandboxExecutor sandboxExecutor;

    /**
     * 沙箱运行状态（仅暴露是否可用，不执行任意命令）。
     */
    @GetMapping("/sandbox")
    @PreAuthorize("hasAuthority('recruit:agent:tool:list')")
    public R<Map<String, Object>> sandbox() {
        return R.ok(Map.<String, Object>of("available", sandboxExecutor.available()));
    }

    @GetMapping("/tools")
    @PreAuthorize("hasAuthority('recruit:agent:tool:list')")
    public R<List<AgentDtos.ToolVO>> tools(@RequestParam(required = false) String status) {
        return R.ok(agentToolService.list(status));
    }

    @PostMapping("/tools")
    @PreAuthorize("hasAuthority('recruit:agent:tool:edit')")
    public R<AgentDtos.ToolVO> saveTool(@Valid @RequestBody AgentDtos.ToolSaveRequest request) {
        return R.ok(agentToolService.save(request));
    }

    @PostMapping("/tools/{id}/publish")
    @PreAuthorize("hasAuthority('recruit:agent:tool:edit')")
    public R<AgentDtos.ToolVO> publish(@PathVariable Long id) {
        return R.ok(agentToolService.publish(id));
    }

    @PostMapping("/tools/{id}/offline")
    @PreAuthorize("hasAuthority('recruit:agent:tool:edit')")
    public R<AgentDtos.ToolVO> offline(@PathVariable Long id) {
        return R.ok(agentToolService.offline(id));
    }

    @PostMapping("/invoke")
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public R<AgentDtos.InvokeResult> invoke(@Valid @RequestBody AgentDtos.InvokeRequest request) {
        return R.ok(toolInvocationService.invoke(request));
    }

    @GetMapping("/invocations")
    @PreAuthorize("hasAuthority('recruit:audit:list')")
    public R<PageResult<AgentDtos.InvocationVO>> invocations(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String toolCode,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(toolInvocationService.page(status, toolCode, pageNum, pageSize));
    }

    @GetMapping("/invocations/{id}")
    @PreAuthorize("hasAuthority('recruit:audit:query')")
    public R<AgentDtos.InvocationVO> invocation(@PathVariable Long id) {
        return R.ok(toolInvocationService.detail(id));
    }

    @PostMapping("/invocations/{id}/approve")
    @PreAuthorize("hasAuthority('recruit:agent:approve')")
    public R<AgentDtos.InvokeResult> approve(@PathVariable Long id,
                                             @Valid @RequestBody AgentDtos.ApprovalRequest request) {
        return R.ok(toolInvocationService.approve(id, request));
    }

    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public SseEmitter chat(@Valid @RequestBody AgentDtos.ChatRequest request) {
        SseEmitter emitter = new SseEmitter(120_000L);
        chatService.stream(request, emitter);
        return emitter;
    }

    @GetMapping("/sessions")
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public R<List<AgentDtos.SessionVO>> sessions() {
        return R.ok(chatService.sessions());
    }

    @GetMapping("/sessions/{sessionNo}/messages")
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public R<List<AgentDtos.MessageVO>> messages(@PathVariable String sessionNo) {
        return R.ok(chatService.messages(sessionNo));
    }

    /**
     * 会话重命名（P1 FR-CHAT-04）。
     */
    @PutMapping("/sessions/{sessionNo}")
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public R<AgentDtos.SessionVO> renameSession(@PathVariable String sessionNo,
                                                @RequestBody AgentDtos.SessionUpdateRequest request) {
        return R.ok(chatService.rename(sessionNo, request.title()));
    }

    /**
     * 会话删除（P1 FR-CHAT-04）。
     */
    @DeleteMapping("/sessions/{sessionNo}")
    @PreAuthorize("hasAuthority('recruit:agent:invoke')")
    public R<Void> deleteSession(@PathVariable String sessionNo) {
        chatService.delete(sessionNo);
        return R.ok();
    }
}
