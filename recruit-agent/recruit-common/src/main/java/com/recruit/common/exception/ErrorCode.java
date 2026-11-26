package com.recruit.common.exception;

import lombok.Getter;

/**
 * 业务错误码。对照 SSD 6.5 的错误码约定。
 */
@Getter
public enum ErrorCode {

    SUCCESS(200, "操作成功"),
    BAD_REQUEST(400, "请求参数不合法"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "没有操作权限"),
    NOT_FOUND(404, "资源不存在"),
    CONFLICT(409, "数据状态冲突"),
    RATE_LIMITED(429, "操作过于频繁，请稍后再试"),
    INTERNAL(500, "系统繁忙，请稍后重试"),
    SERVICE_UNAVAILABLE(503, "依赖服务不可用"),

    RECRUIT_LOGIN_FAILED(401, "用户名或密码错误"),
    RECRUIT_LOGIN_LOCKED(423, "账号已被临时锁定，请稍后再试"),
    RECRUIT_LOGIN_RATE_LIMITED(429, "登录尝试过于频繁，请稍后再试"),
    RECRUIT_TOKEN_INVALID(401, "登录凭证无效"),
    RECRUIT_MAIL_AUTH_FAILED(400, "邮箱授权失败，请检查主机、端口与授权码"),
    RECRUIT_MAIL_DUPLICATE(409, "该邮箱已存在"),
    RECRUIT_MAIL_NOT_FOUND(404, "邮箱账户不存在"),
    RECRUIT_EMAIL_NOT_FOUND(404, "邮件不存在"),
    RECRUIT_RESUME_NOT_FOUND(404, "简历不存在"),
    RECRUIT_JOB_NOT_FOUND(404, "岗位不存在"),
    RECRUIT_MATCH_NOT_FOUND(404, "匹配记录不存在"),
    RECRUIT_INVITATION_NOT_FOUND(404, "邀约不存在"),
    RECRUIT_INVITATION_STATUS_INVALID(409, "当前邀约状态不允许该操作"),
    RECRUIT_INVITE_DUPLICATE(409, "同一候选人与岗位 7 天内已存在邀约"),
    RECRUIT_INVITE_APPROVER_SELF(403, "审批人不能是发起人"),
    RECRUIT_BLACKLISTED(403, "该收件人已在黑名单/退订名单中"),
    RECRUIT_TOOL_NOT_FOUND(404, "工具不存在"),
    RECRUIT_TOOL_NOT_PUBLISHED(409, "工具未发布"),
    RECRUIT_TOOL_SCHEMA_INVALID(400, "工具参数不符合 Schema"),
    RECRUIT_TOOL_APPROVER_SELF(403, "审批人不能是调用发起人"),
    RECRUIT_TOOL_RATE_LIMITED(429, "工具调用超出频率限制"),
    RECRUIT_TOOL_SANDBOX_DENIED(403, "工具调用被沙箱策略拒绝"),
    RECRUIT_TOOL_INVOCATION_NOT_FOUND(404, "工具调用记录不存在"),
    RECRUIT_CONCURRENT_MODIFIED(409, "数据已被他人修改，请刷新后重试"),
    RECRUIT_LLM_UNAVAILABLE(503, "模型服务不可用，已降级为规则处理");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
