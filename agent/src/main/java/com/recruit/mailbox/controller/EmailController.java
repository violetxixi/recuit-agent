package com.recruit.mailbox.controller;

import com.recruit.common.Result;
import com.recruit.mailbox.dto.BindEmailRequest;
import com.recruit.mailbox.dto.ImapConfigRequest;
import com.recruit.mailbox.dto.ImapTestResult;
import com.recruit.mailbox.dto.MailboxActionRequest;
import com.recruit.mailbox.dto.MailboxInfoResponse;
import com.recruit.mailbox.dto.SendCodeRequest;
import com.recruit.mailbox.dto.SendCodeResponse;
import com.recruit.mailbox.service.EmailBindService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户邮箱绑定接口（支持一对多，最多 5 个）。
 * 路径前缀（含 context-path）：/recruit/user/email
 * <p>
 * 全部需要登录（SecurityConfig 仅放行 /auth/** 与 /health），
 * 用户身份统一从 JWT 解析（CurrentUserHolder），请求体不接收 userId。
 * 绑定 / 解绑 / 设为默认 都必须携带发往该邮箱的验证码。
 */
@RestController
@RequestMapping("/user/email")
public class EmailController {

    private final EmailBindService service;

    public EmailController(EmailBindService service) {
        this.service = service;
    }

    /** 当前用户全部邮箱（默认邮箱排最前）；未绑定时返回空数组 */
    @GetMapping
    public Result<List<MailboxInfoResponse>> list() {
        return Result.success(service.listAll());
    }

    /** 兼容旧前端：返回默认邮箱信息（无默认时回退最早绑定的一条），未绑定 data 为 null */
    @GetMapping("/current")
    public Result<MailboxInfoResponse> current() {
        return Result.success(service.getCurrent());
    }

    /** 发送验证码；purpose=BIND（默认）/UNBIND/DEFAULT，验证码按用途隔离 */
    @PostMapping("/code")
    public Result<SendCodeResponse> sendCode(@Valid @RequestBody SendCodeRequest request) {
        return Result.success(service.sendCode(request.getEmail(), request.getPurpose()));
    }

    /** 绑定新邮箱（首个邮箱自动设为默认） */
    @PostMapping("/bind")
    public Result<MailboxInfoResponse> bind(@Valid @RequestBody BindEmailRequest request) {
        return Result.success(service.bind(request.getEmail(), request.getCode()));
    }

    /** 解绑邮箱（需验证码）；解绑默认邮箱后自动提升最早的剩余邮箱为默认 */
    @PostMapping("/unbind")
    public Result<Void> unbind(@Valid @RequestBody MailboxActionRequest request) {
        service.unbind(request.getEmail(), request.getCode());
        return Result.success();
    }

    /** 设为默认邮箱（需验证码）；Agent 邮件工具与 IMAP 配置只作用于默认邮箱 */
    @PutMapping("/default")
    public Result<MailboxInfoResponse> setDefault(@Valid @RequestBody MailboxActionRequest request) {
        return Result.success(service.setDefault(request.getEmail(), request.getCode()));
    }

    /** 保存默认邮箱的 IMAP 连接配置（密码 AES 加密存储，返回脱敏） */
    @PutMapping("/imap-config")
    public Result<MailboxInfoResponse> saveImapConfig(@Valid @RequestBody ImapConfigRequest request) {
        return Result.success(service.saveImapConfig(request));
    }

    /** IMAP 连接测试（结果以 success/message 返回，不抛网络异常） */
    @PostMapping("/imap-test")
    public Result<ImapTestResult> testImap(@Valid @RequestBody ImapConfigRequest request) {
        return Result.success(service.testImap(request));
    }
}
