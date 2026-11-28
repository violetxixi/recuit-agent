package com.recruit.user.service;

import com.recruit.auth.CurrentUser;
import com.recruit.auth.CurrentUserHolder;
import com.recruit.auth.JwtUtil;
import com.recruit.auth.config.JwtProperties;
import com.recruit.auth.dto.*;
import com.recruit.common.BusinessException;
import com.recruit.mailbox.entity.UserMailbox;
import com.recruit.mailbox.mapper.UserMailboxMapper;
import com.recruit.user.entity.SysUser;
import com.recruit.user.mapper.SysUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * UserServiceImpl 单元测试：注册、登录、刷新（含重放防御）、登出。
 */
@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock private SysUserMapper mapper;
    @Mock private UserMailboxMapper mailboxMapper;
    @Mock private PasswordEncoder encoder;
    @Mock private JwtUtil jwtUtil;
    @Mock private JwtProperties props;

    @InjectMocks private UserServiceImpl service;

    // ======= 注册 =======

    @Test
    void register_success() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(encoder.encode("pwd123")).thenReturn("$2a$xx");
        when(mapper.insert(any(SysUser.class))).thenAnswer(inv -> {
            ((SysUser) inv.getArgument(0)).setId(42L);
            return 1;
        });

        RegisterResponse resp = service.register(new RegisterRequest() {{
            setUsername("bob");
            setPassword("pwd123");
        }});

        assertThat(resp.getUserId()).isEqualTo(42L);
        assertThat(resp.getUsername()).isEqualTo("bob");
        assertThat(resp.getRole()).isEqualTo("USER");
        verify(mapper).insert(argThat((SysUser u) -> "bob".equals(u.getUsername()) && "USER".equals(u.getRole())));
    }

    @Test
    void register_usernameConflict_throws() {
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> service.register(new RegisterRequest() {{
            setUsername("alice"); setPassword("pwd");
        }})).isInstanceOf(BusinessException.class).hasMessageContaining("已存在");
    }

    @Test
    void register_rootReserved_throws() {
        assertThatThrownBy(() -> service.register(new RegisterRequest() {{
            setUsername("root"); setPassword("pwd");
        }})).isInstanceOf(BusinessException.class).hasMessageContaining("保留");
    }

    // ======= 登录 =======

    @Test
    void login_success_returnsDoubleToken() {
        SysUser alice = new SysUser();
        alice.setId(1L); alice.setUsername("alice");
        alice.setPassword("$2a$xx"); alice.setRole("USER");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(alice);
        when(encoder.matches("pwd", "$2a$xx")).thenReturn(true);
        when(jwtUtil.issueAccess(1L, "alice", "USER")).thenReturn("access-aaa");
        when(jwtUtil.issueRefresh(1L, "alice", "USER")).thenReturn("refresh-bbb");
        when(props.getAccessTtl()).thenReturn(1800L);

        LoginResponse resp = service.login(new LoginRequest() {{
            setUsername("alice"); setPassword("pwd");
        }});

        assertThat(resp.getAccessToken()).isEqualTo("access-aaa");
        assertThat(resp.getRefreshToken()).isEqualTo("refresh-bbb");
        assertThat(resp.getExpiresIn()).isEqualTo(1800L);
    }

    @Test
    void login_wrongPassword_throws401() {
        SysUser alice = new SysUser();
        alice.setId(1L); alice.setUsername("alice");
        alice.setPassword("$2a$xx");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(alice);
        when(encoder.matches("wrong", "$2a$xx")).thenReturn(false);

        assertThatThrownBy(() -> service.login(new LoginRequest() {{
            setUsername("alice"); setPassword("wrong");
        }})).isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(401));
    }

    @Test
    void login_userNotFound_throws401() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.login(new LoginRequest() {{
            setUsername("nobody"); setPassword("pwd");
        }})).isInstanceOf(BusinessException.class);
    }

    // ======= 邮箱登录（多邮箱：任意已验证邮箱都可作为登录凭证） =======

    @Test
    void login_byVerifiedEmail_success() {
        UserMailbox box = new UserMailbox();
        box.setUserId(5L);
        box.setEmail("bob@example.com");
        box.setVerified(1);
        SysUser bob = new SysUser();
        bob.setId(5L); bob.setUsername("bob");
        bob.setPassword("$2a$yy"); bob.setRole("USER");
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(box);
        when(mapper.selectById(5L)).thenReturn(bob);
        when(encoder.matches("pwd", "$2a$yy")).thenReturn(true);
        when(jwtUtil.issueAccess(5L, "bob", "USER")).thenReturn("access-bob");
        when(jwtUtil.issueRefresh(5L, "bob", "USER")).thenReturn("refresh-bob");
        when(props.getAccessTtl()).thenReturn(1800L);

        LoginResponse resp = service.login(new LoginRequest() {{
            setUsername("Bob@Example.com"); setPassword("pwd");
        }});

        // 邮箱登录走的是同一个 userId，权限与数据访问与用户名登录完全一致
        assertThat(resp.getUser().getId()).isEqualTo(5L);
        assertThat(resp.getUser().getRole()).isEqualTo("USER");
        assertThat(resp.getAccessToken()).isEqualTo("access-bob");
        // 用户名查询不应被触发
        verify(mapper, never()).selectOne(any(QueryWrapper.class));
    }

    @Test
    void login_byUnverifiedEmail_throws401() {
        UserMailbox box = new UserMailbox();
        box.setUserId(5L);
        box.setEmail("bob@example.com");
        box.setVerified(0);
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(box);

        assertThatThrownBy(() -> service.login(new LoginRequest() {{
            setUsername("bob@example.com"); setPassword("pwd");
        }})).isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(401));
    }

    @Test
    void login_byUnknownEmail_throws401() {
        when(mailboxMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);

        assertThatThrownBy(() -> service.login(new LoginRequest() {{
            setUsername("ghost@example.com"); setPassword("pwd");
        }})).isInstanceOf(BusinessException.class)
            .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(401));
    }

    // ======= 身份透传（回归：ROOT 不能被前端误判成 USER） =======

    @Test
    void login_rootUser_returnsUserInfoWithRootRole() {
        SysUser root = new SysUser();
        root.setId(1L); root.setUsername("root");
        root.setPassword("$2a$xx"); root.setRole("ROOT");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(root);
        when(encoder.matches("admin123", "$2a$xx")).thenReturn(true);
        when(jwtUtil.issueAccess(1L, "root", "ROOT")).thenReturn("access-root");
        when(jwtUtil.issueRefresh(1L, "root", "ROOT")).thenReturn("refresh-root");
        when(props.getAccessTtl()).thenReturn(1800L);

        LoginResponse resp = service.login(new LoginRequest() {{
            setUsername("root"); setPassword("admin123");
        }});

        // 登录响应必须带 user，且 role 原样透传 ROOT —— 前端 isRoot 依赖这个字段
        assertThat(resp.getUser()).isNotNull();
        assertThat(resp.getUser().getId()).isEqualTo(1L);
        assertThat(resp.getUser().getUsername()).isEqualTo("root");
        assertThat(resp.getUser().getRole()).isEqualTo("ROOT");
    }

    @Test
    void me_returnsRoleFromDatabase() {
        try (MockedStatic<CurrentUserHolder> holder = mockStatic(CurrentUserHolder.class)) {
            holder.when(CurrentUserHolder::get).thenReturn(new CurrentUser(1L, "root", "ROOT"));

            SysUser root = new SysUser();
            root.setId(1L); root.setUsername("root"); root.setRole("ROOT");
            when(mapper.selectById(1L)).thenReturn(root);

            UserInfo me = service.me();

            assertThat(me.getId()).isEqualTo(1L);
            assertThat(me.getUsername()).isEqualTo("root");
            assertThat(me.getRole()).isEqualTo("ROOT");
        }
    }

    @Test
    void me_notLoggedIn_throws401() {
        try (MockedStatic<CurrentUserHolder> holder = mockStatic(CurrentUserHolder.class)) {
            holder.when(CurrentUserHolder::get).thenReturn(null);

            assertThatThrownBy(() -> service.me())
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(401));
        }
    }

    // ======= 刷新 =======

    @Test
    void refresh_success_rotatesRefresh() {
        Claims claims = mock(Claims.class);
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 3600000));
        when(claims.get(JwtUtil.CLAIM_TYPE, String.class)).thenReturn(JwtUtil.TYPE_REFRESH);
        when(claims.get(JwtUtil.CLAIM_USER_ID, Object.class)).thenReturn(1L);
        when(claims.get(JwtUtil.CLAIM_USERNAME, String.class)).thenReturn("alice");
        when(claims.get(JwtUtil.CLAIM_ROLE, String.class)).thenReturn("USER");
        when(claims.getId()).thenReturn("old-jti");
        when(jwtUtil.parseIgnoreBlacklist("refresh-xxx")).thenReturn(claims);
        when(jwtUtil.parse("refresh-xxx")).thenReturn(claims); // 黑名单检查通过
        when(jwtUtil.isCurrentRefresh(1L, "old-jti")).thenReturn(true);
        when(props.isRefreshRotate()).thenReturn(true);
        when(props.getAccessTtl()).thenReturn(1800L);
        when(jwtUtil.issueAccess(1L, "alice", "USER")).thenReturn("new-access");
        when(jwtUtil.issueRefresh(1L, "alice", "USER")).thenReturn("new-refresh");

        RefreshRequest r1 = new RefreshRequest();
        r1.setRefreshToken("refresh-xxx");
        RefreshResponse resp = service.refresh(r1);

        assertThat(resp.getAccessToken()).isEqualTo("new-access");
        assertThat(resp.getRefreshToken()).isEqualTo("new-refresh");
        // 旧 refresh 应被拉黑
        verify(jwtUtil).blacklist(eq("old-jti"), anyLong());
    }

    @Test
    void refresh_notCurrent_replay_rejectsAndInvalidatesCurrent() {
        Claims claims = mock(Claims.class);
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 3600000));
        when(claims.get(JwtUtil.CLAIM_TYPE, String.class)).thenReturn(JwtUtil.TYPE_REFRESH);
        when(claims.get(JwtUtil.CLAIM_USER_ID, Object.class)).thenReturn(1L);
        when(claims.get(JwtUtil.CLAIM_USERNAME, String.class)).thenReturn("alice");
        when(claims.get(JwtUtil.CLAIM_ROLE, String.class)).thenReturn("USER");
        when(claims.getId()).thenReturn("replay-jti");
        when(jwtUtil.parseIgnoreBlacklist("old-refresh")).thenReturn(claims);
        when(jwtUtil.parse("old-refresh")).thenReturn(claims);
        when(jwtUtil.isCurrentRefresh(1L, "replay-jti")).thenReturn(false); // 不是当前生效的
        when(jwtUtil.getCurrentRefreshJti(1L)).thenReturn("current-jti"); // 当前是另一个

        RefreshRequest r2 = new RefreshRequest();
        r2.setRefreshToken("old-refresh");
        assertThatThrownBy(() -> service.refresh(r2))
                .isInstanceOf(BusinessException.class).hasMessageContaining("重放");

        // 防御：把"当前"也拉黑并 clear，彻底废掉
        verify(jwtUtil).blacklist(eq("current-jti"), anyLong());
        verify(jwtUtil).clearCurrentRefresh(1L);
    }

    @Test
    void refresh_expired_throws() {
        Claims claims = mock(Claims.class);
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() - 1000)); // 已过期
        when(jwtUtil.parseIgnoreBlacklist("expired")).thenReturn(claims);

        RefreshRequest r3 = new RefreshRequest();
        r3.setRefreshToken("expired");
        assertThatThrownBy(() -> service.refresh(r3))
                .isInstanceOf(BusinessException.class).hasMessageContaining("过期");
    }

    @Test
    void refresh_accessTokenPassedIn_throws() {
        Claims claims = mock(Claims.class);
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 3600000));
        when(claims.get(JwtUtil.CLAIM_TYPE, String.class)).thenReturn(JwtUtil.TYPE_ACCESS); // 传了 access
        when(jwtUtil.parseIgnoreBlacklist("access-sent-as-refresh")).thenReturn(claims);

        RefreshRequest r4 = new RefreshRequest();
        r4.setRefreshToken("access-sent-as-refresh");
        assertThatThrownBy(() -> service.refresh(r4))
                .isInstanceOf(BusinessException.class).hasMessageContaining("类型非法");
    }

    @Test
    void refresh_invalidSignature_throws() {
        when(jwtUtil.parseIgnoreBlacklist("garbage")).thenReturn(null);

        RefreshRequest r5 = new RefreshRequest();
        r5.setRefreshToken("garbage");
        assertThatThrownBy(() -> service.refresh(r5))
                .isInstanceOf(BusinessException.class).hasMessageContaining("无效");
    }

    // ======= 登出 =======

    @Test
    void logout_invalidRefresh_noop() {
        when(jwtUtil.parseIgnoreBlacklist("garbage")).thenReturn(null);
        LogoutRequest req = new LogoutRequest();
        req.setRefreshToken("garbage");
        service.logout(req);
        verify(jwtUtil, never()).blacklist(anyString(), anyLong());
    }

    @Test
    void logout_validRefresh_blacklistsAndClears() {
        Claims claims = mock(Claims.class);
        when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 3600000));
        when(claims.get(JwtUtil.CLAIM_USER_ID, Object.class)).thenReturn(1L);
        when(claims.getId()).thenReturn("jti-aaa");
        when(jwtUtil.parseIgnoreBlacklist("refresh-valid")).thenReturn(claims);

        LogoutRequest req = new LogoutRequest();
        req.setRefreshToken("refresh-valid");
        service.logout(req);

        verify(jwtUtil).blacklist(eq("jti-aaa"), anyLong());
        verify(jwtUtil).clearCurrentRefresh(1L);
    }
}
