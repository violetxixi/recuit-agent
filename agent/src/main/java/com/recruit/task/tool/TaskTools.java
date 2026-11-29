package com.recruit.task.tool;

import com.recruit.task.service.AsyncTaskService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

/**
 * 任务状态查询工具（基础通用）。
 * <p>
 * 长耗时操作（简历重新解析、批量匹配等）提交后只会返回 taskId，
 * 模型需要用它查询进度与结果，避免在对话里长时间阻塞。
 * 查询按当前登录用户隔离，不接收 userId。
 */
@Component
public class TaskTools {

    private static final int READ_TIMEOUT_SECONDS = 10;
    private static final int READ_ATTEMPTS = 2;

    private final AsyncTaskService taskService;
    private final AgentToolExecutor executor;

    public TaskTools(AsyncTaskService taskService, AgentToolExecutor executor) {
        this.taskService = taskService;
        this.executor = executor;
    }

    /**
     * 查询异步任务状态与结果。
     * <p>
     * 使用示例：「刚才提交的重解析任务完成了吗？」→ taskId 取自上一步工具返回的 taskId。
     */
    @Tool(name = "getTaskStatus", value = "查询异步任务的进度、状态（PENDING/RUNNING/SUCCESS/FAILED/CANCELLED）与结果；"
            + "用于简历重新解析、批量匹配等长耗时操作的后续跟进。taskId 来自提交任务时返回的 taskId。")
    public String getTaskStatus(
            @P("任务 id（来自提交长任务的返回结果）") Long taskId) {
        return executor.execute("getTaskStatus", READ_TIMEOUT_SECONDS, READ_ATTEMPTS,
                () -> taskService.get(taskId));
    }
}
