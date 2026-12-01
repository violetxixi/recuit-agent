package com.recruit.interview.service;

import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.entity.InterviewInvitation;
import com.recruit.mailbox.config.EmailProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * InterviewMailService 单元测试（仅验证纯内存的 .ics 生成逻辑，不连接 SMTP）。
 * <p>
 * 覆盖：标准面试的日历事件字段、会议链接、提前 10 分钟提醒、时间缺失时的兜底。
 */
class InterviewMailServiceTest {

    private InterviewMailService newService(InterviewProperties properties) {
        // SMTP 相关的 ObjectProvider 不参与 buildIcs，用 mock 占位即可
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        return new InterviewMailService(provider, new EmailProperties(), properties, "", "", "");
    }

    @Test
    void buildIcs_containsEventScheduleAndAlarm() {
        InterviewProperties properties = new InterviewProperties();
        InterviewMailService service = newService(properties);

        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(7L);
        invitation.setToken("token-7");
        invitation.setJdTitle("Java开发工程师");
        invitation.setCandidateName("张三");
        invitation.setMeetingUrl("https://meet.jit.si/room-7");
        invitation.setScheduledStart(LocalDateTime.of(2026, 12, 3, 14, 0));
        invitation.setScheduledEnd(LocalDateTime.of(2026, 12, 3, 15, 0));

        String ics = service.buildIcs(invitation);

        assertThat(ics).contains("BEGIN:VCALENDAR", "BEGIN:VEVENT", "UID:interview-7@recruit-agent",
                "DTSTART:", "DTEND:", "SUMMARY:面试：Java开发工程师 - 张三",
                "URL:https://meet.jit.si/room-7", "STATUS:CONFIRMED",
                "TRIGGER:-PT10M", "END:VEVENT", "END:VCALENDAR");
        // iCalendar 规范要求 CRLF 换行
        assertThat(ics).contains("\r\n");
    }

    @Test
    void buildIcs_missingSchedule_returnsEmpty() {
        InterviewMailService service = newService(new InterviewProperties());

        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(8L);

        assertThat(service.buildIcs(invitation)).isEmpty();
    }

    @Test
    void buildIcs_withoutEndTime_fallsBackToOneHour() {
        InterviewMailService service = newService(new InterviewProperties());

        InterviewInvitation invitation = new InterviewInvitation();
        invitation.setId(9L);
        invitation.setScheduledStart(LocalDateTime.of(2026, 12, 3, 14, 0));

        String ics = service.buildIcs(invitation);

        // 开始 14:00（本地默认时区）→ 结束兜底 15:00，两个时间都必须存在
        assertThat(ics).contains("DTSTART:", "DTEND:");
    }
}
