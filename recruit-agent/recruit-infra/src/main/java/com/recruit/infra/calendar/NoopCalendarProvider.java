package com.recruit.infra.calendar;

import com.recruit.domain.entity.Invitation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 未启用日历同步时的空实现。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.calendar.mode", havingValue = "none", matchIfMissing = true)
public class NoopCalendarProvider implements CalendarProvider {

    @Override
    public String providerName() {
        return "NONE";
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public String publish(Invitation invitation, String icsContent) {
        return null;
    }

    @Override
    public void cancel(String eventId) {
        // 未启用日历，无需处理
    }
}
