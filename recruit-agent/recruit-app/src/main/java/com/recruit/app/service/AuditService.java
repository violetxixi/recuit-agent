package com.recruit.app.service;

import com.recruit.common.audit.Audit;
import com.recruit.common.audit.AuditRead;
import com.recruit.common.security.LoginUser;
import com.recruit.common.security.SecurityUtils;
import com.recruit.common.util.IdGen;
import com.recruit.common.util.JsonUtil;
import com.recruit.domain.entity.AuditLog;
import com.recruit.infra.mapper.AuditLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.HashMap;
import java.util.Map;

/**
 * 审计写入。业务代码不直接操作审计表，统一由切面/工具管线调用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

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
            LoginUser user = SecurityUtils.currentUser().orElse(null);
            if (user != null) {
                entry.setOperatorId(user.getUserId());
                entry.setOperatorName(user.getNickname());
                entry.setRoles(String.join(",", user.getRoles()));
            }
            HttpServletRequest request = currentRequest();
            if (request != null) {
                entry.setIp(clientIp(request));
                entry.setUserAgent(request.getHeader("User-Agent"));
            }
            auditLogMapper.insert(entry);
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

    public com.recruit.common.api.PageResult<AuditLog> page(String eventType, Long operatorId,
                                                           String startTime, String endTime,
                                                           int pageNum, int pageSize) {
        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AuditLog> wrapper =
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AuditLog>()
                        .eq(eventType != null && !eventType.isBlank(), AuditLog::getEventType, eventType)
                        .eq(operatorId != null, AuditLog::getOperatorId, operatorId)
                        .ge(startTime != null && !startTime.isBlank(), AuditLog::getEventTime, startTime)
                        .le(endTime != null && !endTime.isBlank(), AuditLog::getEventTime, endTime)
                        .orderByDesc(AuditLog::getId);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<AuditLog> page =
                auditLogMapper.selectPage(
                        new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize),
                        wrapper);
        return com.recruit.common.api.PageResult.of(page.getRecords(), page.getTotal(), pageNum, pageSize);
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
                java.util.List<Object> list = new java.util.ArrayList<>();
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
