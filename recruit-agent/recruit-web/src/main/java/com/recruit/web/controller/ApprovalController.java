package com.recruit.web.controller;

import com.recruit.app.service.ApprovalService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.ApprovalDtos;
import jakarta.validation.Valid;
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
 * 统一审批中心：邀约与高风险工具调用待办。
 */
@RestController
@RequestMapping("/recruit/approvals")
@RequiredArgsConstructor
public class ApprovalController {

    private final ApprovalService approvalService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:approval:list')")
    public R<PageResult<ApprovalDtos.ApprovalVO>> page(@RequestParam(required = false) String bizType,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) Boolean mine,
                                                       @RequestParam(defaultValue = "1") Integer pageNum,
                                                       @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(approvalService.page(new ApprovalDtos.ApprovalQuery(
                bizType, status, mine, pageNum, pageSize)));
    }

    @GetMapping("/pending-count")
    @PreAuthorize("hasAuthority('recruit:approval:list')")
    public R<ApprovalDtos.PendingCount> pendingCount() {
        return R.ok(approvalService.pendingCount());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:approval:list')")
    public R<ApprovalDtos.ApprovalVO> detail(@PathVariable Long id) {
        return R.ok(approvalService.detail(id));
    }

    @PostMapping("/{id}/handle")
    @PreAuthorize("hasAuthority('recruit:approval:handle')")
    public R<ApprovalDtos.ApprovalVO> handle(@PathVariable Long id,
                                             @Valid @RequestBody ApprovalDtos.HandleRequest request) {
        return R.ok(approvalService.handle(id, request));
    }
}
