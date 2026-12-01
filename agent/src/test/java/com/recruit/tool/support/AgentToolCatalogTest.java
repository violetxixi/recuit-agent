package com.recruit.tool.support;

import com.recruit.tool.support.AgentToolCatalog.Domain;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AgentToolCatalog 单元测试：保证"代码目录"自身的完整性与写工具口径稳定。
 * 不依赖 Spring / 数据库，纯静态数据校验。
 */
class AgentToolCatalogTest {

    @Test
    void catalog_containsAllKnownTools() {
        assertThat(AgentToolCatalog.codes()).hasSize(30);
    }

    @Test
    void writeTools_matchCurrentGovernanceSet() {
        assertThat(AgentToolCatalog.writeTools()).containsExactlyInAnyOrder(
                "markMailRead", "markMailUnread",
                "classifyMail", "reviewMailClassification",
                "reparseResume", "updateResumeFields",
                "importResumeFromMail",
                "runResumeMatch", "sendInterviewInvitation");
    }

    @Test
    void everyDomain_hasAtLeastOneTool_and_noCodeIsDuplicated() {
        Set<String> seen = new HashSet<>();
        for (Domain domain : Domain.values()) {
            Set<String> codes = AgentToolCatalog.codesOf(domain);
            assertThat(codes).as("域 %s 必须有工具", domain).isNotEmpty();
            for (String code : codes) {
                assertThat(seen.add(code)).as("工具编码不可跨域重复: %s", code).isTrue();
            }
        }
        assertThat(seen).isEqualTo(AgentToolCatalog.codes());
    }

    @Test
    void everyTool_hasValidMetadata() {
        AgentToolCatalog.all().forEach(meta -> {
            assertThat(meta.code()).isNotBlank();
            assertThat(meta.domain()).isNotNull();
            assertThat(meta.riskLevel()).isIn("L0", "L1", "L2");
            assertThat(meta.timeoutSeconds()).isPositive();
        });
    }
}
