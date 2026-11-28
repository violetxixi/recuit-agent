package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.user.entity.SysUser;
import com.recruit.user.mapper.SysUserMapper;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Spring Security 的 UserDetailsService 实现。
 * <p>
 * 目前仅在 {@link com.recruit.auth.config.SecurityConfig} 里声明了 BCryptPasswordEncoder，
 * 但 UserDetailsService + AuthenticationManager 是后续密码登录（表单模式）的基础设施。
 * 当前登录链路完全走 {@link com.recruit.user.service.UserServiceImpl#login}
 * （直接查库 + PasswordEncoder.matches），没有走 Spring Security 的认证链——
 * 所以这个类暂时没被 Security 自动使用，但保留它方便后续如果要用 UsernamePasswordAuthenticationFilter。
 */
@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private final SysUserMapper mapper;

    public UserDetailsServiceImpl(SysUserMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUser user = mapper.selectOne(new QueryWrapper<SysUser>()
                .eq("username", username).last("limit 1"));
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在: " + username);
        }
        return new User(
                user.getUsername(),
                user.getPassword(),
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
    }
}
