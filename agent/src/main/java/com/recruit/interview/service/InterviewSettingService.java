package com.recruit.interview.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.common.BusinessException;
import com.recruit.interview.config.InterviewProperties;
import com.recruit.interview.dto.InterviewSettingRequest;
import com.recruit.interview.dto.InterviewSettingVO;
import com.recruit.interview.entity.InterviewSetting;
import com.recruit.interview.mapper.InterviewSettingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 面试邀约设置服务：按用户维护「自动邀约开关 + 触发分数线」。
 * <p>
 * 未配置时回退到 application.yml 中的系统默认值；更新采用 upsert + 字段合并语义。
 */
@Service
public class InterviewSettingService {

    private static final Logger log = LoggerFactory.getLogger(InterviewSettingService.class);

    private final InterviewSettingMapper mapper;
    private final InterviewProperties properties;

    public InterviewSettingService(InterviewSettingMapper mapper, InterviewProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    /** 当前用户的设置（未配置时返回系统默认值） */
    public InterviewSettingVO getSetting() {
        return getSettingForUser(currentUserId());
    }

    /**
     * 指定用户的设置：供匹配后的自动邀约（请求线程内）与定时任务使用。
     * 用户未配置时回退系统默认值。
     */
    public InterviewSettingVO getSettingForUser(Long userId) {
        InterviewSetting stored = find(userId);
        boolean enabled = stored == null || stored.getAutoInviteEnabled() == null
                ? properties.isAutoInviteEnabled()
                : Integer.valueOf(1).equals(stored.getAutoInviteEnabled());
        int threshold = stored == null || stored.getScoreThreshold() == null
                ? properties.getScoreThreshold()
                : stored.getScoreThreshold();
        return new InterviewSettingVO(enabled, threshold, properties.getScoreThreshold());
    }

    /** 更新当前用户设置（未传字段保留原值） */
    public InterviewSettingVO updateSetting(InterviewSettingRequest request) {
        Long userId = currentUserId();
        InterviewSetting stored = find(userId);
        InterviewSettingVO current = getSettingForUser(userId);

        boolean enabled = request != null && request.getAutoInviteEnabled() != null
                ? request.getAutoInviteEnabled()
                : Boolean.TRUE.equals(current.getAutoInviteEnabled());
        int threshold = request != null && request.getScoreThreshold() != null
                ? request.getScoreThreshold()
                : current.getScoreThreshold();
        if (threshold < 0 || threshold > 100) {
            throw new BusinessException("触发分数线必须在 0-100 之间");
        }

        LocalDateTime now = LocalDateTime.now();
        try {
            if (stored == null) {
                InterviewSetting created = new InterviewSetting();
                created.setUserId(userId);
                created.setAutoInviteEnabled(enabled ? 1 : 0);
                created.setScoreThreshold(threshold);
                created.setCreateTime(now);
                created.setUpdateTime(now);
                mapper.insert(created);
            } else {
                stored.setAutoInviteEnabled(enabled ? 1 : 0);
                stored.setScoreThreshold(threshold);
                stored.setUpdateTime(now);
                mapper.updateById(stored);
            }
        } catch (DataAccessException e) {
            log.error("保存面试邀约设置失败 userId={}", userId, e);
            throw new BusinessException("面试邀约设置保存失败，请稍后重试");
        }
        log.info("用户更新面试邀约设置 userId={}, enabled={}, threshold={}", userId, enabled, threshold);
        return new InterviewSettingVO(enabled, threshold, properties.getScoreThreshold());
    }

    private InterviewSetting find(Long userId) {
        try {
            return mapper.selectOne(new QueryWrapper<InterviewSetting>()
                    .eq("user_id", userId).last("limit 1"));
        } catch (DataAccessException e) {
            log.error("查询面试邀约设置失败 userId={}", userId, e);
            throw new BusinessException("面试邀约设置查询失败，请稍后重试");
        }
    }

    private Long currentUserId() {
        Long userId = CurrentUserHolder.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        return userId;
    }
}
