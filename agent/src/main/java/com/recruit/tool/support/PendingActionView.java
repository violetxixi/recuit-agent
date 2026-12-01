package com.recruit.tool.support;

/**
 * 待确认动作的前端视图：不暴露 SecurityContext 与执行闭包。
 */
public record PendingActionView(String id,
                                String toolCode,
                                String title,
                                String target,
                                String message,
                                long expireAt) {
}
