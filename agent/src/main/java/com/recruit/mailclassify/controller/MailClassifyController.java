package com.recruit.mailclassify.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.mailclassify.dto.ClassifyStatsVO;
import com.recruit.mailclassify.dto.MailClassificationDetailVO;
import com.recruit.mailclassify.dto.MailClassificationVO;
import com.recruit.mailclassify.dto.ReviewRequest;
import com.recruit.mailclassify.service.MailClassifyService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 邮件自动分类与人工审核接口。
 * 路径前缀（含 context-path）：/recruit/mail-classify
 * <p>
 * 全部需要登录；用户身份只从 JWT 解析（CurrentUserHolder），
 * Service 层按 user_id 做行级校验，确保只能看到/审核自己的分类记录。
 */
@RestController
@RequestMapping("/mail-classify")
public class MailClassifyController {

    private final MailClassifyService service;

    public MailClassifyController(MailClassifyService service) {
        this.service = service;
    }

    /**
     * 分页查询分类记录。
     *
     * @param status 可选：PENDING_REVIEW / AUTO_APPROVED / MANUAL_APPROVED / MANUAL_REJECTED
     */
    @GetMapping
    public Result<PageResult<MailClassificationVO>> records(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(service.records(status, page, size));
    }

    /** 分类效果统计（自动/待审核/已审核数量 + 自动分类准确率） */
    @GetMapping("/stats")
    public Result<ClassifyStatsVO> stats() {
        return Result.success(service.stats());
    }

    /**
     * 回溯补偿：为历史未分类邮件补分类，并重试已判定为简历但未导入简历库的记录。
     * <p>
     * 异步执行，只返回本次提交数量，不阻塞请求。
     */
    @PostMapping("/backfill")
    public Result<Map<String, Object>> backfill() {
        return Result.success(service.backfill());
    }

    /** 分类详情：含解密后的邮件正文，供审核判断 */
    @GetMapping("/{id}")
    public Result<MailClassificationDetailVO> detail(@PathVariable Long id) {
        return Result.success(service.detail(id));
    }

    /** 人工审核：确认该邮件是简历 / 非简历，结果回流为标注数据 */
    @PostMapping("/{id}/review")
    public Result<MailClassificationDetailVO> review(@PathVariable Long id,
                                                     @RequestBody ReviewRequest request) {
        return Result.success(service.review(id, request == null ? null : request.getIsResume()));
    }
}
