package com.recruit.interview.controller;

import com.recruit.interview.dto.InterviewPublicResult;
import com.recruit.interview.service.InterviewInvitationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;

/**
 * 候选人匿名响应接口（无需登录，仅凭邮件中的一次性 token）。
 * <p>
 * 返回简单的 HTML 结果页，候选人直接点击邮件里的链接即可确认或拒绝，
 * 不需要登录系统，也不会暴露任何 JWT / 管理接口。
 * 该路径已在 SecurityConfig 中匿名放行。
 */
@RestController
@RequestMapping("/interviews")
public class InterviewPublicController {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final InterviewInvitationService invitationService;

    public InterviewPublicController(InterviewInvitationService invitationService) {
        this.invitationService = invitationService;
    }

    /** 确认面试邀约：token 校验通过后立即创建定时任务 */
    @GetMapping(value = "/confirm", produces = "text/html;charset=UTF-8")
    public String confirm(@RequestParam(required = false) String token,
                          @RequestParam(required = false) Integer slot) {
        if (token == null || token.isBlank()) {
            return page(InterviewPublicResult.fail("确认失败", "确认链接无效，请使用邮件中的完整链接。"));
        }
        return page(invitationService.confirm(token, slot));
    }

    /** 拒绝面试邀约 */
    @GetMapping(value = "/reject", produces = "text/html;charset=UTF-8")
    public String reject(@RequestParam(required = false) String token) {
        if (token == null || token.isBlank()) {
            return page(InterviewPublicResult.fail("操作失败", "链接无效，请使用邮件中的完整链接。"));
        }
        return page(invitationService.reject(token));
    }

    /**
     * 渲染极简结果页。
     * <p>
     * 所有动态内容都做 HTML 转义，避免候选人姓名等字段破坏页面结构。
     */
    private String page(InterviewPublicResult result) {
        String color = result.isSuccess() ? "#67C23A" : "#F56C6C";
        StringBuilder extra = new StringBuilder();
        if (result.getScheduledStart() != null) {
            extra.append("<p style=\"margin:6px 0\"><b>面试时间：</b>")
                    .append(result.getScheduledStart().format(DATE_TIME));
            if (result.getScheduledEnd() != null) {
                extra.append(" - ").append(result.getScheduledEnd().format(DATE_TIME));
            }
            extra.append("</p>");
        }
        if (result.getMeetingUrl() != null && !result.getMeetingUrl().isBlank()) {
            String url = escape(result.getMeetingUrl());
            extra.append("<p style=\"margin:6px 0\"><b>会议链接：</b><a href=\"").append(url)
                    .append("\" style=\"color:#409EFF;word-break:break-all\">").append(url).append("</a></p>");
        }
        if (result.getLocation() != null && !result.getLocation().isBlank()) {
            extra.append("<p style=\"margin:6px 0\"><b>面试地点：</b>")
                    .append(escape(result.getLocation())).append("</p>");
        }
        return "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + escape(result.getTitle()) + "</title></head>"
                + "<body style=\"margin:0;background:#f5f7fa;font-family:'Microsoft YaHei',Arial,sans-serif\">"
                + "<div style=\"max-width:560px;margin:80px auto;background:#fff;border-radius:10px;"
                + "padding:32px 36px;box-shadow:0 2px 12px rgba(0,0,0,0.08)\">"
                + "<h2 style=\"color:" + color + ";margin-top:0\">" + escape(result.getTitle()) + "</h2>"
                + "<p style=\"color:#606266;line-height:1.8\">" + escape(result.getMessage()) + "</p>"
                + extra
                + "<p style=\"color:#909399;font-size:12px;margin-top:28px\">本页面由 AI 招聘智能体生成，"
                + "如有疑问请联系招聘方。</p></div></body></html>";
    }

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
}
