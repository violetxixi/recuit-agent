package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.JwtUtil;
import com.recruit.auth.config.JwtProperties;
import com.recruit.auth.dto.*;
import com.recruit.common.BusinessException;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.user.entity.SysUser;
import com.recruit.user.mapper.SysUserMapper;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * 用户认证服务实现。
 * <p>
 * 刷新 token 安全策略：
 * <ul>
 *   <li>refresh 先过黑名单检查（登出/轮换过即失效）</li>
 *   <li>再校验是否为该 userId 当前生效的 refresh jti（防重放）——非当前一律视为重放，
 *       同时把"当前"也拉黑 + clear，防止攻击者继续用当前有效 refresh</li>
 *   <li>rotate=true 时，发新 refresh 并把旧 refresh 黑名单（ttl=剩余有效期）</li>
 * </ul>
 */
@Service
public class UserServiceImpl implements UserService {

    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

    private static final String ROOT_USERNAME = "root";

    private final SysUserMapper mapper;
    /** 邮箱登录用：按 email 反查所属用户（邮箱全局唯一，命中走唯一索引） */
    private final UserMailboxMapper mailboxMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final JwtProperties props;

    public UserServiceImpl(SysUserMapper mapper, UserMailboxMapper mailboxMapper,
                           PasswordEncoder passwordEncoder, JwtUtil jwtUtil, JwtProperties props) {
        this.mapper = mapper;
        this.mailboxMapper = mailboxMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.props = props;
    }

    @Override
    public RegisterResponse register(RegisterRequest req) {
        if (ROOT_USERNAME.equalsIgnoreCase(req.getUsername())) {
            throw new BusinessException("'root' 为保留用户名，不可注册");
        }
        ensureUsernameAvailable(req.getUsername());

        SysUser user = new SysUser();
        user.setUsername(req.getUsername());
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setRole("USER");
        user.setCreateTime(java.time.LocalDateTime.now());
        user.setUpdateTime(user.getCreateTime());
        mapper.insert(user);
        log.info("用户注册成功 id={}, username={}", user.getId(), user.getUsername());
        return new RegisterResponse(user.getId(), user.getUsername(), user.getRole());
    }

