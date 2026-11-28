package com.recruit.interview.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.interview.entity.InterviewInvitation;
import org.apache.ibatis.annotations.Mapper;

/**
 * 面试邀约 Mapper。
 */
@Mapper
public interface InterviewInvitationMapper extends BaseMapper<InterviewInvitation> {
}
