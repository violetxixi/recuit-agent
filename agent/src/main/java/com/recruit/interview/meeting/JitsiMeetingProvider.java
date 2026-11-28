package com.recruit.interview.meeting;

import com.recruit.interview.config.InterviewProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Jitsi Meet 公共实例的会议提供者。
 * <p>
 * 无需企业账号：会议链接为 {@code {jitsi-base-url}/{room}}，room 由 UUID 生成，保证不可猜测。
 * 邀请邮件里预生成的链接在面试开始前即可访问（Jitsi 会议室在首个参与者加入时自动创建）。
 */
@Component
public class JitsiMeetingProvider implements MeetingProvider {

    private static final Logger log = LoggerFactory.getLogger(JitsiMeetingProvider.class);

    /** 会议室前缀，便于在 Jitsi 侧识别来源 */
    private static final String ROOM_PREFIX = "recruit-interview-";

    private final InterviewProperties properties;

    public JitsiMeetingProvider(InterviewProperties properties) {
        this.properties = properties;
    }

    @Override
    public MeetingInfo createMeeting(String topic, LocalDateTime start, LocalDateTime end) {
        String room = ROOM_PREFIX + UUID.randomUUID().toString().replace("-", "");
        String base = trimTrailingSlash(properties.getJitsiBaseUrl());
        String url = base + "/" + room;
        log.info("已预生成 Jitsi 会议链接 room={}, topic={}, start={}", room, topic, start);
        return new MeetingInfo(url, room);
    }

    /** 去掉配置里的尾部斜杠，避免拼出双斜杠 */
    private String trimTrailingSlash(String base) {
        String value = base == null || base.isBlank() ? "https://meet.jit.si" : base.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
