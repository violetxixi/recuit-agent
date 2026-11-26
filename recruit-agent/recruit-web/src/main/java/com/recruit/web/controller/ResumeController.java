package com.recruit.web.controller;

import com.recruit.app.service.ResumeParseService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.ResumeDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 简历与候选人。
 */
@RestController
@RequestMapping("/recruit/resumes")
@RequiredArgsConstructor
public class ResumeController {

    private final ResumeParseService resumeParseService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:resume:list')")
    public R<PageResult<ResumeDtos.ResumeVO>> page(@RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String parseStatus,
                                                   @RequestParam(defaultValue = "1") Integer pageNum,
                                                   @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(resumeParseService.page(keyword, parseStatus, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:resume:query')")
    public R<ResumeDtos.ResumeDetailVO> detail(@PathVariable Long id) {
        return R.ok(resumeParseService.detail(id));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('recruit:resume:confirm')")
    public R<ResumeDtos.ParseResultVO> confirm(@PathVariable Long id,
                                               @RequestBody(required = false) ResumeDtos.ResumeUpdateRequest request) {
        return R.ok(resumeParseService.confirm(id, request,
                com.recruit.common.security.SecurityUtils.userId()));
    }
}
