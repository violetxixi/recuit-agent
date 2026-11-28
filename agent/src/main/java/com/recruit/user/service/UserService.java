package com.recruit.user.service;

import com.recruit.auth.dto.*;

/**
 * 用户认证服务接口：注册、登录、双 token 刷新、登出、当前用户查询。
 * <p>
 * 权限规则（后续模型模块依赖此体系）：
 * <ul>
 *   <li>ROOT 用户上传模型时可选择类型：个人私有（仅 root 本人可用）/ 平台内置（全平台可见）</li>
 *   <li>USER 用户上传的模型：仅自己可见可用</li>
 *   <li>ROOT 上传的内置模型：全平台 USER 可见可用</li>
 * </ul>
 */
public interface UserService {

    /** 注册普通用户；username="root" 保留不可注册 */
    RegisterResponse register(RegisterRequest req);

    /** 账号密码登录，返回 access + refresh + user（脱敏） */
    LoginResponse login(LoginRequest req);

    /** 用 refresh token 换新 access（可选轮换 refresh）+ 返回 user */
    RefreshResponse refresh(RefreshRequest req);

    /** 当前登录用户（从 JWT 解析，走 CurrentUserHolder） */
    UserInfo me();

    /** 登出：refresh 立即失效，access 自动过期 */
    void logout(LogoutRequest req);
}
