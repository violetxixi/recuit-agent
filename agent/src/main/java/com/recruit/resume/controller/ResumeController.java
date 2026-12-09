package com.recruit.resume.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.resume.dto.BatchUploadResult;
import com.recruit.resume.dto.ResumeUpdateRequest;
import com.recruit.resume.dto.ResumeVO;
import com.recruit.resume.service.ResumeService;
import com.recruit.task.dto.AsyncTaskType;
import com.recruit.task.dto.AsyncTaskVO;
import com.recruit.task.service.AsyncTaskService;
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
 * 简历上传与解析接口。
 * 路径前缀（含 context-path）：/recruit/resumes
 * <p>
 * 支持批量上传（multipart 字段名 files）；图片简历依赖当前用户激活的多模态模型识别。
 * 解析结果支持人工修正（PUT），解析失败的简历也可以人工补齐后参与匹配。
 */
@RestController
@RequestMapping("/resumes")
public class ResumeController {

    private final ResumeService service;
    private final AsyncTaskService taskService;

    public ResumeController(ResumeService service, AsyncTaskService taskService) {
        this.service = service;
        this.taskService = taskService;
    }

    /** 批量上传简历（PDF/Word/图片），逐个文件独立解析；未携带文件时返回友好业务提示 */
    @PostMapping("/upload")
    public Result<BatchUploadResult> upload(
            @RequestParam(value = "files", required = false) MultipartFile[] files) {
        return Result.success(service.upload(files));
    }

    /** 人工修正简历结构化字段（只修改传入的非 null 字段） */
    @PutMapping("/{id}")
    public Result<ResumeVO> update(@PathVariable Long id, @RequestBody ResumeUpdateRequest request) {
        return Result.success(service.update(id, request));
    }

    /** 重新解析（文件丢失会提示重新上传） */
    @PostMapping("/{id}/reparse")
    public Result<ResumeVO> reparse(@PathVariable Long id) {
        return Result.success(service.reparse(id));
    }

    /**
     * 重新解析（异步）：立即返回 taskId，用 GET /tasks/{id} 查询进度与结果。
     * 图片简历可能调用多模态模型，耗时较长，推荐使用本接口避免请求超时。
     */
    @PostMapping("/{id}/reparse-task")
    public Result<AsyncTaskVO> reparseTask(@PathVariable Long id) {
        return Result.success(taskService.submit(AsyncTaskType.RESUME_REPARSE, id, "简历重新解析",
                () -> service.reparse(id)));
    }

    /** 关键词分页搜索（姓名/手机/邮箱/技能/文件名），可按解析状态过滤 */
    @GetMapping
    public Result<PageResult<ResumeVO>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String parseStatus,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "10") int size) {
        return Result.success(service.list(keyword, parseStatus, page, size));
    }

    /** 简历详情（含简历全文） */
    @GetMapping("/{id}")
    public Result<ResumeVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 删除简历（同时清理落盘文件与匹配结果） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.success();
    }
}
