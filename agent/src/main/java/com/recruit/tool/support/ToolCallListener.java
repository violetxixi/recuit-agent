package com.recruit.tool.support;

/**
 * 工具调用事件监听（P2）。
 * <p>
 * 用于把工具执行过程实时推给 SSE 前端，也用于写操作需要确认时下发确认卡片。
 * 所有方法都必须是"尽力而为"：实现内部异常不能影响工具执行与对话返回。
 */
public interface ToolCallListener {

    /** 工具开始执行 */
    default void onToolStart(String toolCode) {
    }

    /** 工具执行结束（success=false 表示超时/业务失败/异常） */
    default void onToolEnd(String toolCode, boolean success, long elapsedMs) {
    }

    /** 写操作被确认门禁拦截，需要用户点击确认卡片 */
    default void onConfirmRequired(String pendingActionId, String toolCode, String title,
                                   String target, String message) {
    }
}
