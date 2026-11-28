package com.recruit.tool.controller;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import com.recruit.tool.dto.AgentToolSaveRequest;
import com.recruit.tool.dto.AgentToolView;
import com.recruit.tool.dto.ToolCategoryNode;
import com.recruit.tool.dto.ToolCategorySaveRequest;
import com.recruit.tool.service.ToolCategoryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Agent 工具分类接口。
 * 路径前缀（含 context-path）：/recruit/tools
 * <p>
 * 权限：GET 所有登录用户可用；写接口仅 ROOT（与分类管理一致）。
 * 需要登录（SecurityConfig 已对 /tools/** 要求 authenticated）。
 */
@RestController
@RequestMapping("/tools")
public class ToolCategoryController {

    private final ToolCategoryService service;

    public ToolCategoryController(ToolCategoryService service) {
        this.service = service;
    }

    /** 分类树（每个节点携带直属工具） */
    @GetMapping("/categories")
    public Result<List<ToolCategoryNode>> tree() {
        return Result.success(service.tree());
    }

    /** 工具列表；categoryId 非空时包含其子分类下的工具，enabledOnly=true 只看启用 */
    @GetMapping
    public Result<List<AgentToolView>> listTools(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Boolean enabledOnly) {
        return Result.success(service.listTools(categoryId, enabledOnly));
    }

    // ==================== 分类维护（ROOT） ====================

    @PostMapping("/categories")
    public Result<ToolCategoryNode> createCategory(@Valid @RequestBody ToolCategorySaveRequest request) {
        ensureRoot();
        return Result.success(service.createCategory(request));
    }

    @PutMapping("/categories/{id}")
    public Result<ToolCategoryNode> updateCategory(@PathVariable Long id,
                                                   @Valid @RequestBody ToolCategorySaveRequest request) {
        ensureRoot();
        return Result.success(service.updateCategory(id, request));
    }

    @DeleteMapping("/categories/{id}")
    public Result<Void> deleteCategory(@PathVariable Long id) {
        ensureRoot();
        service.deleteCategory(id);
        return Result.success();
    }

    // ==================== 工具维护（ROOT） ====================

    @PostMapping
    public Result<AgentToolView> createTool(@Valid @RequestBody AgentToolSaveRequest request) {
        ensureRoot();
        return Result.success(service.createTool(request));
    }

    @PutMapping("/{id}")
    public Result<AgentToolView> updateTool(@PathVariable Long id,
                                            @Valid @RequestBody AgentToolSaveRequest request) {
        ensureRoot();
        return Result.success(service.updateTool(id, request));
    }

    @DeleteMapping("/{id}")
    public Result<Void> deleteTool(@PathVariable Long id) {
        ensureRoot();
        service.deleteTool(id);
        return Result.success();
    }

    private void ensureRoot() {
        if (!"ROOT".equals(CurrentUserHolder.getRole())) {
            throw new BusinessException(403, "无权限：仅 ROOT 可维护工具分类");
        }
    }
}
