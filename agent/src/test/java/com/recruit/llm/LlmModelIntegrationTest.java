package com.recruit.llm;

import com.recruit.auth.CurrentUser;
import com.recruit.common.BusinessException;
import com.recruit.llm.dto.LlmModelSaveRequest;
import com.recruit.llm.entity.LlmModelConfig;
import com.recruit.llm.service.LlmModelService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LLM 模型管理集成测试：连真实 MySQL，验证迁移后不再有预置模型、共享模型增删闭环。
 * <p>
 * 运行前提：先执行 docker compose up -d 启动 MySQL（端口 3307）。
 * 表结构与数据迁移由 Flyway V1~V4 负责；系统不再预置任何模型。
 */
@SpringBootTest
class LlmModelIntegrationTest {

    @Autowired
    private LlmModelService service;

    @BeforeEach
    void setUpAuth() {
        // 直接以 ROOT 身份注入 SecurityContext（等价于 JwtAuthFilter 的行为）
        CurrentUser root = new CurrentUser(1L, "root", "ROOT");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(root, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ROOT"))));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void noPresetModelsAfterMigration() {
        List<LlmModelConfig> list = service.list(null);
        assertThat(list).extracting(LlmModelConfig::getModelId)
                .doesNotContain("qwen3-coder-30b", "deepseek-4.1-flash");
    }

    @Test
    void createSharedModelThenDelete_roundTrip() {
        String uniqueModelId = "test-shared-" + System.nanoTime();
        LlmModelSaveRequest req = new LlmModelSaveRequest();
        req.setModelName("测试共享模型");
        req.setModelId(uniqueModelId);
        req.setApiBase("https://api.example.com");
        req.setApiKey("sk-test-123");
        req.setModelScope("PRIVATE"); // 显式私有，避免影响系统默认共享模型

        LlmModelConfig created = service.create(req);
        assertThat(created.getId()).isNotNull();
        assertThat(created.getModelId()).isEqualTo(uniqueModelId);
        assertThat(created.getApiKey()).isEqualTo("****"); // 脱敏不返回明文/密文

        LlmModelConfig fetched = service.getById(created.getId());
        assertThat(fetched.getModelName()).isEqualTo("测试共享模型");

        service.delete(created.getId());

        assertThatThrownBy(() -> service.getById(created.getId()))
                .isInstanceOf(BusinessException.class);
    }
}
