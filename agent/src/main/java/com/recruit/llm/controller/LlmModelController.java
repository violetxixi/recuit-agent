package com.recruit.llm.controller;

import com.recruit.common.Result;
import com.recruit.llm.dto.LlmModelSaveRequest;
import com.recruit.llm.dto.LlmModelTestRequest;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.LlmClient;
import com.recruit.llm.service.LlmModelService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 模型配置管理接口。
 * 路径前缀（含 context-path）：/recruit/llm/models
 */
@RestController
@RequestMapping("/llm/models")
public class LlmModelController {

    private final LlmModelService service;

    public LlmModelController(LlmModelService service) {
        this.service = service;
    }

    /** 模型列表；categoryId 可选，按分类筛选 */
    @GetMapping
    public Result<List<LlmModelConfig>> list(@RequestParam(required = false) Long categoryId) {
        return Result.success(service.list(categoryId));
    }

    /** 模型详情 */
    @GetMapping("/{id}")
    public Result<LlmModelConfig> get(@PathVariable Long id) {
        return Result.success(service.getById(id));
    }

    /** 新增自定义模型 */
    @PostMapping
    public Result<LlmModelConfig> create(@Valid @RequestBody LlmModelSaveRequest request) {
        return Result.success(service.create(request));
    }

    /** 更新模型 */
    @PutMapping("/{id}")
    public Result<LlmModelConfig> update(@PathVariable Long id,
                                         @Valid @RequestBody LlmModelSaveRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除模型 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** 切换激活模型 */
    @PutMapping("/{id}/activate")
    public Result<Void> activate(@PathVariable Long id) {
        service.activate(id);
        return Result.success();
    }

    /** 连接测试（用入参，不落库） */
    @PostMapping("/test")
    public Result<LlmClient.TestResult> test(@Valid @RequestBody LlmModelTestRequest request) {
        return Result.success(service.test(request));
    }
}
