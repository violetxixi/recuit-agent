package com.recruit.mailbox.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.mailbox.entity.UserMailbox;

/**
 * 用户邮箱绑定 Mapper。
 * 查询条件统一在 Service 层用 QueryWrapper + 字符串列名构造。
 */
public interface UserMailboxMapper extends BaseMapper<UserMailbox> {
}
