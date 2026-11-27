package com.recruit.infra.calendar;

import com.recruit.domain.entity.Invitation;

/**
 * 外部日历同步适配器（P1 FR-INVITE-05）。
 * 默认 noop；通过 recruit.calendar.mode 切换 caldav / feishu。
 */
public interface CalendarProvider {

    String providerName();

    boolean available();

    /**
     * 创建或更新日历事件，返回外部事件 ID 或资源 URL；不可用时返回 null。
     */
    String publish(Invitation invitation, String icsContent);

    /**
     * 删除/取消外部日历事件；失败由调用方记录日志，不影响主流程。
     */
    void cancel(String eventId);

    /**
     * 拉取外部事件状态，用于日历双向同步；不支持时返回 null。
     */
    default CalendarEventState fetch(String eventId) {
        return null;
    }

    record CalendarEventState(String status, String attendeeStatus, String rawStatus) {
    }
}
