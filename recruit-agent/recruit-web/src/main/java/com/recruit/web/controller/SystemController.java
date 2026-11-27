package com.recruit.web.controller;

import com.recruit.app.service.ConfigService;
import com.recruit.app.service.RetentionService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.AuditDtos;
import com.recruit.domain.entity.AuditLog;
import com.recruit.domain.entity.SysConfig;
import jakarta.validation.Valid;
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
import java.util.List;
import java.util.Map;

/**
 * 配置与审计查询。
 */
@RestController
@RequestMapping("/recruit")
@RequiredArgsConstructor
public class SystemController {

    private final ConfigService configService;
    private final com.recruit.app.service.AuditService auditService;
    private final RetentionService retentionService;

    @GetMapping("/configs")
    @PreAuthorize("hasAuthority('recruit:config:query')")
    public R<List<SysConfig>> configs() {
        return R.ok(configService.list());
    }

    @PutMapping("/configs/{key}")
    @PreAuthorize("hasAuthority('recruit:config:edit')")
    public R<Void> updateConfig(@PathVariable String key, @RequestBody ConfigRequest request) {
        configService.update(key, request.value());
        return R.ok();
    }

    @GetMapping("/audits")
    @PreAuthorize("hasAuthority('recruit:audit:list')")
    public R<PageResult<AuditLog>> audits(@RequestParam(required = false) String eventType,
                                          @RequestParam(required = false) Long operatorId,
                                          @RequestParam(required = false) String startTime,
                                          @RequestParam(required = false) String endTime,
                                          @RequestParam(defaultValue = "1") Integer pageNum,
                                          @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(auditService.page(eventType, operatorId, startTime, endTime, pageNum, pageSize));
    }

    /**
     * 申请审计导出：需填写原因；不具备审批权限时进入待审批。
     */
    @PostMapping("/audits/exports")
    @PreAuthorize("hasAuthority('recruit:audit:export')")
    public R<AuditDtos.ExportVO> createExport(@Valid @RequestBody AuditDtos.ExportRequest request) {
        return R.ok(auditService.createExport(request));
    }

    @GetMapping("/audits/exports")
    @PreAuthorize("hasAuthority('recruit:audit:export')")
    public R<PageResult<AuditDtos.ExportVO>> exports(@RequestParam(defaultValue = "1") Integer pageNum,
                                                     @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(auditService.pageExports(pageNum, pageSize));
    }

    @PostMapping("/audits/exports/{id}/approve")
    @PreAuthorize("hasAuthority('recruit:audit:approve')")
    public R<AuditDtos.ExportVO> approveExport(@PathVariable Long id,
                                               @Valid @RequestBody AuditDtos.ExportApprovalRequest request) {
        return R.ok(auditService.approveExport(id, request));
    }

    @GetMapping("/audits/exports/{id}/download")
    @PreAuthorize("hasAuthority('recruit:audit:export')")
    public ResponseEntity<byte[]> downloadExport(@PathVariable Long id) {
        AuditDtos.ExportDownload download = auditService.downloadExport(id);
        String fileName = URLEncoder.encode(download.fileName(), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(download.content());
    }

    @GetMapping("/audits/alerts")
    @PreAuthorize("hasAuthority('recruit:audit:alert:list')")
    public R<PageResult<AuditDtos.AlertVO>> alerts(@RequestParam(required = false) String status,
                                                   @RequestParam(required = false) String level,
                                                   @RequestParam(defaultValue = "1") Integer pageNum,
                                                   @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(auditService.pageAlerts(status, level, pageNum, pageSize));
    }

    @PostMapping("/audits/alerts/{id}/handle")
    @PreAuthorize("hasAuthority('recruit:audit:alert:handle')")
    public R<Void> handleAlert(@PathVariable Long id) {
        auditService.handleAlert(id);
        return R.ok();
    }

    @PostMapping("/retention/purge")
    @PreAuthorize("hasAuthority('recruit:retention:purge')")
    public R<Map<String, Object>> purge(@RequestParam(defaultValue = "true") boolean dryRun) {
        return R.ok(retentionService.purge(dryRun));
    }

    public record ConfigRequest(String value) {
    }
}
