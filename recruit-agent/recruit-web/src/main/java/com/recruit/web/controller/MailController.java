package com.recruit.web.controller;

import com.recruit.app.service.MailMessageService;
import com.recruit.app.service.ResumeParseService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.MailDtos;
import com.recruit.domain.dto.ResumeDtos;
import com.recruit.domain.entity.MailAttachment;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 邮件监理：列表、详情、人工改判、附件下载、触发解析。
 */
@RestController
@RequestMapping("/recruit/mails")
@RequiredArgsConstructor
public class MailController {

    private final MailMessageService mailMessageService;
    private final ResumeParseService resumeParseService;

    @GetMapping
    @PreAuthorize("hasAuthority('recruit:email:list')")
    public R<PageResult<MailDtos.MailVO>> page(@RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String classifyStatus,
                                               @RequestParam(required = false) Long jobId,
                                               @RequestParam(required = false) String fromAddr,
                                               @RequestParam(required = false) String startTime,
                                               @RequestParam(required = false) String endTime,
                                               @RequestParam(required = false) String tag,
                                               @RequestParam(required = false) String hasAttachment,
                                               @RequestParam(defaultValue = "1") Integer pageNum,
                                               @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(mailMessageService.page(new MailDtos.MailQuery(keyword, classifyStatus, jobId,
                fromAddr, startTime, endTime, pageNum, pageSize, tag, hasAttachment)));
    }

    @PutMapping("/{id}/tags")
    @PreAuthorize("hasAuthority('recruit:email:edit')")
    public R<MailDtos.MailVO> updateTags(@PathVariable Long id,
                                         @RequestBody MailDtos.TagUpdateRequest request) {
        return R.ok(mailMessageService.updateTags(id, request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('recruit:email:query')")
    public R<MailDtos.MailDetailVO> detail(@PathVariable Long id) {
        return R.ok(mailMessageService.detail(id));
    }

    @PostMapping("/{id}/reclassify")
    @PreAuthorize("hasAuthority('recruit:email:edit')")
    public R<MailDtos.MailVO> reclassify(@PathVariable Long id,
                                         @RequestBody MailDtos.ClassifyRequest request) {
        return R.ok(mailMessageService.reclassify(id, request));
    }

    @PostMapping("/{id}/parse")
    @PreAuthorize("hasAuthority('recruit:resume:confirm')")
    public R<ResumeDtos.ParseResultVO> parse(@PathVariable Long id) {
        return R.ok(resumeParseService.parseMail(id, null));
    }

    @GetMapping("/attachments/{attachmentId}/download")
    @PreAuthorize("hasAuthority('recruit:resume:download')")
    public ResponseEntity<byte[]> download(@PathVariable Long attachmentId) {
        MailAttachment attachment = mailMessageService.requireAttachment(attachmentId);
        byte[] content = mailMessageService.downloadAttachment(attachmentId);
        String fileName = URLEncoder.encode(attachment.getFileName(), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(content);
    }
}
