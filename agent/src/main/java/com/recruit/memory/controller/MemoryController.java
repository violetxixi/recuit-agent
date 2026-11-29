package com.recruit.memory.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.memory.dto.MemorySettingsUpdateRequest;
import com.recruit.memory.dto.MemorySettingsVO;
import com.recruit.memory.dto.MemoryUpdateRequest;
import com.recruit.memory.entity.AgentMemory;
import com.recruit.memory.service.AgentMemoryService;
import com.recruit.memory.service.MemorySettingsService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Agent 记忆管理接口。
 * <p>
 * 路径前缀（含 context-path）：/recruit/memories
 * 全部需要登录；用户身份只从 JWT 解析（CurrentUserHolder），
 * Service 层按 user_id 做行级校验，确保只能查看/编辑/删除自己的记忆。
 * <p>
 * 说明：记忆的自动捕获与注入由对话链路完成（AgentChatService），本 Controller 只负责管理操作。
 */
@RestController
@RequestMapping("/memories")
public class MemoryController {

    private final AgentMemoryService service;
    /** 全局记忆配置：GET 读取当前生效参数，PUT 仅 ROOT 可改（运行时生效） */
    private final MemorySettingsService settingsService;

    public MemoryController(AgentMemoryService service, MemorySettingsService settingsService) {
        this.service = service;
        this.settingsService = settingsService;
    }

    /** 当前生效的记忆参数（容量 / 过期时间 / 检索阈值等） */
    @GetMapping("/config")
    public Result<MemorySettingsVO> config() {
        return Result.success(settingsService.current());
    }

    /**
     * 修改记忆参数（仅 ROOT）。
     * <p>
     * 只提交需要修改的字段即可，未提交的保持原值；保存后立即对后续对话生效。
     */
    @PutMapping("/config")
    public Result<MemorySettingsVO> updateConfig(@RequestBody MemorySettingsUpdateRequest request) {
        return Result.success(settingsService.update(request));
    }

    /**
     * 分页查询当前用户的记忆。
     *
     * @param type    可选：SHORT_TERM / LONG_TERM / KEY_FACT
     * @param keyword 可选：按内容或关键词模糊搜索
     */
    @GetMapping
    public Result<PageResult<AgentMemory>> list(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.list(type, keyword, page, size));
    }

    /**
     * 导出当前用户全部记忆。
     * <p>
     * 返回完整列表，由前端组装成 JSON 文件下载（与 request.ts 的统一 Result 拦截逻辑保持一致）。
     */
    @GetMapping("/export")
    public Result<List<AgentMemory>> export() {
        return Result.success(service.exportAll());
    }

    /** 单条记忆详情（非本人 403） */
    @GetMapping("/{id}")
    public Result<AgentMemory> detail(@PathVariable Long id) {
        return Result.success(service.get(id));
    }

    /** 编辑记忆内容 / 重要度 / 永久保留标记 */
    @PutMapping("/{id}")
    public Result<AgentMemory> update(@PathVariable Long id, @RequestBody MemoryUpdateRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除单条记忆 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** 清空当前用户全部记忆，返回删除条数 */
    @DeleteMapping
    public Result<Integer> clear() {
        return Result.success(service.clearAll());
    }
}
