package com.recruit.task.dto;

/**
 * 异步任务状态枚举（统一状态机）。
 * <p>
 * 流转：PENDING → RUNNING → SUCCESS / FAILED；PENDING → CANCELLED。
 * 一旦进入 RUNNING，底层 JDBC/IMAP 调用无法可靠中断，因此不允许取消，避免"显示已取消但实际仍在写库"。
 */
public enum AsyncTaskStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED
}