    @Override
    public LoginResponse login(LoginRequest req) {
        String account = req.getUsername() == null ? "" : req.getUsername().trim();
        // 含 @ 视为邮箱登录：邮箱只能绑定到一个账号，因此反查到的用户即目标账号，
        // 登录后的权限、数据隔离与用户名登录完全一致（同一个 userId → 同一套 JWT claims）
        SysUser user = account.contains("@") ? findUserByEmail(account) : findByUsername(account);
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            throw new BusinessException(401, "用户名或密码错误");
        }
        String access = jwtUtil.issueAccess(user.getId(), user.getUsername(), user.getRole());
        String refresh = jwtUtil.issueRefresh(user.getId(), user.getUsername(), user.getRole());
        log.info("用户登录成功 username={}, viaEmail={}", user.getUsername(), account.contains("@"));
        UserInfo info = new UserInfo(user.getId(), user.getUsername(), user.getRole());
        return new LoginResponse(access, refresh, props.getAccessTtl(), info);
    }

    private SysUser findByUsername(String username) {
        return mapper.selectOne(new QueryWrapper<SysUser>()
                .eq("username", username).last("limit 1"));
    }

    /** 邮箱登录：仅已验证邮箱可作为登录凭证；未验证或未绑定一律按"用户名或密码错误"处理，避免账号枚举 */
    private SysUser findUserByEmail(String email) {
        UserMailbox box = mailboxMapper.selectOne(new QueryWrapper<UserMailbox>()
                .eq("email", email.toLowerCase()).last("limit 1"));
        if (box == null) {
            return null;
        }
        if (!Integer.valueOf(1).equals(box.getVerified())) {
            log.warn("邮箱登录被拒绝：邮箱未完成验证 email={}", email);
            return null;
        }
        return mapper.selectById(box.getUserId());
    }

    @Override
    public RefreshResponse refresh(RefreshRequest req) {
        // refresh 不走常规 parse（parse 会查黑名单+过期，我们需要先精确区分过期/非法/重放）
        Claims claims = jwtUtil.parseIgnoreBlacklist(req.getRefreshToken());
        if (claims == null) {
            throw new BusinessException(401, "无效的 refresh token");
        }
        // 明确过期 → 直接 401，提示重新登录
        if (claims.getExpiration() != null && claims.getExpiration().before(new Date())) {
            throw new BusinessException(401, "refresh token 已过期，请重新登录");
        }
        // 只接受 refresh 类型
        if (!JwtUtil.TYPE_REFRESH.equals(claims.get(JwtUtil.CLAIM_TYPE, String.class))) {
            throw new BusinessException(401, "token 类型非法");
        }

        Long userId = toLong(claims.get(JwtUtil.CLAIM_USER_ID, Object.class));
        String username = claims.get(JwtUtil.CLAIM_USERNAME, String.class);
        String role = claims.get(JwtUtil.CLAIM_ROLE, String.class);
        String jti = claims.getId();

        // 黑名单（登出过 / 旧 refresh）
        Claims blackClaims = jwtUtil.parse(req.getRefreshToken());
        if (blackClaims == null) {
            throw new BusinessException(401, "refresh token 已失效");
        }
        // 重放检测：必须是该 userId 当前生效的 refresh
        if (!jwtUtil.isCurrentRefresh(userId, jti)) {
            // 非当前 → 重放攻击，把当前有效的 refresh 也一起拉黑，彻底废掉
            String currentJti = jwtUtil.getCurrentRefreshJti(userId);
            if (currentJti != null) {
                jwtUtil.blacklist(currentJti, remainingSecondsFromExp(userId));
            }
            jwtUtil.clearCurrentRefresh(userId);
            log.warn("检测到 refresh token 重放 userId={}, jti={}", userId, jti);
            throw new BusinessException(401, "refresh token 重放，已作废");
        }

        // 都 OK，发新 access
        String newAccess = jwtUtil.issueAccess(userId, username, role);
        String newRefresh = null;
        if (props.isRefreshRotate()) {
            // 轮换：发新 refresh；把旧 refresh 拉黑（ttl = 旧剩余有效期）
            newRefresh = jwtUtil.issueRefresh(userId, username, role);
            jwtUtil.blacklist(jti, remainingSecondsFromExp(claims));
        }
        UserInfo info = new UserInfo(userId, username, role);
        return new RefreshResponse(newAccess, newRefresh, props.getAccessTtl(), info);
    }

    @Override
    public UserInfo me() {
        // 从 SecurityContext（由 JwtAuthFilter 注入）拿当前用户快照；
        // 再查一下 DB 确保 role 等信息是最新的（比如 ROOT 改了 USER 的 role）
        var cu = com.recruit.auth.CurrentUserHolder.get();
        if (cu == null) {
            throw new BusinessException(401, "未登录");
        }
        SysUser u = mapper.selectById(cu.getUserId());
        if (u == null) {
            throw new BusinessException(401, "用户不存在");
        }
        return new UserInfo(u.getId(), u.getUsername(), u.getRole());
    }

    @Override
    public void logout(LogoutRequest req) {
        // 处理 refresh
        if (req.getRefreshToken() != null && !req.getRefreshToken().isBlank()) {
            Claims claims = jwtUtil.parseIgnoreBlacklist(req.getRefreshToken());
            if (claims != null) {
                String jti = claims.getId();
                Long userId = toLong(claims.get(JwtUtil.CLAIM_USER_ID, Object.class));
                jwtUtil.blacklist(jti, remainingSecondsFromExp(claims));
                jwtUtil.clearCurrentRefresh(userId);
            }
        }
        // 可选：access 一并拉黑
        if (req.getAccessToken() != null && !req.getAccessToken().isBlank()) {
            Claims claims = jwtUtil.parseIgnoreBlacklist(req.getAccessToken());
            if (claims != null && claims.getExpiration() != null) {
                long remaining = Math.max(claims.getExpiration().getTime() - System.currentTimeMillis(), 0) / 1000;
                jwtUtil.blacklist(claims.getId(), remaining);
            }
        }
    }

    // ==================== 私有工具 ====================

    private void ensureUsernameAvailable(String username) {
        Long count = mapper.selectCount(new QueryWrapper<SysUser>().eq("username", username));
        if (count != null && count > 0) {
            throw new BusinessException("用户名已存在");
        }
    }

    private long remainingSecondsFromExp(Claims claims) {
        if (claims.getExpiration() == null) return props.getRefreshTtl();
        return Math.max((claims.getExpiration().getTime() - System.currentTimeMillis()) / 1000, 1);
    }

    /** remaining 用不到 userId，只是避免 NPE */
    private long remainingSecondsFromExp(Long userId) {
        return props.getRefreshTtl();
    }

    /** JJWT 0.12.x 对数值类型可能把 Integer/Float 塞进 claim，用 Number 统一转换 */
    private static Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Long l) return l;
        if (value instanceof Number n) return n.longValue();
        return Long.valueOf(value.toString());
    }
}
