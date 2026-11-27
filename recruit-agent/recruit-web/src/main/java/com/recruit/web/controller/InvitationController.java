package com.recruit.web.controller;

import com.recruit.app.service.InvitationService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.BatchDtos;
import com.recruit.domain.dto.InvitationDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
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
 * 面试邀约全流程与黑名单。
 */
@RestController
@RequestMapping("/recruit")
@RequiredArgsConstructor
public class InvitationController {

    private final InvitationService invitationService;

    @PostMapping("/invitations/draft")
    @PreAuthorize("hasAuthority('recruit:invitation:draft')")
    public R<InvitationDtos.InvitationVO> draft(@Valid @RequestBody InvitationDtos.DraftRequest request) {
        return R.ok(invitationService.draft(request));
    }

    @PostMapping("/invitations/batch-draft")
    @PreAuthorize("hasAuthority('recruit:invitation:draft')")
    public R<BatchDtos.BatchDraftResult> batchDraft(
            @Valid @RequestBody BatchDtos.BatchDraftRequest request) {
        return R.ok(invitationService.createBatch(request));
    }

    @PostMapping("/invitations/batch-send")
    @PreAuthorize("hasAuthority('recruit:invitation:send')")
    public R<BatchDtos.BatchSendResult> batchSend(
            @Valid @RequestBody BatchDtos.BatchSendRequest request) {
        return R.ok(invitationService.sendBatch(request));
    }

    @GetMapping("/invitations")
    @PreAuthorize("hasAuthority('recruit:invitation:list')")
    public R<PageResult<InvitationDtos.InvitationVO>> page(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long jobId,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(invitationService.page(new InvitationDtos.InvitationQuery(
                status, jobId, pageNum, pageSize, startTime, endTime)));
    }

    @GetMapping("/invitations/{id}")
    @PreAuthorize("hasAuthority('recruit:invitation:query')")
    public R<InvitationDtos.InvitationVO> detail(@PathVariable Long id) {
        return R.ok(invitationService.detail(id));
    }

    @PutMapping("/invitations/{id}")
    @PreAuthorize("hasAuthority('recruit:invitation:draft')")
    public R<InvitationDtos.InvitationVO> update(@PathVariable Long id,
                                                 @RequestBody InvitationDtos.DraftUpdateRequest request) {
        return R.ok(invitationService.updateDraft(id, request));
    }

    @GetMapping("/invitations/{id}/preview")
    @PreAuthorize("hasAuthority('recruit:invitation:query')")
    public R<InvitationDtos.PreviewVO> preview(@PathVariable Long id) {
        return R.ok(invitationService.preview(id));
    }

    @PostMapping("/invitations/{id}/submit")
    @PreAuthorize("hasAuthority('recruit:invitation:draft')")
    public R<InvitationDtos.InvitationVO> submit(@PathVariable Long id) {
        return R.ok(invitationService.submit(id));
    }

    @PostMapping("/invitations/{id}/approve")
    @PreAuthorize("hasAuthority('recruit:invitation:approve')")
    public R<InvitationDtos.InvitationVO> approve(@PathVariable Long id,
                                                  @Valid @RequestBody InvitationDtos.ApprovalRequest request) {
        return R.ok(invitationService.approve(id, request));
    }

    @PostMapping("/invitations/{id}/send")
    @PreAuthorize("hasAuthority('recruit:invitation:send')")
    public R<InvitationDtos.SendResult> send(@PathVariable Long id) {
        return R.ok(invitationService.send(id));
    }

    @PostMapping("/invitations/{id}/cancel")
    @PreAuthorize("hasAuthority('recruit:invitation:cancel')")
    public R<InvitationDtos.InvitationVO> cancel(@PathVariable Long id) {
        return R.ok(invitationService.cancel(id));
    }

    @GetMapping("/invitation-templates")
    @PreAuthorize("hasAuthority('recruit:template:list')")
    public R<List<InvitationDtos.TemplateVO>> templates() {
        return R.ok(invitationService.templates());
    }

    /**
     * 模板管理列表：含停用模板。
     */
    @GetMapping("/invitation-templates/all")
    @PreAuthorize("hasAuthority('recruit:template:list')")
    public R<List<InvitationDtos.TemplateVO>> allTemplates() {
        return R.ok(invitationService.adminTemplates());
    }

    @PostMapping("/invitation-templates")
    @PreAuthorize("hasAuthority('recruit:template:edit')")
    public R<InvitationDtos.TemplateVO> createTemplate(
            @Valid @RequestBody InvitationDtos.TemplateSaveRequest request) {
        return R.ok(invitationService.saveTemplate(null, request));
    }

    @PutMapping("/invitation-templates/{id}")
    @PreAuthorize("hasAuthority('recruit:template:edit')")
    public R<InvitationDtos.TemplateVO> updateTemplate(@PathVariable Long id,
                                                       @Valid @RequestBody InvitationDtos.TemplateSaveRequest request) {
        return R.ok(invitationService.saveTemplate(id, request));
    }

    @DeleteMapping("/invitation-templates/{id}")
    @PreAuthorize("hasAuthority('recruit:template:edit')")
    public R<Void> deleteTemplate(@PathVariable Long id) {
        invitationService.deleteTemplate(id);
        return R.ok();
    }

    @PostMapping("/blacklist")
    @PreAuthorize("hasAuthority('recruit:blacklist:edit')")
    public R<InvitationDtos.BlacklistVO> addBlacklist(@RequestBody InvitationDtos.BlacklistRequest request) {
        return R.ok(invitationService.addBlacklist(request));
    }

    @PostMapping("/blacklist/{id}/release")
    @PreAuthorize("hasAuthority('recruit:blacklist:edit')")
    public R<InvitationDtos.BlacklistVO> releaseBlacklist(@PathVariable Long id,
                                                          @RequestBody(required = false)
                                                          InvitationDtos.BlacklistReleaseRequest request) {
        return R.ok(invitationService.releaseBlacklist(id, request == null ? null : request.reason()));
    }

    @GetMapping("/blacklist")
    @PreAuthorize("hasAuthority('recruit:blacklist:list')")
    public R<PageResult<InvitationDtos.BlacklistVO>> blacklist(@RequestParam(required = false) String status,
                                                              @RequestParam(defaultValue = "1") Integer pageNum,
                                                              @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(invitationService.listBlacklist(status, pageNum, pageSize));
    }
}
