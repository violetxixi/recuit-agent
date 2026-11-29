package com.recruit.interview.tool;

import com.recruit.common.BusinessException;
import com.recruit.conversation.dto.PageResult;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.dto.InterviewInviteRequest;
import com.recruit.interview.dto.InterviewSlot;
import com.recruit.interview.service.InterviewInvitationService;
import com.recruit.tool.support.AgentToolExecutor;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 供聊天 Agent 调用的「面试邀约」工具集。
 * <p>
 * 查询类：邀约列表（只读）；
 * 执行类：{@link InterviewInvitationService#invite} 对应 {@code sendInterviewInvitation}，
 * 会真实向候选人发送邀约邮件，属于写操作，需用户确认后执行。
 * 候选人侧的确认/拒绝走邮件匿名链接（无需登录），不作为聊天工具开放。
 * <p>
 * 返回值协议与其他工具一致：
 * <pre>
 * 成功：{ "success": true,  "data": { ... } }
 * 失败：{ "success": false, "message": "可读错误原因" }
 * </pre>
 * 权限：按当前登录用户隔离，不接收 userId；单次最多返回 50 条。
 */
@Component
public class InterviewTools {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;
    private static final int READ_TIMEOUT_SECONDS = 10;
    private static final int READ_ATTEMPTS = 2;
    /** 邀约写操作：真实发送邮件，SMTP 可能较慢，超时放宽 */
    private static final int WRITE_TIMEOUT_SECONDS = 60;

    /** 邀约状态机取值（与 InterviewInvitationVO 注释保持一致），用于提前拦截拼写错误 */
    private static final Set<String> ALLOWED_STATUS = Set.of(
            "PENDING_CONFIRM", "CONFIRMED", "MEETING_CREATED",
            "REJECTED", "EXPIRED", "CANCELLED", "FAILED");

    private final InterviewInvitationService invitationService;
    private final AgentToolExecutor executor;

    public InterviewTools(InterviewInvitationService invitationService, AgentToolExecutor executor) {
        this.invitationService = invitationService;
        this.executor = executor;
    }

    /**
     * 查询面试邀约列表。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「现在的面试邀约情况怎么样？」→ status=null</li>
     *   <li>「有哪些邀约还没确认？」→ status=PENDING_CONFIRM</li>
     *   <li>「哪些邀约失败了？」→ status=FAILED</li>
     * </ul>
     */
    @Tool(name = "listInterviewInvitations", value = "查询当前登录用户的面试邀约列表（按创建时间倒序），可按状态过滤；"
            + "返回邀约 id、候选人、岗位、Agent 评分、状态、确认时间段、预约时间、会议链接与失败原因。"
            + "只读查询，不会发送邮件或改变邀约状态。")
    public String listInterviewInvitations(
            @P("状态过滤：PENDING_CONFIRM=待候选人确认，CONFIRMED=已确认，MEETING_CREATED=会议已创建，"
                    + "REJECTED=已拒绝，EXPIRED=已过期，CANCELLED=已取消，FAILED=失败；留空表示全部") String status,
            @P("最多返回条数，默认 10，最大 50") Integer limit) {
        return executor.execute("listInterviewInvitations", READ_TIMEOUT_SECONDS, READ_ATTEMPTS, () -> {
            String normalizedStatus = normalizeStatus(status);
            PageResult<InterviewInvitationVO> page =
                    invitationService.list(normalizedStatus, 1, normalizeLimit(limit));
            List<Map<String, Object>> records = new ArrayList<>();
            for (InterviewInvitationVO item : page.getRecords()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", item.getId());
                row.put("resumeId", item.getResumeId());
                row.put("resumeName", item.getResumeName());
                row.put("jdId", item.getJdId());
                row.put("jdTitle", item.getJdTitle());
                row.put("candidateName", item.getCandidateName());
                row.put("candidateEmail", item.getCandidateEmail());
                row.put("score", item.getScore());
                row.put("status", item.getStatus());
                row.put("interviewMode", item.getInterviewMode());
                row.put("location", item.getLocation());
                row.put("expireAt", text(item.getExpireAt()));
                row.put("confirmedSlot", item.getConfirmedSlot());
                row.put("scheduledStart", text(item.getScheduledStart()));
                row.put("scheduledEnd", text(item.getScheduledEnd()));
                row.put("meetingUrl", item.getMeetingUrl());
                row.put("lastError", item.getLastError());
                row.put("inviteSentAt", text(item.getInviteSentAt()));
                row.put("createTime", text(item.getCreateTime()));
                records.add(row);
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("total", page.getTotal());
            data.put("count", records.size());
            data.put("records", records);
            return data;
        });
    }

    /**
     * 发送面试邀约邮件（写操作，需确认）。
     * <p>
     * 使用示例：
     * <ul>
     *   <li>「给第 3 份简历发一个 Java 开发岗的视频面试邀约」→ resumeId=3，jdId=岗位 id，interviewMode=ONLINE</li>
     *   <li>「安排明天下午到公司现场面试」→ interviewMode=ONSITE，location=具体地址</li>
     * </ul>
     * 服务端会完成归属校验、邮箱校验、重复邀约拦截，并生成 3 个可选时间段与确认/拒绝链接。
     */
    @Tool(name = "sendInterviewInvitation", value = "为候选人发送面试邀约邮件：邮件包含可选时间段、确认与拒绝链接，"
            + "视频面试自动生成会议链接，现场面试必须填写地点；同一候选人同一岗位只允许一条邀约，重复发送会被拒绝。"
            + "这是写操作：调用前必须先向用户确认候选人、岗位、面试方式与补充说明。")
    public String sendInterviewInvitation(
            @P("候选人简历 id（来自 listResumes 返回的 id）") Long resumeId,
            @P("岗位 id（来自 listJobs 返回的 id）") Long jdId,
            @P("面试方式：ONLINE=视频面试（默认，自动生成会议链接），ONSITE=现场面试（必须填写地点）") String interviewMode,
            @P("现场面试地点；视频面试可留空") String location,
            @P("给候选人的补充说明，可选，最多 500 字") String note) {
        // 确认签名包含候选人与岗位：换人/换岗位都会生成新的待确认卡片，避免复用误执行
        return executor.execute("sendInterviewInvitation", "sendInterviewInvitation:" + resumeId + ":" + jdId,
                WRITE_TIMEOUT_SECONDS, 1, () -> {
                    if (resumeId == null || resumeId < 1) {
                        throw new BusinessException("候选人简历 id 必须为正整数，可先调用 listResumes 获取");
                    }
                    if (jdId == null || jdId < 1) {
                        throw new BusinessException("岗位 id 必须为正整数，可先调用 listJobs 获取");
                    }
                    InterviewInviteRequest request = new InterviewInviteRequest();
                    request.setResumeId(resumeId);
                    request.setJdId(jdId);
                    request.setInterviewMode(interviewMode);
                    request.setLocation(location);
                    request.setNote(note);
                    InterviewInvitationVO invitation = invitationService.invite(request);

                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("invitationId", invitation.getId());
                    data.put("status", invitation.getStatus());
                    data.put("candidateName", invitation.getCandidateName());
                    data.put("candidateEmail", invitation.getCandidateEmail());
                    data.put("jdTitle", invitation.getJdTitle());
                    data.put("interviewMode", invitation.getInterviewMode());
                    data.put("location", invitation.getLocation());
                    data.put("note", invitation.getNote());
                    data.put("expireAt", text(invitation.getExpireAt()));
                    data.put("slots", slotTexts(invitation.getSlots()));
                    data.put("meetingUrl", invitation.getMeetingUrl());
                    data.put("inviteSentAt", text(invitation.getInviteSentAt()));
                    data.put("message", "面试邀约邮件已发送，等待候选人确认时间段");
                    return data;
                });
    }

    // ==================== 内部辅助 ====================

    /** 候选时间段转为可读文案，方便模型直接复述给用户 */
    private List<String> slotTexts(List<InterviewSlot> slots) {
        List<String> texts = new ArrayList<>();
        if (slots == null) {
            return texts;
        }
        for (InterviewSlot slot : slots) {
            texts.add(slot.getLabel());
        }
        return texts;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    /** 状态归一 + 枚举校验；Service 对非法状态只会返回空列表，这里提前给出可读错误 */
    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_STATUS.contains(normalized)) {
            throw new BusinessException("非法的邀约状态：" + status
                    + "，可选值：PENDING_CONFIRM/CONFIRMED/MEETING_CREATED/REJECTED/EXPIRED/CANCELLED/FAILED");
        }
        return normalized;
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
