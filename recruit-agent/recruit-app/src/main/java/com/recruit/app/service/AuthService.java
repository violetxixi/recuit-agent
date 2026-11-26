package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.LoginUser;
import com.recruit.domain.dto.AuthDtos;
import com.recruit.domain.entity.Permission;
import com.recruit.domain.entity.User;
import com.recruit.infra.mapper.UserMapper;
import com.recruit.infra.security.JwtTokenProvider;
import com.recruit.infra.security.UserAuthService;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 认证服务：登录、刷新、当前用户。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;
    private final JwtTokenProvider tokenProvider;
    private final UserAuthService userAuthService;
    private final PasswordEncoder passwordEncoder;
    private final LoginGuard loginGuard;

    @Transactional
    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request, String ip) {
        loginGuard.check(request.username(), ip);
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, request.username())
                .eq(User::getDelFlag, "0"));
        if (user == null || !"ENABLED".equals(user.getStatus()) || !matches(request.password(), user)) {
            loginGuard.onFailure(request.username());
            throw new BizException(ErrorCode.RECRUIT_LOGIN_FAILED);
        }
        loginGuard.onSuccess(request.username());
        user.setLastLoginTime(LocalDateTime.now());
        user.setLastLoginIp(ip);
        userMapper.updateById(user);
        userAuthService.evict(user.getId());

        String accessToken = tokenProvider.createAccessToken(user.getId(), user.getUsername());
        String refreshToken = tokenProvider.createRefreshToken(user.getId(), user.getUsername());
        return new AuthDtos.TokenResponse(accessToken, refreshToken,
                tokenProvider.accessExpiresInSeconds(), userInfo(user.getId()));
    }

    public AuthDtos.TokenResponse refresh(String refreshToken) {
        try {
            Claims claims = tokenProvider.parse(refreshToken);
            if (!"refresh".equals(claims.get("type", String.class))) {
                throw new BizException(ErrorCode.RECRUIT_TOKEN_INVALID);
            }
            Long userId = Long.valueOf(claims.getSubject());
            LoginUser loginUser = userAuthService.load(userId);
            if (loginUser == null) {
                throw new BizException(ErrorCode.RECRUIT_TOKEN_INVALID);
            }
            String accessToken = tokenProvider.createAccessToken(userId, loginUser.getUsername());
            return new AuthDtos.TokenResponse(accessToken, refreshToken,
                    tokenProvider.accessExpiresInSeconds(), userInfo(userId));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.RECRUIT_TOKEN_INVALID);
        }
    }

    public AuthDtos.UserInfoVO userInfo(Long userId) {
        LoginUser loginUser = userAuthService.load(userId);
        if (loginUser == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        List<Permission> menus = userMapper.selectMenus(userId);
        List<AuthDtos.MenuVO> menuVos = menus.stream()
                .map(m -> new AuthDtos.MenuVO(m.getMenuId(), m.getPermName(), m.getRoutePath(), m.getIcon()))
                .toList();
        return new AuthDtos.UserInfoVO(loginUser.getUserId(), loginUser.getUsername(),
                loginUser.getNickname(), loginUser.getDeptId(), loginUser.getRoles(),
                loginUser.getPermissions(), menuVos);
    }

    public void changePassword(Long userId, AuthDtos.PasswordRequest request) {
        User user = userMapper.selectById(userId);
        if (user == null || !matches(request.oldPassword(), user)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userMapper.updateById(user);
    }

    private boolean matches(String rawPassword, User user) {
        String stored = user.getPasswordHash();
        if (stored != null && stored.startsWith("{plain}")) {
            if (stored.substring("{plain}".length()).equals(rawPassword)) {
                // 首次登录自动升级为 BCrypt
                user.setPasswordHash(passwordEncoder.encode(rawPassword));
                userMapper.updateById(user);
                return true;
            }
            return false;
        }
        return passwordEncoder.matches(rawPassword, stored);
    }

    public Set<String> permissions(Long userId) {
        return userAuthService.load(userId).getPermissions();
    }
}
