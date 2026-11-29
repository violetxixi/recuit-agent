package com.recruit.interview.controller;

import com.recruit.common.Result;
import com.recruit.conversation.dto.PageResult;
import com.recruit.interview.dto.InterviewDuplicateVO;
import com.recruit.interview.dto.InterviewInvitationVO;
import com.recruit.interview.dto.InterviewInviteRequest;
import com.recruit.interview.dto.InterviewLogVO;
import com.recruit.interview.dto.InterviewSettingRequest;
import com.recruit.interview.dto.InterviewSettingVO;
import com.recruit.interview.service.InterviewInvitationService;
import com.recruit.interview.service.InterviewSettingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * AI 面试邀约管理接口（需登录）。
 * 路径前缀（含 context-path）：/recruit/interviews
 * <p>
 * 所有接口身份取自 JWT，服务层按 user_id 做行级校验，ROOT 也不能跨用户访问。
 * 候选人的确认/拒绝链接见 {@link InterviewPublicController}（匿名）。
 */
@RestController
@RequestMapping("/interviews")
public class InterviewController {

    private final InterviewInvitationService invitationService;
    private final InterviewSettingService settingService;

    public InterviewController(InterviewInvitationService invitationService,
                               InterviewSettingService settingService) {
        this.invitationService = invitationService;
        this.settingService = settingService;
    }

    /** 分页查询当前用户的面试邀约（可按状态、候选人姓名/邮箱过滤） */
    @GetMapping
    public Result<PageResult<InterviewInvitationVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "10") int size) {
        return Result.success(invitationService.list(status, keyword, page, size));
    }

    /** 按状态统计当前用户邀约数量（看板卡片） */
    @GetMapping("/stats")
    public Result<Map<String, Long>> stats() {
        return Result.success(invitationService.stats());
    }

    /** 重复邀约预校验：前端选完岗位 + 候选人后即时调用 */
    @GetMapping("/check")
    public Result<InterviewDuplicateVO> check(@RequestParam Long resumeId, @RequestParam Long jdId) {
        return Result.success(invitationService.check(resumeId, jdId));
    }

    /** 查询当前用户的邀约设置（未配置返回系统默认 85 分） */
    @GetMapping("/settings")
    public Result<InterviewSettingVO> getSetting() {
        return Result.success(settingService.getSetting());
    }

    /** 更新当前用户的邀约设置（开关 + 触发分数线） */
    @PutMapping("/settings")
    public Result<InterviewSettingVO> updateSetting(@RequestBody InterviewSettingRequest request) {
        return Result.success(settingService.updateSetting(request));
    }

    /** 手动发起邀约：支持按匹配结果或「简历 + 岗位」直接选择，支持自定义时间段/方式/地点 */
    @PostMapping("/invite")
    public Result<InterviewInvitationVO> invite(@RequestBody InterviewInviteRequest request) {
        return Result.success(invitationService.invite(request));
    }

    /** 邀约详情 */
    @GetMapping("/{id}")
    public Result<InterviewInvitationVO> detail(@PathVariable Long id) {
        return Result.success(invitationService.detail(id));
    }

    /** 邀约操作日志（全链路追溯） */
    @GetMapping("/{id}/logs")
    public Result<List<InterviewLogVO>> logs(@PathVariable Long id) {
        return Result.success(invitationService.logs(id));
    }

    /** 重新发送 / 重新邀约（待确认可重发；已过期、已拒绝、已取消可重新发起，可传新的候选时间段） */
    @PostMapping("/{id}/resend")
    public Result<InterviewInvitationVO> resend(@PathVariable Long id,
                                                @RequestBody(required = false) InterviewInviteRequest request) {
        return Result.success(invitationService.resend(id, request));
    }

    /** 取消邀约 */
    @PostMapping("/{id}/cancel")
    public Result<InterviewInvitationVO> cancel(@PathVariable Long id) {
        return Result.success(invitationService.cancel(id));
    }

    /** 失败重试（会立即重新排队会议创建/提醒任务） */
    @PostMapping("/{id}/retry")
    public Result<InterviewInvitationVO> retry(@PathVariable Long id) {
        return Result.success(invitationService.retry(id));
    }
}
