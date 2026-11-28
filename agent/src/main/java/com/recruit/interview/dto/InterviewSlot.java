package com.recruit.interview.dto;

import java.time.LocalDateTime;

/**
 * 候选面试时间段。
 * <p>
 * 邀约创建时生成 3 个可选时间段，以 JSON 形式存放在 interview_invitation.slots_json；
 * 候选人通过邮件里的「确认该时间段」链接回传 {@code slotId}（即数组下标，从 0 开始）。
 */
public class InterviewSlot {

    /** 时间段下标（0 开始），与邮件链接中的 slot 参数一致 */
    private Integer slotId;

    /** 开始时间 */
    private LocalDateTime start;

    /** 结束时间 */
    private LocalDateTime end;

    /** 展示文案，如「2026-11-29（周六）10:00-11:00」 */
    private String label;

    public InterviewSlot() {
    }

    public InterviewSlot(Integer slotId, LocalDateTime start, LocalDateTime end, String label) {
        this.slotId = slotId;
        this.start = start;
        this.end = end;
        this.label = label;
    }

    public Integer getSlotId() { return slotId; }
    public void setSlotId(Integer slotId) { this.slotId = slotId; }

    public LocalDateTime getStart() { return start; }
    public void setStart(LocalDateTime start) { this.start = start; }

    public LocalDateTime getEnd() { return end; }
    public void setEnd(LocalDateTime end) { this.end = end; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
}
