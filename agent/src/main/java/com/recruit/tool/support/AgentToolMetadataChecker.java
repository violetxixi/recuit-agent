package com.recruit.tool.support;

import com.recruit.agent.tool.AgentDelegationTools;
import com.recruit.interview.tool.InterviewTools;
import com.recruit.llm.tool.ChatAttachmentTools;
import com.recruit.mailbox.tool.MailboxTools;
import com.recruit.mailclassify.tool.MailClassifyTools;
import com.recruit.resume.tool.JobMatchTools;
import com.recruit.resume.tool.ResumeImportTools;
import com.recruit.resume.tool.ResumeTools;
import com.recruit.task.tool.TaskTools;
import com.recruit.tool.entity.AgentTool;
import com.recruit.tool.mapper.AgentToolMapper;
import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Agent 工具元数据一致性校验（启动时执行，只告警不阻断启动）。
 * <p>
 * 校验三方是否一致：
 * <ol>
 *   <li>代码注解：各工具 Bean 上 {@code @Tool(name)} 的实际名称；</li>
 *   <li>代码目录：{@link AgentToolCatalog} 登记的编码、写操作标记；</li>
 *   <li>数据库：{@code agent_tool} 表中的工具编码与 write_operation。</li>
 * </ol>
 * 不一致只记录 WARN，不影响应用启动与工具执行；目的是让"新增工具漏登记/改了名字忘迁移"
 * 在启动日志里立刻暴露，避免工具目录与真实能力长期漂移。
 * <p>
 * 数据库未启动时（本地只跑应用）直接跳过，符合项目"未起中间件也能启动"的约定。
 */
@Component
@Order(20)
public class AgentToolMetadataChecker implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentToolMetadataChecker.class);

    /** 所有声明 @Tool 的 Bean 类型；新增工具类时必须同步加入 */
    private static final List<Class<?>> TOOL_BEAN_TYPES = List.of(
            MailboxTools.class,
            MailClassifyTools.class,
            ResumeTools.class,
            ResumeImportTools.class,
            ChatAttachmentTools.class,
            JobMatchTools.class,
            InterviewTools.class,
            TaskTools.class,
            AgentDelegationTools.class
    );

    private final ApplicationContext context;
    private final AgentToolMapper toolMapper;

    public AgentToolMetadataChecker(ApplicationContext context, AgentToolMapper toolMapper) {
        this.context = context;
        this.toolMapper = toolMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> scanned = scanToolNames();
        compareCodeAndCatalog(scanned);
        checkDatabase(scanned);
    }

    /** 扫描工具 Bean 上的 @Tool(name)，得到代码里真实存在的工具名 */
    private Set<String> scanToolNames() {
        Set<String> names = new LinkedHashSet<>();
        for (Class<?> type : TOOL_BEAN_TYPES) {
            Object bean;
            try {
                bean = context.getBean(type);
            } catch (RuntimeException e) {
                // 个别 Bean 未创建（例如条件装配）时跳过，不影响其他工具
                log.debug("跳过工具 Bean 扫描 type={}: {}", type.getSimpleName(), e.getMessage());
                continue;
            }
            Class<?> target = ClassUtils.getUserClass(bean.getClass());
            for (Method method : target.getMethods()) {
                Tool tool = method.getAnnotation(Tool.class);
                if (tool == null) {
                    continue;
                }
                String name = tool.name() == null || tool.name().isBlank()
                        ? method.getName() : tool.name();
                names.add(name);
            }
        }
        return names;
    }

    /** 对比"代码注解"与"代码目录" */
    private void compareCodeAndCatalog(Set<String> scanned) {
        Set<String> catalog = AgentToolCatalog.codes();
        Set<String> missingInCatalog = new LinkedHashSet<>(scanned);
        missingInCatalog.removeAll(catalog);
        if (!missingInCatalog.isEmpty()) {
            log.warn("@Tool 未在 AgentToolCatalog 登记（路由/评测无法识别）: {}", missingInCatalog);
        }
        Set<String> missingInCode = new LinkedHashSet<>(catalog);
        missingInCode.removeAll(scanned);
        if (!missingInCode.isEmpty()) {
            log.warn("AgentToolCatalog 登记但代码中不存在对应 @Tool: {}", missingInCode);
        }
    }

    /** 对比"代码"与"数据库 agent_tool" */
    private void checkDatabase(Set<String> scanned) {
        List<AgentTool> tools;
        try {
            tools = toolMapper.selectList(null);
        } catch (RuntimeException e) {
            log.info("Agent 工具元数据校验跳过（数据库不可用）: {}", e.getMessage());
            return;
        }
        Set<String> dbCodes = new LinkedHashSet<>();
        for (AgentTool tool : tools) {
            if (tool == null || tool.getToolCode() == null) {
                continue;
            }
            dbCodes.add(tool.getToolCode());
        }

        Set<String> missingInDb = new LinkedHashSet<>(scanned);
        missingInDb.removeAll(dbCodes);
        if (!missingInDb.isEmpty()) {
            log.warn("以下 @Tool 未在 agent_tool 登记，工具管理页看不到且无法单独停用: {}", missingInDb);
        }
        Set<String> staleInDb = new LinkedHashSet<>(dbCodes);
        staleInDb.removeAll(scanned);
        if (!staleInDb.isEmpty()) {
            log.warn("agent_tool 中存在代码里已不存在的工具编码: {}", staleInDb);
        }

        // 元数据校验：以代码目录为准，数据库不一致时提示补迁移
        for (AgentTool tool : tools) {
            if (tool == null) {
                continue;
            }
            AgentToolCatalog.ToolMeta meta = AgentToolCatalog.of(tool.getToolCode());
            if (meta == null) {
                continue;
            }
            int dbWrite = tool.getWriteOperation() == null ? 0 : tool.getWriteOperation();
            int codeWrite = meta.writeOperation() ? 1 : 0;
            if (dbWrite != codeWrite) {
                log.warn("工具写操作标记不一致 tool={}, db={}, code={}", tool.getToolCode(), dbWrite, codeWrite);
            }
            int dbConfirm = tool.getNeedConfirm() == null ? 0 : tool.getNeedConfirm();
            int codeConfirm = meta.needConfirm() ? 1 : 0;
            if (dbConfirm != codeConfirm) {
                log.warn("工具确认标记不一致 tool={}, db={}, code={}", tool.getToolCode(), dbConfirm, codeConfirm);
            }
            int codeTimeoutMs = meta.timeoutSeconds() * 1000;
            if (tool.getTimeoutMs() == null || tool.getTimeoutMs() != codeTimeoutMs) {
                log.warn("工具超时不一致 tool={}, db={}, code={}",
                        tool.getToolCode(), tool.getTimeoutMs(), codeTimeoutMs);
            }
            if (tool.getRiskLevel() != null && !tool.getRiskLevel().equals(meta.riskLevel())) {
                log.warn("工具风险级别不一致 tool={}, db={}, code={}",
                        tool.getToolCode(), tool.getRiskLevel(), meta.riskLevel());
            }
        }
        log.info("Agent 工具元数据校验完成：代码注解 {} 个，目录 {} 个，数据库 {} 个",
                scanned.size(), AgentToolCatalog.codes().size(), dbCodes.size());
    }
}
