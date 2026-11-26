package com.recruit.web.controller;

import com.recruit.app.service.ConfigService;
import com.recruit.app.service.RetentionService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.entity.AuditLog;
import com.recruit.domain.entity.SysConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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

    @PostMapping("/retention/purge")
    @PreAuthorize("hasAuthority('recruit:retention:purge')")
    public R<Map<String, Object>> purge(@RequestParam(defaultValue = "true") boolean dryRun) {
        return R.ok(retentionService.purge(dryRun));
    }

    public record ConfigRequest(String value) {
    }
}
