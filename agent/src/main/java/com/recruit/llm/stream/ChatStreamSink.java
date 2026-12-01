package com.recruit.llm.stream;

/**
 * 流式对话输出目标（SSE 事件出口）。
 * <p>
 * 放在接口层，避免 Service 直接依赖 Servlet/SSE 类型：
 * <ul>
 *   <li>生产实现：Controller 内的 SseEmitter 包装（发送 meta/token/done/error 事件）</li>
 *   <li>测试/其他输出：可实现该接口把数据写到日志、WebSocket 等</li>
 * </ul>
 * 所有方法都应是非阻塞的；发送失败（客户端断开）时实现类内部标记 cancelled，后续调用直接忽略。
 */
public interface ChatStreamSink {

    /** 会话已确定（新建或沿用），先告知前端 sessionId */
    void meta(Long sessionId);

    /** 一个文本分片（可能是 token、词或短句），按生成顺序调用 */
    void token(String text);

    /** 生成完成，携带最终完整回复（前端可用它校正累积文本） */
    void done(Long sessionId, String reply);

    /** 生成失败，message 为可直接展示给用户的友好文案 */
    void error(String message);

    /** 工具开始执行（默认空实现，兼容只关心文本的调用方） */
    default void toolStart(String toolCode) {
    }

    /** 工具执行结束 */
    default void toolEnd(String toolCode, boolean success, long elapsedMs) {
    }

    /** 写操作需要在界面上弹出确认卡片 */
    default void confirmRequired(String pendingActionId, String toolCode, String title,
                                 String target, String message) {
    }

    /**
     * 客户端是否已断开/取消。
     * 生成过程中轮询该状态，已取消时不再累积文本，避免无意义的内存占用。
     */
    default boolean cancelled() {
        return false;
    }
}
