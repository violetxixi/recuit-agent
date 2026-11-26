package com.recruit.app.aspect;

import com.recruit.app.service.AuditService;
import com.recruit.common.audit.Audit;
import com.recruit.common.audit.AuditRead;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

/**
 * 审计切面：覆盖成功与失败调用。
 */
@Aspect
@Component
@RequiredArgsConstructor
public class AuditAspect {

    private final AuditService auditService;

    @Around("@annotation(audit)")
    public Object aroundAudit(ProceedingJoinPoint joinPoint, Audit audit) throws Throwable {
        try {
            Object result = joinPoint.proceed();
            auditService.record(audit.event(), audit.action(), audit.objectType(),
                    null, "SUCCESS", joinPoint.getArgs(), null);
            return result;
        } catch (Throwable e) {
            auditService.record(audit.event(), audit.action(), audit.objectType(),
                    null, "FAILED", joinPoint.getArgs(), e.getMessage());
            throw e;
        }
    }

    @Around("@annotation(auditRead)")
    public Object aroundAuditRead(ProceedingJoinPoint joinPoint, AuditRead auditRead) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String result = "SUCCESS";
        try {
            return joinPoint.proceed();
        } catch (Throwable e) {
            result = "FAILED";
            throw e;
        } finally {
            auditService.record(auditRead.event(), "READ", auditRead.objectType(),
                    null, result, signature.getParameterNames() == null ? null
                            : java.util.Arrays.toString(joinPoint.getArgs()), null);
        }
    }
}
