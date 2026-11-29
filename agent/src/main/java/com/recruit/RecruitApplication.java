package com.recruit;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 企业招聘邮箱监理筛选及面试智能体 —— 启动入口。
 * <p>
 * 表结构由 Flyway 管理；启动时仅播种 root 用户（见 {@code UserInitializer}）。
 * 模型不再预置：系统共享模型由 ROOT 录入，私有模型由各用户自行录入。
 */
@SpringBootApplication
@ConfigurationPropertiesScan(basePackages = {
        "com.recruit.llm.config", "com.recruit.auth.config", "com.recruit.mailbox.config",
        "com.recruit.mailclassify.config", "com.recruit.interview.config", "com.recruit.mcp.config",
        "com.recruit.memory.config", "com.recruit.personaltool.config"})
// 定时任务：邮件增量同步（MailSyncScheduler，每 15 分钟）
@EnableScheduling
// 注意：MapperScan 不能扫整个 com.recruit——会把 service 层的接口也当成 Mapper 注册
// （比如 LlmModelService 被扫成一个 MyBatis Mapper Bean → 和 @Service 实现类冲突报 UnsatisfiedDependencyException）
@MapperScan({
        "com.recruit.category.mapper",
        "com.recruit.user.mapper",
        "com.recruit.llm.mapper",
        "com.recruit.mailbox.mapper",
        "com.recruit.tool.mapper",
        "com.recruit.conversation.mapper",
        "com.recruit.mailsync.mapper",
        "com.recruit.mailclassify.mapper",
        "com.recruit.resume.mapper",
        "com.recruit.interview.mapper",
        "com.recruit.interview.ai.mapper",
        "com.recruit.memory.mapper",
        "com.recruit.task.mapper",
        "com.recruit.eval.mapper",
        "com.recruit.personaltool.mapper"})
public class RecruitApplication {

    public static void main(String[] args) {
        SpringApplication.run(RecruitApplication.class, args);
    }
}
