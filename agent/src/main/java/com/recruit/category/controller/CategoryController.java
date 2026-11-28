package com.recruit.category.controller;

import com.recruit.auth.CurrentUserHolder;
import com.recruit.category.dto.CategorySaveRequest;
import com.recruit.category.entity.SysCategory;
import com.recruit.category.service.CategoryService;
import com.recruit.common.BusinessException;
import com.recruit.common.Result;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 分类管理接口。
 * 权限：GET 所有登录用户可见；写接口仅 ROOT。
 */
@RestController
@RequestMapping("/categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    public Result<List<SysCategory>> list() {
        return Result.success(service.list());
    }

    @PostMapping
    public Result<SysCategory> create(@Valid @RequestBody CategorySaveRequest req) {
        ensureRoot();
        return Result.success(service.create(req));
    }

    @PutMapping("/{id}")
    public Result<SysCategory> update(@PathVariable Long id,
                                      @Valid @RequestBody CategorySaveRequest req) {
        ensureRoot();
        return Result.success(service.update(id, req));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        ensureRoot();
        service.delete(id);
        return Result.success();
    }

    private void ensureRoot() {
        if (!"ROOT".equals(CurrentUserHolder.getRole())) {
            throw new BusinessException(403, "无权限：仅 ROOT 可操作分类");
        }
    }
}
