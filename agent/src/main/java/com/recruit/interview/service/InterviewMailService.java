package com.recruit.interview.service;

import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.dto.InterviewSlot;
import com.recruit.interview.entity.InterviewInvitation;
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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 面试邀约邮件服务（HTML）。
 * <p>
 * 两类邮件：
 * <ol>
 *   <li><b>邀约邮件</b>：发送给候选人，包含面试说明、3 个可选时间段（每个时间段一条确认链接）、
 *       拒绝链接，以及预生成的视频会议链接；</li>
 *   <li><b>会议提醒</b>：面试开始前 10 分钟分别发送给候选人与面试官，附会议时间与链接。</li>
 * </ol>
 * SMTP 复用 spring.mail 配置；未配置时 {@link #isConfigured()} 返回 false，由调用方降级处理。
 */
@Component
public class InterviewMailService {

    private static final Logger log = LoggerFactory.getLogger(InterviewMailService.class);

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA);

    private final ObjectProvider<JavaMailSender> senderProvider;
    private final EmailProperties emailProperties;
    private final InterviewProperties properties;
    private final String mailUsername;

    public InterviewMailService(ObjectProvider<JavaMailSender> senderProvider,
                                EmailProperties emailProperties,
                                InterviewProperties properties,
                                @Value("${spring.mail.username:}") String mailUsername) {
        this.senderProvider = senderProvider;
        this.emailProperties = emailProperties;
        this.properties = properties;
        this.mailUsername = mailUsername;
    }

    /** SMTP 是否已配置完整 */
    public boolean isConfigured() {
        return senderProvider.getIfAvailable() != null && !resolveFrom().isBlank();
    }

    /**
     * 发送面试邀约邮件。
     *
     * @param invitation 邀约记录（含 token、会议链接、候选人/面试官邮箱）
     * @param slots      候选时间段
     * @throws MessagingException 构造/发送失败
     */
    public void sendInvitation(InterviewInvitation invitation, List<InterviewSlot> slots) throws MessagingException {
        MimeMessage message = createMessage(invitation, invitation.getCandidateEmail());
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        helper.setSubject("【面试邀约】" + safe(invitation.getJdTitle(), "招聘岗位")
                + " - " + safe(invitation.getCandidateName(), "候选人"));
        helper.setText(buildInviteHtml(invitation, slots), true);
        send(message, invitation.getCandidateEmail(), "面试邀约");
    }

    /**
     * 发送会议提醒。
     *
     * @param invitation 邀约记录
     * @param candidate  true=发给候选人，false=发给面试官
     * @throws MessagingException 构造/发送失败
     */
    public void sendReminder(InterviewInvitation invitation, boolean candidate) throws MessagingException {
        String to = candidate ? invitation.getCandidateEmail() : invitation.getInterviewerEmail();
        String name = candidate ? safe(invitation.getCandidateName(), "候选人") : "面试官";
        MimeMessage message = createMessage(invitation, to);
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        helper.setSubject("【面试提醒】" + invitation.getScheduledStart().format(DATE_TIME) + " 开始 - "
                + safe(invitation.getCandidateName(), "候选人"));
        helper.setText(buildReminderHtml(invitation, name, candidate), true);
        send(message, to, candidate ? "候选人会议提醒" : "面试官会议提醒");
    }

    // ==================== 内部实现 ====================

    /** 创建基础邮件并设置收发件人 */
    private MimeMessage createMessage(InterviewInvitation invitation, String to) throws MessagingException {
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            throw new MessagingException("未配置邮件服务器（spring.mail.host 为空）");
        }
        if (to == null || to.isBlank()) {
            throw new MessagingException("收件人邮箱为空");
        }
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        helper.setFrom(resolveFrom(), emailProperties.getFromName());
        helper.setTo(to);
        // 候选人回复邮件时直接回到面试官邮箱
        if (invitation.getInterviewerEmail() != null && !invitation.getInterviewerEmail().isBlank()) {
            helper.setReplyTo(invitation.getInterviewerEmail());
        }
        return message;
    }

    private void send(MimeMessage message, String to, String scene) throws MessagingException {
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            throw new MessagingException("未配置邮件服务器（spring.mail.host 为空）");
        }
        try {
            sender.send(message);
            log.info("{}邮件已发送 to={}", scene, maskEmail(to));
        } catch (Exception e) {
            throw new MessagingException(scene + "邮件发送失败：" + e.getMessage(), e);
        }
    }

    /** 邀约邮件正文 */
    private String buildInviteHtml(InterviewInvitation invitation, List<InterviewSlot> slots) {
        String candidate = escape(safe(invitation.getCandidateName(), "候选人"));
        String jdTitle = escape(safe(invitation.getJdTitle(), "招聘岗位"));
        String meetingUrl = invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl();
        long ttlHours = Math.max(properties.getConfirmTokenTtlHours(), 1);

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#303133;line-height:1.7;max-width:640px\">");
        html.append("<h2 style=\"color:#409EFF;margin-bottom:8px\">面试邀约</h2>");
        html.append("<p>您好，<b>").append(candidate).append("</b>：</p>");
        html.append("<p>您应聘的「<b>").append(jdTitle)
                .append("</b>」岗位已完成 AI 初筛，Agent 综合评分 <b style=\"color:#67C23A\">")
                .append(invitation.getScore()).append("</b> 分，现邀请您参加视频面试。</p>");

        html.append("<h3 style=\"margin:20px 0 8px\">面试说明</h3>");
        html.append("<ul style=\"margin:0;padding-left:20px\">");
        html.append("<li>面试形式：视频面试（Jitsi Meet），预计 45-60 分钟</li>");
        html.append("<li>面试岗位：").append(jdTitle).append("</li>");
        html.append("<li>请从下方 3 个时间段中选择 1 个，点击对应按钮即可完成确认</li>");
        html.append("<li>确认成功后，系统会在面试开始前 10 分钟再次发送会议提醒</li>");
        html.append("</ul>");

        html.append("<h3 style=\"margin:20px 0 8px\">可选时间段</h3>");
        for (InterviewSlot slot : slots) {
            String link = confirmLink(invitation.getToken(), slot.getSlotId());
            html.append("<div style=\"border:1px solid #EBEEF5;border-radius:6px;padding:12px 16px;margin-bottom:10px\">")
                    .append("<span style=\"display:inline-block;min-width:220px;font-weight:600\">")
                    .append(escape(safe(slot.getLabel()))).append("</span>")
                    .append("<a href=\"").append(link)
                    .append("\" style=\"display:inline-block;background:#409EFF;color:#fff;text-decoration:none;")
                    .append("padding:6px 16px;border-radius:4px;margin-left:12px\">确认该时间段</a>")
                    .append("</div>");
        }
        html.append("<p style=\"color:#909399\">如以上时间均不合适，可点击 <a href=\"")
                .append(rejectLink(invitation.getToken()))
                .append("\" style=\"color:#F56C6C\">拒绝本次邀约</a>。</p>");

        html.append("<h3 style=\"margin:20px 0 8px\">视频会议链接（已预生成）</h3>");
        html.append("<p><a href=\"").append(escape(meetingUrl)).append("\" style=\"color:#409EFF\">")
                .append(escape(meetingUrl)).append("</a></p>");

        html.append("<p style=\"color:#909399;font-size:12px;margin-top:24px\">确认链接 ")
                .append(ttlHours).append(" 小时内有效，请勿转发给他人。如非本人操作，请忽略本邮件。</p>");
        html.append("</div>");
        return html.toString();
    }

    /** 会议提醒正文 */
    private String buildReminderHtml(InterviewInvitation invitation, String greetingName, boolean candidate) {
        String jdTitle = escape(safe(invitation.getJdTitle(), "招聘岗位"));
        String meetingUrl = escape(invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl());
        String start = invitation.getScheduledStart().format(DATE_TIME);
        String end = invitation.getScheduledEnd() == null ? "" : invitation.getScheduledEnd().format(DATE_TIME);

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#303133;line-height:1.7;max-width:640px\">");
        html.append("<h2 style=\"color:#E6A23C;margin-bottom:8px\">面试提醒</h2>");
        html.append("<p>").append(escape(greetingName)).append("，您好：</p>");
        html.append("<p>「<b>").append(jdTitle).append("</b>」岗位的视频面试将在约 ")
                .append(properties.getMeetingAdvanceMinutes()).append(" 分钟后开始，请提前调试设备并进入会议。</p>");
        html.append("<ul style=\"margin:0;padding-left:20px\">");
        html.append("<li>开始时间：").append(start).append("</li>");
        if (!end.isBlank()) {
            html.append("<li>结束时间：").append(end).append("</li>");
        }
        if (!candidate) {
            html.append("<li>候选人：").append(escape(safe(invitation.getCandidateName(), "候选人"))).append("</li>");
        }
        html.append("</ul>");
        html.append("<p style=\"margin-top:16px\">会议链接：<a href=\"").append(meetingUrl)
                .append("\" style=\"color:#409EFF\">").append(meetingUrl).append("</a></p>");
        html.append("<p style=\"color:#909399;font-size:12px;margin-top:24px\">本邮件由 AI 招聘智能体自动发送，请勿回复。</p>");
        html.append("</div>");
        return html.toString();
    }

    /** 确认链接（HTML 属性中 & 需转义为 &amp;） */
    private String confirmLink(String token, int slotId) {
        return escape(trimTrailingSlash(properties.getPublicBaseUrl())
                + "/interviews/confirm?token=" + token + "&slot=" + slotId);
    }

    /** 拒绝链接 */
    private String rejectLink(String token) {
        return escape(trimTrailingSlash(properties.getPublicBaseUrl())
                + "/interviews/reject?token=" + token);
    }

    /** 发件人地址：优先 email.from-address，其次 spring.mail.username */
    private String resolveFrom() {
        String from = emailProperties.getFromAddress();
        if (from != null && !from.isBlank()) {
            return from.trim();
        }
        return mailUsername == null ? "" : mailUsername.trim();
    }

    private String trimTrailingSlash(String base) {
        String value = base == null || base.isBlank() ? "http://localhost:8080/recruit" : base.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    /** 空值兜底文案 */
    private String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /** HTML 转义，避免简历/JD 中的特殊字符破坏邮件结构 */
    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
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
