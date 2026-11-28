package com.recruit.category.service;

import com.recruit.category.entity.SysCategory;
import com.recruit.category.mapper.SysCategoryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 启动初始化器：兜底补齐 4 条预置分类。
 * <p>
 * 表结构 + 初始分类数据由 Flyway V1/V2 负责。这里的 seed() 是兜底——
 * 如果用户手动删了某条分类，重启会自动补回去。
 *
 * @Order(1) —— 在 User(0) 之后执行，保证分类数据先于业务数据就绪
 */
@Component
@Order(1)
public class CategoryInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CategoryInitializer.class);

    /** 预置分类：名称 + sort */
    private static final Object[][] SEEDS = {
            {"聊天", 1, "对话交互场景"},
            {"代码生成", 2, "代码编写、补全、审查"},
            {"嵌入向量", 3, "文本向量化、检索增强"},
            {"图像生成", 4, "图片生成与处理"},
    };

    private final SysCategoryMapper mapper;

    public CategoryInitializer(SysCategoryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        // 表结构 + 初始数据已由 Flyway V1/V2 负责，此处只做兜底补齐
        seed();
    }

    private void seed() {
        LocalDateTime now = LocalDateTime.now();
        for (Object[] seed : SEEDS) {
            String name = (String) seed[0];
            Integer sort = (Integer) seed[1];
            String desc = (String) seed[2];
            List<SysCategory> exists = mapper.selectList(null);
            boolean existsName = exists.stream().anyMatch(c -> name.equals(c.getName()));
            if (existsName) continue;
            SysCategory c = new SysCategory();
            c.setName(name);
            c.setSort(sort);
            c.setDescription(desc);
            c.setCreateTime(now);
            c.setUpdateTime(now);
            mapper.insert(c);
            log.info("兜底补齐分类 {}", name);
        }
    }
}
