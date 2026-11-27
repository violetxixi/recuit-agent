package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.common.api.PageResult;
import com.recruit.common.audit.Audit;
import com.recruit.common.audit.AuditRead;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.common.util.MaskUtil;
import com.recruit.domain.dto.AuditDtos;
import com.recruit.domain.entity.AuditAlert;
import com.recruit.domain.entity.AuditExport;
import com.recruit.domain.entity.AuditLog;
import com.recruit.infra.mapper.AuditAlertMapper;
import com.recruit.infra.mapper.AuditExportMapper;
import com.recruit.infra.mapper.AuditLogMapper;
import com.recruit.infra.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 审计写入、哈希链、导出审批与告警。业务代码不直接操作审计表，统一由切面/工具管线调用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final int MAX_EXPORT_ROWS = 50_000;
    private static final int EXPORT_KEEP_DAYS = 7;
    private static final String GENESIS_HASH = "GENESIS";
    private static final Object CHAIN_LOCK = new Object();

    private final AuditLogMapper auditLogMapper;
    private final AuditExportMapper auditExportMapper;
    private final AuditAlertMapper auditAlertMapper;
    private final StorageService storageService;
    private final ConfigService configService;

    public void record(String eventType, String action, String objectType, String objectId,
                       String result, Object params, String failReason) {
        try {
            AuditLog entry = new AuditLog();
            entry.setEventType(eventType);
            entry.setAction(action);
            entry.setObjectType(objectType);
            entry.setObjectId(objectId);
            entry.setResult(result);
            entry.setFailReason(failReason);
            entry.setParamsMasked(params == null ? null : JsonUtil.safeJson(MaskSupport.mask(params)));
            entry.setTraceId(IdGen.traceId());
            entry.setEventTime(LocalDateTime.now());
            LoginUser user = SecurityUtils.currentUser().orElse(null);
            if (user != null) {
                entry.setOperatorId(user.getUserId());
                entry.setOperatorName(user.getNickname());
                entry.setRoles(user.getRoles() == null ? null : String.join(",", user.getRoles()));
            }
            HttpServletRequest request = currentRequest();
            if (request != null) {
                entry.setIp(clientIp(request));
                entry.setUserAgent(request.getHeader("User-Agent"));
            }
            appendWithHashChain(entry);
            maybeAlert(entry);
        } catch (Exception e) {
            // 审计失败不阻断主流程
            log.error("写入审计日志失败: {}", e.getMessage());
        }
    }

    public void fromAnnotation(Audit audit, String result, Object params, String failReason) {
        record(audit.event(), audit.action(), audit.objectType(), null, result, params, failReason);
    }

    public void fromAnnotation(AuditRead audit, String result) {
        record(audit.event(), "READ", audit.objectType(), null, result, null, null);
    }

    public PageResult<AuditLog> page(String eventType, Long operatorId,
                                     String startTime, String endTime,
                                     int pageNum, int pageSize) {
        Page<AuditLog> page = auditLogMapper.selectPage(
                new Page<>(pageNum, pageSize), buildQuery(eventType, operatorId, startTime, endTime)
                        .orderByDesc(AuditLog::getId));
        return PageResult.of(page.getRecords(), page.getTotal(), pageNum, pageSize);
    }

    // ------------------------------------------------------------------
    // 审计导出（申请 → 审批 → 生成文件 → 7 天过期）
    // ------------------------------------------------------------------

    public AuditDtos.ExportVO createExport(AuditDtos.ExportRequest request) {
        LoginUser user = SecurityUtils.requireUser();
        if (!StringUtils.hasText(request.reason())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "导出原因不能为空");
        }
        AuditExport entity = new AuditExport();
        entity.setTenantId(0L);
        entity.setRequesterId(user.getUserId());
        entity.setRequesterName(user.getNickname());
        entity.setReason(request.reason().trim());
        String format = "XLSX".equalsIgnoreCase(request.format()) ? "XLSX" : "CSV";
        Map<String, Object> filters = new HashMap<>();
        filters.put("format", format);
        filters.put("eventType", request.eventType());
        filters.put("operatorId", request.operatorId());
        filters.put("startTime", request.startTime());
        filters.put("endTime", request.endTime());
        entity.setFiltersJson(JsonUtil.safeJson(filters));
        entity.setStatus("PENDING_APPROVAL");
        entity.setCreateTime(LocalDateTime.now());
        boolean selfApprove = SecurityUtils.hasPermission("recruit:audit:approve");
        if (selfApprove) {
            entity.setStatus("READY");
            entity.setApproverId(user.getUserId());
            entity.setApprovalComment("具备导出审批权限，自动通过");
            entity.setApproveTime(LocalDateTime.now());
        }
        auditExportMapper.insert(entity);
        if ("READY".equals(entity.getStatus())) {
            buildExportFile(entity, format);
        }
        record("AUDIT_EXPORT", "REQUEST", "AUDIT_EXPORT", String.valueOf(entity.getId()),
                "SUCCESS", Map.of("reason", entity.getReason(), "format", format), null);
        return toVo(entity);
    }

    public AuditDtos.ExportVO approveExport(Long id, AuditDtos.ExportApprovalRequest request) {
        AuditExport entity = requireExport(id);
        LoginUser user = SecurityUtils.requireUser();
        if (!"PENDING_APPROVAL".equals(entity.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "当前导出申请不处于待审批状态");
        }
        if (user.getUserId().equals(entity.getRequesterId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "审批人不能是导出申请人");
        }
        boolean approved = "APPROVE".equalsIgnoreCase(request.action());
        if (!approved && !"REJECT".equalsIgnoreCase(request.action())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "审批动作仅支持 APPROVE/REJECT");
        }
        entity.setApproverId(user.getUserId());
        entity.setApprovalComment(request.comment());
        entity.setApproveTime(LocalDateTime.now());
        if (approved) {
            entity.setStatus("READY");
            auditExportMapper.updateById(entity);
            buildExportFile(entity, resolvedFormat(entity));
        } else {
            entity.setStatus("REJECTED");
            auditExportMapper.updateById(entity);
        }
        record("AUDIT_EXPORT", approved ? "APPROVE" : "REJECT", "AUDIT_EXPORT", String.valueOf(id),
                "SUCCESS", Map.of("comment", String.valueOf(request.comment())), null);
        return toVo(entity);
    }

    public PageResult<AuditDtos.ExportVO> pageExports(int pageNum, int pageSize) {
        LambdaQueryWrapper<AuditExport> wrapper = new LambdaQueryWrapper<AuditExport>()
                .orderByDesc(AuditExport::getId);
        if (!SecurityUtils.hasPermission("recruit:audit:approve")) {
            wrapper.eq(AuditExport::getRequesterId, SecurityUtils.userId());
        }
        Page<AuditExport> page = auditExportMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getRecords().stream().map(this::toVo).toList(),
                page.getTotal(), pageNum, pageSize);
    }

    public AuditDtos.ExportDownload downloadExport(Long id) {
        AuditExport entity = requireExport(id);
        if (!SecurityUtils.hasPermission("recruit:audit:approve")
                && !entity.getRequesterId().equals(SecurityUtils.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        if (!"READY".equals(entity.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "导出文件尚未就绪");
        }
        if (entity.getExpireTime() != null && entity.getExpireTime().isBefore(LocalDateTime.now())) {
            entity.setStatus("EXPIRED");
            auditExportMapper.updateById(entity);
            throw new BizException(ErrorCode.BAD_REQUEST, "导出文件已过期，请重新申请");
        }
        if (!StringUtils.hasText(entity.getStoragePath())) {
            throw new BizException(ErrorCode.NOT_FOUND, "导出文件不存在或已被清理");
        }
        record("AUDIT_EXPORT", "DOWNLOAD", "AUDIT_EXPORT", String.valueOf(id),
                "SUCCESS", null, null);
        try {
            return new AuditDtos.ExportDownload(entity.getFileName(),
                    storageService.read(entity.getStoragePath()));
        } catch (Exception e) {
            throw new BizException(ErrorCode.NOT_FOUND, "导出文件不存在或已被清理");
        }
    }

    // ------------------------------------------------------------------
    // 审计告警
    // ------------------------------------------------------------------

    public PageResult<AuditDtos.AlertVO> pageAlerts(String status, String level,
                                                    int pageNum, int pageSize) {
        Page<AuditAlert> page = auditAlertMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AuditAlert>()
                        .eq(StringUtils.hasText(status), AuditAlert::getStatus, status)
                        .eq(StringUtils.hasText(level), AuditAlert::getLevel, level)
                        .orderByDesc(AuditAlert::getId));
        return PageResult.of(page.getRecords().stream().map(this::toVo).toList(),
                page.getTotal(), pageNum, pageSize);
    }

    public void handleAlert(Long id) {
        AuditAlert alert = auditAlertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "告警不存在");
        }
        alert.setStatus("HANDLED");
        auditAlertMapper.updateById(alert);
        record("AUDIT_ALERT", "HANDLE", "AUDIT_ALERT", String.valueOf(id), "SUCCESS", null, null);
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private void appendWithHashChain(AuditLog entry) {
        synchronized (CHAIN_LOCK) {
            AuditLog last = auditLogMapper.selectOne(new LambdaQueryWrapper<AuditLog>()
                    .orderByDesc(AuditLog::getId).last("LIMIT 1"));
            String prevHash = last == null || !StringUtils.hasText(last.getEntryHash())
                    ? GENESIS_HASH : last.getEntryHash();
            entry.setPrevHash(prevHash);
            entry.setEntryHash(MaskUtil.sha256(canonical(entry, prevHash)
                    .getBytes(StandardCharsets.UTF_8)));
            auditLogMapper.insert(entry);
        }
    }

    private String canonical(AuditLog entry, String prevHash) {
        return String.join("|", prevHash,
                nullSafe(entry.getEventType()), nullSafe(entry.getAction()),
                nullSafe(entry.getObjectType()), nullSafe(entry.getObjectId()),
                nullSafe(entry.getResult()), nullSafe(entry.getOperatorId()),
                nullSafe(entry.getTraceId()),
                entry.getEventTime() == null ? "" : entry.getEventTime().toString(),
                nullSafe(entry.getParamsMasked()));
    }

    private String nullSafe(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private void maybeAlert(AuditLog entry) {
        String eventType = entry.getEventType() == null ? "" : entry.getEventType();
        String result = entry.getResult() == null ? "" : entry.getResult();
        String alertType = null;
        String level = "WARN";
        String message = null;
        if ("DENIED".equalsIgnoreCase(result) || eventType.contains("DENIED")) {
            alertType = "DENIED";
            level = "WARN";
            message = "检测到越权或限流拒绝：" + eventType + " / " + entry.getAction();
        } else if (eventType.contains("TOOL") && entry.getParamsMasked() != null
                && entry.getParamsMasked().contains("\"command\"")) {
            alertType = "HIGH_RISK";
            level = "CRITICAL";
            message = "检测到高风险沙箱命令执行：" + entry.getAction();
        } else if ("TOOL_APPROVE".equals(eventType) && "EXPIRE".equalsIgnoreCase(entry.getAction())) {
            alertType = "HIGH_RISK";
            level = "WARN";
            message = "高风险调用审批超时失效";
        } else if ("FAILED".equalsIgnoreCase(result)) {
            int threshold = configService.getInt("audit.alert.failed.threshold", 5);
            Long recent = auditLogMapper.selectCount(new LambdaQueryWrapper<AuditLog>()
                    .eq(AuditLog::getResult, "FAILED")
                    .ge(AuditLog::getEventTime, LocalDateTime.now().minusMinutes(5)));
            if (recent != null && recent >= threshold) {
                alertType = "FAILED_BURST";
                level = "CRITICAL";
                message = "5 分钟内失败操作达到 " + recent + " 次，请排查";
            }
        }
        if (alertType == null) {
            return;
        }
        AuditAlert alert = new AuditAlert();
        alert.setTenantId(0L);
        alert.setAlertType(alertType);
        alert.setLevel(level);
        alert.setEventType(eventType);
        alert.setObjectType(entry.getObjectType());
        alert.setObjectId(entry.getObjectId());
        alert.setMessage(message);
        alert.setStatus("OPEN");
        alert.setCreateTime(LocalDateTime.now());
        auditAlertMapper.insert(alert);
    }

    private void buildExportFile(AuditExport entity, String format) {
        Map<String, Object> filters = JsonUtil.toMap(entity.getFiltersJson());
        List<AuditLog> logs = auditLogMapper.selectList(
                buildQuery(strOf(filters.get("eventType")), longOf(filters.get("operatorId")),
                        strOf(filters.get("startTime")), strOf(filters.get("endTime")))
                        .orderByAsc(AuditLog::getId)
                        .last("LIMIT " + MAX_EXPORT_ROWS));
        byte[] content;
        String ext;
        String contentType;
        if ("XLSX".equals(format)) {
            content = buildXlsx(logs);
            ext = ".xlsx";
            contentType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        } else {
            content = buildCsv(logs).getBytes(StandardCharsets.UTF_8);
            ext = ".csv";
            contentType = "text/csv";
        }
        String fileName = "audit-export-" + entity.getId() + "-"
                + LocalDateTime.now().format(FILE_TS) + ext;
        String path = storageService.store(content, fileName, contentType);
        entity.setFileName(fileName);
        entity.setStoragePath(path);
        entity.setExpireTime(LocalDateTime.now().plusDays(EXPORT_KEEP_DAYS));
        auditExportMapper.updateById(entity);
    }

    private String buildCsv(List<AuditLog> logs) {
        StringBuilder builder = new StringBuilder("\uFEFF");
        builder.append("ID,eventTime,eventType,action,result,operatorId,operatorName,roles,ip,"
                + "objectType,objectId,failReason,traceId\n");
        for (AuditLog log : logs) {
            builder.append(csv(log.getId())).append(',')
                    .append(csv(log.getEventTime())).append(',')
                    .append(csv(log.getEventType())).append(',')
                    .append(csv(log.getAction())).append(',')
                    .append(csv(log.getResult())).append(',')
                    .append(csv(log.getOperatorId())).append(',')
                    .append(csv(log.getOperatorName())).append(',')
                    .append(csv(log.getRoles())).append(',')
                    .append(csv(log.getIp())).append(',')
                    .append(csv(log.getObjectType())).append(',')
                    .append(csv(log.getObjectId())).append(',')
                    .append(csv(log.getFailReason())).append(',')
                    .append(csv(log.getTraceId())).append('\n');
        }
        return builder.toString();
    }

    private byte[] buildXlsx(List<AuditLog> logs) {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("audit");
            String[] headers = {"ID", "事件时间", "事件类型", "动作", "结果", "操作人ID",
                    "操作人", "角色", "IP", "对象类型", "对象ID", "失败原因", "TraceId"};
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }
            int rowIndex = 1;
            for (AuditLog log : logs) {
                Row row = sheet.createRow(rowIndex++);
                row.createCell(0).setCellValue(log.getId() == null ? 0 : log.getId());
                row.createCell(1).setCellValue(log.getEventTime() == null
                        ? "" : log.getEventTime().toString());
                row.createCell(2).setCellValue(nullSafe(log.getEventType()));
                row.createCell(3).setCellValue(nullSafe(log.getAction()));
                row.createCell(4).setCellValue(nullSafe(log.getResult()));
                row.createCell(5).setCellValue(log.getOperatorId() == null ? 0 : log.getOperatorId());
                row.createCell(6).setCellValue(nullSafe(log.getOperatorName()));
                row.createCell(7).setCellValue(nullSafe(log.getRoles()));
                row.createCell(8).setCellValue(nullSafe(log.getIp()));
                row.createCell(9).setCellValue(nullSafe(log.getObjectType()));
                row.createCell(10).setCellValue(nullSafe(log.getObjectId()));
                row.createCell(11).setCellValue(nullSafe(log.getFailReason()));
                row.createCell(12).setCellValue(nullSafe(log.getTraceId()));
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL, "生成 XLSX 导出失败: " + e.getMessage());
        }
    }

    private String csv(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value).replace("\"", "\"\"");
        return "\"" + text + "\"";
    }

    private LambdaQueryWrapper<AuditLog> buildQuery(String eventType, Long operatorId,
                                                    String startTime, String endTime) {
        return new LambdaQueryWrapper<AuditLog>()
                .eq(StringUtils.hasText(eventType), AuditLog::getEventType, eventType)
                .eq(operatorId != null, AuditLog::getOperatorId, operatorId)
                .ge(StringUtils.hasText(startTime), AuditLog::getEventTime, startTime)
                .le(StringUtils.hasText(endTime), AuditLog::getEventTime, endTime);
    }

    private AuditExport requireExport(Long id) {
        AuditExport entity = auditExportMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "导出记录不存在");
        }
        return entity;
    }

    private String resolvedFormat(AuditExport entity) {
        Map<String, Object> filters = JsonUtil.toMap(entity.getFiltersJson());
        return "XLSX".equalsIgnoreCase(strOf(filters.get("format"))) ? "XLSX" : "CSV";
    }

    private String strOf(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Long longOf(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private AuditDtos.ExportVO toVo(AuditExport entity) {
        return new AuditDtos.ExportVO(entity.getId(), entity.getRequesterId(),
                entity.getRequesterName(), entity.getReason(), entity.getStatus(),
                entity.getFileName(), entity.getApproverId(), entity.getApprovalComment(),
                entity.getApproveTime(), entity.getExpireTime(), entity.getCreateTime());
    }

    private AuditDtos.AlertVO toVo(AuditAlert alert) {
        return new AuditDtos.AlertVO(alert.getId(), alert.getAlertType(), alert.getLevel(),
                alert.getEventType(), alert.getObjectType(), alert.getObjectId(),
                alert.getMessage(), alert.getStatus(), alert.getCreateTime());
    }

    private HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletRequestAttributes) {
            return servletRequestAttributes.getRequest();
        }
        return null;
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * 参数脱敏：敏感键替换为 ***。
     */
    static final class MaskSupport {
        private static final String[] SENSITIVE = {"password", "token", "credential", "secret",
                "phone", "mobile", "email", "authorization"};

        static Object mask(Object value) {
            if (value instanceof Map<?, ?> map) {
                Map<String, Object> result = new HashMap<>();
                map.forEach((k, v) -> {
                    String key = String.valueOf(k);
                    if (isSensitive(key)) {
                        result.put(key, "***");
                    } else {
                        result.put(key, mask(v));
                    }
                });
                return result;
            }
            if (value instanceof Iterable<?> iterable) {
                List<Object> list = new ArrayList<>();
                iterable.forEach(item -> list.add(mask(item)));
                return list;
            }
            return value;
        }

        private static boolean isSensitive(String key) {
            String lower = key.toLowerCase();
            for (String s : SENSITIVE) {
                if (lower.contains(s)) {
                    return true;
                }
            }
            return false;
        }
    }
}
