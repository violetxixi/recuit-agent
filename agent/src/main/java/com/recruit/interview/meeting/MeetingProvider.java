package com.recruit.interview.meeting;

import java.time.LocalDateTime;

/**
 * 视频会议提供者抽象。
 * <p>
 * 当前默认实现为 Jitsi Meet 公共实例（{@link JitsiMeetingProvider}），
 * 后续若接入企业会议服务（腾讯会议 / 飞书会议等），只需新增实现类，业务代码无需改动。
 * <p>
 * 约定：
 * <ul>
 *   <li>{@link #createMeeting} 在「创建邀约」时调用，用于预生成可用的会议链接；</li>
 *   <li>{@link #ensureMeetingReady} 在「面试开始前 10 分钟」由定时任务调用，用于正式创建/激活会议。</li>
 * </ul>
 */
public interface MeetingProvider {

    /**
     * 预生成会议（邀约阶段调用）。
     *
     * @param topic 会议主题（用于企业会议服务的会议标题）
     * @param start 面试开始时间
     * @param end   面试结束时间
     * @return 会议链接与会议室编码
     */
    MeetingInfo createMeeting(String topic, LocalDateTime start, LocalDateTime end);

    /**
     * 正式创建/激活会议（面试开始前 10 分钟调用）。
     * <p>
     * Jitsi Meet 的会议室在首个参与者加入时自动创建，因此默认实现无需额外动作；
     * 接入需要显式建会的服务时，在实现类里覆盖本方法即可。
     *
     * @param meetingCode 会议室编码
     * @param start       面试开始时间
     * @param end         面试结束时间
     */
    default void ensureMeetingReady(String meetingCode, LocalDateTime start, LocalDateTime end) {
        // Jitsi 等「加入即建会」的服务默认无需额外操作
    }

    /**
     * 会议信息。
     *
     * @param meetingUrl  可加入的会议链接
     * @param meetingCode 会议室编码（用于日志与后续扩展）
     */
    record MeetingInfo(String meetingUrl, String meetingCode) {
    }
}
