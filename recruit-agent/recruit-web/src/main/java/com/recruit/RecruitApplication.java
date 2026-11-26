package com.recruit;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * 企业招聘邮箱监理筛选及面试智能体。
 */
@SpringBootApplication(scanBasePackages = "com.recruit")
@MapperScan("com.recruit.infra.mapper")
@EnableScheduling
@EnableMethodSecurity
public class RecruitApplication {

    public static void main(String[] args) {
        SpringApplication.run(RecruitApplication.class, args);
    }
}
