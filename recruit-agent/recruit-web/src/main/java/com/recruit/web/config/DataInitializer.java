package com.recruit.web.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.recruit.domain.entity.User;
import com.recruit.infra.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时把种子数据中的 {plain} 密码升级为 BCrypt，避免演示账号以明文形式长期存在。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .likeRight(User::getPasswordHash, "{plain}")
                .eq(User::getDelFlag, "0"));
        for (User user : users) {
            String raw = user.getPasswordHash().substring("{plain}".length());
            user.setPasswordHash(passwordEncoder.encode(raw));
            userMapper.updateById(user);
        }
        if (!users.isEmpty()) {
            log.info("已升级 {} 个演示账号密码为 BCrypt", users.size());
        }
    }
}
