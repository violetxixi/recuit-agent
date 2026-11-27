package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Agent 工具、调用、会话与对话 DTO。
 */
public final class AgentDtos {

    private AgentDtos() {
    }

    public record ToolVO(Long id, String toolCode, String toolName, String description, String module,
                         String riskLevel, String approvalPolicy, String status, Integer version,
                         String paramSchema, String requiredPermission) {
    }

    public record ToolSaveRequest(@NotBlank String toolCode,
                                  @NotBlank String toolName,
                                  @NotBlank String description,
                                  @NotBlank String module,
                                  @NotBlank String riskLevel,
                                  String paramSchema,
                                  String requiredPermission,
                                  String approvalPolicy,
                                  String toolType) {
    }

    public record InvokeRequest(@NotBlank String toolCode,
                                Map<String, Object> params,
                                String idempotencyKey) {
    }

    public record InvokeResult(Long invocationId, String status, String riskLevel,
                               Object result, String message, String approvalDeadline) {
    }

    public record ApprovalRequest(@NotBlank String action, String comment) {
    }

    public record InvocationVO(Long id, String toolCode, String riskLevel, Long invokerId,
                               String status, String paramsMasked, String resultSummary,
                               Long approverId, Integer approvalCount, LocalDateTime approvalDeadline,
                               String errorMsg, Integer elapsedMs, LocalDateTime createTime) {
    }

    public record ChatRequest(String sessionNo, @NotBlank String message) {
    }

    public record SessionVO(Long id, String sessionNo, String title, LocalDateTime lastActiveTime) {
    }

    public record MessageVO(Long id, String role, String content, String cardType,
                            String cardJson, LocalDateTime createTime) {
    }

    /**
     * 对话卡片。meta 用于承载审批卡片等结构化上下文（如 approvalId/invocationId）。
     */
    public record ChatCard(String type, String title, List<Map<String, Object>> items,
                           Map<String, Object> meta) {
    }

    /**
     * 会话重命名。
     */
    public record SessionUpdateRequest(String title) {
    }
}
