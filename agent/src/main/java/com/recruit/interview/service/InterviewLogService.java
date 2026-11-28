package com.recruit.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.interview.dto.InterviewLogVO;
import com.recruit.interview.entity.InterviewOperationLog;
import com.recruit.interview.mapper.InterviewOperationLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 面试邀约操作日志服务。
 * <p>
 * 日志用于追溯整条链路（创建 → 发信 → 确认/拒绝 → 建会 → 提醒 → 重试/失败），
 * 写入失败只打告警日志，绝不打断业务主流程。
 */
@Service
public class InterviewLogService {

    private static final Logger log = LoggerFactory.getLogger(InterviewLogService.class);

    /** detail 列长度上限 */
    private static final int MAX_DETAIL_LENGTH = 1000;

    private final InterviewOperationLogMapper mapper;

    public InterviewLogService(InterviewOperationLogMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 记录一条操作日志（异常吞掉，仅告警）。
     *
     * @param invitationId 邀约 id
     * @param userId       操作人（系统任务传 null）
     * @param action       动作编码，见 {@link InterviewOperationLog}
     * @param detail       详情
     */
    public void record(Long invitationId, Long userId, String action, String detail) {
        try {
            InterviewOperationLog entry = new InterviewOperationLog();
            entry.setInvitationId(invitationId);
            entry.setUserId(userId);
            entry.setAction(action);
            entry.setDetail(truncate(detail));
            entry.setCreateTime(LocalDateTime.now());
            mapper.insert(entry);
        } catch (Exception e) {
            log.warn("写入面试邀约操作日志失败 invitationId={}, action={}, error={}",
                    invitationId, action, e.getMessage());
        }
    }

    /** 查询某条邀约的操作日志（按时间正序，调用方需先做归属校验） */
    public List<InterviewLogVO> list(Long invitationId) {
        QueryWrapper<InterviewOperationLog> wrapper = new QueryWrapper<>();
        wrapper.eq("invitation_id", invitationId).orderByAsc("create_time").orderByAsc("id");
        return mapper.selectList(wrapper).stream().map(entry -> {
            InterviewLogVO vo = new InterviewLogVO();
            vo.setId(entry.getId());
            vo.setAction(entry.getAction());
            vo.setDetail(entry.getDetail());
            vo.setCreateTime(entry.getCreateTime());
            return vo;
        }).collect(Collectors.toList());
    }

    private String truncate(String detail) {
        if (detail == null) {
            return null;
        }
        return detail.length() <= MAX_DETAIL_LENGTH ? detail : detail.substring(0, MAX_DETAIL_LENGTH);
    }
}
