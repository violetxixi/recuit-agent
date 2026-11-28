package com.recruit.user.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.recruit.auth.config.JwtProperties;
import com.recruit.user.entity.SysUser;
import com.recruit.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 启动初始化器：幂等播种 root 用户。
 * <p>
 * 表结构由 Flyway V1__init_all_tables.sql 负责，此处只做"运行时种子"——
 * root 密码需要 PasswordEncoder BCrypt 加密，Flyway 纯 SQL 无法完成。
 *
 * <h3>初始化顺序（@Order 保证）</h3>
 * <ol>
 *   <li>UserInitializer  (order=0) —— 播种 root（BCrypt 密码）</li>
 *   <li>CategoryInitializer(order=1) —— 分类表已由 Flyway 建 + 播种，这里只做兜底校验</li>
 * </ol>
 * 表结构全部由 Flyway 负责，不再手写 DDL；系统不再预置任何 LLM 模型。
 */
@Component
@Order(0)
public class UserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserInitializer.class);

    private final SysUserMapper mapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtProperties jwtProperties;

    public UserInitializer(SysUserMapper mapper, PasswordEncoder passwordEncoder, JwtProperties jwtProperties) {
        this.mapper = mapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtProperties = jwtProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        // 表结构已由 Flyway 建好，只做播种
        seedRoot();
    }

    private void seedRoot() {
        SysUser existing = mapper.selectOne(new QueryWrapper<SysUser>()
                .eq("username", "root").last("limit 1"));
        if (existing != null) {
            log.debug("root 用户已存在，跳过播种");
            return;
        }
        SysUser root = new SysUser();
        root.setUsername("root");
        root.setPassword(passwordEncoder.encode(jwtProperties.getRootPassword()));
        root.setRole("ROOT");
        LocalDateTime now = LocalDateTime.now();
        root.setCreateTime(now);
        root.setUpdateTime(now);
        mapper.insert(root);
        log.info("已播种 root 用户，默认密码来自 jwt.root-password 配置");
    }
}
