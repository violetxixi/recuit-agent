package com.recruit.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 插件配置。
 * <p>
 * 1) 分页插件：让 selectPage 真正生成 LIMIT，并回填 total（对话列表分页依赖它）；
 * 2) 乐观锁插件：只对带 {@code @Version} 的实体生效（chat_session 用它防止并发覆盖更新）。
 * <p>
 * 之前项目没有配置任何 InnerInterceptor，这里新增不会影响既有的 selectList/selectOne 用法。
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 分页必须在乐观锁之前添加（官方推荐顺序）
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }
}
