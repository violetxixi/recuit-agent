package com.recruit.tool;

import com.recruit.tool.dto.AgentToolView;
import com.recruit.tool.dto.ToolCategoryNode;
import com.recruit.tool.service.ToolCategoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具分类体系集成测试：连真实 MySQL，验证 Flyway V5 播种的邮箱工具分类与工具元数据可用。
 * <p>
 * 运行前提：先执行 docker compose up -d 启动 MySQL（端口 3307）。
 */
@SpringBootTest
class ToolCatalogIntegrationTest {

    @Autowired
    private ToolCategoryService service;

    @Test
    void mailToolsAreCategorizedAfterMigration() {
        List<ToolCategoryNode> roots = service.tree();
        ToolCategoryNode mail = roots.stream()
                .filter(node -> "MAIL".equals(node.getCode()))
                .findFirst()
                .orElse(null);
        assertThat(mail).isNotNull();
        assertThat(mail.getChildren()).extracting(ToolCategoryNode::getCode)
                .contains("MAIL_QUERY", "MAIL_ACTION");

        List<AgentToolView> tools = service.listTools(mail.getId(), true);
        assertThat(tools).extracting(AgentToolView::getToolCode)
                .contains("listMails", "searchMails", "getMailDetail", "markMailRead", "markMailUnread");
    }
}
