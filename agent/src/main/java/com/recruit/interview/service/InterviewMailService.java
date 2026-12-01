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
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 面试邀约邮件服务（HTML）。
 * <p>
 * 三类邮件：
 * <ol>
 *   <li><b>邀约邮件</b>：发送给候选人，包含面试说明、3 个可选时间段（每个时间段一条确认链接）、
 *       拒绝链接，以及预生成的视频会议链接；</li>
 *   <li><b>确认邮件</b>：候选人确认时间段后立即发送，附会议时间、会议链接与 iCalendar（.ics）日历文件；</li>
 *   <li><b>会议提醒</b>：面试开始前 10 分钟分别发送给候选人与面试官，附会议时间、链接与 .ics 日历文件。</li>
 * </ol>
 * .ics 附件让候选人/面试官一键把面试加入本地日历（Outlook、Apple 日历、Google 日历等），
 * 即「日程同步」能力，不依赖任何外部日历服务。
 * SMTP 复用 spring.mail 配置；未配置时 {@link #isConfigured()} 返回 false，由调用方降级处理。
 */
@Component
public class InterviewMailService {

    private static final Logger log = LoggerFactory.getLogger(InterviewMailService.class);

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA);

    /** iCalendar 时间格式：UTC 时间（如 20261203T060000Z），兼容 Outlook / Apple 日历 / Google 日历 */
    private static final DateTimeFormatter ICS_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private final ObjectProvider<JavaMailSender> senderProvider;
    private final EmailProperties emailProperties;
    private final InterviewProperties properties;
    private final String mailHost;
    private final String mailUsername;
    private final String mailPassword;

    public InterviewMailService(ObjectProvider<JavaMailSender> senderProvider,
                                EmailProperties emailProperties,
                                InterviewProperties properties,
                                @Value("${spring.mail.host:}") String mailHost,
                                @Value("${spring.mail.username:}") String mailUsername,
                                @Value("${spring.mail.password:}") String mailPassword) {
        this.senderProvider = senderProvider;
        this.emailProperties = emailProperties;
        this.properties = properties;
        this.mailHost = mailHost;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
    }

    /** SMTP 是否已配置完整（host + 密码 + 发件人） */
    public boolean isConfigured() {
        return senderProvider.getIfAvailable() != null
                && mailHost != null && !mailHost.isBlank()
                && mailPassword != null && !mailPassword.isBlank()
                && !resolveFrom().isBlank();
    }

    /** 开发模式下的默认发件/面试官邮箱；未配置时回退本地占位地址 */
    public String defaultMailboxEmail() {
        String from = resolveFrom();
        return from == null || from.isBlank() ? "dev@localhost" : from;
    }

    /**
     * 发送面试邀约邮件（兼容旧调用：不附带 AI 面试链接）。
     *
     * @param invitation 邀约记录（含 token、会议链接、候选人/面试官邮箱）
     * @param slots      候选时间段
     * @throws MessagingException 构造/发送失败
     */
    public void sendInvitation(InterviewInvitation invitation, List<InterviewSlot> slots) throws MessagingException {
        sendInvitation(invitation, slots, null);
    }

    /**
     * 发送面试邀约邮件（附带候选人 AI 面试链接）。
     *
     * @param invitation   邀约记录（含 token、会议链接、候选人/面试官邮箱）
     * @param slots        候选时间段
     * @param aiInterviewUrl 候选人 AI 面试链接；为空时正文不展示该模块
     * @throws MessagingException 构造/发送失败
     */
    public void sendInvitation(InterviewInvitation invitation, List<InterviewSlot> slots,
                               String aiInterviewUrl) throws MessagingException {
        if (!isConfigured()) {
            log.warn("开发模式：SMTP 未配置，跳过面试邀约邮件 invitationId={}, to={}",
                    invitation.getId(), maskEmail(invitation.getCandidateEmail()));
            return;
        }
        MimeMessage message = createMessage(invitation, invitation.getCandidateEmail());
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        helper.setSubject("【面试邀约】" + safe(invitation.getJdTitle(), "招聘岗位")
                + " - " + safe(invitation.getCandidateName(), "候选人"));
        helper.setText(buildInviteHtml(invitation, slots, aiInterviewUrl), true);
        send(message, invitation.getCandidateEmail(), "面试邀约");
    }

    /**
     * 发送面试确认邮件（候选人确认时间段后立即发送）。
     * <p>
     * 邮件附 iCalendar（.ics）文件，候选人点击附件即可把面试加入本地日历。
     * 该邮件属于「锦上添花」的通知：调用方必须 try-catch 包裹，发送失败不得影响确认结果。
     *
     * @param invitation 已确认的邀约记录（scheduledStart 必须非空）
     * @throws MessagingException 构造/发送失败
     */
    public void sendConfirmed(InterviewInvitation invitation) throws MessagingException {
        if (invitation.getScheduledStart() == null) {
            throw new MessagingException("面试时间缺失，无法发送确认邮件");
        }
        MimeMessage message = createMessage(invitation, invitation.getCandidateEmail());
        // multipart=true：正文（HTML）之外还要挂载 .ics 附件
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setSubject("【面试确认】" + safe(invitation.getJdTitle(), "招聘岗位") + " - "
                + invitation.getScheduledStart().format(DATE_TIME));
        helper.setText(buildConfirmedHtml(invitation), true);
        attachIcs(helper, invitation);
        send(message, invitation.getCandidateEmail(), "面试确认");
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
        // multipart=true：提醒邮件同时附带 .ics，方便面试官/候选人直接加入日历
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setSubject("【面试提醒】" + invitation.getScheduledStart().format(DATE_TIME) + " 开始 - "
                + safe(invitation.getCandidateName(), "候选人"));
        helper.setText(buildReminderHtml(invitation, name, candidate), true);
        attachIcs(helper, invitation);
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
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            // 注意：setFrom(String, String) 除 MessagingException 外还会抛出受检的 UnsupportedEncodingException，
            // 这里统一包装成 MessagingException，避免上层调用方被迫声明该异常
            helper.setFrom(resolveFrom(), emailProperties.getFromName());
            helper.setTo(to);
            // 候选人回复邮件时直接回到面试官邮箱
            if (invitation.getInterviewerEmail() != null && !invitation.getInterviewerEmail().isBlank()) {
                helper.setReplyTo(invitation.getInterviewerEmail());
            }
        } catch (MessagingException e) {
            throw e;
        } catch (Exception e) {
            throw new MessagingException("构建邮件失败：" + e.getMessage(), e);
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
    private String buildInviteHtml(InterviewInvitation invitation, List<InterviewSlot> slots,
                                   String aiInterviewUrl) {
        String candidate = escape(safe(invitation.getCandidateName(), "候选人"));
        String jdTitle = escape(safe(invitation.getJdTitle(), "招聘岗位"));
        String meetingUrl = invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl();
        boolean onsite = InterviewInvitation.MODE_ONSITE.equals(effectiveMode(invitation));
        String location = escape(safe(invitation.getLocation(), ""));
        String note = escapeMultiline(invitation.getNote());
        long ttlHours = Math.max(properties.getConfirmTokenTtlHours(), 1);

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#303133;line-height:1.7;max-width:640px\">");
        html.append("<h2 style=\"color:#409EFF;margin-bottom:8px\">面试邀约</h2>");
        html.append("<p>您好，<b>").append(candidate).append("</b>：</p>");
        boolean hasScore = invitation.getScore() != null && invitation.getScore().doubleValue() > 0;
        html.append("<p>您应聘的「<b>").append(jdTitle).append("</b>」岗位");
        if (hasScore) {
            html.append("已完成 AI 初筛，Agent 综合评分 <b style=\"color:#67C23A\">")
                    .append(invitation.getScore()).append("</b> 分，");
        }
        html.append("现邀请您参加").append(onsite ? "现场面试" : "视频面试").append("。</p>");

        html.append("<h3 style=\"margin:20px 0 8px\">面试说明</h3>");
        html.append("<ul style=\"margin:0;padding-left:20px\">");
        html.append("<li>面试形式：").append(onsite ? "现场面试" : "视频面试（Jitsi Meet）")
                .append("，预计 45-60 分钟</li>");
        html.append("<li>面试岗位：").append(jdTitle).append("</li>");
        html.append("<li>请从下方 ").append(slots.size()).append(" 个时间段中选择 1 个，点击对应按钮即可完成确认</li>");
        html.append("<li>确认成功后，系统会在面试开始前 ").append(properties.getMeetingAdvanceMinutes())
                .append(" 分钟再次发送面试提醒</li>");
        html.append("</ul>");

        html.append("<h3 style=\"margin:20px 0 8px\">可选时间段</h3>");
        for (InterviewSlot slot : slots) {
            String link = confirmLink(invitation.getToken(), slot.getSlotId());
            html.append("<div style=\"border:1px solid #EBEEF5;border-radius:6px;padding:12px 16px;margin-bottom:10px\">")
                    .append("<span style=\"display:inline-block;min-width:220px;font-weight:600\">")
                    .append(escape(safe(slot.getLabel(), "待定"))).append("</span>")
                    .append("<a href=\"").append(link)
                    .append("\" style=\"display:inline-block;background:#409EFF;color:#fff;text-decoration:none;")
                    .append("padding:6px 16px;border-radius:4px;margin-left:12px\">确认该时间段</a>")
                    .append("</div>");
        }
        html.append("<p style=\"color:#909399\">如以上时间均不合适，可点击 <a href=\"")
                .append(rejectLink(invitation.getToken()))
                .append("\" style=\"color:#F56C6C\">拒绝本次邀约</a>。</p>");

        if (onsite) {
            html.append("<h3 style=\"margin:20px 0 8px\">面试地点</h3>");
            html.append("<p>").append(location).append("</p>");
        } else {
            html.append("<h3 style=\"margin:20px 0 8px\">视频会议链接（已预生成）</h3>");
            html.append("<p><a href=\"").append(escape(meetingUrl)).append("\" style=\"color:#409EFF\">")
                    .append(escape(meetingUrl)).append("</a></p>");
        }
        // 笔试链接：由邀约发起流程自动创建场次后传入；生成失败时为空，此处整段跳过
        if (aiInterviewUrl != null && !aiInterviewUrl.isBlank()) {
            String aiUrl = escape(aiInterviewUrl);
            html.append("<h3 style=\"margin:20px 0 8px\">在线笔试（面试前必做）</h3>");
            html.append("<p>笔试会结合岗位要求与您的简历进行多轮文字提问，完成后自动生成能力评估供招聘方参考，")
                    .append("预计 10 分钟左右。请在确认面试时间前完成笔试。</p>");
            html.append("<p><a href=\"").append(aiUrl)
                    .append("\" style=\"display:inline-block;background:#67C23A;color:#fff;text-decoration:none;")
                    .append("padding:8px 20px;border-radius:4px\">进入笔试</a></p>");
            html.append("<p style=\"color:#909399;font-size:12px\">该链接无需登录即可访问，请在有效期内完成；")
                    .append("如已开始，可继续作答剩余问题。</p>");
        }
        if (!note.isBlank()) {
            html.append("<h3 style=\"margin:20px 0 8px\">补充说明</h3>");
            html.append("<p style=\"color:#606266\">").append(note).append("</p>");
        }

        html.append("<p style=\"color:#909399;font-size:12px;margin-top:24px\">确认链接 ")
                .append(ttlHours).append(" 小时内有效，请勿转发给他人。如非本人操作，请忽略本邮件。</p>");
        html.append("</div>");
        return html.toString();
    }

    /** 会议提醒正文 */
    private String buildReminderHtml(InterviewInvitation invitation, String greetingName, boolean candidate) {
        String jdTitle = escape(safe(invitation.getJdTitle(), "招聘岗位"));
        String meetingUrl = escape(invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl());
        boolean onsite = InterviewInvitation.MODE_ONSITE.equals(effectiveMode(invitation));
        String location = escape(safe(invitation.getLocation(), ""));
        String note = escapeMultiline(invitation.getNote());
        String start = invitation.getScheduledStart().format(DATE_TIME);
        String end = invitation.getScheduledEnd() == null ? "" : invitation.getScheduledEnd().format(DATE_TIME);

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#303133;line-height:1.7;max-width:640px\">");
        html.append("<h2 style=\"color:#E6A23C;margin-bottom:8px\">面试提醒</h2>");
        html.append("<p>").append(escape(greetingName)).append("，您好：</p>");
        html.append("<p>「<b>").append(jdTitle).append("</b>」岗位的").append(onsite ? "现场面试" : "视频面试")
                .append("将在约 ").append(properties.getMeetingAdvanceMinutes())
                .append(" 分钟后开始，请提前做好准备。</p>");
        html.append("<ul style=\"margin:0;padding-left:20px\">");
        html.append("<li>开始时间：").append(start).append("</li>");
        if (!end.isBlank()) {
            html.append("<li>结束时间：").append(end).append("</li>");
        }
        if (onsite) {
            html.append("<li>面试地点：").append(location).append("</li>");
        }
        if (!candidate) {
            html.append("<li>候选人：").append(escape(safe(invitation.getCandidateName(), "候选人"))).append("</li>");
        }
        html.append("</ul>");
        if (!onsite) {
            html.append("<p style=\"margin-top:16px\">会议链接：<a href=\"").append(meetingUrl)
                    .append("\" style=\"color:#409EFF\">").append(meetingUrl).append("</a></p>");
        }
        if (!note.isBlank()) {
            html.append("<p style=\"color:#606266\"><b>补充说明：</b>").append(note).append("</p>");
        }
        html.append("<p style=\"color:#909399;font-size:12px;margin-top:24px\">本邮件由 AI 招聘智能体自动发送，请勿回复。</p>");
        html.append("</div>");
        return html.toString();
    }

    /** 确认成功邮件正文 */
    private String buildConfirmedHtml(InterviewInvitation invitation) {
        String jdTitle = escape(safe(invitation.getJdTitle(), "招聘岗位"));
        String meetingUrl = escape(invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl());
        boolean onsite = InterviewInvitation.MODE_ONSITE.equals(effectiveMode(invitation));
        String location = escape(safe(invitation.getLocation(), ""));
        String note = escapeMultiline(invitation.getNote());
        String start = invitation.getScheduledStart().format(DATE_TIME);
        String end = invitation.getScheduledEnd() == null ? "" : invitation.getScheduledEnd().format(DATE_TIME);

        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#303133;line-height:1.7;max-width:640px\">");
        html.append("<h2 style=\"color:#67C23A;margin-bottom:8px\">面试时间已确认</h2>");
        html.append("<p>").append(escape(safe(invitation.getCandidateName(), "候选人"))).append("，您好：</p>");
        html.append("<p>您应聘的「<b>").append(jdTitle).append("</b>」岗位面试时间已确认，请按时参加。</p>");
        html.append("<ul style=\"margin:0;padding-left:20px\">");
        html.append("<li>开始时间：").append(start).append("</li>");
        if (!end.isBlank()) {
            html.append("<li>结束时间：").append(end).append("</li>");
        }
        html.append("<li>面试形式：").append(onsite ? "现场面试" : "视频面试（Jitsi Meet）")
                .append("，预计 45-60 分钟</li>");
        if (onsite) {
            html.append("<li>面试地点：").append(location).append("</li>");
        }
        html.append("</ul>");
        if (!onsite) {
            html.append("<p style=\"margin-top:16px\">会议链接：<a href=\"").append(meetingUrl)
                    .append("\" style=\"color:#409EFF\">").append(meetingUrl).append("</a></p>");
        }
        if (!note.isBlank()) {
            html.append("<p style=\"color:#606266\"><b>补充说明：</b>").append(note).append("</p>");
        }
        html.append("<p style=\"color:#606266\">邮件附件为日历文件（.ics），双击即可将面试加入 Outlook / Apple 日历 / Google 日历，")
                .append("面试开始前 ").append(properties.getMeetingAdvanceMinutes()).append(" 分钟还会再次发送提醒。</p>");
        html.append("<p style=\"color:#909399;font-size:12px;margin-top:24px\">本邮件由 AI 招聘智能体自动发送，请勿回复。</p>");
        html.append("</div>");
        return html.toString();
    }

    // ==================== iCalendar（日程同步） ====================

    /**
     * 生成 iCalendar（RFC 5545 精简版）内容：单个 VEVENT + 提前 N 分钟提醒。
     * <p>
     * 时间统一转换为 UTC（带 Z 后缀），避免不同客户端时区解析差异；
     * 会议链接同时写入 DESCRIPTION / LOCATION / URL，方便日历客户端一键入会。
     * 面试时间缺失时返回空字符串，调用方跳过附件（不阻断邮件正文发送）。
     */
    String buildIcs(InterviewInvitation invitation) {
        LocalDateTime start = invitation.getScheduledStart();
        if (start == null) {
            return "";
        }
        LocalDateTime end = invitation.getScheduledEnd();
        if (end == null || !end.isAfter(start)) {
            end = start.plusHours(1);
        }
        String jdTitle = safe(invitation.getJdTitle(), "招聘岗位");
        String candidate = safe(invitation.getCandidateName(), "候选人");
        boolean onsite = InterviewInvitation.MODE_ONSITE.equals(effectiveMode(invitation));
        String meetingUrl = invitation.getMeetingUrl() == null ? "" : invitation.getMeetingUrl().trim();
        String location = onsite ? safe(invitation.getLocation(), "面试地点待定") : meetingUrl;
        String note = safe(invitation.getNote(), "");
        String uid = "interview-" + (invitation.getId() == null ? invitation.getToken() : invitation.getId())
                + "@recruit-agent";

        StringBuilder ics = new StringBuilder();
        appendIcsLine(ics, "BEGIN:VCALENDAR");
        appendIcsLine(ics, "VERSION:2.0");
        appendIcsLine(ics, "PRODID:-//Recruit Agent//Interview//CN");
        appendIcsLine(ics, "CALSCALE:GREGORIAN");
        appendIcsLine(ics, "METHOD:PUBLISH");
        appendIcsLine(ics, "BEGIN:VEVENT");
        appendIcsLine(ics, "UID:" + uid);
        appendIcsLine(ics, "DTSTAMP:" + icsTime(LocalDateTime.now()));
        appendIcsLine(ics, "DTSTART:" + icsTime(start));
        appendIcsLine(ics, "DTEND:" + icsTime(end));
        appendIcsLine(ics, "SUMMARY:" + icsText("面试：" + jdTitle + " - " + candidate));
        String description = onsite
                ? "现场面试，地点：" + location
                : "视频面试，会议链接：" + meetingUrl;
        if (!note.isBlank()) {
            description = description + "；补充说明：" + note;
        }
        appendIcsLine(ics, "DESCRIPTION:" + icsText(description));
        if (!location.isBlank()) {
            appendIcsLine(ics, "LOCATION:" + icsText(location));
        }
        if (!onsite && !meetingUrl.isBlank()) {
            appendIcsLine(ics, "URL:" + icsText(meetingUrl));
        }
        appendIcsLine(ics, "STATUS:CONFIRMED");
        appendIcsLine(ics, "BEGIN:VALARM");
        appendIcsLine(ics, "TRIGGER:-PT" + Math.max(properties.getMeetingAdvanceMinutes(), 0) + "M");
        appendIcsLine(ics, "ACTION:DISPLAY");
        appendIcsLine(ics, "DESCRIPTION:" + icsText("面试即将开始"));
        appendIcsLine(ics, "END:VALARM");
        appendIcsLine(ics, "END:VEVENT");
        appendIcsLine(ics, "END:VCALENDAR");
        return ics.toString();
    }

    /** 把 .ics 作为附件挂到邮件上；时间缺失时跳过 */
    private void attachIcs(MimeMessageHelper helper, InterviewInvitation invitation) throws MessagingException {
        String content = buildIcs(invitation);
        if (content.isBlank()) {
            return;
        }
        String fileName = "interview-" + (invitation.getId() == null ? "invitation" : invitation.getId()) + ".ics";
        helper.addAttachment(fileName,
                new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)),
                "text/calendar; charset=UTF-8; method=PUBLISH");
    }

    /** 本地时间转 iCalendar UTC 时间（避免客户端时区差异） */
    private String icsTime(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault())
                .withZoneSameInstant(ZoneOffset.UTC)
                .format(ICS_DATE_TIME);
    }

    /** iCalendar 文本转义：反斜杠/分号/逗号/换行 */
    private String icsText(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\\n")
                .replace("\n", "\\n")
                .replace("\r", "\\n");
    }

    /** iCalendar 规范要求 CRLF 换行 */
    private void appendIcsLine(StringBuilder builder, String line) {
        builder.append(line).append("\r\n");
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

    /** 历史数据 interview_mode 为空时按线上面试处理 */
    private String effectiveMode(InterviewInvitation invitation) {
        return invitation.getInterviewMode() == null || invitation.getInterviewMode().isBlank()
                ? InterviewInvitation.MODE_ONLINE : invitation.getInterviewMode();
    }

    /** 多行文本转义后把换行转成 &lt;br&gt;，避免备注破坏邮件排版 */
    private String escapeMultiline(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return escape(value).replace("\r\n", "<br>").replace("\n", "<br>").replace("\r", "<br>");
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
