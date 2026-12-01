package com.recruit.mailbox.service;

import com.recruit.mailbox.config.EmailProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 验证邮件发送服务（SMTP）。
 * <p>
 * 未配置 SMTP 时不阻塞整个功能：{@link #isConfigured()} 返回 false，
 * 由 {@link EmailBindService} 走"开发模式"（验证码写日志 + 响应返回 devCode）。
 * <p>
 * JavaMailSender 之所以用 {@link ObjectProvider} 懒取：
 * spring.mail.host 为空时自动配置可能不会注册该 Bean，直接构造注入会启动失败。
 */
@Component
public class MailSendService {

    private static final Logger log = LoggerFactory.getLogger(MailSendService.class);

    private final ObjectProvider<JavaMailSender> senderProvider;
    private final EmailProperties properties;
    private final String mailHost;
    private final String mailUsername;
    private final String mailPassword;

    public MailSendService(ObjectProvider<JavaMailSender> senderProvider,
                           EmailProperties properties,
                           @Value("${spring.mail.host:}") String mailHost,
                           @Value("${spring.mail.username:}") String mailUsername,
                           @Value("${spring.mail.password:}") String mailPassword) {
        this.senderProvider = senderProvider;
        this.properties = properties;
        this.mailHost = mailHost;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
    }

    /** SMTP 是否已配置完整（有 JavaMailSender + host + 密码 + 发件人地址） */
    public boolean isConfigured() {
        return senderProvider.getIfAvailable() != null
                && mailHost != null && !mailHost.isBlank()
                && mailPassword != null && !mailPassword.isBlank()
                && !resolveFrom().isBlank();
    }

    /**
     * 发送邮箱验证码（默认用途文案为"绑定"）。
     *
     * @param to   目标邮箱
     * @param code 6 位验证码
     * @throws MessagingException 构造/发送邮件失败（由调用方转为业务提示）
     */
    public void sendVerificationCode(String to, String code) throws MessagingException {
        sendVerificationCode(to, code, "绑定");
    }

    /**
     * 发送邮箱验证码，按用途（绑定/解绑/设为默认）生成主题与正文，
     * 让收件人能明确本次验证码要执行什么操作。
     *
     * @param to     目标邮箱
     * @param code   6 位验证码
     * @param action 操作名称：绑定 / 解绑 / 设为默认
     * @throws MessagingException 构造/发送邮件失败（由调用方转为业务提示）
     */
    public void sendVerificationCode(String to, String code, String action) throws MessagingException {
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            throw new MessagingException("未配置邮件服务器（spring.mail.host 为空）");
        }
        String act = (action == null || action.isBlank()) ? "绑定" : action.trim();
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(resolveFrom(), properties.getFromName());
            helper.setTo(to);
            helper.setSubject("【" + properties.getFromName() + "】邮箱" + act + "验证码");
            helper.setText(buildContent(code, act), false);
            sender.send(message);
            log.info("验证码邮件已发送 to={}, action={}", maskEmail(to), act);
        } catch (MessagingException e) {
            throw e;
        } catch (Exception e) {
            // MimeMessageHelper 可能抛编码异常，sender.send 可能抛 MailException，统一转为可读消息
            throw new MessagingException("发送验证邮件失败：" + e.getMessage(), e);
        }
    }

    /** 发件人地址：优先 email.from-address，其次 spring.mail.username */
    private String resolveFrom() {
        String from = properties.getFromAddress();
        if (from != null && !from.isBlank()) {
            return from.trim();
        }
        return mailUsername == null ? "" : mailUsername.trim();
    }

    /** 纯文本验证邮件正文 */
    private String buildContent(String code, String action) {
        long minutes = Math.max(properties.getCodeTtlSeconds() / 60, 1);
        return "您好：\n\n"
                + "您正在「" + action + "」邮箱（账号平台：" + properties.getFromName() + "），本次验证码为：\n\n"
                + "    " + code + "\n\n"
                + "验证码 " + minutes + " 分钟内有效，请勿泄露给他人。\n"
                + "如非本人操作，请忽略本邮件。\n";
    }

    /** 日志脱敏：ab***@example.com */
    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        int at = email.indexOf('@');
        String name = email.substring(0, at);
        String domain = email.substring(at);
        if (name.length() <= 2) return "***" + domain;
        return name.substring(0, 2) + "***" + domain;
    }
}
