package com.recruit.common.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 审计注解：标注在 Controller 方法上，由 AuditAspect 统一写入 t_recruit_audit_log。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Audit {

    /** 事件类型，如 MAIL_AUTH / INVITE_SEND / TOOL_APPROVE */
    String event();

    /** 动作描述 */
    String action();

    /** 对象类型 */
    String objectType() default "";
}
