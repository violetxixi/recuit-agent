package com.recruit.resume.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.JobSaveRequest;
import com.recruit.resume.dto.JobVO;
import com.recruit.resume.service.JobDescriptionService;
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
import org.springframework.web.multipart.MultipartFile;

/**
 * 招聘 JD 管理接口。
 * 路径前缀（含 context-path）：/recruit/jobs
 * <p>
 * 全部需要登录；userId 只取 JWT，数据严格按用户隔离（ROOT 也不能跨用户访问）。
 */
@RestController
@RequestMapping("/jobs")
public class JobController {

    private final JobDescriptionService service;

    public JobController(JobDescriptionService service) {
        this.service = service;
    }

    /** 新增 JD（文本粘贴/手动填写） */
    @PostMapping
    public Result<JobVO> create(@Valid @RequestBody JobSaveRequest request) {
        return Result.success(service.create(request));
    }

    /** 修改 JD */
    @PutMapping("/{id}")
    public Result<JobVO> update(@PathVariable Long id, @Valid @RequestBody JobSaveRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 删除 JD（同时清理关联匹配结果） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }

    /** JD 详情 */
    @GetMapping("/{id}")
    public Result<JobVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 关键词分页搜索（岗位名称/关键词/职责/要求） */
    @GetMapping
    public Result<PageResult<JobVO>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "10") int size) {
        return Result.success(service.list(keyword, page, size));
    }

    /** 从 PDF/Word 文件抽取 JD 文本（仅返回文本，不落库，前端确认后再新增） */
    @PostMapping("/upload")
    public Result<String> upload(@RequestParam("file") MultipartFile file) {
        return Result.success(service.extractText(file));
    }
}
