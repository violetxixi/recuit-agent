package com.recruit.mailsync.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.mailsync.entity.MailMessage;

/**
 * 本地邮件副本 Mapper。
 * 只在 mailsync 模块内部使用，不对外暴露，也不被 agent 包引用。
 */
public interface MailMessageMapper extends BaseMapper<MailMessage> {
}
