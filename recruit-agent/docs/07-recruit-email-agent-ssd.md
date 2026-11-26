# 企业招聘邮箱监理筛选及面试智能体 · 系统设计说明书（SSD）

| 项 | 内容 |
| --- | --- |
| 文档名称 | 企业招聘邮箱监理筛选及面试智能体 系统设计说明书 |
| 文档版本 | v0.1（对应 PRD v0.2） |
| 文档状态 | 待评审（Draft for Review） |
| 编写日期 | 2026-11-24 |
| 编写人 | 系统架构（待补充责任人） |
| 评审人 | 招聘业务负责人、后端负责人、前端负责人、测试负责人、安全与法务（待补充责任人） |
| 关联文档 | `06-recruit-email-agent.md`（PRD v0.2） |
| 技术基线 | Spring Boot 3.3.x + Java 17（假设，见 1.4 与 SD-Q01） |
| 交付形态 | 独立工程 `recruit-agent-server` + 独立前端 `recruit-agent-web`，独立数据库与部署 |

> 阅读约定：本文所有未确认内容以 **【假设】** 或 **【待确认】** 标注，编号与 PRD 第 11 章对应（A-xx / Q-xx），SSD 新增项使用 `SD-Qxx` 编号。P0 = MVP 必须落地；P1/P2 仅给出接口与扩展点，不展开实现细节。

**目录**

| 章 | 标题 | 章 | 标题 |
| --- | --- | --- | --- |
| 1 | 设计目标、约束与关键假设 | 9 | MCP 服务设计（P1） |
| 2 | 总体架构 | 10 | LLM 结构化解析与匹配设计 |
| 3 | 技术选型与理由 | 11 | 邮件与日历集成 |
| 4 | 模块划分与职责（含 4.4 状态机汇总） | 12 | 安全与合规 |
| 5 | 数据模型设计 | 13 | 可观测性与运维 |
| 6 | API 设计 | 14 | 部署与扩展 |
| 7 | 核心时序设计 | 15 | 测试策略 |
| 8 | Agent 工具权限分层设计 | 16 | 风险、替代方案与待确认问题 |
| 附录 | A 权限串 / B 字典 / C 表清单 / D 配置默认值 / E 自检清单 | — | — |

---

## 1. 设计目标、约束与关键假设

### 1.1 设计目标

| 编号 | 设计目标 | 对应 PRD 目标 | 可验证的设计结果 |
| --- | --- | --- | --- |
| D1 | 支撑 P0 闭环：授权邮箱 → 同步 → 筛选 → 解析 → 匹配 → 人工决策 → 邀约审批 → 发送 → 状态追踪 | G1、G2、G3、G4 | 每个环节都有状态机、幂等键、失败补偿与页面入口 |
| D2 | AI 输出可解释、可覆盖、不可自动淘汰 | G3、原则 1/2 | 匹配记录强制携带维度分、证据片段、模型与 Prompt 版本；决策必须有人工记录 |
| D3 | 能力可控：工具分级、审批、限流、沙箱、审计形成闭环 | G5 | 工具调用管线对 L0–L3 有统一拦截点，L2/L3 无审批不可执行 |
| D4 | 安全合规：凭据加密、最小权限、全链路审计、脱敏与保留策略 | G6 | 敏感字段密文 + 展示脱敏 + 审计切面全覆盖（含失败调用） |
| D5 | 可演进：外部依赖（LLM/邮箱/MCP/存储）全部适配器化，模块化单体可拆 | 架构原则 3 | 领域模块不直接依赖第三方 SDK；P1 的 MCP/OAuth2/OCR 只新增适配器 |
| D6 | 可运维：任务可视、指标可观测、故障可降级 | 8.4/8.6 | 统一任务中心 + 关键指标与告警阈值 + 降级开关 |

### 1.2 设计范围

| 范围 | 内容 | 本文设计深度 |
| --- | --- | --- |
| P0（MVP） | 邮箱授权（IMAP）、增量同步、邮件监理与分类、简历解析与复核、候选人与版本、JD 与门槛、匹配与人工决策、邀约草稿/审批/发送/重试/黑名单、Agent 工具注册与治理、对话窗口（查询/匹配/草稿）、审计、任务中心、配置字典 | 表结构、接口、时序、权限、异常分支全部落地 |
| P1 | OAuth2 邮箱、MCP Server 接入、OCR、日历双向、批量匹配、对话内审批、数据保留自动化、独立沙箱 | 只给接口契约、扩展点与数据表草案，不做详细实现 |
| P2 | 多租户 SaaS、工具灰度回滚、自助改期、RAG 知识库、多通道触达 | 仅说明演进方向，不设计 |

### 1.3 设计约束

| 编号 | 约束 | 设计影响 |
| --- | --- | --- |
| C1 | Spring Boot 3.x + Java 17 | 使用 Jakarta 命名空间（`jakarta.mail`、`jakarta.validation`），不引入 `javax.*` 依赖 |
| C2 | 独立工程、独立数据库、独立部署 | 不共享任何外部系统的表、代码、账号体系；IAM 自建（见 5.3.1） |
| C3 | 命名规范：API `/recruit/**`、表 `t_recruit_`、包 `com.recruit`、权限串 `recruit:<对象>:<动作>`、菜单 1000–1999 | 全局统一，评审与自动化校验可静态检查 |
| C4 | 人在环内：AI 不自动淘汰、不自动外发 | 匹配决策与发信必须有人工动作；工具层默认拒绝无审批的 L2/L3 |
| C5 | 邮箱只读同步 | IMAP 以 `READ_ONLY` 打开，不回写、不删除服务器邮件 |
| C6 | P0 单封发送，批量发送 P1/P2 | 发送接口按单邀约维度设计，批量通过循环任务实现（限流 + 审批） |
| C7 | P0 单租户，预留 `tenant_id` | 所有业务表带 `tenant_id BIGINT NOT NULL DEFAULT 0`，查询统一由拦截器注入 |
| C8 | P0 不引入向量库/RAG | 匹配采用「规则预筛 + LLM 结构化评分」，证据来自原文片段而非向量召回 |
| C9 | 外部依赖可降级 | LLM 不可用 → 规则匹配 + 人工；MCP 不可达 → 工具置 `UNAVAILABLE`；邮箱不可达 → 账户级隔离 |

### 1.4 关键假设

| 编号 | 假设 | 对应 PRD | 若不成立的影响 |
| --- | --- | --- | --- |
| A-S01 | 单租户部署，用户 < 500，招聘邮箱 < 50，日邮件量 < 5,000 | A-01 / Q-02 | 需引入租户路由、配额与独立索引，数据层改动较大 |
| A-S02 | 企业邮箱以 IMAP 授权码为主（腾讯企业邮/阿里云/Exchange/163），OAuth2 放 P1 | A-02 / Q-01 | 若客户仅支持 OAuth2，M1 需前置 OAuth2 授权与 Token 刷新 |
| A-S03 | LLM 使用境内 OpenAI 兼容服务（DeepSeek），支持 `response_format=json_object` | A-04 / Q-04 | 不支持 JSON 模式时改用「强约束提示词 + 解析修复」，稳定性下降 |
| A-S04 | MCP 规范按 `2025-06-18`，传输支持 Streamable HTTP 与 SSE | A-05 / Q-11 | 版本差异需在适配层做协议兼容 |
| A-S05 | 对象存储为 MinIO（S3 兼容），私有桶 + 5 分钟签名 URL | A-07 | 换公有云 OSS 需调整签名与合规配置，接口不变 |
| A-S06 | 前端为独立 Vue 3 + Element Plus 工程 | A-06（PRD 残留表述不采用） | 若并入其他前端，仅需复用 API 契约与权限串 |
| A-S07 | 数据库为 MySQL 8.0（团队现状），需要 JSON 字段与窗口函数 | Q-15 未定 | 换 PostgreSQL 需调整 JSON 函数、分页与部分索引写法（见 3.3） |
| A-S08 | 日历 P0 仅生成 ICS 附件，不做双向同步 | A-08 / Q-05 | 若要求双向同步，需新增 Graph/CalDAV 适配器与冲突处理 |
| A-S09 | 简历以中文为主，PDF/DOC/DOCX 文本型为主，扫描件 OCR 放 P1 | A-09 | 无文本层简历只能人工补录 |
| A-S10 | 通知 P0 仅站内信 + 邮件 | A-10 / Q-06 | 触达不足，需补短信/企微适配器 |
| A-S11 | 候选人、JD 均为本系统主数据（自建表），不依赖外部招聘系统 | Q-08 / Q-16 | 若需回写外部 ATS，需新增同步适配器与冲突策略 |
| A-S12 | P0 审批为内置简单审批（单级/双人），不接外部工作流引擎 | Q-07 | 接入 BPM/飞书审批需抽象 `ApprovalProvider` |
| A-S13 | 附件病毒扫描依赖企业邮件网关，P0 不内置杀毒引擎 | A-14 | 需新增扫描服务与隔离桶 |
| A-S14 | 审计日志保留 36 个月，导出需管理员审批 | Q-12 | 保留期变更影响分区与归档策略 |

### 1.5 设计原则

1. **先闭环后智能**：任何 AI 能力缺失时，业务链路必须能靠规则 + 人工走完（降级不阻断）。
2. **状态机驱动**：邮件、简历、匹配、邀约、任务、工具调用均为显式状态机，禁止自由更新 `status`。
3. **一切写操作可幂等**：HTTP 层用 `Idempotency-Key`，任务层用业务幂等键（见 6.6）。
4. **权限三层**：功能权限（RBAC）→ 数据范围（ABAC/DataScope）→ 工具风险（风险等级 + 审批）。
5. **审计与业务解耦**：审计由切面 + 领域事件统一产出，业务代码不写审计表。
6. **外部依赖必须有超时、重试、熔断、降级四件套**。
7. **敏感数据默认不可见**：密文存储、脱敏展示、按需解密并留痕。
8. **模块化单体**：先按领域分包，禁止跨模块直接访问 Mapper；跨模块只通过应用服务接口与领域事件。

### 1.6 命名与工程约定

**工程结构（Maven 多模块，单体部署）**

```
recruit-agent/
├── recruit-common      # 统一返回体、异常、错误码、加密、脱敏、审计注解、工具类
├── recruit-domain      # 领域模型、枚举、状态机、领域服务接口、仓储接口
├── recruit-infra       # MyBatis-Plus、Redis、MQ、MinIO、邮件、LLM、MCP 适配器实现
├── recruit-app         # 应用服务（编排）、事务边界、领域事件发布
├── recruit-web         # Controller、SSE、鉴权、审计切面、参数校验
├── recruit-job         # Quartz 任务、MQ 消费者、补偿任务
└── recruit-web-ui      # 前端独立工程（Vue 3.5 + Element Plus + Vite + Pinia）
```

| 项 | 取值 | 说明 |
| --- | --- | --- |
| API 前缀 | `/recruit/**` | 对话流式接口 `/recruit/agent/chat`（SSE） |
| 表前缀 | `t_recruit_` | IAM 表同样使用该前缀，保证独立库可辨识 |
| 包名 | `com.recruit` | `com.recruit.{module}.{layer}` |
| 权限串 | `recruit:<对象>:<动作>` | 与 PRD 附录 A 一致 |
| 字典前缀 | `recruit_` | 见附录 B |
| 菜单 ID | 1000–1999 | 本工程独立分配 |
| 分层 | controller → app → domain ← infra | 禁止 controller 直接调用 Mapper |
| 接口返回 | `R<T>{code,msg,data,traceId}`；分页 `PageResult<T>{rows,total,pageNum,pageSize}` | 统一包装 |
| 时间 | 存储 `DATETIME(3)`（Asia/Shanghai 业务时区），接口 ISO-8601 带时区 | 跨时区展示由前端处理 |

### 1.7 与 PRD 的对齐与差异

| 项 | PRD 表述 | SSD 处理 | 原因 |
| --- | --- | --- | --- |
| Spring Boot 版本 | 4.1.0 | **3.3.x**（【待确认】SD-Q01） | 用户明确要求 3.x + Java 17；4.x 与 3.x 在本文涉及的 API 上差异不影响架构 |
| 候选人/JD 主数据 | 部分章节残留「复用现有表」表述 | 自建 `t_recruit_candidate`、`t_recruit_job` | 本项目为独立工程、独立库（PRD v0.2 已明确），跨库复用不可行 |
| 对话入口 | 残留「复用统一 AI 网关」 | 自建 `/recruit/agent/chat`（SSE），领域内独立编排 | 独立部署，无共享网关 |
| JSON 字段类型 | `longtext` | MySQL `JSON`（结构固定者），原始文本用 `LONGTEXT` | 便于约束合法性与按维度查询；替代方案见 3.3 |
| 审批 | 分散在邀约与工具调用 | P0 保持字段内聚；P1 抽 `t_recruit_approval` 统一审批中心 | 避免 MVP 过度抽象 |
| 新增表 | 无 | `t_recruit_prompt_template`、`t_recruit_config` | Prompt 版本化与运行期配置是 P0 必需（10.2、13.4） |

---

## 2. 总体架构

### 2.1 分层架构

```mermaid
flowchart TB
    subgraph 接入层
        W1[recruit-agent-web<br/>Vue3 + Element Plus]
        W2[开放 REST /recruit/**]
        W3[SSE 对话通道 /recruit/agent/chat]
        W4[任务状态 WebSocket（可选）]
    end

    subgraph 应用层 recruit-app
        A1[邮箱授权应用服务]
        A2[邮件同步应用服务]
        A3[简历解析应用服务]
        A4[JD 匹配应用服务]
        A5[邀约应用服务]
        A6[Agent 编排应用服务]
        A7[审计与任务应用服务]
    end

    subgraph 领域层 recruit-domain
        D1[邮件监理域<br/>状态机/分类策略]
        D2[简历域<br/>版本/合并/置信度]
        D3[匹配域<br/>评分/证据/决策]
        D4[邀约域<br/>审批/发送/黑名单]
        D5[Agent 治理域<br/>工具/风险/限流/沙箱]
        D6[MCP 接入域]
    end

    subgraph 基础设施层 recruit-infra
        I1[IMAP/SMTP 适配器]
        I2[LLM 适配器]
        I3[对象存储适配器]
        I4[MQ 生产者/消费者]
        I5[Redis 缓存/限流/锁]
        I6[MyBatis-Plus 仓储]
        I7[MCP 客户端]
    end

    subgraph 平台支撑
        S1[IAM：用户/角色/权限/数据范围]
        S2[任务中心 + Quartz]
        S3[审计 + 指标 + 链路]
        S4[配置与字典]
    end

    W1 --> W2
    W1 --> W3
    W2 --> A1 & A2 & A3 & A4 & A5 & A6 & A7
    W3 --> A6
    A1 & A2 & A3 & A4 & A5 --> D1 & D2 & D3 & D4
    A6 --> D5 & D6
    D1 & D2 & D3 & D4 & D5 & D6 --> I1 & I2 & I3 & I4 & I5 & I6 & I7
    A7 --> S2 & S3
    A1 & A6 --> S1
    A7 --> S4
```

**层次职责与依赖规则**

| 层 | 职责 | 允许依赖 | 禁止 |
| --- | --- | --- | --- |
| `recruit-web` | 协议转换、参数校验、鉴权注解、审计切面、SSE 推送 | app、common | 直接依赖 infra、Mapper |
| `recruit-app` | 用例编排、事务边界、幂等、事件发布、DTO 组装 | domain、common | 写 SQL、拼接第三方报文 |
| `recruit-domain` | 实体、值对象、状态机、策略、领域服务接口 | common | 依赖 Spring Web、MyBatis、第三方 SDK |
| `recruit-infra` | 仓储实现、外部适配器、MQ/Redis/存储 | domain、common | 反向被 domain 依赖 |
| `recruit-job` | 定时任务、消费者、补偿与对账 | app、infra | 承载 HTTP 请求 |

### 2.2 核心组件与职责

| 组件 | 职责 | 关键实现点 | 阶段 |
| --- | --- | --- | --- |
| 邮箱授权器 `MailAccountAuthorizer` | 校验连通性、加密存储凭证、记录同意 | IMAP 只读握手；AES-GCM；授权 IP/时间留痕 | P0 |
| 邮件同步器 `MailSyncWorker` | 按账户增量拉取、去重、落库、投递分类事件 | UIDVALIDITY 变化处理；`account_id+message_id` 唯一键；单账户隔离 | P0 |
| 邮件分类器 `MailClassifier` | 规则 + 模型判定是否简历邮件、投递岗位 | 置信度阈值 0.75/0.45；低置信度转人工 | P0 |
| 附件处理器 `AttachmentPipeline` | MIME 校验、限流、哈希、存储、文本提取 | 单文件 20MB、总量 50MB；sha256 去重 | P0 |
| 简历解析器 `ResumeParser` | 结构化解析、字段置信度、版本合并 | JSON Schema 校验、重试 2 次、超时 60s | P0 |
| 匹配引擎 `MatchEngine` | 硬门槛过滤、维度评分、证据校验、结论 | 评分权重可配置；证据必须命中原文；缓存按输入哈希 | P0 |
| 邀约服务 `InvitationService` | 草稿、审批、渲染、发送、重试、退订 | 审批人≠发起人；7 天重复邀约拦截；SMTP 失败退避 | P0 |
| 工具治理器 `ToolGovernor` | 工具注册、Schema 校验、风险判定、限流、审批、沙箱 | 统一执行管线；L2/L3 审批；参数脱敏留痕 | P0 |
| 对话编排器 `AgentOrchestrator` | 意图识别、工具选择、流式输出、卡片渲染 | SSE 事件协议；上下文裁剪；降级标识 | P0 |
| MCP 客户端 `McpClientRegistry` | Server 注册、发现、调用、健康检查 | 命名空间 `mcp.<server>.<tool>`；熔断；调用日志 | P1 |
| 审计服务 `AuditService` | 接收审计事件、脱敏、落库、导出 | 只追加；异步批量写；导出审批 | P0 |
| 任务中心 `TaskCenter` | 任务登记、进度、重试、取消 | 状态机 + 幂等键 + 最大重试 3 次 | P0 |
| 通知服务 `NotifyService` | 站内信、邮件通知、审批待办 | 模板化；失败不阻断主流程 | P0 |
| 配置服务 `ConfigService` | 阈值、开关、白名单、模板默认值 | 库表 + 本地缓存 + 变更事件广播 | P0 |

### 2.3 运行视图

**（1）同步链路（高吞吐、可重入）**

```
Quartz(每 5 分钟) → 选可用账户(Redis 锁) → MailSyncWorker
  → IMAP 增量拉取 → 邮件/附件落库 → 发布 MailSyncedEvent
  → MailClassifier 消费 → 更新 classify_status → 发布 MailClassifiedEvent
  → 简历解析任务入队（RabbitMQ） → 解析完成事件 → 候选人合并
```

**（2）异步任务隔离**

| 队列 | 用途 | 并发 | 超时 | 说明 |
| --- | --- | --- | --- | --- |
| `recruit.mail.sync` | 同步 | 每账户 1，全局 4 | 300s | 单账户串行，避免 UID 游标错乱 |
| `recruit.mail.classify` | 分类 | 8 | 60s | 可并行到邮件级 |
| `recruit.resume.parse` | 解析 | 4 | 60s | 受 LLM 并发配额约束 |
| `recruit.match` | 匹配 | 4 | 90s | 与解析共用 LLM 配额池 |
| `recruit.invite.send` | 发信 | 2 | 30s | 严格控制发送速率，保护发信域名 |
| `recruit.tool.invoke` | 工具调用 | 8 | 30s | 与对话请求隔离，防拖垮在线接口 |
| `recruit.audit.write` | 审计落库 | 4 | 10s | 批量写，允许最终一致 |

**（3）对话链路（低延迟、可中断）**

```
浏览器 EventSource → POST /recruit/agent/chat (Accept: text/event-stream)
  → 会话与权限校验 → 上下文装配（最近 N 轮 + 业务上下文）
  → LLM 规划（是否调用工具） → ToolGovernor 校验/审批/执行
  → 事件流：status → tool → delta → card → done
```

### 2.4 部署拓扑（文字描述）

- **接入层**：Nginx 反向代理，终止 TLS，转发 `/api/` 到 `recruit-web`；SSE 需关闭 `proxy_buffering`，`proxy_read_timeout ≥ 300s`；WebSocket（若启用）单独 location。
- **应用层**：`recruit-web` 无状态，2 副本起步；`recruit-job` 独立部署 1–2 副本，通过 Redis 锁/ShedLock 保证任务单实例执行。
- **数据层**：MySQL 8 主从（P0 单主 + 每日备份，读副本 P1）；Redis 主从 + 哨兵（P0 可单实例但需持久化）；MinIO 4 节点或单节点 + 定期备份（按规模选）。
- **中间件**：RabbitMQ 单节点 + 镜像队列 P1；LLM 通过内网网关访问，出口在防火墙白名单。
- **网络分区**：公网仅暴露 Nginx；应用与数据库/缓存/存储/MQ 位于内网；MCP 外部服务仅允许白名单出网（P1）。
- **环境**：dev（单机 Docker Compose）/ test（准生产，接邮件沙箱与 LLM 测试配额）/ prod（K8s 或 Compose + 外部托管 MySQL/Redis）。

```mermaid
flowchart LR
    U[用户浏览器] -->|HTTPS| N[Nginx]
    N -->|/api| WEB1[recruit-web-1]
    N -->|/api| WEB2[recruit-web-2]
    N -->|SSE| WEB1
    WEB1 & WEB2 --> DB[(MySQL 8 主从)]
    WEB1 & WEB2 --> RD[(Redis)]
    WEB1 & WEB2 --> MQ[(RabbitMQ)]
    WEB1 & WEB2 --> OS[(MinIO 私有桶)]
    JOB[recruit-job] --> DB & RD & MQ & OS
    JOB -->|IMAP/SMTP| MAIL[企业邮箱服务器]
    WEB1 & JOB -->|HTTPS 内网| LLM[LLM 网关/DeepSeek]
    WEB2 & JOB -.P1.-> MCP[外部 MCP Server]
```

### 2.5 关键架构决策

| 决策 | 选择 | 理由 | 替代方案与取舍 |
| --- | --- | --- | --- |
| 架构形态 | 模块化单体（多模块 Maven） | P0 规模小、团队小，单体部署与事务简单；按领域分包为后续拆分留边界 | 微服务：独立扩缩容但引入分布式事务、网关、链路成本，P0 不划算 |
| 同步模型 | 同步 REST + 异步任务 + SSE 流 | 长耗时（同步/解析/匹配）必须异步；对话需流式反馈 | 全异步（消息驱动前端轮询）：实现简单但交互体验差 |
| 状态管理 | 显式状态机 + 数据库状态字段 | 可审计、可重放、便于补偿任务扫描 | 事件溯源：一致性强但改造与查询成本高 |
| 外部集成 | 端口—适配器（Ports & Adapters） | LLM/邮箱/存储/MCP 都可能替换，隔离第三方 SDK | 直接在服务中调用 SDK：短期快，长期替换成本高 |
| 数据一致性 | 本地事务 + 领域事件（事务后发布）+ 补偿任务 | 避免分布式事务；任务表可对账 | Outbox 表严格模式：更强一致，P0 以任务表 + 重试兜底 |

---

## 3. 技术选型与理由

### 3.1 选型总表

| 领域 | 选型 | 版本 | 设计理由 | 替代方案与取舍 |
| --- | --- | --- | --- | --- |
| 语言/运行时 | Java 17（LTS） | 17 | 团队基线；Records/密封类便于领域建模；长期支持 | Java 21 虚拟线程可提升 IO 并发，但需评估框架兼容（P1 可升级） |
| 应用框架 | Spring Boot | 3.3.x | 生态完整、Jakarta 命名空间、Actuator 可观测 | 4.x（PRD 基线）：新特性但生态与团队经验待验证，见 SD-Q01 |
| Web | Spring MVC + Validation + `SseEmitter` | 随 Boot | SSE 原生支持、实现简单、可复用现有鉴权链 | WebFlux：高并发流式更优，但团队学习与调试成本高；WebSocket：双向但代理与心跳复杂（见 3.4） |
| 安全 | Spring Security 6 + JWT（HS256/RS256） | 随 Boot | 方法级权限、过滤器链成熟；无状态便于水平扩展 | Session + Redis：可即时踢下线，但多实例与跨域成本高；OAuth2 资源服务器：若接入企业 SSO 可平滑升级（SD-Q02） |
| 邮箱 OAuth2（P1） | Spring Security OAuth2 Client + PKCE | 随 Boot | 标准授权码流程、Token 刷新现成 | 手写 HTTP 流程：可控但易错（状态校验、PKCE） |
| 持久层 | MyBatis-Plus | 3.5.x | SQL 可控、复杂报表与分页成熟、团队熟悉；逻辑删除/乐观锁插件 | Spring Data JPA：领域建模友好，但复杂查询与慢 SQL 调优成本高（见 3.3） |
| 数据库 | MySQL | 8.0 | 团队运维成熟；JSON 类型、窗口函数满足需求；生态工具多 | PostgreSQL 16：JSONB/GIN 与部分索引更强，适合复杂检索，但团队运维与迁移成本高（见 3.3） |
| 迁移 | Flyway | 10.x | DDL 版本化、可重复执行校验、与 CI 集成 | Liquibase：XML/YAML 抽象强，但可读性与团队习惯不如 SQL |
| 缓存/限流 | Redis | 7.x | Token 黑名单、分布式锁、令牌桶限流、会话上下文、幂等键 | Caffeine 本地缓存：性能更好但多实例不一致；可做二级缓存 |
| 消息队列 | RabbitMQ | 3.13 | 任务型消息、延迟重试（TTL+DLX）、路由灵活、运维简单 | Kafka：高吞吐与回放强，但 P0 量级不需要，且延迟队列需额外实现（见 3.4） |
| 调度 | Quartz + ShedLock | 随 Boot / 5.x | 与 Spring 集成好；ShedLock 保证多副本单实例执行 | XXL-JOB：有控制台与告警，但引入额外组件；K8s CronJob：简单但缺业务重试与可视化 |
| 对象存储 | MinIO（S3 SDK） | 稳定版 | 私有部署、S3 兼容、签名 URL、生命周期策略 | 本地磁盘：P0 可用但多实例共享难；公有云 OSS：需合规评估 |
| 文档解析 | PDFBox 3 + POI 5 + Apache Tika（MIME 探测）+ jsoup（HTML 清洗） | — | 覆盖 PDF/DOC/DOCX；Tika 统一识别真实类型防伪装；jsoup 白名单清洗防 XSS | 商用 OCR/解析服务：准确率高但成本与数据出境风险（OCR 放 P1） |
| LLM 接入 | 自建适配层（OpenAI 兼容 `/chat/completions`）+ Resilience4j | — | 供应商可替换；超时/重试/熔断/降级集中治理；统一记录 token 与模型 | 直连 SDK：简单但替换成本高；LangChain4j：抽象强但版本迭代快、可观测性需自建 |
| JSON Schema 校验 | networknt json-schema-validator | 1.5.x | 对 LLM 输出与工具参数做严格校验，错误信息可回灌重试 | 手写校验：灵活但易漏；Jackson 反序列化：只能校验类型 |
| MCP | 自研 JSON-RPC 2.0 客户端（抽象 `McpTransport`） | 规范 2025-06-18 | 传输差异（HTTP/SSE/STDIO）与认证可控；避免 SDK 版本绑定 | 官方 Java SDK（若稳定）：减少协议实现量，但需评估维护活跃度（SD-Q03） |
| 前端 | Vue 3.5 + Element Plus + Vite + Pinia + TypeScript | — | 生态成熟、组件齐全、SSE 通过 fetch 流读取 | React + Ant Design：同样可行，团队栈决定 |
| 可观测 | Micrometer + Prometheus + OpenTelemetry + JSON 日志 | — | 指标/追踪/日志三件套标准方案，易接入现有监控 | 仅日志：成本低但排障慢 |
| 测试 | JUnit 5 + Mockito + Testcontainers + GreenMail + WireMock | — | 真实依赖集成测试（MySQL/Redis/MinIO/RabbitMQ）、邮件沙箱、LLM 桩 | H2 内存库：快但与 MySQL 方言差异大，易漏问题 |

### 3.2 持久层：MyBatis-Plus vs Spring Data JPA

- **选择 MyBatis-Plus**。理由：① 本项目查询形态以「多条件筛选 + 分页 + 统计看板」为主，SQL 直写更可控；② JSON 字段的部分查询与聚合需要手写 SQL；③ 逻辑删除、乐观锁、分页插件开箱即用；④ 团队已有经验，评审与 DBA 审核顺畅。
- **替代方案 JPA**：实体映射与领域模型贴合度高，跨库可移植性好；但复杂查询易退化为 N+1，JSON 字段与批量 upsert 需要原生 SQL，实际是「JPA + 大量 Native Query」的混合，收益不明显。
- **约束**：所有 SQL 必须经过 Code Review；禁止 `SELECT *`；分页上限 100；慢 SQL（> 500ms）记录指标并告警。

### 3.3 数据库：MySQL 8 vs PostgreSQL

| 维度 | MySQL 8（选择） | PostgreSQL 16（替代） |
| --- | --- | --- |
| JSON 能力 | JSON 类型 + 函数，满足维度分/证据存储 | JSONB + GIN 索引更强，适合证据检索 |
| 部分索引/表达式索引 | 不支持部分索引 | 支持，适合 `is_current=1` 等场景 |
| 运维成熟度 | 团队与云厂商支持完善 | 需额外运维经验 |
| 迁移成本 | 低 | 中（DDL、函数、分页语法差异） |

**结论**：P0 用 MySQL 8；若后续需要强检索（全文/JSON 组合查询），优先引入 Elasticsearch 或升级 PostgreSQL，而不是在 MySQL 上堆索引。**【待确认】SD-Q04**

**替代方案要点**：若选 PostgreSQL，`JSON` 改 `JSONB`，`DATETIME(3)` 改 `timestamptz`，`INSERT ... ON DUPLICATE KEY` 改 `ON CONFLICT`，其余设计不变。

### 3.4 消息与实时通道

**MQ：RabbitMQ vs Kafka**

| 维度 | RabbitMQ（选择） | Kafka |
| --- | --- | --- |
| 消息模型 | 任务队列 + 路由，天然适合「一任务一消费」 | 日志流，适合事件回放与多订阅 |
| 延迟重试 | TTL + 死信队列即可实现 1/5/15 分钟退避 | 需自建延迟主题或外部调度 |
| 运维 | 轻量，单节点可用 | 依赖 ZooKeeper/KRaft，运维重 |
| 适用 | P0 日邮件 5k、任务万级 | 未来多租户/大规模事件分析 |

**实时通道：SSE vs WebSocket**

| 维度 | SSE（选择，对话主通道） | WebSocket |
| --- | --- | --- |
| 方向 | 服务端 → 客户端单向，符合「流式回答」 | 双向，适合协同/推送 |
| 实现 | Spring MVC `SseEmitter`，Nginx 配置简单 | 需心跳、重连、鉴权握手 |
| 断线恢复 | 浏览器自动重连 + `Last-Event-ID` 续传 | 需自研 |
| 结论 | 对话用 SSE；任务状态推送 P1 可用 WebSocket 或轮询 | 若需多人协同/实时看板，再引入 WebSocket |

### 3.5 LLM 适配层

```
LlmClient (interface)
 ├── chat(messages, options) : LlmResponse
 ├── chatJson(messages, schema, options) : JsonResult
 └── health() : HealthStatus
实现：OpenAiCompatLlmClient（DeepSeek/其他兼容服务）
装饰：Resilience4j（超时 60s、重试 1 次、熔断 50%/10s、并发舱壁 8）
观测：模型名、prompt_version、token 用量、耗时、降级标记
```

**理由**：供应商可替换、配额与降级集中治理、便于回归测试。
**替代方案**：直接使用厂商 SDK → 替换成本高；使用 LangChain4j → 抽象完善但版本演进快、调试链路长。

### 3.6 MCP 接入方式

- **P1 采用「自研协议客户端 + 适配器」**：`McpTransport`（HTTP/SSE/STDIO）→ `McpSession`（initialize / tools/list / tools/call / resources/list / prompts/list）→ 统一转换为内部 `AgentToolDescriptor`。
- **理由**：协议版本与传输差异被隔离；可在同一治理管线中复用风险分级、审批、限流、审计。
- **替代方案**：直接依赖官方 SDK → 减少实现量，但版本升级与异常行为不可控；仅支持单一传输 → 兼容性差。

---

## 4. 模块划分与职责

### 4.1 模块总览

| 模块 | 包路径 | 核心职责 | 对外接口（应用服务） | 阶段 |
| --- | --- | --- | --- | --- |
| 邮箱授权 | `com.recruit.mail.account` | 账户 CRUD、连通性校验、凭证加密、同意记录、启停与解绑 | `MailAccountService` | P0 |
| 邮件同步 | `com.recruit.mail.sync` | 增量同步、UID 游标、去重、附件落库、失败隔离 | `MailSyncService`、`MailQueryService` | P0 |
| 邮件分类 | `com.recruit.mail.classify` | 规则 + 模型判定简历邮件、岗位推断、置信度、人工改判 | `MailClassifyService` | P0 |
| 简历解析 | `com.recruit.resume` | 文本提取、LLM 结构化、字段置信度、版本与合并、人工复核 | `ResumeParseService`、`ResumeService` | P0 |
| JD 管理 | `com.recruit.job` | 岗位 JD 维护、招聘门槛、状态与负责人 | `JobService`、`JdSettingService` | P0 |
| 匹配分析 | `com.recruit.match` | 硬门槛、维度评分、证据校验、报告、人工决策与覆盖 | `MatchService` | P0 |
| 邀约 | `com.recruit.invitation` | 草稿、审批、渲染、发送、重试、退信/退订、黑名单、模板 | `InvitationService`、`TemplateService`、`BlacklistService` | P0 |
| Agent 治理 | `com.recruit.agent` | 工具注册与发布、风险分级、审批、限流、沙箱、调用审计、会话与消息 | `AgentToolService`、`ToolInvokeService`、`AgentChatService` | P0 |
| MCP 接入 | `com.recruit.mcp` | Server 注册、发现、认证、调用、健康检查、日志 | `McpServerService`、`McpInvokeService` | P1 |
| 审计合规 | `com.recruit.audit` | 审计事件收集、脱敏、查询、导出、保留与清理 | `AuditService`、`RetentionService` | P0 |
| 任务中心 | `com.recruit.task` | 任务登记、进度、重试、取消、对账 | `TaskService` | P0 |
| 平台支撑 | `com.recruit.platform` | IAM、配置字典、通知、加解密、脱敏、幂等、指标 | `IamService`、`ConfigService`、`NotifyService` | P0 |

### 4.2 模块依赖规则

```mermaid
flowchart LR
    MAIL[mail.account / sync / classify] --> RESUME[resume]
    RESUME --> CAND[candidate]
    RESUME --> MATCH[match]
    JOB[job] --> MATCH
    MATCH --> INV[invitation]
    AGENT[agent] -->|只读/写统一走应用服务| MAIL & RESUME & MATCH & INV
    MCP[mcp] -->|注册为工具| AGENT
    TASK[task] -.事件与状态.-> MAIL & RESUME & MATCH & INV & AGENT
    AUDIT[audit] -.切面/事件.-> 所有模块
    PLATFORM[platform] --> 所有模块
```

1. 允许 `mail → resume → match → invitation` 单向依赖（上游产出下游输入）。
2. `agent` 不直接调用其他模块的 Mapper，只能调用其应用服务，并强制经过 `ToolGovernor`。
3. `mcp` 仅向 `agent` 注册工具描述，不直接对外暴露。
4. `task`/`audit`/`platform` 为横切模块，其他模块可依赖；它们不得反向依赖业务模块（通过事件解耦）。

### 4.3 关键模块的设计要点

| 模块 | 关键设计点 | 替代方案 |
| --- | --- | --- |
| 邮箱授权 | 凭证「信封加密」：DEK 加密授权码，KEK 存环境变量/KMS；连通性校验与保存分离（先校验后落库） | 仅存明文 + 网络隔离：不满足合规 |
| 邮件同步 | 每账户串行、账户间并行；先写邮件再写附件；失败账户标记 `AUTH_FAILED` 并隔离 | 全账户并行：触发邮箱限流，UID 游标易错乱 |
| 简历解析 | 文本提取与 LLM 解析分离，文本提取可单测；解析结果以版本追加，不覆盖历史 | 直接覆盖旧记录：无法追溯与回滚 |
| 匹配 | 规则硬门槛先行（学历/年限/城市），LLM 只对通过者评分；证据必须能在原文定位 | 全量 LLM 评分：成本高、幻觉风险大 |
| 邀约 | 状态机 + 审批单 + 发送任务三层；发送前统一校验黑名单/重复/模板变量 | 直接 SMTP 同步发送：无法重试与追踪 |
| Agent 治理 | 统一执行管线（校验 → 风险 → 审批 → 限流 → 沙箱 → 审计） | 各工具自行实现治理：不可审计、不可收敛 |
| MCP | 发现结果落库并做 Schema 哈希；变更需人工确认后才可启用 | 自动信任远端工具：供应链风险 |
| 审计 | 注解 + 领域事件双通道；异步批量落库；失败重试 | 业务内手写：易漏、侵入强 |

### 4.4 状态机汇总

所有状态流转由领域服务统一校验，Mapper 层禁止直接 `UPDATE status`；非法流转抛 `RECRUIT_STATE_INVALID` 且不产生副作用。

**邮件 `t_recruit_mail_message.status`**

| 当前状态 | 允许流转 | 触发方 | 守护条件 |
| --- | --- | --- | --- |
| `NEW` | `CLASSIFYING` | 分类任务 | 已入库且附件落地 |
| `CLASSIFYING` | `RESUME` / `NON_RESUME` / `NEED_REVIEW` / `FAILED` | 分类器 | 置信度 ≥ 0.75 判定；0.45–0.75 进 `NEED_REVIEW`；异常进 `FAILED` |
| `NEED_REVIEW` | `RESUME` / `NON_RESUME` | 人工改判 | 需 `recruit:email:edit` + 审计 |
| `RESUME` | `PARSING` | 解析任务 | 已定位简历来源（附件或正文） |
| `PARSING` | `PARSED` / `PARSE_FAILED` | 解析器 | 超时 60s 或校验失败 → `PARSE_FAILED` |
| `PARSE_FAILED` | `PARSING` | 重试 / 人工重解析 | 重试 ≤ 2 次 |
| `PARSED` / `NON_RESUME` / `FAILED` | `ARCHIVED` | 归档任务 | 到达保留期或人工归档 |

**简历 `t_recruit_resume.status`**（版本维度，新版本不覆盖旧版本）

| 当前状态 | 允许流转 | 触发方 | 守护条件 |
| --- | --- | --- | --- |
| `PENDING` | `PARSING` | 解析任务 | 同一邮件仅一个活跃版本 |
| `PARSING` | `SUCCESS` / `FAILED` | 解析器 | 字段置信度达标，否则仍 `SUCCESS` 但标记待复核 |
| `FAILED` | `PARSING` | 重试 | 重试 ≤ 2 次 |
| `SUCCESS` | `CONFIRMED` / `MANUAL` | 人工复核 / 人工修正 | `confirm` 权限 |
| `MANUAL` | `CONFIRMED` | 人工复核 | — |
| `SUCCESS` / `CONFIRMED` | `SUPERSEDED` | 新版本生成 | 同候选人同岗位新版本落库后旧版本置 `SUPERSEDED` |

**匹配 `t_recruit_match.decision`**

| 当前状态 | 允许流转 | 触发方 | 守护条件 |
| --- | --- | --- | --- |
| `PENDING` | `ADVANCE` / `HOLD` / `REJECT` / `INVALID` | 人工决策 | `recruit:match:decide`；`INVALID` 用于数据异常（如简历为空） |
| `ADVANCE` / `HOLD` / `REJECT` | 同组其他决策 | 人工改判 | 需 `recruit:match:override` + 理由（≥ 10 字）+ 审计，`override_flag='1'` |
| 任意 | 不可回到 `PENDING` | — | 需重新发起匹配生成新记录 |

**邀约 `t_recruit_invitation.status`**

| 当前状态 | 允许流转 | 触发方 | 守护条件 |
| --- | --- | --- | --- |
| `DRAFT` | `PENDING_APPROVAL` / `CANCELED` | 提交人 | 必填模板、时间、方式；预览通过 |
| `PENDING_APPROVAL` | `APPROVED` / `DRAFT` / `CANCELED` | 审批人 | 审批人 ≠ 提交人；驳回回 `DRAFT` 并记录意见 |
| `APPROVED` | `SENDING` / `CANCELED` | 发送任务 | 发送前二次校验黑名单、7 天重复、模板变量 |
| `SENDING` | `SENT` / `FAILED` | SMTP | 记录 `smtp_message_id` |
| `FAILED` | `SENDING` | 重试 / 人工重试 | 重试 ≤ 3（1/5/15 min） |
| `SENT` | `REPLIED` / `BOUNCED` / `UNSUBSCRIBED` | 回复扫描 | 退信/退订同时写入黑名单 |

**任务 `t_recruit_task.status`**

| 当前状态 | 允许流转 | 触发方 | 守护条件 |
| --- | --- | --- | --- |
| `QUEUED` | `RUNNING` / `CANCELED` | 消费者 / 人工 | 抢占成功（Redis 锁） |
| `RUNNING` | `SUCCESS` / `FAILED` / `CANCELED` | 执行器 / 人工 | 超阈值视为 `FAILED` 并告警 |
| `FAILED` | `QUEUED` | 人工重试 | 未超过 `max_retry` |

**工具调用 `t_recruit_tool_invocation.status`**：见 8.5（含 `WAIT_APPROVAL` / `APPROVED` / `REJECTED` / `EXPIRED`）。

---

## 5. 数据模型设计

### 5.1 建模约定

| 项 | 约定 |
| --- | --- |
| 库与字符集 | MySQL 8.0，`utf8mb4` / `utf8mb4_0900_ai_ci`，InnoDB |
| 主键 | `id BIGINT AUTO_INCREMENT`；不使用 UUID 作为主键（索引膨胀） |
| 公共字段 | `tenant_id`、`create_by`、`create_time`、`update_by`、`update_time`、`del_flag` |
| 逻辑删除 | `del_flag CHAR(1)`：`0` 存在、`2` 删除；唯一索引不直接拼 `del_flag`，改用 `deleted_seq BIGINT DEFAULT 0`（删除时置为 `id`），避免「删除后无法重建同名邮箱/工具」 |
| 外键 | 不建物理外键，使用逻辑外键 + 应用校验（便于归档与分库） |
| JSON | 结构稳定的用 `JSON`（MySQL 8），原始文本/HTML 用 `LONGTEXT` |
| 时间 | `DATETIME(3)`，业务时区 `Asia/Shanghai`；接口 ISO-8601 |
| 金额/分数 | `DECIMAL(5,2)` 表示 0–100 分；置信度 `DECIMAL(4,3)` |
| 枚举 | 统一 `VARCHAR` 存编码，字典集中在附录 B，禁止魔法数字 |
| 加密字段 | 命名 `*_enc`（密文）、`*_hash`（检索用不可逆哈希）、`*_mask`（展示脱敏） |
| 审计表 | 只追加，不更新不删除；按月分区（P1） |

### 5.2 实体关系

```mermaid
erDiagram
    t_recruit_mail_account ||--o{ t_recruit_mail_message : "1:N"
    t_recruit_mail_message ||--o{ t_recruit_mail_attachment : "1:N"
    t_recruit_mail_message ||--o{ t_recruit_resume : "来源"
    t_recruit_mail_attachment ||--o{ t_recruit_resume : "来源"
    t_recruit_candidate ||--o{ t_recruit_resume : "1:N 版本"
    t_recruit_resume ||--o{ t_recruit_match : "1:N"
    t_recruit_job ||--o{ t_recruit_match : "1:N"
    t_recruit_job ||--|| t_recruit_jd_setting : "1:1"
    t_recruit_match ||--o{ t_recruit_invitation : "0:N"
    t_recruit_invitation_template ||--o{ t_recruit_invitation : "模板"
    t_recruit_agent_tool ||--o{ t_recruit_tool_invocation : "1:N"
    t_recruit_mcp_server ||--o{ t_recruit_mcp_tool : "1:N"
    t_recruit_agent_session ||--o{ t_recruit_agent_message : "1:N"
    t_recruit_agent_session ||--o{ t_recruit_tool_invocation : "1:N"
    t_recruit_task }o--|| t_recruit_audit_log : "同 trace_id"
```

### 5.3 表结构（DDL 草案）

> 以下为 MySQL 8 DDL 草案，评审后由 Flyway 脚本 `V1__init.sql` 落地。示例仅保留关键索引，完整索引见 5.4。

#### 5.3.1 IAM 表（自建，独立于任何外部账号体系）

```sql
CREATE TABLE t_recruit_user (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id     BIGINT NOT NULL DEFAULT 0,
  username      VARCHAR(64)  NOT NULL COMMENT '登录名',
  nickname      VARCHAR(64)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt',
  mobile_enc    VARCHAR(512) NULL,
  mobile_mask   VARCHAR(32)  NULL,
  email_enc     VARCHAR(512) NULL,
  email_mask    VARCHAR(128) NULL,
  dept_id       BIGINT NULL,
  status        VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED/LOCKED',
  last_login_time DATETIME(3) NULL,
  last_login_ip   VARCHAR(64) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_username (username, deleted_seq),
  KEY idx_dept (dept_id)
) ENGINE=InnoDB COMMENT='招聘系统用户';

CREATE TABLE t_recruit_dept (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  parent_id BIGINT NOT NULL DEFAULT 0,
  ancestors VARCHAR(512) NOT NULL DEFAULT '' COMMENT '祖级路径，便于部门及以下查询',
  dept_name VARCHAR(64) NOT NULL,
  leader_user_id BIGINT NULL,
  order_num INT NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id), KEY idx_parent (parent_id)
) ENGINE=InnoDB COMMENT='部门';

CREATE TABLE t_recruit_role (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  role_code VARCHAR(64) NOT NULL COMMENT 'recruit_hr/recruit_manager/recruit_admin/sys_admin/agent_ops/auditor',
  role_name VARCHAR(64) NOT NULL,
  data_scope VARCHAR(24) NOT NULL DEFAULT 'SELF' COMMENT 'SELF/DEPT/DEPT_AND_CHILD/ALL',
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id), UNIQUE KEY uk_code (role_code, deleted_seq)
) ENGINE=InnoDB COMMENT='角色';

CREATE TABLE t_recruit_permission (
  id BIGINT NOT NULL AUTO_INCREMENT,
  perm_code VARCHAR(128) NOT NULL COMMENT 'recruit:mail:list 等',
  perm_name VARCHAR(64) NOT NULL,
  perm_type VARCHAR(16) NOT NULL COMMENT 'MENU/BUTTON/API',
  menu_id INT NULL COMMENT '1000-1999',
  parent_id BIGINT NOT NULL DEFAULT 0,
  route_path VARCHAR(255) NULL,
  component VARCHAR(255) NULL,
  icon VARCHAR(64) NULL,
  order_num INT NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id), UNIQUE KEY uk_perm (perm_code)
) ENGINE=InnoDB COMMENT='权限/菜单';

CREATE TABLE t_recruit_user_role (
  user_id BIGINT NOT NULL, role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id), KEY idx_role (role_id)
) ENGINE=InnoDB COMMENT='用户角色';

CREATE TABLE t_recruit_role_permission (
  role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, permission_id), KEY idx_perm (permission_id)
) ENGINE=InnoDB COMMENT='角色权限';
```

#### 5.3.2 邮箱账户 `t_recruit_mail_account`

```sql
CREATE TABLE t_recruit_mail_account (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  account_email VARCHAR(128) NOT NULL,
  display_name VARCHAR(64) NULL,
  owner_user_id BIGINT NOT NULL COMMENT '归属用户',
  dept_id BIGINT NULL,
  auth_type VARCHAR(16) NOT NULL DEFAULT 'IMAP' COMMENT 'IMAP/OAUTH2',
  imap_host VARCHAR(128) NOT NULL,
  imap_port INT NOT NULL DEFAULT 993,
  imap_ssl CHAR(1) NOT NULL DEFAULT '1',
  folder VARCHAR(128) NOT NULL DEFAULT 'INBOX',
  password_enc VARCHAR(1024) NULL COMMENT '授权码密文（AES-GCM, envelope）',
  oauth_provider VARCHAR(32) NULL COMMENT 'M365/GOOGLE（P1）',
  oauth_token_enc TEXT NULL COMMENT 'Token 密文（P1）',
  oauth_expire_time DATETIME(3) NULL,
  last_uid BIGINT NULL COMMENT '增量游标',
  uid_validity BIGINT NULL COMMENT 'IMAP UIDVALIDITY，变化需重置游标',
  last_sync_time DATETIME(3) NULL,
  last_sync_status VARCHAR(16) NULL COMMENT 'SUCCESS/PARTIAL/FAILED',
  last_error VARCHAR(512) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED/AUTH_FAILED',
  consent_version VARCHAR(32) NOT NULL COMMENT '隐私同意版本',
  consent_time DATETIME(3) NOT NULL,
  consent_ip VARCHAR(64) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_email (account_email, deleted_seq),
  KEY idx_owner (owner_user_id),
  KEY idx_status (status)
) ENGINE=InnoDB COMMENT='招聘邮箱账户';
```

#### 5.3.3 邮件 `t_recruit_mail_message`

```sql
CREATE TABLE t_recruit_mail_message (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  account_id BIGINT NOT NULL,
  message_id VARCHAR(255) NOT NULL COMMENT 'Message-ID 头',
  uid BIGINT NULL,
  subject VARCHAR(512) NULL,
  from_addr VARCHAR(255) NULL,
  from_name VARCHAR(128) NULL,
  to_addr VARCHAR(1024) NULL,
  cc_addr VARCHAR(1024) NULL,
  sent_time DATETIME(3) NULL,
  received_time DATETIME(3) NULL,
  body_text LONGTEXT NULL,
  body_html_sanitized LONGTEXT NULL,
  has_attachment CHAR(1) NOT NULL DEFAULT '0',
  classify_status VARCHAR(20) NOT NULL DEFAULT 'NEW',
  classify_confidence DECIMAL(4,3) NULL,
  classify_reason VARCHAR(512) NULL COMMENT '规则命中/模型结论摘要',
  job_id BIGINT NULL COMMENT '人工或自动关联岗位',
  candidate_id BIGINT NULL,
  is_duplicate CHAR(1) NOT NULL DEFAULT '0',
  duplicate_of_id BIGINT NULL,
  parse_error VARCHAR(512) NULL,
  raw_headers TEXT NULL COMMENT 'In-Reply-To/References 等',
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_msg (account_id, message_id),
  KEY idx_received (received_time),
  KEY idx_classify (account_id, classify_status),
  KEY idx_job (job_id)
) ENGINE=InnoDB COMMENT='邮件（监理对象）';
```

#### 5.3.4 附件 `t_recruit_mail_attachment`

```sql
CREATE TABLE t_recruit_mail_attachment (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  mail_id BIGINT NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  file_ext VARCHAR(16) NULL,
  mime_type VARCHAR(128) NULL,
  file_size BIGINT NOT NULL DEFAULT 0,
  sha256 VARCHAR(64) NOT NULL,
  storage_type VARCHAR(16) NOT NULL DEFAULT 'MINIO' COMMENT 'LOCAL/MINIO',
  storage_path VARCHAR(512) NOT NULL COMMENT '不对前端暴露',
  is_primary_resume CHAR(1) NOT NULL DEFAULT '0',
  parse_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSED/FAILED/SKIPPED',
  error_msg VARCHAR(512) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (id),
  KEY idx_mail (mail_id),
  KEY idx_sha (sha256)
) ENGINE=InnoDB COMMENT='邮件附件';
```

#### 5.3.5 候选人 `t_recruit_candidate`

```sql
CREATE TABLE t_recruit_candidate (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  name VARCHAR(64) NOT NULL,
  phone_enc VARCHAR(512) NULL,
  phone_mask VARCHAR(32) NULL,
  phone_hash VARCHAR(64) NULL COMMENT '用于去重检索',
  email_enc VARCHAR(512) NULL,
  email_mask VARCHAR(128) NULL,
  email_hash VARCHAR(64) NULL,
  gender VARCHAR(16) NULL,
  city VARCHAR(64) NULL,
  current_company VARCHAR(128) NULL,
  current_title VARCHAR(128) NULL,
  years_of_experience DECIMAL(4,1) NULL,
  highest_degree VARCHAR(32) NULL,
  school VARCHAR(128) NULL,
  major VARCHAR(128) NULL,
  skill_tags JSON NULL,
  job_intention VARCHAR(255) NULL,
  expected_salary VARCHAR(64) NULL,
  resume_source VARCHAR(32) NOT NULL DEFAULT 'MAIL' COMMENT 'MAIL/MANUAL/REFERRAL/HEADHUNTER',
  owner_user_id BIGINT NULL COMMENT '负责 HR',
  dept_id BIGINT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'NEW' COMMENT 'NEW/SCREENING/INTERVIEWING/REJECTED/ARCHIVED',
  dedupe_key VARCHAR(64) NULL COMMENT '手机号/邮箱归一化后哈希',
  merged_to_id BIGINT NULL COMMENT '合并目标候选人',
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_dedupe (dedupe_key),
  KEY idx_owner (owner_user_id),
  KEY idx_name (name)
) ENGINE=InnoDB COMMENT='候选人主数据（自建）';
```

#### 5.3.6 简历版本 `t_recruit_resume`

```sql
CREATE TABLE t_recruit_resume (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  candidate_id BIGINT NOT NULL,
  mail_id BIGINT NULL,
  attachment_id BIGINT NULL,
  source_type VARCHAR(24) NOT NULL COMMENT 'MAIL_ATTACHMENT/MAIL_BODY/MANUAL',
  version_no INT NOT NULL DEFAULT 1,
  is_current CHAR(1) NOT NULL DEFAULT '1',
  parse_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  name VARCHAR(64) NULL,
  phone_enc VARCHAR(512) NULL,
  phone_mask VARCHAR(32) NULL,
  email_enc VARCHAR(512) NULL,
  email_mask VARCHAR(128) NULL,
  city VARCHAR(64) NULL,
  job_intention VARCHAR(255) NULL,
  education_json JSON NULL,
  work_json JSON NULL,
  project_json JSON NULL,
  skill_tags JSON NULL,
  cert_json JSON NULL,
  expected_salary VARCHAR(64) NULL,
  confidence_json JSON NULL COMMENT '字段级置信度',
  evidence_json JSON NULL COMMENT '字段证据片段（含起止偏移）',
  raw_text LONGTEXT NULL COMMENT '提取原文（受限访问）',
  text_hash VARCHAR(64) NULL COMMENT '原文哈希，用于缓存与去重',
  file_hash VARCHAR(64) NULL,
  model_name VARCHAR(64) NULL,
  prompt_version VARCHAR(32) NULL,
  parse_time DATETIME(3) NULL,
  error_code VARCHAR(64) NULL,
  error_msg VARCHAR(512) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_candidate (candidate_id, is_current),
  KEY idx_mail (mail_id),
  KEY idx_status (parse_status),
  KEY idx_file_hash (file_hash)
) ENGINE=InnoDB COMMENT='简历解析版本';
```

#### 5.3.7 岗位 JD `t_recruit_job`

```sql
CREATE TABLE t_recruit_job (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  job_code VARCHAR(64) NOT NULL COMMENT '对外岗位编码',
  title VARCHAR(128) NOT NULL,
  dept_id BIGINT NULL,
  city VARCHAR(64) NULL,
  job_type VARCHAR(32) NULL COMMENT 'FULL_TIME/INTERN/CONTRACT',
  jd_text LONGTEXT NOT NULL COMMENT 'JD 原文',
  jd_html LONGTEXT NULL COMMENT '展示用（已清洗）',
  requirements_json JSON NULL COMMENT '结构化要求（技能/学历/年限）',
  headcount INT NULL,
  owner_user_id BIGINT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/PAUSED/CLOSED',
  version INT NOT NULL DEFAULT 1 COMMENT 'JD 变更递增，匹配记录引用',
  publish_time DATETIME(3) NULL,
  close_time DATETIME(3) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_code (job_code, deleted_seq),
  KEY idx_status (status),
  KEY idx_owner (owner_user_id)
) ENGINE=InnoDB COMMENT='招聘岗位/JD（自建）';
```

#### 5.3.8 JD 招聘门槛 `t_recruit_jd_setting`

```sql
CREATE TABLE t_recruit_jd_setting (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  job_id BIGINT NOT NULL,
  owner_user_id BIGINT NULL,
  dept_id BIGINT NULL,
  recommend_score INT NOT NULL DEFAULT 80 COMMENT '推荐阈值',
  hold_score INT NOT NULL DEFAULT 60 COMMENT '待定下限',
  degree_required VARCHAR(32) NULL,
  min_years DECIMAL(4,1) NULL,
  city_required VARCHAR(64) NULL,
  skills_required JSON NULL,
  hard_filter_enabled CHAR(1) NOT NULL DEFAULT '1',
  default_template_id BIGINT NULL,
  enabled CHAR(1) NOT NULL DEFAULT '1',
  version INT NOT NULL DEFAULT 1,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_job (job_id, deleted_seq)
) ENGINE=InnoDB COMMENT='JD 招聘门槛';
```

#### 5.3.9 匹配记录 `t_recruit_match`

```sql
CREATE TABLE t_recruit_match (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  resume_id BIGINT NOT NULL,
  candidate_id BIGINT NOT NULL,
  job_id BIGINT NOT NULL,
  jd_version INT NULL,
  match_score DECIMAL(5,2) NOT NULL COMMENT '0-100',
  ai_conclusion VARCHAR(16) NOT NULL COMMENT 'RECOMMEND/HOLD/REJECT',
  dimension_json JSON NULL COMMENT '各维度得分与权重',
  evidence_json JSON NULL COMMENT '证据片段（简历原文 + JD 原文）',
  strengths_json JSON NULL,
  gaps_json JSON NULL,
  decision VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ADVANCE/HOLD/REJECT/INVALID',
  decision_reason VARCHAR(512) NULL,
  override_flag CHAR(1) NOT NULL DEFAULT '0',
  decision_by BIGINT NULL,
  decision_time DATETIME(3) NULL,
  model_name VARCHAR(64) NULL,
  prompt_version VARCHAR(32) NULL,
  input_hash VARCHAR(64) NULL COMMENT '输入摘要，用于缓存与复现',
  degraded CHAR(1) NOT NULL DEFAULT '0',
  elapsed_ms INT NULL,
  token_usage INT NULL,
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁（人工决策并发保护）',
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_resume (resume_id),
  KEY idx_job_decision (job_id, decision),
  KEY idx_input_hash (input_hash),
  KEY idx_decision_time (decision_time)
) ENGINE=InnoDB COMMENT='简历-JD 匹配记录';
```

### 5.4 其余业务表

#### 5.4.1 邀约 `t_recruit_invitation`

```sql
CREATE TABLE t_recruit_invitation (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  match_id BIGINT NULL,
  candidate_id BIGINT NOT NULL,
  job_id BIGINT NOT NULL,
  account_id BIGINT NOT NULL COMMENT '发件邮箱',
  template_id BIGINT NULL,
  to_email VARCHAR(255) NOT NULL,
  subject VARCHAR(512) NOT NULL,
  body_snapshot LONGTEXT NOT NULL COMMENT '发送时正文快照',
  interview_time DATETIME(3) NOT NULL,
  timezone VARCHAR(32) NOT NULL DEFAULT 'Asia/Shanghai',
  interview_mode VARCHAR(16) NOT NULL COMMENT 'ONSITE/VIDEO/PHONE',
  location VARCHAR(255) NULL,
  interviewer VARCHAR(255) NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
  approval_user_id BIGINT NULL,
  approval_time DATETIME(3) NULL,
  approval_comment VARCHAR(512) NULL,
  smtp_message_id VARCHAR(255) NULL,
  sent_time DATETIME(3) NULL,
  retry_count INT NOT NULL DEFAULT 0,
  next_retry_time DATETIME(3) NULL,
  last_error VARCHAR(1024) NULL,
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁（审批/发送并发保护）',
  ics_content TEXT NULL,
  unsubscribe_token VARCHAR(64) NULL,
  reply_time DATETIME(3) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_candidate_job (candidate_id, job_id, create_time),
  KEY idx_status (status),
  KEY idx_sent (sent_time),
  KEY idx_retry (status, next_retry_time),
  UNIQUE KEY uk_unsub_token (unsubscribe_token)
) ENGINE=InnoDB COMMENT='面试邀约';
```

#### 5.4.2 邀约模板 `t_recruit_invitation_template`

```sql
CREATE TABLE t_recruit_invitation_template (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  template_code VARCHAR(64) NOT NULL,
  template_name VARCHAR(128) NOT NULL,
  subject_tpl VARCHAR(512) NOT NULL COMMENT '支持 ${candidateName} 等变量',
  body_tpl LONGTEXT NOT NULL,
  variables_json JSON NULL COMMENT '变量声明与示例值',
  channel VARCHAR(16) NOT NULL DEFAULT 'EMAIL',
  is_default CHAR(1) NOT NULL DEFAULT '0',
  status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
  version INT NOT NULL DEFAULT 1,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_code (template_code, deleted_seq)
) ENGINE=InnoDB COMMENT='邀约模板';
```

#### 5.4.3 黑名单 `t_recruit_blacklist`

```sql
CREATE TABLE t_recruit_blacklist (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  candidate_id BIGINT NULL,
  email_hash VARCHAR(64) NULL,
  email_mask VARCHAR(128) NULL,
  phone_hash VARCHAR(64) NULL,
  phone_mask VARCHAR(32) NULL,
  source VARCHAR(16) NOT NULL COMMENT 'UNSUBSCRIBE/MANUAL/BOUNCE',
  reason VARCHAR(512) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/RELEASED',
  release_by BIGINT NULL,
  release_time DATETIME(3) NULL,
  release_reason VARCHAR(512) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_email_hash (email_hash),
  KEY idx_phone_hash (phone_hash),
  KEY idx_status (status)
) ENGINE=InnoDB COMMENT='退订/黑名单';
```

#### 5.4.4 Agent 工具 `t_recruit_agent_tool`

```sql
CREATE TABLE t_recruit_agent_tool (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  tool_code VARCHAR(128) NOT NULL COMMENT '如 recruit.mail.search',
  tool_name VARCHAR(128) NOT NULL,
  description VARCHAR(1024) NOT NULL COMMENT '供 LLM 选择工具',
  module VARCHAR(32) NOT NULL COMMENT 'mail/resume/match/invite/mcp',
  tool_type VARCHAR(16) NOT NULL DEFAULT 'INTERNAL' COMMENT 'INTERNAL/MCP',
  mcp_tool_id BIGINT NULL,
  risk_level VARCHAR(4) NOT NULL COMMENT 'L0/L1/L2/L3',
  param_schema JSON NOT NULL COMMENT 'JSON Schema 2020-12 子集',
  result_schema JSON NULL,
  required_permission VARCHAR(128) NULL,
  allowed_roles VARCHAR(255) NULL COMMENT '为空表示全部可见',
  approval_policy VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT 'NONE/SINGLE/DUAL',
  approval_timeout_hours INT NOT NULL DEFAULT 24,
  rate_limit_per_min INT NULL,
  daily_quota INT NULL,
  timeout_ms INT NOT NULL DEFAULT 30000,
  idempotent CHAR(1) NOT NULL DEFAULT '0',
  sandbox_policy JSON NULL COMMENT 'egress 白名单、最大行数、只读标记',
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/OFFLINE',
  version INT NOT NULL DEFAULT 1,
  published_time DATETIME(3) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_code_version (tool_code, version),
  KEY idx_status (status),
  KEY idx_module (module)
) ENGINE=InnoDB COMMENT='Agent 工具注册表';
```

#### 5.4.5 工具调用 `t_recruit_tool_invocation`

```sql
CREATE TABLE t_recruit_tool_invocation (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  session_id BIGINT NULL,
  tool_code VARCHAR(128) NOT NULL,
  tool_version INT NOT NULL,
  risk_level VARCHAR(4) NOT NULL,
  invoker_id BIGINT NOT NULL,
  idempotency_key VARCHAR(128) NULL,
  params_masked LONGTEXT NULL,
  params_hash VARCHAR(64) NULL,
  result_summary LONGTEXT NULL,
  result_size INT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  approver_id BIGINT NULL,
  approval_count INT NOT NULL DEFAULT 0 COMMENT '已通过审批人数（L3 双人复核）',
  approval_deadline DATETIME(3) NULL,
  approval_time DATETIME(3) NULL,
  approval_comment VARCHAR(512) NULL,
  error_code VARCHAR(64) NULL,
  error_msg VARCHAR(512) NULL,
  elapsed_ms INT NULL,
  trace_id VARCHAR(64) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_invoker (invoker_id, create_time),
  KEY idx_status (status, create_time),
  KEY idx_trace (trace_id),
  UNIQUE KEY uk_idem (invoker_id, tool_code, idempotency_key)
) ENGINE=InnoDB COMMENT='工具调用与审批';
```

#### 5.4.6 会话与消息

```sql
CREATE TABLE t_recruit_agent_session (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  session_no VARCHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  title VARCHAR(128) NULL,
  context_json JSON NULL COMMENT '裁剪后的上下文快照',
  token_used INT NOT NULL DEFAULT 0,
  last_active_time DATETIME(3) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/ARCHIVED',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_session_no (session_no),
  KEY idx_user (user_id, last_active_time)
) ENGINE=InnoDB COMMENT='Agent 会话';

CREATE TABLE t_recruit_agent_message (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  session_id BIGINT NOT NULL,
  seq_no INT NOT NULL,
  role VARCHAR(16) NOT NULL COMMENT 'USER/ASSISTANT/TOOL/SYSTEM',
  content LONGTEXT NULL,
  card_type VARCHAR(32) NULL COMMENT 'MAIL_LIST/MATCH_REPORT/INVITE_DRAFT/APPROVAL/TASK',
  card_json JSON NULL,
  tool_invocation_id BIGINT NULL,
  token_usage INT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_session (session_id, seq_no)
) ENGINE=InnoDB COMMENT='Agent 消息';
```

#### 5.4.7 MCP 服务与工具（P1）

```sql
CREATE TABLE t_recruit_mcp_server (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  server_code VARCHAR(64) NOT NULL,
  server_name VARCHAR(128) NOT NULL,
  transport VARCHAR(24) NOT NULL COMMENT 'STREAMABLE_HTTP/SSE/STDIO',
  endpoint VARCHAR(512) NOT NULL,
  auth_type VARCHAR(24) NOT NULL DEFAULT 'NONE' COMMENT 'NONE/BEARER/OAUTH2',
  credential_enc TEXT NULL,
  timeout_ms INT NOT NULL DEFAULT 30000,
  retry_max INT NOT NULL DEFAULT 1,
  egress_allowlist VARCHAR(512) NULL COMMENT '允许访问的主机',
  health_status VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN' COMMENT 'UP/DOWN/UNKNOWN',
  status VARCHAR(16) NOT NULL DEFAULT 'DISABLED' COMMENT 'ENABLED/DISABLED/UNAVAILABLE',
  last_check_time DATETIME(3) NULL,
  protocol_version VARCHAR(32) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  del_flag CHAR(1) NOT NULL DEFAULT '0', deleted_seq BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id), UNIQUE KEY uk_code (server_code, deleted_seq)
) ENGINE=InnoDB COMMENT='MCP Server 注册';

CREATE TABLE t_recruit_mcp_tool (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  server_id BIGINT NOT NULL,
  tool_name VARCHAR(128) NOT NULL COMMENT '远端原始名称',
  namespaced_code VARCHAR(192) NOT NULL COMMENT 'mcp.<server_code>.<tool_name>',
  description VARCHAR(1024) NULL,
  param_schema JSON NULL,
  result_schema JSON NULL,
  schema_hash VARCHAR(64) NULL COMMENT '发现结果版本指纹',
  risk_level VARCHAR(4) NOT NULL DEFAULT 'L1',
  authorized CHAR(1) NOT NULL DEFAULT '0',
  status VARCHAR(16) NOT NULL DEFAULT 'DISCOVERED' COMMENT 'DISCOVERED/AUTHORIZED/REVOKED',
  last_discover_time DATETIME(3) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_namespaced (namespaced_code),
  KEY idx_server (server_id)
) ENGINE=InnoDB COMMENT='MCP 工具发现与授权';
```

#### 5.4.8 任务 `t_recruit_task`

```sql
CREATE TABLE t_recruit_task (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  task_no VARCHAR(64) NOT NULL,
  task_type VARCHAR(32) NOT NULL COMMENT 'MAIL_SYNC/RESUME_PARSE/MATCH/INVITE_SEND/MAIL_REPLY_SCAN/AUDIT_EXPORT/TOOL_INVOKE',
  biz_type VARCHAR(32) NOT NULL,
  biz_id BIGINT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED/RUNNING/SUCCESS/FAILED/CANCELED',
  progress INT NOT NULL DEFAULT 0,
  retry_count INT NOT NULL DEFAULT 0,
  max_retry INT NOT NULL DEFAULT 3,
  idempotency_key VARCHAR(128) NOT NULL,
  payload_json JSON NULL,
  error_code VARCHAR(64) NULL,
  error_msg VARCHAR(512) NULL,
  trace_id VARCHAR(64) NULL,
  start_time DATETIME(3) NULL,
  end_time DATETIME(3) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_task_no (task_no),
  UNIQUE KEY uk_idem (task_type, idempotency_key),
  KEY idx_status (status, create_time),
  KEY idx_biz (biz_type, biz_id)
) ENGINE=InnoDB COMMENT='异步任务中心';
```

#### 5.4.9 审计日志 `t_recruit_audit_log`

```sql
CREATE TABLE t_recruit_audit_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  event_type VARCHAR(64) NOT NULL COMMENT 'MAIL_AUTH/MAIL_READ/RESUME_VIEW/INVITE_SEND/TOOL_APPROVE/...',
  operator_id BIGINT NULL,
  operator_name VARCHAR(64) NULL,
  roles VARCHAR(255) NULL COMMENT '角色快照',
  ip VARCHAR(64) NULL,
  user_agent VARCHAR(512) NULL,
  object_type VARCHAR(64) NULL,
  object_id VARCHAR(64) NULL,
  action VARCHAR(64) NOT NULL,
  result VARCHAR(16) NOT NULL COMMENT 'SUCCESS/FAIL',
  fail_reason VARCHAR(512) NULL,
  params_masked LONGTEXT NULL,
  trace_id VARCHAR(64) NULL,
  event_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_event (event_type, event_time),
  KEY idx_operator (operator_id, event_time),
  KEY idx_object (object_type, object_id)
) ENGINE=InnoDB COMMENT='审计日志（只追加）';
```

#### 5.4.10 Prompt 模板 `t_recruit_prompt_template`

```sql
CREATE TABLE t_recruit_prompt_template (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  template_code VARCHAR(64) NOT NULL COMMENT 'RESUME_PARSE/MATCH_SCORE/INVITE_DRAFT/CHAT_PLAN',
  scene VARCHAR(32) NOT NULL,
  version VARCHAR(32) NOT NULL COMMENT '语义化版本 v1.2.0',
  system_prompt LONGTEXT NOT NULL,
  user_prompt LONGTEXT NOT NULL,
  output_schema JSON NULL,
  model_params JSON NULL COMMENT 'temperature/max_tokens/response_format',
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/ARCHIVED',
  ab_weight INT NOT NULL DEFAULT 100 COMMENT '灰度权重 0-100',
  published_time DATETIME(3) NULL,
  create_by BIGINT NULL, create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by BIGINT NULL, update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_code_version (template_code, version),
  KEY idx_scene_status (scene, status)
) ENGINE=InnoDB COMMENT='Prompt 模板与版本';
```

#### 5.4.11 配置 `t_recruit_config`

```sql
CREATE TABLE t_recruit_config (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  config_key VARCHAR(128) NOT NULL,
  config_value VARCHAR(4096) NOT NULL,
  value_type VARCHAR(16) NOT NULL DEFAULT 'STRING' COMMENT 'STRING/INT/BOOL/JSON',
  group_code VARCHAR(32) NOT NULL COMMENT 'MAIL/RESUME/MATCH/INVITE/AGENT',
  description VARCHAR(512) NULL,
  editable_perm VARCHAR(128) NULL COMMENT 'recruit:config:edit',
  secret CHAR(1) NOT NULL DEFAULT '0' COMMENT '密钥类配置不落库',
  version INT NOT NULL DEFAULT 1,
  update_by BIGINT NULL,
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_key (config_key)
) ENGINE=InnoDB COMMENT='业务配置';
```

### 5.5 索引与容量估算

| 表 | 年增量（估算） | 关键索引 | 容量策略 |
| --- | --- | --- | --- |
| `t_recruit_mail_message` | 180 万（5k/日） | `uk_msg`、`idx_received`、`idx_classify` | 正文 `LONGTEXT` 3 年后归档；P1 按月分区或迁冷存储 |
| `t_recruit_mail_attachment` | 60 万 | `idx_mail`、`idx_sha` | 文件在 MinIO，库内仅元数据 |
| `t_recruit_resume` | 20 万 | `idx_candidate`、`idx_file_hash` | `raw_text` 建议 12 个月后压缩/归档（待合规确认） |
| `t_recruit_match` | 40 万 | `idx_job_decision`、`idx_input_hash` | 保留全量用于效果评估 |
| `t_recruit_invitation` | 10 万 | `idx_candidate_job`、`idx_retry` | 长期保留（合规要求） |
| `t_recruit_tool_invocation` | 50 万 | `idx_invoker`、`idx_status` | 12 个月在线，之后归档 |
| `t_recruit_audit_log` | 100 万 | `idx_event`、`idx_operator` | P1 按月分区；保留 36 个月 |

**估算口径（假设）**：50 个邮箱 × 100 封/日 ≈ 5,000 封/日；简历邮件占比 40%；单封平均 1.2 个附件。峰值按 3 倍（约 15k/日）设计。

### 5.6 多租户隔离

| 层 | P0（单租户） | P1（多租户） |
| --- | --- | --- |
| 数据 | 所有业务表 `tenant_id=0`；MyBatis 拦截器统一注入 | 拦截器从 JWT 取 `tenantId`，强制拼接；唯一索引调整为 `(tenant_id, 业务键, deleted_seq)` |
| 缓存 | Key 前缀 `recruit:{env}:` | `recruit:{env}:{tenant}:` |
| 存储 | MinIO Bucket 单一 | Bucket 或 Prefix 按租户隔离，签名 URL 带租户校验 |
| 任务/MQ | 单队列 | 队列按租户分片，或消息体带租户并在消费端校验 |
| 配额 | 全局 | 按租户配置 LLM token、工具调用、邮箱数量 |

**替代方案**：库级隔离（一租户一库）→ 隔离最强但运维成本高，适合大客户专有部署，P2 再评估。

### 5.7 数据保留、脱敏与删除

| 数据 | 保留期（默认，待法务确认） | 到期处理 | 脱敏策略 |
| --- | --- | --- | --- |
| 邮箱凭证 | 账户存续期间 | 解绑即删除密文 | 永不展示明文 |
| 邮件正文/附件 | 24 个月 | 删除附件文件 + 正文置空，保留元数据 | 列表页不展示手机号/邮箱 |
| 简历原文 `raw_text` | 12 个月 | 压缩归档或删除 | 详情页默认掩码，查看全文需权限 + 审计 |
| 候选人联系方式 | 候选人存续期间 | 匿名化（`*_enc` 清空、`*_mask` 保留） | 手机号 `138****1234`、邮箱 `a***@x.com` |
| 匹配记录 | 36 个月 | 归档 | 无直接 PII，保留统计 |
| 邀约记录 | 36 个月 | 归档 | 收件人脱敏 |
| 审计日志 | 36 个月 | 分区删除 | 参数已脱敏 |
| 工具调用日志 | 12 个月 | 归档 | 参数脱敏 |

**删除流程**：`t_recruit_task` 生成 `RETENTION_PURGE` 任务 → 分批（每批 500）删除/匿名化 → 写审计 → 失败重试 3 次并告警。删除为「不可逆」，需双人确认（P1）。

### 5.8 并发、一致性与迁移

| 场景 | 机制 |
| --- | --- |
| 邀请/匹配并发修改 | 乐观锁 `version` 字段 + `UPDATE ... WHERE version = ?`，影响行数为 0 抛 `RECRUIT_CONCURRENT_MODIFIED` |
| 状态流转 | 领域服务内校验状态机，禁止直接更新 `status`；SQL 层加 `WHERE status IN (...)` |
| 重复同步 | `account_id + message_id` 唯一键 + Redis 锁（账户级） |
| 重复发信 | `invitationId` 幂等键 + 状态校验（仅 `APPROVED` 可发送） |
| 迁移 | Flyway 版本化；破坏性变更采用「加列 → 双写 → 回填 → 切读 → 删列」四步 |
| 备份 | 每日全量 + binlog 增量；RPO ≤ 15 分钟，RTO ≤ 2 小时（P0 目标） |

---

## 6. API 设计

### 6.1 通用约定

| 项 | 约定 |
| --- | --- |
| 基础路径 | `/recruit/**`；认证接口 `/recruit/auth/**` |
| 协议 | HTTPS + JSON（`application/json;charset=UTF-8`）；对话为 `text/event-stream` |
| 返回体 | `R<T>`：`{ "code": 200, "msg": "操作成功", "data": {...}, "traceId": "..." }` |
| 分页 | 入参 `pageNum`（默认 1）、`pageSize`（默认 20，最大 100）；返回 `PageResult<T>{rows,total,pageNum,pageSize}` |
| 鉴权 | `Authorization: Bearer <JWT>`；方法级 `@PreAuthorize("@ss.hasPermi('recruit:xxx:yyy')")` |
| 数据范围 | 服务层注入 `DataScope`（SELF/DEPT/DEPT_AND_CHILD/ALL），SQL 统一追加条件 |
| 幂等 | 写接口支持 `Idempotency-Key`（建议 UUID）；任务类接口另按业务键幂等（6.6） |
| 时间 | ISO-8601 带时区，如 `2026-11-24T10:00:00+08:00` |
| 错误 | 业务码 `RECRUIT_xxx` + 合适 HTTP 状态；禁止裸 500；`traceId` 用于排障 |
| 审计 | 写操作与敏感读由切面记录，前端不传审计字段 |
| 限流 | 网关/应用双层；超限返回 429 + `Retry-After` |
| 版本 | 路径暂不带版本；破坏性变更通过新路径（如 `/recruit/v2/**`）或字段弃用策略 |
| 接口文档 | SpringDoc（OpenAPI 3.1），每个接口标注权限串、幂等性、错误码 |

### 6.2 认证与授权

| 接口 | 方法 | 说明 |
| --- | --- | --- |
| `/recruit/auth/login` | POST | 用户名密码登录，返回 accessToken（30 分钟）+ refreshToken（7 天） |
| `/recruit/auth/refresh` | POST | 刷新 accessToken（refreshToken 轮换） |
| `/recruit/auth/logout` | POST | accessToken 加入 Redis 黑名单，清理 refreshToken |
| `/recruit/auth/me` | GET | 当前用户、角色、权限串、数据范围、菜单 |
| `/recruit/auth/password` | PUT | 修改密码（需旧密码，强制复杂度） |

**实现要点**

1. JWT 载荷仅放 `userId/username/tenantId/jti`，权限每次请求从 Redis 缓存的权限快照读取（避免 Token 内权限过期不一致）。
2. 角色变更后主动失效该用户权限缓存（Redis 事件 + 本地缓存失效）。
3. 邮箱 OAuth2（P1）回调地址 `/recruit/mail/oauth/callback`，使用 `state` + PKCE，`state` 存 Redis 5 分钟。
4. 外部候选人访问（退订/确认链接）使用一次性签名 Token（`unsubscribe_token`），不走 JWT，仅能访问极窄接口。

**替代方案**：接入企业 SSO（OIDC/SAML）→ 本系统退化为资源服务器，权限映射保留；P1 评估（SD-Q02）。

### 6.3 接口清单

#### 6.3.1 邮箱账户与邮件

| 方法 | 路径 | 权限 | 说明 | 幂等 |
| --- | --- | --- | --- | --- |
| GET | `/recruit/mail/accounts` | `recruit:mail:list` | 账户列表（按数据范围） | — |
| POST | `/recruit/mail/accounts/verify` | `recruit:mail:authorize` | 仅校验连通性，不落库 | 是 |
| POST | `/recruit/mail/accounts` | `recruit:mail:authorize` | 新增账户（含连通性校验与同意记录） | `Idempotency-Key` |
| PUT | `/recruit/mail/accounts/{id}` | `recruit:mail:edit` | 修改/启停/重新授权 | 是 |
| DELETE | `/recruit/mail/accounts/{id}` | `recruit:mail:remove` | 解绑（逻辑删除 + 清密文） | 是 |
| POST | `/recruit/mail/accounts/{id}/sync` | `recruit:mail:sync` | 触发同步，返回 `taskId` | 业务键：`accountId + 时间窗` |
| GET | `/recruit/mail/accounts/{id}/sync-status` | `recruit:mail:list` | 游标、最近同步、错误 | — |
| GET | `/recruit/mails` | `recruit:email:list` | 邮件分页：`keyword/from/dateRange/classifyStatus/jobId/hasAttachment` | — |
| GET | `/recruit/mails/{id}` | `recruit:email:query` | 详情（写读取审计） | — |
| PUT | `/recruit/mails/{id}/classify` | `recruit:email:edit` | 人工改判分类/绑定岗位 | 是 |
| GET | `/recruit/mails/{id}/timeline` | `recruit:email:query` | 处理时间线（同步/分类/解析/匹配/邀约） | — |
| GET | `/recruit/mails/{id}/attachments/{attachmentId}/url` | `recruit:resume:download` | 获取 5 分钟签名 URL（写审计） | — |

#### 6.3.2 简历与候选人

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/resumes` | `recruit:resume:list` | 简历分页（岗位/状态/关键词/置信度区间） |
| GET | `/recruit/resumes/{id}` | `recruit:resume:query` | 简历详情（字段 + 置信度 + 证据 + 原文片段） |
| PUT | `/recruit/resumes/{id}` | `recruit:resume:edit` | 人工修正字段（生成 `MANUAL` 版本或更新当前草稿） |
| POST | `/recruit/resumes/{id}/reparse` | `recruit:resume:edit` | 重新解析（异步，返回 `taskId`） |
| POST | `/recruit/resumes/{id}/confirm` | `recruit:resume:confirm` | 复核确认（`SUCCESS/MANUAL → CONFIRMED`） |
| POST | `/recruit/resumes/manual` | `recruit:resume:edit` | 人工录入生成版本 |
| GET | `/recruit/candidates/{id}/resumes` | `recruit:resume:list` | 候选人简历版本列表 |
| POST | `/recruit/candidates/{id}/merge` | `recruit:resume:edit` | 合并重复候选人（需理由） |
| POST | `/recruit/candidates/{id}/split` | `recruit:resume:edit` | 拆分（仅招聘管理员/系统管理员） |

#### 6.3.3 JD 与匹配

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/jobs` | `recruit:jd:list` | 岗位列表（状态/负责人/部门） |
| GET | `/recruit/jobs/{id}` | `recruit:jd:query` | JD 正文 + 门槛 + 历史版本 |
| POST/PUT | `/recruit/jobs`、`/recruit/jobs/{id}` | `recruit:jd:edit` | 新建/编辑岗位与 JD |
| PUT | `/recruit/jobs/{id}/setting` | `recruit:jd:edit` | 保存门槛（阈值、学历、年限、城市） |
| POST | `/recruit/matches` | `recruit:match:run` | 发起匹配（单份/多份，返回 `taskIds`） |
| GET | `/recruit/matches` | `recruit:match:list` | 匹配列表（岗位/结论/分数区间/决策） |
| GET | `/recruit/matches/{id}` | `recruit:match:query` | 匹配报告（维度、证据、风险、模型信息） |
| PUT | `/recruit/matches/{id}/decision` | `recruit:match:decide` | 人工决策；覆盖 AI 结论需 `recruit:match:override` + 理由 |
| POST | `/recruit/matches/{id}/recalc` | `recruit:match:run` | 强制重算（忽略缓存） |

#### 6.3.4 邀约

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/invitations` | `recruit:invitation:list` | 列表/看板（状态、时间范围、岗位） |
| GET | `/recruit/invitations/{id}` | `recruit:invitation:query` | 详情（正文快照、审批、发送记录、ICS） |
| POST | `/recruit/invitations/draft` | `recruit:invitation:draft` | 创建草稿（模板 + 变量 + 时间 + 方式） |
| PUT | `/recruit/invitations/{id}` | `recruit:invitation:draft` | 编辑草稿（仅 `DRAFT`） |
| POST | `/recruit/invitations/{id}/preview` | `recruit:invitation:draft` | 渲染预览（返回主题/正文/ICS） |
| POST | `/recruit/invitations/{id}/submit` | `recruit:invitation:draft` | 提交审批 |
| POST | `/recruit/invitations/{id}/approve` | `recruit:invitation:approve` | 审批通过/驳回（审批人≠发起人） |
| POST | `/recruit/invitations/{id}/send` | `recruit:invitation:send` | 发送（仅 `APPROVED`，异步执行） |
| POST | `/recruit/invitations/{id}/retry` | `recruit:invitation:send` | 手动重试（`FAILED`） |
| POST | `/recruit/invitations/{id}/cancel` | `recruit:invitation:cancel` | 取消（发送前） |
| GET/POST/PUT | `/recruit/invitation-templates` | `recruit:template:list/edit` | 模板 CRUD |
| GET/POST | `/recruit/blacklist` | `recruit:blacklist:list/edit` | 黑名单查询/新增 |
| POST | `/recruit/blacklist/{id}/release` | `recruit:blacklist:edit` | 解除（需理由 + 审计） |

#### 6.3.5 Agent 工具、会话与对话

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/agent/tools` | `recruit:agent:tool:list` | 工具列表（含风险等级、状态） |
| POST | `/recruit/agent/tools` | `recruit:agent:tool:edit` | 注册工具（JSON Schema 校验） |
| PUT | `/recruit/agent/tools/{id}` | `recruit:agent:tool:edit` | 修改（仅 `DRAFT`；已发布需新版本） |
| POST | `/recruit/agent/tools/{id}/publish` | `recruit:agent:tool:edit` | 发布（二次确认 + 审计） |
| POST | `/recruit/agent/tools/{id}/offline` | `recruit:agent:tool:edit` | 下线（二次确认 + 审计） |
| POST | `/recruit/agent/tools/{id}/invoke` | `recruit:agent:invoke` | 调试调用（仍走风险与审批） |
| GET | `/recruit/agent/invocations` | `recruit:audit:list` | 调用记录查询 |
| GET | `/recruit/agent/invocations/{id}` | `recruit:audit:query` | 调用详情（脱敏参数、结果摘要） |
| POST | `/recruit/agent/invocations/{id}/approve` | `recruit:agent:approve` | 审批通过（审批人≠发起人） |
| POST | `/recruit/agent/invocations/{id}/reject` | `recruit:agent:approve` | 驳回 |
| GET | `/recruit/agent/sessions` | `isAuthenticated()` | 会话列表（仅本人） |
| GET | `/recruit/agent/sessions/{id}/messages` | `isAuthenticated()` | 会话消息（分页） |
| POST | `/recruit/agent/sessions/{id}/archive` | `isAuthenticated()` | 归档会话 |
| POST | `/recruit/agent/chat` | `isAuthenticated()` | 对话（SSE 流式），参数含 `module=recruit` |
| POST | `/recruit/agent/chat/cancel` | `isAuthenticated()` | 中断当前流式响应 |

#### 6.3.6 MCP（P1）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/mcp/servers` | `recruit:mcp:server:list` | Server 列表与健康状态 |
| POST | `/recruit/mcp/servers` | `recruit:mcp:edit` | 注册 Server |
| PUT | `/recruit/mcp/servers/{id}` | `recruit:mcp:edit` | 修改配置/启停 |
| POST | `/recruit/mcp/servers/{id}/test` | `recruit:mcp:edit` | 连通测试（initialize） |
| POST | `/recruit/mcp/servers/{id}/discover` | `recruit:mcp:edit` | 工具/资源/提示词发现 |
| PUT | `/recruit/mcp/tools/{id}/authorize` | `recruit:mcp:edit` | 授权工具（设定风险等级） |
| GET | `/recruit/mcp/logs` | `recruit:mcp:log` | 调用日志 |

#### 6.3.7 任务、审计、配置与 IAM

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/recruit/tasks` | `recruit:task:list` | 任务列表（类型/状态/时间） |
| GET | `/recruit/tasks/{id}` | `recruit:task:list` | 任务详情与错误 |
| POST | `/recruit/tasks/{id}/retry` | `recruit:task:retry` | 重试（受最大次数限制） |
| POST | `/recruit/tasks/{id}/cancel` | `recruit:task:retry` | 取消（仅 QUEUED/RUNNING） |
| GET | `/recruit/audit/logs` | `recruit:audit:list` | 审计查询（事件类型/操作人/对象/时间） |
| GET | `/recruit/audit/logs/{id}` | `recruit:audit:query` | 审计详情 |
| POST | `/recruit/audit/logs/export` | `recruit:audit:export` | 异步导出（需理由，审批后下载） |
| GET/PUT | `/recruit/config` | `recruit:config:query/edit` | 业务配置与开关 |
| GET/POST/PUT/DELETE | `/recruit/iam/users` | `recruit:user:*` | 用户管理（系统管理员） |
| GET/POST/PUT/DELETE | `/recruit/iam/roles` | `recruit:role:*` | 角色与权限分配 |

### 6.4 关键接口示例

**（1）新增邮箱账户（先校验，后保存）**

```http
POST /recruit/mail/accounts
Authorization: Bearer <jwt>
Content-Type: application/json
Idempotency-Key: 6f1c2a9e-...

{
  "accountEmail": "hr@example.com",
  "displayName": "招聘主邮箱",
  "authType": "IMAP",
  "imapHost": "imap.exmail.qq.com",
  "imapPort": 993,
  "imapSsl": true,
  "folder": "INBOX",
  "password": "授权码明文（仅传输，服务端立即加密）",
  "consentVersion": "v1.0"
}
```

```json
// 200 OK
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "id": 12,
    "accountEmail": "hr@example.com",
    "status": "ENABLED",
    "lastUid": null,
    "syncReady": true
  },
  "traceId": "8f2c1d..."
}
```

**（2）触发同步**

```http
POST /recruit/mail/accounts/12/sync
Idempotency-Key: sync-12-20261124T1000
```

```json
{
  "code": 200,
  "data": { "taskId": 9001, "taskNo": "T20261124100000-9001", "status": "QUEUED" }
}
```

**（3）邮件列表**

```http
GET /recruit/mails?pageNum=1&pageSize=20&classifyStatus=RESUME&receivedFrom=2026-11-20T00:00:00%2B08:00&keyword=Java
```

```json
{
  "code": 200,
  "data": {
    "rows": [
      {
        "id": 501,
        "subject": "应聘 Java 开发工程师 - 张三",
        "fromAddr": "zhangsan@mail.com",
        "receivedTime": "2026-11-24T09:12:33+08:00",
        "hasAttachment": true,
        "classifyStatus": "RESUME",
        "classifyConfidence": 0.92,
        "jobId": 101,
        "jobTitle": "Java 开发工程师"
      }
    ],
    "total": 137, "pageNum": 1, "pageSize": 20
  }
}
```

**（4）发起匹配并查询报告**

```http
POST /recruit/matches
{ "resumeIds": [3001], "jobId": 101, "force": false }
```

```json
{ "code": 200, "data": { "taskIds": [9101], "status": "QUEUED" } }
```

```http
GET /recruit/matches/4101
```

```json
{
  "code": 200,
  "data": {
    "id": 4101,
    "candidateName": "张*",
    "jobTitle": "Java 开发工程师",
    "matchScore": 86.5,
    "aiConclusion": "RECOMMEND",
    "dimensions": [
      { "code": "SKILL", "name": "技能匹配", "score": 92, "weight": 0.35, "evidenceCount": 4 },
      { "code": "EXPERIENCE", "name": "经验匹配", "score": 85, "weight": 0.30, "evidenceCount": 3 },
      { "code": "EDUCATION", "name": "学历匹配", "score": 80, "weight": 0.15, "evidenceCount": 1 },
      { "code": "PROJECT", "name": "项目匹配", "score": 84, "weight": 0.10, "evidenceCount": 2 },
      { "code": "STABILITY", "name": "稳定性", "score": 78, "weight": 0.10, "evidenceCount": 2 }
    ],
    "strengths": ["5 年 Java 后端经验", "熟悉 Spring Cloud 与高并发"],
    "gaps": ["无金融行业经验"],
    "evidence": [
      { "field": "skill", "text": "主导支付网关重构，QPS 提升 3 倍", "source": "RESUME", "offset": 1820 },
      { "field": "skill", "text": "岗位要求：熟悉分布式与高并发", "source": "JD", "offset": 320 }
    ],
    "decision": "PENDING",
    "model": "deepseek-chat",
    "promptVersion": "match_score@v1.3.0",
    "degraded": false,
    "elapsedMs": 4210
  }
}
```

**（5）创建邀约草稿 + 审批 + 发送**

```http
POST /recruit/invitations/draft
{
  "matchId": 4101,
  "templateId": 21,
  "toEmail": "zhangsan@mail.com",
  "interviewTime": "2026-11-27T14:00:00+08:00",
  "interviewMode": "VIDEO",
  "location": "https://meeting.example.com/abc",
  "interviewer": "李四",
  "variables": { "candidateName": "张三", "jobTitle": "Java 开发工程师" }
}
```

```json
{ "code": 200, "data": { "id": 7001, "status": "DRAFT" } }
```

```http
POST /recruit/invitations/7001/submit
POST /recruit/invitations/7001/approve   { "approved": true, "comment": "时间与岗位一致" }
POST /recruit/invitations/7001/send      { "expectedStatus": "APPROVED" }
```

```json
{ "code": 200, "data": { "id": 7001, "status": "SENDING", "taskId": 9201 } }
```

**（6）对话（SSE）**

```http
POST /recruit/agent/chat
Accept: text/event-stream
Content-Type: application/json

{
  "module": "recruit",
  "sessionId": "S-20261124-001",
  "question": "把今天收到的 Java 简历按匹配度排一下，给前 3 名生成邀约草稿",
  "context": { "jobId": 101 }
}
```

```text
event: status
data: {"stage":"planning","message":"正在分析意图"}

event: tool
data: {"toolCode":"recruit.mail.search","invocationId":88001,"riskLevel":"L0","status":"RUNNING"}

event: tool
data: {"toolCode":"recruit.match.list","invocationId":88002,"riskLevel":"L0","status":"SUCCESS","elapsedMs":820}

event: card
data: {"type":"MATCH_RANKING","total":3,"items":[{"matchId":4101,"name":"张*","score":86.5}]}

event: approval_required
data: {"toolCode":"recruit.invitation.createDraft","invocationId":88003,"riskLevel":"L2","expiresAt":"2026-11-25T10:00:00+08:00"}

event: delta
data: {"text":"已生成 3 份邀约草稿，其中 1 份需要你确认面试时间后提交审批。"}

event: done
data: {"degraded":false,"elapsedMs":3820,"tokenUsage":{"prompt":2120,"completion":480}}
```

**（7）统一错误响应**

```json
{
  "code": 40901,
  "msg": "该候选人 7 天内已发送过本岗位邀约",
  "data": { "lastInvitationId": 6902, "lastSentTime": "2026-11-21T16:20:00+08:00" },
  "traceId": "a1b2c3..."
}
```

### 6.5 错误码

| 错误码 | HTTP | 含义 | 处理建议 |
| --- | --- | --- | --- |
| `RECRUIT_UNAUTHORIZED` | 401 | 未登录/Token 失效 | 重新登录 |
| `RECRUIT_PERMISSION_DENIED` | 403 | 无权限或越权数据 | 联系管理员 |
| `RECRUIT_MAIL_AUTH_FAILED` | 400 | 邮箱认证失败 | 检查授权码/开启 IMAP |
| `RECRUIT_MAIL_UNREACHABLE` | 400 | 邮件服务器不可达 | 检查主机/端口/网络 |
| `RECRUIT_MAIL_DUPLICATE` | 409 | 邮箱已被绑定 | 联系归属人或管理员 |
| `RECRUIT_MAIL_SYNC_RUNNING` | 409 | 该账户同步进行中 | 等待或查看任务 |
| `RECRUIT_ATTACHMENT_INVALID` | 400 | 附件损坏/类型不支持 | 人工上传或转人工处理 |
| `RECRUIT_RESUME_NOT_CONFIRMED` | 409 | 简历未确认 | 先复核确认 |
| `RECRUIT_RESUME_PARSE_FAILED` | 422 | 解析失败 | 重试或人工补录 |
| `RECRUIT_MATCH_INVALID` | 409 | 匹配已失效（JD/简历变更） | 重新匹配 |
| `RECRUIT_MATCH_DEGRADED` | 200 | 降级结果（规则评分） | 页面展示降级标识 |
| `RECRUIT_INVITE_BLACKLISTED` | 403 | 命中黑名单 | 禁止发送，需管理员解禁 |
| `RECRUIT_INVITE_DUPLICATE` | 409 | 7 天内重复邀约 | 查看已有邀约 |
| `RECRUIT_INVITE_APPROVER_SELF` | 403 | 审批人=发起人 | 更换审批人 |
| `RECRUIT_INVITE_STATUS_INVALID` | 409 | 状态不允许该操作 | 刷新后重试 |
| `RECRUIT_TEMPLATE_VARIABLE_MISSING` | 422 | 模板变量缺失 | 补齐变量 |
| `RECRUIT_TOOL_NOT_PUBLISHED` | 403 | 工具未发布 | 联系 Agent 运维 |
| `RECRUIT_TOOL_PARAM_INVALID` | 422 | 参数 Schema 校验失败 | 按返回字段修正 |
| `RECRUIT_TOOL_RATE_LIMITED` | 429 | 触发限流 | 按 `Retry-After` 重试 |
| `RECRUIT_TOOL_APPROVAL_EXPIRED` | 410 | 审批已过期 | 重新发起 |
| `RECRUIT_TOOL_SANDBOX_DENIED` | 403 | 沙箱策略拒绝（越权/越界） | 联系运维 |
| `RECRUIT_MCP_UNAVAILABLE` | 503 | MCP 服务不可达 | 稍后重试/联系运维 |
| `RECRUIT_AI_DEGRADED` | 200 | AI 降级（业务成功） | 展示降级标识 |
| `RECRUIT_CONCURRENT_MODIFIED` | 409 | 乐观锁冲突 | 刷新后重试 |
| `RECRUIT_RATE_LIMITED` | 429 | 接口级限流 | 降低频率 |

### 6.6 幂等、分页与并发

| 场景 | 幂等键 | 实现 |
| --- | --- | --- |
| 新增邮箱 | `Idempotency-Key` | Redis SETNX 10 分钟 + 唯一索引兜底 |
| 触发同步 | `accountId + 时间窗（小时）` | `t_recruit_task.uk_idem` 唯一约束 |
| 解析 | `resumeId + fileHash + promptVersion` | 命中缓存直接返回，不重复调用 LLM |
| 匹配 | `resumeId + jobId + jdVersion + inputHash` | 命中时可选复用结果，`force=true` 强制重算 |
| 创建邀约 | `matchId + candidateId + jobId + interviewTime` | 应用校验 + 7 天重复邀约规则 |
| 发送 | `invitationId` | 状态机校验（仅 `APPROVED`）+ 任务唯一键 |
| 工具调用 | 调用方传 `idempotencyKey` | `uk_idem(invoker_id, tool_code, idempotency_key)` |

**分页**：默认按 `id DESC` 或业务时间倒序；深分页（> 10 万）改用游标（`lastId`）接口（P1）。
**并发**：更新类接口接受 `version` 字段，冲突返回 409；批量接口限制单次 ≤ 100 条。

### 6.7 SSE 事件协议

| 事件 | 触发时机 | 关键字段 | 前端处理 |
| --- | --- | --- | --- |
| `status` | 阶段变化（planning/tool_call/generating） | `stage`、`message` | 展示进度条 |
| `tool` | 工具开始/结束 | `toolCode`、`invocationId`、`riskLevel`、`status`、`elapsedMs` | 工具时间线 |
| `approval_required` | L2/L3 需要审批 | `toolCode`、`invocationId`、`expiresAt` | 审批卡片 |
| `delta` | 流式文本增量 | `text` | 追加渲染 |
| `card` | 结构化结果 | `type`、`items`/`payload` | 渲染卡片 |
| `error` | 业务/系统错误 | `code`、`msg`、`retryable` | 错误提示 + 重试 |
| `done` | 结束 | `degraded`、`elapsedMs`、`tokenUsage` | 收尾、解除输入锁 |

**实现约束**：① 心跳每 15s 发送注释行 `: ping`；② 事件 id 递增，支持 `Last-Event-ID` 断点续传（P1）；③ 单次对话最长 180s，超时发送 `error` 后关闭；④ 客户端断开时取消未开始的工具调用，已执行的记录审计。

**替代方案**：WebSocket 全双工（适合未来协同/实时看板），但当下对话是单向流，SSE 更简单且天然支持断线重连。

---

## 7. 核心时序设计

> 以下时序以「正常路径 + 关键异常分支」为主，省略鉴权与审计落库的细节（统一在切面完成）。

### 7.1 邮箱授权与首次同步

```mermaid
sequenceDiagram
    autonumber
    actor HR
    participant WEB as recruit-web
    participant ACC as MailAccountService
    participant IMAP as IMAP Server
    participant ENC as CryptoService
    participant DB as MySQL
    participant MQ as RabbitMQ

    HR->>WEB: POST /recruit/mail/accounts（含授权码、同意版本）
    WEB->>ACC: 校验参数与权限（recruit:mail:authorize）
    ACC->>IMAP: 只读连接 + 认证 + 打开 INBOX
    alt 认证/连接失败
        IMAP-->>ACC: AuthenticationException
        ACC-->>WEB: RECRUIT_MAIL_AUTH_FAILED（含具体原因）
    else 成功
        IMAP-->>ACC: UIDVALIDITY + 最新 UID
        ACC->>ENC: 加密授权码（DEK + KEK）
        ACC->>DB: 写入账户（状态 ENABLED，游标初始化）
        ACC->>DB: 写审计（授权人/时间/IP/方式/同意版本）
        ACC-->>WEB: 账户信息
        WEB->>ACC: 异步触发首次同步（task）
        ACC->>MQ: 投递 MAIL_SYNC 任务
    end

    MQ->>ACC: 消费同步任务（账户级锁）
    ACC->>IMAP: 拉取 UID > lastUid（只读）
    ACC->>DB: 批量插入邮件（account_id+message_id 唯一键去重）
    ACC->>DB: 附件落 MinIO + 元数据入库
    ACC->>DB: 更新 lastUid/uidValidity/lastSyncTime
    ACC->>MQ: 发布 MailSyncedEvent → 分类任务
```

**异常与边界**

| 场景 | 处理 |
| --- | --- |
| `UIDVALIDITY` 变化 | 重置 `lastUid=0` 并记录事件，按 `message_id` 去重重新扫描（避免重复入库） |
| 同步中断 | 每批 100 封提交一次，游标随批推进；失败仅回退当前批 |
| 单账户认证失效 | 账户置 `AUTH_FAILED`，暂停该账户，站内信通知归属人，其他账户不受影响 |
| 邮箱限流 | 指数退避（1/5/15 分钟），超 3 次转人工 |

### 7.2 邮件筛选（监理）

```mermaid
sequenceDiagram
    autonumber
    participant MQ as RabbitMQ
    participant CLS as MailClassifier
    participant RULE as RuleEngine
    participant LLM as LlmClient
    participant DB as MySQL
    participant TASK as TaskCenter

    MQ->>CLS: MailSyncedEvent（mailId 列表）
    CLS->>DB: 读取邮件元数据/正文/附件清单
    CLS->>RULE: 规则判定（发件人/主题/附件类型/关键词/黑名单）
    alt 规则高置信（≥0.75）
        RULE-->>CLS: RESUME / NON_RESUME + 命中依据
    else 规则不确定
        CLS->>LLM: 分类提示词（主题 + 正文摘要 + 附件名）
        LLM-->>CLS: JSON {isResume, jobId?, confidence, reason}
        CLS->>CLS: Schema 校验与置信度归一
    end
    CLS->>DB: 更新 classify_status / confidence / reason / job_id
    alt 置信度 < 0.45
        CLS->>DB: 状态置 NEED_REVIEW，进入人工归类队列
    else 判定为简历
        CLS->>MQ: 发布 MailClassifiedEvent → 简历解析任务
    end
    CLS->>TASK: 记录分类进度与失败原因
```

**设计理由**：规则先行可覆盖 60–70% 的明确邮件，降低 LLM 成本与延迟；模型只处理灰区。
**替代方案**：全量 LLM 分类 → 准确率略高但成本与不稳定风险大；纯规则 → 对转发/猎头格式召回不足。

### 7.3 简历解析

```mermaid
sequenceDiagram
    autonumber
    participant MQ as RabbitMQ
    participant RP as ResumeParser
    participant OS as MinIO
    participant EXT as TextExtractor
    participant LLM as LlmClient
    participant VAL as SchemaValidator
    participant DB as MySQL

    MQ->>RP: MailClassifiedEvent（mailId, attachmentId）
    RP->>OS: 下载附件（服务端直读，不经公网）
    RP->>EXT: 提取文本（PDFBox/POI；HTML 清洗；编码归一）
    alt 无文本层（扫描件）
        EXT-->>RP: empty text
        RP->>DB: parse_status=FAILED，error=NO_TEXT_LAYER
        Note over RP: P1 走 OCR；P0 提示人工补录
    else 有文本
        RP->>DB: 计算 text_hash/file_hash，命中缓存则复用
        RP->>LLM: 解析提示词（脱敏文本 + JSON Schema）
        LLM-->>RP: JSON（姓名/联系方式/教育/工作/项目/技能 + 字段置信度）
        RP->>VAL: JSON Schema + 业务规则校验（时间区间、手机号格式）
        alt 校验失败
            RP->>LLM: 修复提示词（携带错误详情）重试 1 次
            alt 仍失败
                RP->>DB: parse_status=FAILED + 原始文本保留
            end
        end
        RP->>DB: 候选人去重（phone_hash/email_hash）→ 合并或新建
        RP->>DB: 插入新简历版本（is_current=1，旧版本置 SUPERSEDED）
        RP->>DB: 更新附件/邮件状态，写审计
    end
```

**关键设计**

1. **版本追加而非覆盖**：每次重解析生成新 `version_no`，`is_current` 唯一，历史可追溯（10.7）。
2. **字段级置信度**：`confidence_json` 保存每个字段的 0–1 分；低于阈值（0.45）的字段在 UI 高亮待确认。
3. **超时与重试**：单次 LLM 60s，超时重试 2 次；仍失败保留原文并转人工（符合 PRD 3.3）。
4. **缓存**：`file_hash + prompt_version` 命中则直接复制结构化结果，避免重复计费。

### 7.4 JD 匹配

```mermaid
sequenceDiagram
    autonumber
    actor HR
    participant WEB as recruit-web
    participant MS as MatchService
    participant JOB as JobService
    participant RULE as HardFilter
    participant LLM as LlmClient
    participant DB as MySQL

    HR->>WEB: POST /recruit/matches {resumeIds, jobId}
    WEB->>MS: 校验权限 + 简历已确认 + JD 有效
    MS->>JOB: 读取 JD 正文与门槛（version）
    MS->>RULE: 硬门槛校验（学历/年限/城市/必备技能）
    alt 硬门槛不通过
        RULE-->>MS: 结论 REJECT + 命中原因
        MS->>DB: 保存匹配记录（degraded=0，不调用 LLM）
    else 通过
        MS->>MS: 计算 input_hash（简历版本 + JD 版本 + Prompt 版本）
        alt 命中缓存且 force=false
            MS->>DB: 复用历史结果并标记 cached
        else
            MS->>LLM: 评分提示词（维度定义 + 权重 + 证据要求）
            LLM-->>MS: JSON（维度分/理由/证据片段）
            MS->>MS: 证据校验（片段必须能在原文定位，否则该维度不计分）
            MS->>MS: 归一化加权 → 总分 → 结论（≥80 推荐，≥60 待定）
            MS->>DB: 保存匹配记录（模型/Prompt/token/耗时）
        end
    end
    MS-->>WEB: taskId / matchId
    MS->>DB: 通知与看板更新（MatchCompletedEvent）
```

**降级路径**：LLM 不可用时，返回规则评分（技能命中率 + 年限 + 学历）并置 `degraded=1`，前端展示「AI 暂不可用，以下为规则评分」。

### 7.5 邀约发送（含审批）

```mermaid
sequenceDiagram
    autonumber
    actor HR as HR专员
    actor MGR as 招聘经理
    participant INV as InvitationService
    participant TPL as TemplateRenderer
    participant BL as BlacklistService
    participant MQ as RabbitMQ
    participant SMTP as SMTP Server
    participant DB as MySQL

    HR->>INV: 创建草稿（模板 + 变量 + 时间 + 方式）
    INV->>TPL: 渲染并校验变量完整性
    INV->>BL: 校验黑名单 + 7 天重复邀约
    INV->>DB: 保存 DRAFT（正文快照）
    HR->>INV: submit → PENDING_APPROVAL
    MGR->>INV: approve（审批人≠发起人）→ APPROVED
    HR->>INV: send
    INV->>INV: 状态校验 + 黑名单二次校验
    INV->>DB: 状态置 SENDING，写发送任务
    INV->>MQ: INVITE_SEND 任务
    MQ->>INV: 消费发送
    INV->>SMTP: SMTP 发送（含 ICS 附件、退订链接）
    alt 成功
        SMTP-->>INV: 250 OK + message-id
        INV->>DB: SENT + smtp_message_id + sent_time
    else 5xx/超时
        SMTP-->>INV: 错误
        INV->>DB: FAILED + retry_count+1 + next_retry_time（1/5/15 分钟）
        alt retry_count >= 3
            INV->>DB: 保持 FAILED，通知人工处理
        else
            INV->>MQ: 延迟重试
        end
    end
    Note over INV,DB: 回复/退信扫描任务定期更新 REPLIED/BOUNCED/UNSUBSCRIBED
```

**关键约束**：① 发送前二次校验黑名单与重复；② 审批超时（默认 24h）置 `EXPIRED`；③ 正文以快照为准，模板后续修改不影响已发邀约；④ 退订链接使用一次性 Token，点击即入黑名单。

### 7.6 Agent 工具调用（含 L2 审批）

```mermaid
sequenceDiagram
    autonumber
    actor U as 用户
    participant CHAT as AgentChatService
    participant GOV as ToolGovernor
    participant ABAC as DataScope
    participant RL as RateLimiter
    participant APR as ApprovalService
    participant EXE as ToolExecutor
    participant DB as MySQL

    U->>CHAT: 自然语言请求
    CHAT->>CHAT: 意图识别 + 可见工具过滤（权限/风险/模块）
    CHAT->>GOV: 调用工具（toolCode, params, idempotencyKey）
    GOV->>GOV: 参数 JSON Schema 校验 + 敏感字段检查
    GOV->>ABAC: 数据权限校验（岗位/部门/候选人归属）
    GOV->>GOV: 风险判定（L2 写操作 / L3 高风险）
    alt L0/L1
        GOV->>RL: 用户/工具/租户限流
        RL-->>GOV: 通过
        GOV->>EXE: 执行（超时 + 沙箱 + 只读约束）
        EXE-->>GOV: 结果
    else L2/L3
        GOV->>DB: 创建调用记录（WAIT_APPROVAL，deadline=+24h）
        GOV-->>CHAT: approval_required（卡片）
        CHAT-->>U: 展示审批卡片（含参数摘要、影响范围）
        Note over U,DB: 审批人（≠发起人）在审批中心/对话内处理
        U->>APR: 审批通过
        APR->>DB: APPROVED + 审批人/意见/时间
        APR->>GOV: 触发继续执行
        GOV->>RL: 限流
        GOV->>EXE: 执行
        EXE-->>GOV: 结果
    end
    GOV->>DB: 结果摘要（脱敏）+ 耗时 + 状态
    GOV-->>CHAT: 结构化结果
    CHAT-->>U: 卡片 + 文本说明
```

**失败分支**：参数非法 → `RECRUIT_TOOL_PARAM_INVALID`，不落调用记录（仅审计）；限流 → 429 并记录；执行超时 → 终止线程并置 `FAILED`；审批超时 → 定时任务置 `EXPIRED`。

### 7.7 MCP 工具调用（P1）

```mermaid
sequenceDiagram
    autonumber
    participant AGT as AgentOrchestrator
    participant GOV as ToolGovernor
    participant MCP as McpClient
    participant SRV as 外部 MCP Server
    participant DB as MySQL

    Note over MCP,SRV: 注册后执行 initialize → tools/list → 落库（schema_hash）
    AGT->>GOV: 调用 mcp.<server>.<tool>
    GOV->>DB: 查询工具授权状态与风险等级
    alt 未授权/已下线
        GOV-->>AGT: RECRUIT_TOOL_NOT_PUBLISHED
    else 已授权
        GOV->>GOV: 参数校验 + 数据范围 + 限流 + 审批（按风险）
        GOV->>MCP: tools/call（JSON-RPC 2.0，超时 30s）
        MCP->>SRV: HTTPS（egress 白名单校验）
        alt 成功
            SRV-->>MCP: result
            MCP->>MCP: 结果 Schema 校验 + 大小截断 + 脱敏
            MCP-->>GOV: 标准化结果
        else 超时/不可达
            MCP-->>GOV: 错误
            GOV->>DB: Server 健康状态置 DOWN（连续 3 次）
            GOV-->>AGT: RECRUIT_MCP_UNAVAILABLE
        end
        GOV->>DB: 调用日志（工具、耗时、状态、traceId）
    end
```

**关键设计**：MCP 工具默认按 `L1` 接入，外部写操作必须人工提升为 `L2/L3`；`tools/list` 结果与本地 `schema_hash` 不一致时禁止自动启用，需运维确认（9.3）。

---

## 8. Agent 工具权限分层设计

### 8.1 风险分层模型

| 等级 | 定义 | 判定规则（满足任一） | P0 示例 | 执行策略 |
| --- | --- | --- | --- | --- |
| L0 只读 | 仅查询，无副作用 | 仅调用查询服务、无写库、无外发 | 邮件检索、简历详情、匹配报告、任务状态 | 登录 + 数据权限 + 限流，直接执行，记审计 |
| L1 草稿/计算 | 产生草稿或中间结果，不改变业务终态 | 写草稿表、写计算结果、可撤销 | 生成邀约草稿、发起匹配、生成摘要 | 登录 + 数据权限 + 限流，直接执行，结果需人工确认 |
| L2 写操作/外发 | 修改业务终态或对外发信 | 状态机推进、发信、修改匹配决策 | 提交邀约审批、发送单封邀约、修改候选人状态 | 审批（审批人≠发起人）+ 限流 + 全量审计 |
| L3 高风险 | 批量、删除、外部写入、不可逆 | 批量 > 20 条、删除、黑名单变更、MCP 外部写 | 批量发信、删除候选人、解除黑名单、MCP 外部写 | 系统管理员审批 + 双人复核（可配置）+ 告警 + 审计 |

**设计理由**：以「是否改变终态 / 是否对外 / 是否可逆 / 影响面」四维判定，避免按工具名称主观分级。
**替代方案**：纯 RBAC（按角色授权工具）→ 无法表达「同一工具不同参数风险不同」（如单封 vs 批量），因此引入参数级规则（8.3 步骤 6）。

### 8.2 工具注册与参数 Schema

**注册字段**（对应 `t_recruit_agent_tool`）

| 字段 | 必填 | 约束 |
| --- | --- | --- |
| `toolCode` | 是 | `^[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+$`，如 `recruit.mail.search`；全局唯一 + 版本 |
| `description` | 是 | 20–300 字，必须说明「做什么、返回什么、何时不该用」 |
| `riskLevel` | 是 | `L0/L1/L2/L3`；注册时填入，发布前需 Agent 运维复核 |
| `paramSchema` | 是 | JSON Schema 2020-12 子集：`type/object/properties/required/enum/minimum/maximum/maxLength/items/additionalProperties=false` |
| `requiredPermission` | 否 | 与 RBAC 权限串绑定；为空则仅校验登录 |
| `allowedRoles` | 否 | 可见角色白名单；为空表示全部可见（仍受权限串约束） |
| `approvalPolicy` | 是 | `NONE/SINGLE/DUAL`；L2 至少 `SINGLE`，L3 至少 `DUAL` |
| `rateLimitPerMin` | 否 | 用户级；默认 L0 60、L1 30、L2 10、L3 3 |
| `dailyQuota` | 否 | 用户级日配额；默认 1000/500/200/50 |
| `timeoutMs` | 是 | 默认 30000；L3 建议 ≤ 60000 |
| `sandboxPolicy` | 否 | `{readOnly, maxRows, maxBytes, egressAllowlist, allowSql:false}` |
| `idempotent` | 是 | 写工具必须为 `true` 并要求 `idempotencyKey` |

**发布流程**

```
DRAFT（创建/修改）
  → Schema 静态校验 + 单元用例校验（必填/边界/非法枚举）
  → 沙箱试运行（测试账号 + 模拟数据，至少 3 个用例）
  → Agent 运维复核（风险等级、审批策略、限流、描述准确性）
  → PUBLISHED（写审计 + 版本号 +1）
  → 变更需新版本（旧版本可 OFFLINE，不支持原地修改）
```

**参数 Schema 示例**：`recruit.mail.search`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "type": "object",
  "additionalProperties": false,
  "properties": {
    "keyword": { "type": "string", "maxLength": 100 },
    "dateFrom": { "type": "string", "format": "date-time" },
    "dateTo": { "type": "string", "format": "date-time" },
    "classifyStatus": { "type": "string", "enum": ["NEW", "RESUME", "NON_RESUME", "NEED_REVIEW", "PARSED"] },
    "jobId": { "type": "integer", "minimum": 1 },
    "hasAttachment": { "type": "boolean" },
    "pageSize": { "type": "integer", "minimum": 1, "maximum": 50, "default": 20 }
  }
}
```

**约束**：Schema 中不允许出现 `password`、`credential`、`token`、`sql`、`url`（除 MCP 工具）等敏感或危险字段；出现即拒绝发布。

### 8.3 统一执行管线

```
① 身份与上下文：userId/roles/tenantId/sessionId/traceId
② 工具可见性过滤：status=PUBLISHED ∧ requiredPermission ∈ 用户权限 ∧ allowedRoles 命中
③ 参数校验：JSON Schema（严格，additionalProperties=false）
④ 敏感参数检查：手机号/邮箱/身份证 → 脱敏后再落库；密钥类字段直接拒绝
⑤ 数据权限（ABAC）：按工具声明的资源类型校验归属/部门/岗位
⑥ 风险复判：基础等级 + 参数规则（批量条数、目标域名、是否跨部门、是否工作时间）
⑦ 审批：L2/L3 创建审批单（WAIT_APPROVAL），审批人≠发起人；L3 需双人
⑧ 限流与配额：用户/工具/租户/会话四级令牌桶
⑨ 幂等：写工具校验 idempotencyKey，命中已成功记录直接返回
⑩ 执行与沙箱：隔离线程池、超时中断、结果截断、只读约束
⑪ 结果处理：Schema 校验 + 脱敏 + 摘要
⑫ 审计与指标：调用记录 + 审计事件 + 耗时/失败率/token
```

**风险复判规则（参数级）**

| 规则 | 命中条件 | 结果 |
| --- | --- | --- |
| 批量升级 | `items.length > 20` 或 `pageSize > 100` | L2 → L3 |
| 删除升级 | 参数含 `delete/remove/purge` 语义 | 强制 L3 |
| 外部写入 | 目标为 MCP 外部服务且非只读 | 强制 L3 |
| 跨部门 | 资源部门 ∉ 用户数据范围 | 拒绝（`RECRUIT_TOOL_SANDBOX_DENIED`） |
| 发信域名 | 收件人域名 ∉ 白名单且工具为发信类 | 强制 L2 + 人工确认 |
| 非工作时段批量 | 22:00–08:00 且批量发信 | 强制 L3 + 告警 |
| 黑名单变更 | 解除黑名单/批量加入 | 强制 L3 |

**伪代码**

```java
public ToolResult invoke(ToolInvokeCommand cmd, UserContext ctx) {
    AgentTool tool = toolRepo.mustGetPublished(cmd.toolCode());
    assertVisible(tool, ctx);                       // ②
    schemaValidator.validate(tool.getParamSchema(), cmd.params()); // ③
    Map<String, Object> safeParams = masker.maskForLog(cmd.params()); // ④
    abac.check(tool.getResourceType(), cmd.params(), ctx);            // ⑤
    RiskLevel risk = riskEvaluator.evaluate(tool, cmd.params());      // ⑥
    if (risk.needsApproval()) {                                       // ⑦
        return approvalService.createOrContinue(tool, cmd, risk, ctx);
    }
    rateLimiter.acquire(tool, ctx);                                   // ⑧
    String key = cmd.idempotencyKey();
    if (tool.isIdempotent() && invocationRepo.existsSuccess(ctx.userId(), tool, key)) {
        return invocationRepo.getSuccessResult(ctx.userId(), tool, key);
    }
    ToolResult result = executor.execute(tool, cmd.params(), tool.getTimeoutMs()); // ⑩
    ToolResult bounded = resultLimiter.truncate(result, tool.getSandboxPolicy());
    invocationRepo.markSuccess(cmd, bounded, safeParams);             // ⑫
    auditService.record(ToolInvokedEvent.of(tool, ctx, bounded));
    return bounded;
}
```

### 8.4 RBAC 与 ABAC 的组合

| 层 | 回答的问题 | 实现 | 示例 |
| --- | --- | --- | --- |
| RBAC | 这个用户能否使用这类能力？ | 角色-权限串（`t_recruit_role_permission`）+ `@PreAuthorize` | HR 有 `recruit:invitation:draft`，无 `recruit:agent:tool:edit` |
| 工具可见性 | 这个用户能看到/调用哪些工具？ | `requiredPermission` + `allowedRoles` + 模块开关 | HR 看不到 `sys` 类工具 |
| ABAC | 能否对这条数据执行？ | 资源属性 vs 用户属性（部门/负责人/岗位/创建人） | HR 只能对「本人负责岗位」的候选人发邀约 |
| 风险策略 | 是否需要审批/额外约束？ | 工具等级 + 参数规则 + 环境（时间/域名） | 批量 30 封 → L3 |

**ABAC 规则表（策略即代码，集中在 `ToolAccessPolicy`）**

| 资源类型 | 规则 | 拒绝码 |
| --- | --- | --- |
| `MAIL_ACCOUNT` | `owner_user_id == userId` 或角色 ∈ {recruit_admin, sys_admin} | `RECRUIT_PERMISSION_DENIED` |
| `MAIL` | 邮件所属账户 ∈ 用户可见账户集合 | 同上 |
| `RESUME/CANDIDATE` | `candidate.owner_user_id == userId` 或候选人岗位负责人 == userId 或数据范围覆盖其部门 | 同上 |
| `MATCH` | 匹配所属岗位负责人 == userId 或数据范围覆盖 | 同上 |
| `INVITATION` | 邀约所属岗位负责人 == userId 或数据范围覆盖；发送还需 `recruit:invitation:send` | 同上 |
| `TOOL_CONFIG` | 仅 `agent_ops/sys_admin` | 同上 |
| `AUDIT` | `auditor` 只读；导出需 `recruit:audit:export` + 理由 | 同上 |

**设计理由**：RBAC 管「功能」，ABAC 管「数据」，两者组合能覆盖「HR 可以发邀约，但只能发自己岗位的候选人」这类真实诉求。
**替代方案**：纯 RBAC + 硬编码数据过滤 → 规则分散、难以审计；纯 ABAC（策略引擎如 OPA）→ 灵活但 P0 引入成本高，可在 P1 以策略文件形式演进。

### 8.5 审批流

**状态机（`t_recruit_tool_invocation.status`）**

```
PENDING → RUNNING → SUCCESS | FAILED
PENDING → WAIT_APPROVAL → APPROVED → RUNNING → SUCCESS | FAILED
WAIT_APPROVAL → REJECTED（终态）
WAIT_APPROVAL → EXPIRED（超时 24h，终态）
RUNNING → FAILED（超时/异常）
```

**审批人解析顺序**

1. 工具配置的 `approvalPolicy` 指定角色（L2：`recruit_manager` / `recruit_admin`；L3：`sys_admin`）。
2. 取发起人所属部门的负责人（`t_recruit_dept.leader_user_id`），若其具备审批权限则优先。
3. 兜底：招聘管理员池（L2）/ 系统管理员池（L3），按负载轮询。
4. **强制校验**：`approverId != invokerId`，否则返回 `RECRUIT_INVITE_APPROVER_SELF`（工具侧同码 `RECRUIT_TOOL_APPROVER_SELF`）。

**双人复核（L3）**

- 第一位审批通过后状态为 `APPROVED_PARTIAL`（内部状态，落库用 `WAIT_APPROVAL` + `approval_count`），第二位通过才进入 `APPROVED`。
- 两位审批人不得相同；任一人驳回即 `REJECTED`。
- 审批意见必填（≥ 5 字），用于审计。
- 落库约定：`t_recruit_tool_invocation.approval_count` 记录已通过人数，`approver_id` 记录首位审批人，第二位审批人及意见写入 `t_recruit_audit_log`。

**超时与通知**

| 事件 | 处理 |
| --- | --- |
| 创建审批 | 站内信 + 邮件通知审批人；对话内在场时推送 `approval_required` 事件 |
| 剩余 4 小时 | 再次提醒（站内信） |
| 超时 24h | 定时任务置 `EXPIRED`，通知发起人；不执行 |
| 审批通过 | 异步继续执行，SSE 推送结果；失败则回到 `FAILED` 并通知 |

**设计理由**：审批与执行解耦，避免长事务占用连接；审批单独立可查、可统计。
**替代方案**：接入 BPM/飞书审批（P1）→ 通过 `ApprovalProvider` 接口替换，业务状态不变。

### 8.6 限流与配额

| 维度 | Key | 默认值 | 算法 |
| --- | --- | --- | --- |
| 用户 × 工具 | `rl:tool:{toolCode}:u:{userId}` | L0 60/min、L1 30/min、L2 10/min、L3 3/min | Redis 令牌桶（Lua 原子） |
| 用户 × 日 | `quota:tool:{toolCode}:u:{userId}:{yyyyMMdd}` | 1000/500/200/50 | 计数器（过期 25h） |
| 工具全局 | `rl:tool:{toolCode}:global` | 200/min | 令牌桶 |
| 会话 | `rl:session:{sessionId}` | 20 次工具调用/轮 | 计数器 |
| LLM 并发 | `sem:llm:global` | 8（可配） | Redis 信号量/本地 Semaphore |
| 发信 | `rl:smtp:{accountId}` | 20 封/分钟 | 令牌桶 |

**超限响应**：HTTP 429 + `Retry-After`（秒）+ `RECRUIT_TOOL_RATE_LIMITED`；对话中降级为文本提示「操作过于频繁，请稍后再试」，不中断会话。
**降级**：Redis 不可用时退化为本地 `Bucket4j` 单机限流（阈值减半），并告警。

### 8.7 沙箱与执行隔离

| 层 | P0（应用层沙箱） | P1（容器级沙箱） |
| --- | --- | --- |
| 线程隔离 | 独立线程池 `tool-executor`（core 8 / max 16 / queue 100），拒绝即 429 | 独立 Deployment + 资源配额 |
| 超时 | `Future.get(timeout)` + 中断；超时置 `FAILED` 并释放配额 | 容器超时强杀 |
| 数据边界 | 只读工具使用只读数据源（`readOnly=true` 事务）；写工具必须经领域服务状态机 | 独立 DB 账号 + 行级策略 |
| 网络 | 内部工具禁止外网；MCP 工具仅允许 `egressAllowlist` 域名 | 网络策略（NetworkPolicy）+ 出口代理 |
| 文件 | 仅允许对象存储临时路径，禁止任意路径读写 | 只读根文件系统 + 临时卷 |
| 结果 | 最大 64KB / 500 行，超出截断并标记 `truncated` | 同左 |
| 代码执行 | **不支持**动态脚本/SQL 透传 | 如需代码执行，独立沙箱 + 无网络 |

**明确不做**：P0 不开放「LLM 生成代码/任意 HTTP 请求」类工具；不提供通用 SQL 查询工具。

### 8.8 审计

**每次调用记录（`t_recruit_tool_invocation`）**

`toolCode/version/riskLevel/invokerId/paramsMasked/paramsHash/status/approverId/approvalTime/approvalComment/errorCode/elapsedMs/traceId/resultSummary/resultSize`

**审计事件（`t_recruit_audit_log`）**

| 事件类型 | 触发 | 关键字段 |
| --- | --- | --- |
| `TOOL_INVOKE` | 调用开始与结束（两次或一次合并） | 工具、风险、参数摘要、结果状态 |
| `TOOL_APPROVE` | 审批通过/驳回 | 审批人、意见、耗时 |
| `TOOL_PUBLISH` | 发布/下线 | 版本、变更摘要、操作人 |
| `TOOL_DENIED` | 权限/沙箱/限流拒绝 | 拒绝原因、策略命中项 |

**审计要求**：① 参数中的手机号/邮箱/身份证必须脱敏；② 结果只存摘要（前 500 字 + 结构字段），不存完整简历；③ `traceId` 与日志、链路追踪贯通；④ 保留 12 个月（P0），可配置。

### 8.9 高危操作拦截清单

| 编号 | 操作 | 拦截策略 | 返回 |
| --- | --- | --- | --- |
| G1 | 批量发信 > 20 封 | 强制 L3 + 双人审批 + 发送速率限制 | 待审批 |
| G2 | 删除候选人/简历/邮件 | 强制 L3 + 二次确认（输入对象名称） | 待审批 |
| G3 | 解除黑名单 | 强制 L3 + 理由必填 + 审计告警 | 待审批 |
| G4 | 导出审计/简历 > 1000 条 | 强制 L3 + 水印 + 7 天过期下载 | 待审批 |
| G5 | 跨部门/跨负责人数据访问 | 直接拒绝，不进入审批 | 403 |
| G6 | 非白名单域名发信 | 直接拒绝 | 403 |
| G7 | MCP 外部写操作 | 强制 L3 + 双人 + 结果人工核验 | 待审批 |
| G8 | 同一工具连续失败 5 次 | 熔断 10 分钟，工具置 `DEGRADED` | 429/503 |
| G9 | 会话内工具调用 > 20 次/轮 | 中断并提示拆分会话 | 429 |
| G10 | 审批人=发起人 | 直接拒绝 | 403 |

### 8.10 P0 内置工具清单

| # | toolCode | 名称 | 风险 | 绑定权限 | 超时 | 说明 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `recruit.mail.search` | 邮件检索 | L0 | `recruit:email:list` | 15s | 按关键词/时间/分类/岗位检索，最多 50 条 |
| 2 | `recruit.mail.detail` | 邮件详情 | L0 | `recruit:email:query` | 15s | 返回正文摘要 + 附件清单（不返回附件内容） |
| 3 | `recruit.resume.get` | 简历详情 | L0 | `recruit:resume:query` | 15s | 结构化字段 + 置信度 + 证据片段 |
| 4 | `recruit.candidate.search` | 候选人检索 | L0 | `recruit:resume:list` | 15s | 按岗位/技能/城市/状态检索 |
| 5 | `recruit.match.report` | 匹配报告 | L0 | `recruit:match:query` | 15s | 维度分、证据、风险、决策状态 |
| 6 | `recruit.match.run` | 发起匹配 | L1 | `recruit:match:run` | 90s | 异步执行，返回 taskId；单次 ≤ 20 份 |
| 7 | `recruit.invitation.createDraft` | 生成邀约草稿 | L1 | `recruit:invitation:draft` | 30s | 仅生成 DRAFT，不提交、不发送 |
| 8 | `recruit.invitation.submit` | 提交邀约审批 | L2 | `recruit:invitation:draft` | 30s | 草稿 → 待审批，需审批人确认 |
| 9 | `recruit.invitation.send` | 发送邀约 | L2 | `recruit:invitation:send` | 60s | 单封；发送前二次校验黑名单与重复 |
| 10 | `recruit.task.status` | 任务状态查询 | L0 | `recruit:task:list` | 10s | 返回进度与错误摘要 |

> P0 首批按 PRD 要求交付 8 个（1–8），9–10 为紧随其后的补充；所有工具默认不出现在「未知用户」的工具清单中。

---

## 9. MCP 服务设计（P1）

### 9.1 角色与拓扑

```mermaid
flowchart LR
    AGT[AgentOrchestrator] --> GOV[ToolGovernor]
    GOV --> REG[McpServerRegistry]
    REG -->|Streamable HTTP / SSE| S1[外部 MCP Server A]
    REG -->|Streamable HTTP| S2[外部 MCP Server B]
    REG -.P2.-> SRV[recruit-mcp-server<br/>对外暴露只读能力]
    SRV -.-> EXT[其他 Agent/客户端]
```

- **P1 仅实现 Client 角色**：接入企业内网 MCP Server（如知识库、日历、工单）。
- **P2 可提供 Server 角色**：把「邮件检索、匹配报告」等只读能力以 MCP 暴露给其他 Agent，默认关闭。

### 9.2 注册与发现

**注册流程**

```
① 运维填写：serverCode/名称/传输方式/endpoint/认证方式/超时/出口白名单
② 连通测试：initialize（协议版本、capabilities）
③ 工具发现：tools/list（分页）→ 落库 t_recruit_mcp_tool（schema_hash）
④ 人工授权：逐工具设定风险等级、可调用角色、是否允许写
⑤ 注册为 Agent 工具：生成 toolCode = mcp.<serverCode>.<toolName>，状态 PUBLISHED
```

**发现结果变更处理**

| 变更 | 处理 |
| --- | --- |
| 新增工具 | 状态 `DISCOVERED`，未授权不可见 |
| Schema 哈希变化 | 标记「待复核」，暂停该工具，通知 Agent 运维 |
| 工具消失 | 置 `REVOKED`，调用直接返回 `RECRUIT_TOOL_NOT_PUBLISHED` |
| 协议版本不兼容 | Server 置 `UNAVAILABLE`，记录协商结果 |

**设计理由**：远端工具不可信，必须「先发现、再人工授权、后可用」，避免供应链风险。
**替代方案**：启动时自动信任全部工具 → 接入快但无法防止恶意 Schema 变更。

### 9.3 认证与授权

| 认证方式 | 适用 | 存储 | 刷新 |
| --- | --- | --- | --- |
| `NONE` | 内网只读、无敏感数据 | — | — |
| `BEARER` | 内网服务 Token | AES-GCM 密文（`credential_enc`） | 手工轮换，双 Token 灰度 |
| `OAUTH2`（client credentials） | 企业统一授权 | 密文 + 过期时间 | 提前 5 分钟刷新，失败告警 |

**授权模型**

1. **Server 级**：状态 `ENABLED` 且健康 `UP` 才可调用。
2. **工具级**：`authorized='1'` 且 `status='AUTHORIZED'`。
3. **角色级**：工具可绑定 `allowedRoles` 与 `requiredPermission`。
4. **租户级**（P1）：`tenant_id` 匹配才可见。
5. **风险级**：写操作强制 L2/L3 审批；初次接入默认 L1，禁止默认 L3。

**SSRF 与出口控制**

- `endpoint` 必须为 `https`（内网允许 `http` 但需显式配置）。
- 解析后 IP 不得为回环/链路本地/云元数据地址（`127.0.0.0/8`、`169.254.0.0/16`、`::1`、`fc00::/7`）。
- 出口域名必须命中 `egress_allowlist`，且与注册时一致（变更需重新审批）。
- 跳转（3xx）不自动跟随，需显式允许。
- 响应大小上限 2MB，超时 30s，禁止流式无限读取。

### 9.4 工具、资源、提示词接入

| 能力 | MCP 方法 | 内部映射 | 使用约束 |
| --- | --- | --- | --- |
| 工具 | `tools/list`、`tools/call` | `t_recruit_mcp_tool` → `t_recruit_agent_tool` | 必须授权；参数 Schema 严格校验 |
| 资源 | `resources/list`、`resources/read` | 只读资源快照（P1 不落库，按需读取） | 仅允许白名单 URI；结果截断 + 脱敏 |
| 提示词 | `prompts/list`、`prompts/get` | `t_recruit_prompt_template`（来源标记 MCP） | 必须人工复核后才能启用；不允许直接覆盖本地 Prompt |

**命名空间**：`mcp.<serverCode>.<toolName>`，长度 ≤ 192；与内置工具（`recruit.*`）隔离，避免同名劫持。
**提示词安全**：MCP 返回的提示词视为「外部内容」，启用前需人工 diff 审核；运行时不得包含系统指令覆盖（防提示注入）。

### 9.5 多租户隔离

| 维度 | 隔离方式 |
| --- | --- |
| 注册 | `tenant_id` 必填；跨租户不可见 |
| 凭证 | 按租户独立加密，DEK 不同 |
| 配额 | 每租户独立 QPS/日配额/并发 |
| 日志 | 按租户分区查询，审计员仅见授权租户 |
| 工具可见性 | 租户级开关 + 角色级开关双重控制 |

### 9.6 调用链与日志

**日志字段**：`traceId/serverCode/toolName/riskLevel/invokerId/tenantId/status/elapsedMs/requestBytes/responseBytes/errorCode/approvalId`

**指标**

| 指标 | 类型 | 用途 |
| --- | --- | --- |
| `mcp_call_total{server,tool,status}` | Counter | 调用量与失败率 |
| `mcp_call_duration_seconds` | Histogram | P95/P99 延迟 |
| `mcp_server_health{server}` | Gauge | 健康状态 |
| `mcp_schema_changed_total{server}` | Counter | Schema 变更次数 |
| `mcp_egress_denied_total{server}` | Counter | 出口拦截次数（安全告警） |

**熔断**：连续 5 次失败或失败率 > 50%（1 分钟窗口）→ 熔断 60s；连续 3 次健康检查失败 → Server 置 `UNAVAILABLE`，对话中降级提示。

### 9.7 我方作为 MCP Server（P2，预留）

| 项 | 设计 |
| --- | --- |
| 端点 | `POST /recruit/mcp/rpc`（JSON-RPC 2.0，Streamable HTTP） |
| 认证 | OAuth2 Client Credentials（企业 IdP）或 mTLS |
| 暴露能力 | 仅只读工具：`mail.search`、`match.report`、`task.status`；资源：匹配报告快照 |
| 数据边界 | 按调用方 `client_id` 映射租户与数据范围；禁止写操作 |
| 限流 | 每 client 60 req/min，突发 20 |
| 审计 | 全量记录调用方、租户、工具、参数摘要 |
| 开关 | 默认关闭，需系统管理员 + 安全审批开启 |

### 9.8 P1 落地清单

1. `t_recruit_mcp_server` / `t_recruit_mcp_tool` 建表与 CRUD。
2. `McpTransport`（Streamable HTTP 优先，SSE 兼容）。
3. `initialize` 协议协商与 `tools/list` 分页。
4. 工具授权与风险等级配置页。
5. 调用日志、健康检查、熔断与告警。
6. 契约测试（Mock Server + 真实内网 Server 各一套）。

---

## 10. LLM 结构化解析与匹配设计

### 10.1 适配层与模型策略

| 能力 | 方法 | 关键参数 | 失败策略 |
| --- | --- | --- | --- |
| 结构化解析 | `chatJson(messages, schema)` | `temperature=0.1`、`max_tokens=4096`、`response_format=json_object` | 重试 1 次（修复提示）→ 规则兜底 → 人工 |
| 匹配评分 | `chatJson(messages, schema)` | `temperature=0.2`、`max_tokens=3072` | 重试 1 次 → 规则评分（`degraded=1`） |
| 邀约润色 | `chat(messages)` | `temperature=0.5`、`max_tokens=800` | 直接使用模板原文 |
| 对话规划 | `chatJson(messages, toolSchema)` | `temperature=0.2`、工具选择 | 无工具可用时纯文本回答 |

**统一约束**：单次超时 60s（对话 30s）；单请求输入 ≤ 24k tokens（超长简历分段摘要）；记录 `model/promptVersion/tokenUsage/elapsedMs`；禁止在 Prompt 中拼接未脱敏的手机号/邮箱（用占位符映射）。

### 10.2 Prompt 模板管理与版本

| 字段 | 说明 |
| --- | --- |
| `template_code` | `RESUME_PARSE` / `MATCH_SCORE` / `INVITE_DRAFT` / `CHAT_PLAN` |
| `version` | 语义化版本，发布后不可修改 |
| `system_prompt` | 角色、边界、禁止事项（不得编造、不得输出 PII） |
| `user_prompt` | 变量占位符 `${resumeText}`、`${jdText}`、`${jobTitle}` |
| `output_schema` | JSON Schema，与解析器共用 |
| `ab_weight` | 灰度权重（0–100），支持双版本并行 |
| `status` | `DRAFT/ACTIVE/ARCHIVED` |

**发布规则**：新版本先在测试集回归（10.9），通过后以 10% 流量灰度 24h，关键指标不劣化再全量。

**设计理由**：Prompt 是核心资产，必须版本化、可回滚、可对比，不能硬编码在代码里。
**替代方案**：Prompt 存配置中心（如 Nacos）→ 改动快但缺少结构化字段与灰度语义，仍需库表承载。

### 10.3 简历解析 Schema

```json
{
  "type": "object",
  "additionalProperties": false,
  "required": ["name", "confidence"],
  "properties": {
    "name": { "type": "string", "maxLength": 64 },
    "phone": { "type": "string", "pattern": "^[0-9+\\-() ]{6,32}$" },
    "email": { "type": "string", "format": "email" },
    "city": { "type": "string", "maxLength": 64 },
    "jobIntention": { "type": "string", "maxLength": 255 },
    "yearsOfExperience": { "type": "number", "minimum": 0, "maximum": 50 },
    "highestDegree": { "type": "string", "enum": ["HIGH_SCHOOL", "ASSOCIATE", "BACHELOR", "MASTER", "PHD", "UNKNOWN"] },
    "education": {
      "type": "array", "maxItems": 10,
      "items": {
        "type": "object", "additionalProperties": false,
        "required": ["school"],
        "properties": {
          "school": { "type": "string" }, "major": { "type": "string" },
          "degree": { "type": "string" }, "startDate": { "type": "string" }, "endDate": { "type": "string" }
        }
      }
    },
    "work": {
      "type": "array", "maxItems": 20,
      "items": {
        "type": "object", "additionalProperties": false,
        "required": ["company"],
        "properties": {
          "company": { "type": "string" }, "title": { "type": "string" },
          "startDate": { "type": "string" }, "endDate": { "type": "string" },
          "description": { "type": "string", "maxLength": 1000 }
        }
      }
    },
    "projects": { "type": "array", "maxItems": 10, "items": { "type": "object" } },
    "skills": { "type": "array", "maxItems": 50, "items": { "type": "string", "maxLength": 64 } },
    "certificates": { "type": "array", "maxItems": 20, "items": { "type": "string" } },
    "expectedSalary": { "type": "string", "maxLength": 64 },
    "confidence": {
      "type": "object",
      "additionalProperties": { "type": "number", "minimum": 0, "maximum": 1 }
    },
    "evidence": {
      "type": "object",
      "additionalProperties": { "type": "string", "maxLength": 300 }
    }
  }
}
```

**业务校验（Schema 之外）**

| 校验项 | 规则 | 失败处理 |
| --- | --- | --- |
| 手机号 | 中国大陆 11 位或国际格式 | 置空 + 置信度 0 + 待人工 |
| 邮箱 | RFC 5322 简化校验 | 置空 + 待人工 |
| 时间区间 | `start <= end`，年份 1970–当前 | 修正或置空 |
| 工作年限 | 与工作经历累计偏差 ≤ 3 年 | 以显式字段为准，标记 `inconsistent` |
| 姓名 | 非空、长度 2–32、不含邮箱/手机号 | 待人工 |
| 证据 | 每个关键字段必须能定位原文（可选） | 无证据字段置信度 × 0.8 |

### 10.4 校验、重试与降级

```mermaid
flowchart TB
    A[简历文本] --> B[脱敏 + 截断/分段]
    B --> C[LLM 解析（JSON 模式）]
    C --> D{JSON 可解析?}
    D -- 否 --> E[修复提示：附错误位置，重试 1 次]
    E --> D
    D -- 是 --> F{Schema 校验通过?}
    F -- 否 --> E
    F -- 是 --> G{业务规则校验}
    G -- 通过 --> H[落库：简历版本 + 置信度 + 证据]
    G -- 部分失败 --> I[字段置空/标记，进入人工复核]
    D -- 连续失败 --> J[规则提取兜底<br/>正则：手机号/邮箱/姓名/学校]
    J --> K[人工补录入口]
```

| 失败类型 | 重试 | 兜底 | 用户可见 |
| --- | --- | --- | --- |
| 超时 | 2 次（退避 2s/5s） | 保留原文 + 人工补录 | 「解析超时，可重试或手动录入」 |
| JSON 非法 | 1 次（修复提示） | 规则提取 | 「部分字段需人工确认」 |
| Schema 不通过 | 1 次 | 规则提取 + 人工 | 同上 |
| 模型不可用 | 0（熔断） | 规则提取 | 「AI 暂不可用」降级标识 |
| 文本超长 | 分段摘要后解析 | 取前 N 段 + 人工 | 「简历过长，已解析主要部分」 |

### 10.5 匹配评分设计

**阶段一：硬门槛（规则，不调用 LLM）**

| 门槛 | 规则 | 不通过处理 |
| --- | --- | --- |
| 学历 | `candidate.highest_degree >= setting.degree_required` | `REJECT`，原因 `DEGREE_NOT_MATCH` |
| 年限 | `years_of_experience >= setting.min_years` | `REJECT`，原因 `YEARS_NOT_ENOUGH` |
| 城市 | 城市匹配或接受远程 | `HOLD`，原因 `CITY_MISMATCH` |
| 必备技能 | 必备技能命中率 < 50% | `REJECT`，原因 `MUST_SKILL_MISSING` |

**阶段二：LLM 维度评分**

| 维度 | 权重（默认） | 评分要点 | 证据要求 |
| --- | --- | --- | --- |
| 技能匹配 `SKILL` | 0.35 | 技术栈/工具/领域经验覆盖度 | ≥ 2 条原文片段 |
| 经验匹配 `EXPERIENCE` | 0.30 | 年限、职责层级、行业相关性 | ≥ 1 条 |
| 学历匹配 `EDUCATION` | 0.15 | 学历/专业/院校 | ≥ 1 条 |
| 项目匹配 `PROJECT` | 0.10 | 项目复杂度、规模、角色 | ≥ 1 条 |
| 稳定性 `STABILITY` | 0.10 | 平均在职时长、跳槽频率 | ≥ 1 条 |

**总分计算**

```
rawScore = Σ(dimensionScore_i × weight_i) / Σ(有效维度权重)
证据不足的维度不计分，并按剩余权重归一（避免「无证据也高分」）
最终分 = round(rawScore, 1)，范围 0–100
```

**结论映射**（阈值来自 `t_recruit_jd_setting`，默认 80/60）

| 总分 | 结论 | 说明 |
| --- | --- | --- |
| ≥ 80 | `RECOMMEND` | 推荐推进，可发起邀约草稿 |
| 60–79 | `HOLD` | 待定，需人工判断 |
| < 60 | `REJECT` | 不推荐（AI 建议，非终态） |

**稳定性措施**：`temperature=0.2`；同一 `input_hash` 24 小时内复用；同一简历连续两次评分差异 > 15 分时标记 `unstable` 并提示人工复核。

### 10.6 评分解释与幻觉控制

| 控制点 | 措施 |
| --- | --- |
| 证据可定位 | 每条证据必须能在简历原文/JD 原文中 `indexOf` 命中，否则丢弃该证据 |
| 禁止推断 | Prompt 明确「未提及即未知，不得补全」；缺失字段输出 `null` |
| 分数与证据绑定 | 维度分必须附至少一条证据；无证据维度不计分 |
| 结论与分数一致 | 若模型结论与分数区间冲突，以分数为准并记录 `conclusionAdjusted=true` |
| 解释可读 | 输出 2–4 条优势 + 1–3 条风险，禁止空泛表述（如「综合素质好」） |
| 免责声明 | 报告页固定展示「AI 结论仅供参考，最终以人工决策为准」 |

**替代方案**：两阶段「先抽取结构化事实 + 规则打分」→ 更稳定可控，但对软性匹配（潜力、领域迁移）表达不足；P1 可作为 `degraded` 模式补充。

### 10.7 人工复核与反馈闭环

| 环节 | 设计 |
| --- | --- |
| 解析复核 | 置信度 < 0.45 的字段高亮；HR 修正后生成 `MANUAL` 版本 |
| 匹配复核 | 所有 `HOLD/REJECT` 必须人工确认；`RECOMMEND` 可直接进入邀约草稿 |
| 覆盖记录 | `override_flag=1` + `decision_reason` 必填（≥ 10 字）+ 审计 |
| 反馈指标 | 采纳率 = 人工决策与 AI 一致数 / 已决策总数；按岗位/模型/Prompt 版本分组 |
| 阈值调优 | 每月基于采纳率与误拒率调整 `recommend_score/hold_score`（需招聘管理员审批） |

### 10.8 缓存、成本与并发

| 项 | 策略 |
| --- | --- |
| 解析缓存 | `file_hash + prompt_version` 命中且 `parse_status=SUCCESS` → 复用（24h） |
| 匹配缓存 | `resume_id + job_id + jd_version + input_hash` → 复用（24h），`force=true` 跳过 |
| Token 预算 | 单次解析 ≤ 6k 输入；单次匹配 ≤ 8k 输入；超长先摘要 |
| 并发 | 全局信号量 8；解析队列 4 并发、匹配 4 并发（可配） |
| 成本监控 | 按场景/模型统计 token 与费用，日环比 > 50% 告警 |
| 限流 | 供应商 429 时指数退避（1s/2s/4s），连续 3 次熔断 60s |

### 10.9 回归与灰度

| 测试集 | 规模 | 指标 | 通过标准 |
| --- | --- | --- | --- |
| 简历解析集 | 200 份（含 PDF/DOC/DOCX/正文） | 字段准确率、Schema 通过率 | 姓名/邮箱/手机 ≥ 95%，整体字段 ≥ 85% |
| 匹配评分集 | 100 组（简历 × JD，含人工标注） | 与人工结论一致率、分数 MAE | 一致率 ≥ 75%，MAE ≤ 10 |
| 幻觉检查集 | 50 份「信息缺失」简历 | 编造字段数 | 0 |
| 分类集 | 300 封邮件 | 准确率/召回率 | 准确率 ≥ 90%，召回 ≥ 85% |

**灰度流程**：新 Prompt/模型 → 离线回归 → 10% 流量（按 `hash(userId) % 100 < 10`）→ 观察 24h → 50% → 全量；任一关键指标下降 > 5% 自动回滚。

---

## 11. 邮件与日历集成

### 11.1 IMAP 收信设计

| 项 | 设计 | 理由 |
| --- | --- | --- |
| 连接方式 | IMAP over SSL（993），`mail.imaps.*`；超时：连接 10s、读 30s | 企业邮箱普遍支持，TLS 保障传输安全 |
| 打开模式 | `Folder.open(READ_ONLY)` | 只读同步，绝不回写/删除服务器邮件（C5） |
| 同步范围 | 默认仅 `INBOX`，可配置招聘专用文件夹；支持发件人/主题排除规则 | 最小采集原则 |
| 增量策略 | 记录 `lastUid` + `uidValidity`；每次拉取 `UID > lastUid` | 避免全量扫描，降低邮箱压力 |
| UIDVALIDITY 变化 | 重置游标并按 `message_id` 去重重扫最近 30 天 | 服务端重建索引时避免漏信/重复 |
| 批量 | 每次 100 封，逐批提交事务并推进游标 | 中断可恢复，内存占用可控 |
| 并发 | 账户级串行（Redis 锁），账户间并行 4 | 避免同一账户并发导致游标错乱 |
| 编码 | 统一转 UTF-8；主题使用 `MimeUtility.decodeText`，异常时回退原文 | 中文邮件编码混乱常见 |
| 正文 | 优先 `text/plain`，否则 HTML 经 jsoup 白名单清洗 | 防 XSS 与脚本注入 |
| 去重 | `(account_id, message_id)` 唯一；附件 `sha256` 去重 | 幂等重入 |
| 限流 | 单账户 1 次/5 分钟；错误退避 1/5/15 分钟 | 尊重邮箱服务商限流 |
| 失败隔离 | 单账户失败不影响其他账户；连续 3 次认证失败置 `AUTH_FAILED` | 局部故障不扩散 |

**Provider 适配差异（假设）**

| 服务商 | 主机示例 | 注意事项 |
| --- | --- | --- |
| 腾讯企业邮 | `imap.exmail.qq.com:993` | 需开启 IMAP 并使用「客户端专用密码」 |
| 阿里云企业邮 | `imap.qiye.aliyun.com:993` | 支持授权码；部分账号限制并发 |
| Exchange（IMAP） | 企业自建域名 | 需确认 IMAP 已启用；OAuth2 优先（P1） |
| 163/126 | `imap.163.com:993` | 需开启 IMAP 并使用授权码；频率限制严格 |

**【待确认】SD-Q05**：是否需要支持 Exchange EWS/Graph 作为 P0 备选。

### 11.2 附件处理

```
MIME 解析 → 大小校验（单文件 ≤ 20MB，单邮件总量 ≤ 50MB）
  → Tika 真实类型探测（防扩展名伪装）
  → 允许类型校验（pdf/doc/docx/图片[P1]）
  → sha256 计算（同邮件内去重）
  → 病毒扫描钩子（P0 预留接口，默认放行并记录）
  → 上传 MinIO（私有桶，路径 cipher/{yyyyMM}/{sha256}.{ext}）
  → 元数据入库（parse_status=PENDING）
  → 文本提取（PDFBox/POI）→ 投递解析队列
```

| 场景 | 处理 |
| --- | --- |
| 超大附件 | 跳过附件，邮件保留，标记 `ATTACHMENT_INVALID`，提示人工上传 |
| 类型不在白名单 | 不解析，仅保存元数据（可按配置禁存） |
| 加密 PDF | 提取失败 → `FAILED`，提示人工处理 |
| 压缩包 | P0 不解压（防 ZIP 炸弹），仅提示 |
| 图片简历 | P1 OCR；P0 标记 `SKIPPED` + 人工补录 |

### 11.3 SMTP 发信设计

| 项 | 设计 |
| --- | --- |
| 客户端 | Spring `JavaMailSenderImpl`，按账户动态构建（连接池按账户缓存） |
| 安全 | STARTTLS（587）或 SSL（465），强制校验证书；禁止明文 |
| 超时 | 连接 10s、读 20s、写 20s |
| 发件人 | 与授权账户一致；`From` 显示名可配；`Reply-To` 默认同账户 |
| 邮件头 | 设置 `Message-ID`（自有域名 + UUID）、`Date`、`List-Unsubscribe`（P1）、`X-Recruit-Invitation` |
| 正文 | HTML + 纯文本双版本（multipart/alternative），HTML 由模板渲染并清洗 |
| 附件 | ICS（`text/calendar; method=REQUEST`），P1 支持简历附件回传 |
| 速率 | 单账户 20 封/分钟；全局 60 封/分钟（可配） |
| 重试 | 1/5/15 分钟，最多 3 次；仅对 4xx/超时重试，5xx 永久失败转人工 |
| 退信 | 解析 DSN 退信邮件，更新 `BOUNCED`，连续 2 次硬退信入黑名单 |
| 送达率 | SPF/DKIM/DMARC 由运维在发信域名配置；建议独立招聘子域（【待确认】SD-Q06） |

**发送前置校验（顺序固定）**

1. 邀约状态 ∈ {`APPROVED`}；
2. 收件人邮箱格式合法且域名在允许范围；
3. 未命中黑名单；
4. 同候选人 + 同岗位 7 天内无已发送邀约（除非管理员强制 + 理由）；
5. 模板变量完整、正文非空；
6. 发件账户状态 `ENABLED` 且未触发限流。

**幂等**：以 `invitationId` 为发送幂等键；`SENDING` 状态超 10 分钟未回写视为未知，补偿任务查询 SMTP 日志或置 `FAILED` 待人工确认。

### 11.4 退订与黑名单

| 入口 | 机制 |
| --- | --- |
| 邮件退订链接 | 每封邀约生成 `unsubscribe_token`（随机 32 字节 + HMAC），链接 `GET /recruit/public/unsubscribe?token=...` |
| 回复关键词 | 回复扫描识别「退订/不感兴趣/unsubscribe」等关键词（可配） |
| 硬退信 | DSN 解析（`5.x.x` 永久失败）自动加入 |
| 人工加入 | HR/管理员手动加入，需理由 |
| 生效范围 | 邮箱哈希 + 手机号哈希；发送前强校验 |
| 解除 | 仅招聘管理员/系统管理员，需理由 + 审计 + 二次确认 |

**设计理由**：退订必须「一键可达、立即生效」，既是合规要求，也保护发信域名信誉。
**替代方案**：仅依赖回复人工处理 → 时效差、易漏，且不合规。

### 11.5 日历与会议

**P0：ICS 附件**

| 字段 | 取值 |
| --- | --- |
| `UID` | `invitation-{invitationId}@{domain}`（稳定，改期不变） |
| `SEQUENCE` | 首次 0，每次改期 +1 |
| `METHOD` | `REQUEST`（新建/改期）、`CANCEL`（取消） |
| `DTSTART/DTEND` | 带时区（`Asia/Shanghai`），格式 `yyyyMMdd'T'HHmmss` |
| `SUMMARY` | `面试邀请：{jobTitle} - {candidateName}` |
| `LOCATION` | 现场地址或会议链接 |
| `ORGANIZER` | 发件邮箱 |
| `ATTENDEE` | 候选人邮箱（`RSVP=TRUE`） |
| `DESCRIPTION` | 面试方式、联系人、退订说明 |

**P1：双向日历**

| 系统 | 方式 | 能力 |
| --- | --- | --- |
| Microsoft 365 | Graph `calendars.ReadWrite` | 创建/更新/取消事件，查询忙闲 |
| Google | Calendar API | 同上 |
| 飞书 | 开放平台日历 API | 同上 |
| CalDAV | 通用协议 | 兼容自建 Exchange/Zimbra |

**约束**：双向同步必须处理「候选人在外部日历改期」的冲突（以 `SEQUENCE` + `LAST-MODIFIED` 为准），P1 设计独立同步任务与冲突告警。

### 11.6 回复与退信扫描

| 项 | 设计 |
| --- | --- |
| 频率 | 每 10 分钟（可配） |
| 匹配 | 优先 `In-Reply-To/References` 匹配 `smtp_message_id`；其次 `unsubscribe_token`；最后「发件人 + 主题前缀」 |
| 状态流转 | 匹配成功 → `REPLIED` + `reply_time`；退信 → `BOUNCED`；退订 → `UNSUBSCRIBED` + 黑名单 |
| 误判保护 | 仅处理发件人为候选人邮箱或 DSN 系统地址的邮件；不确定时进人工队列 |
| 幂等 | `(account_id, message_id)` 去重 |

### 11.7 送达率与合规

1. 发信域名独立子域 + SPF/DKIM/DMARC（运维配置，**待确认** SD-Q06）。
2. 控制发送速率，避免突发；批量发送必须审批并限速。
3. 每封邀约包含退订入口与「为何收到此邮件」说明。
4. 禁止向黑名单、硬退信地址再次发送。
5. 发信内容不得包含虚假信息；面试时间/地点必须由人工确认。

---

## 12. 安全与合规

### 12.1 凭据与密钥管理

| 对象 | 保护方式 | 轮换 |
| --- | --- | --- |
| 邮箱授权码/Token | 信封加密：每条记录随机 DEK（AES-256-GCM），DEK 由 KEK 加密；KEK 来自环境变量/KMS，不入库 | KEK 每年轮换；DEK 随记录更新 |
| MCP 凭证 | 同上，独立 DEK | 支持双 Token 灰度 |
| JWT 签名密钥 | RS256 私钥存 KMS/环境变量，公钥可分发 | 每年或泄露时轮换，支持 `kid` 多钥并存 |
| 数据库/Redis 密码 | 环境变量/Secret Manager，禁止写入代码与配置表 | 90 天 |
| LLM API Key | 环境变量/密钥服务；配置表仅存引用名 | 90 天 |
| 日志中的敏感值 | 统一脱敏器（手机号/邮箱/身份证/授权码/Token） | — |

**加密实现要点**：`CryptoService.encrypt(plain, aad)` 使用 `recordId` 作为 AAD，防止密文被跨记录搬运；解密失败记录告警并返回明确错误，不静默降级。

### 12.2 认证、授权与最小权限

| 控制 | 设计 |
| --- | --- |
| 密码 | BCrypt（cost 10+）；长度 ≥ 10，含大小写/数字/符号；连续 5 次失败锁定 15 分钟 |
| 登录 | JWT（access 30min / refresh 7d）；refresh 轮换 + 复用检测 |
| 会话 | 支持管理员强制下线；Redis 维护 `jti` 黑名单 |
| MFA | P1（TOTP）；系统管理员与 L3 审批人建议强制 |
| 数据权限 | 服务层统一 `DataScope`，默认最小（SELF） |
| 数据库账号 | 应用账号仅 DML；DDL 由 Flyway 专用账号执行；报表/工具只读账号 |
| 管理接口 | `/recruit/iam/**` 与 `/recruit/config/**` 仅系统管理员；操作全审计 |
| 默认拒绝 | 未声明权限的接口默认拒绝（白名单机制） |

### 12.3 审计

| 事件类别 | 覆盖操作 |
| --- | --- |
| 邮箱 | 授权、重新授权、停用、解绑、同步触发 |
| 邮件 | 详情查看、附件下载、人工改判 |
| 简历 | 查看原文、下载附件、修改字段、确认、合并/拆分、删除 |
| 匹配 | 发起、重算、人工决策、覆盖 AI 结论 |
| 邀约 | 草稿、提交、审批、发送、重试、取消、黑名单变更 |
| Agent | 工具注册/发布/下线、调用、审批、拒绝、限流/沙箱拦截 |
| MCP | Server 注册/修改/发现/授权、调用 |
| 系统 | 用户/角色/权限变更、配置修改、导出、登录失败 |

**审计完整性**：只追加；应用账号无 `UPDATE/DELETE` 权限；P1 增加哈希链（`prev_hash`）防篡改；导出文件水印（操作人 + 时间 + 用途）且 7 天过期。
**审计查询**：按事件类型/操作人/对象/时间范围；审计员只读；导出需管理员审批（`recruit:audit:export`）。

### 12.4 隐私与脱敏

| 数据 | 存储 | 展示 | 明文访问 |
| --- | --- | --- | --- |
| 手机号 | 密文 + 哈希（去重） | `138****1234` | 需 `recruit:resume:query` + 查看明文接口（审计） |
| 邮箱 | 密文 + 哈希 | `a***@x.com` | 同上 |
| 简历原文 | 加密存储/受限桶 | 默认不展示全文 | 单独权限 + 审计 |
| 邮件正文 | 明文（业务必需） | 列表不展示 | 详情页按权限 |
| LLM 输入 | 脱敏后传输 | — | 手机号/邮箱替换为占位符，回填在本地完成 |
| 日志 | 脱敏 | — | 禁止输出请求体原文 |

**原则**：能脱敏就不传明文；必须传明文时最小化字段并记录用途。

### 12.5 数据保留与删除

沿用 5.7：到期由 `RETENTION_PURGE` 任务分批处理；删除前生成清单并写审计；候选人行使删除权时，7 个工作日内完成（可配置），并保留最小审计记录（不含 PII）。

### 12.6 合规要求（默认口径，待法务确认）

| 要求 | 设计响应 |
| --- | --- |
| 个人信息保护法（告知-同意） | 首次授权展示隐私说明，记录同意版本/时间/IP；简历来源与用途可追溯 |
| 最小必要 | 仅采集招聘文件夹；仅解析必要字段；LLM 输入脱敏 |
| 数据出境 | 默认使用境内 LLM；如需出境需单独评估（Q-04） |
| 等保 2.0（二级/三级） | 身份鉴别、访问控制、审计、入侵防范、数据备份；具体级别**待确认** |
| 反歧视与公平 | AI 不输出性别/年龄/婚育等敏感维度评分；不自动淘汰 |
| 邮件通信合规 | 只读同步、退订可达、发信频控、域名认证 |
| 审计留存 | 36 个月（Q-12） |

### 12.7 应用安全

| 风险 | 防护 |
| --- | --- |
| SQL 注入 | 参数化查询；禁止字符串拼接；工具禁止 SQL 透传 |
| XSS | 邮件 HTML 经 jsoup 白名单清洗；前端统一转义；CSP 头 |
| SSRF | MCP endpoint 白名单 + 内网地址拦截 + 不跟随跳转 |
| CSRF | JWT + 自定义头 + SameSite Cookie（如需） |
| 越权 | 每次请求校验功能权限 + 数据权限；对象级校验（IDOR） |
| 文件上传 | 类型/大小校验 + 随机文件名 + 私有桶 + 签名 URL |
| 反序列化 | 禁用 Java 原生反序列化；JSON 白名单 |
| 提示注入 | 简历/邮件内容视为不可信输入；系统提示与用户内容分隔；工具调用需策略校验 |
| 暴力破解 | 登录限流 + 锁定 + 验证码（P1） |
| 密钥泄露 | 密钥不入库、不写日志；启动时校验配置完整性 |

### 12.8 安全测试与应急

1. 上线前：依赖漏洞扫描（SCA）、镜像扫描、SAST、权限矩阵负向测试。
2. 每季度：越权与注入专项渗透测试。
3. 应急：密钥泄露 → 立即轮换 KEK/API Key + 失效全部会话；邮箱凭证泄露 → 停用账户 + 通知归属人；工具被滥用 → 下线工具 + 冻结调用方 + 审计追溯。

---

## 13. 可观测性与运维

### 13.1 日志规范

| 项 | 规范 |
| --- | --- |
| 格式 | JSON：`timestamp/level/logger/traceId/spanId/userId/module/action/message/elapsedMs/errorCode` |
| 级别 | ERROR（需处理）、WARN（可恢复异常）、INFO（关键业务节点）、DEBUG（仅测试） |
| 采样 | 正常请求 10%；错误 100% |
| 脱敏 | 手机号/邮箱/授权码/Token 统一 `***`；禁止打印请求体全文 |
| 保留 | 在线 30 天；归档 180 天 |
| 关联 | 与 `traceId`、`taskId`、`invocationId` 贯通 |

### 13.2 指标体系

**技术指标**

| 指标 | 类型 | 告警阈值 |
| --- | --- | --- |
| HTTP 5xx 比例 | Gauge | > 1%（5 分钟） |
| 接口 P95 延迟 | Histogram | > 1s（查询）/ > 3s（提交） |
| 数据库连接池使用率 | Gauge | > 85% 持续 5 分钟 |
| Redis 命中率 | Gauge | < 80% |
| MQ 堆积 | Gauge | > 1,000 条 |
| LLM 错误率 | Gauge | > 10%（5 分钟） |
| LLM P95 延迟 | Histogram | > 30s |
| 任务失败率 | Gauge | > 5%（1 小时） |

**业务指标**

| 指标 | 计算 | 告警/关注 |
| --- | --- | --- |
| 同步成功率 | 成功账户数 / 启用账户数 | < 95% 告警 |
| 单账户同步滞后 | now - last_sync_time | > 30 分钟告警 |
| 分类待复核积压 | `NEED_REVIEW` 数量 | > 100 提醒 |
| 解析成功率 | `SUCCESS / (SUCCESS+FAILED)` | < 90% 告警 |
| 匹配降级率 | `degraded=1 / 总数` | > 20% 告警 |
| 邀约发送成功率 | `SENT / (SENT+FAILED)` | < 98% 告警 |
| 退信率 | `BOUNCED / SENT` | > 5% 告警 |
| 审批平均时长 | AVG(approval_time - create_time) | > 8 小时提醒 |
| 工具拒绝率 | `DENIED / 调用总数` | > 10% 关注（可能配置错误） |
| LLM 日 token 成本 | 按场景汇总 | 日环比 > 50% 告警 |

### 13.3 链路追踪

- 使用 OpenTelemetry 自动埋点（HTTP、JDBC、Redis、RabbitMQ）+ 手动埋点（LLM 调用、邮件发送、工具执行）。
- `traceId` 在 HTTP 响应、日志、审计、任务记录中一致；跨 MQ 通过消息头传递。
- 关键 Span：`mail.sync`、`mail.classify`、`resume.parse`、`match.score`、`invitation.send`、`tool.invoke`、`mcp.call`。
- 追踪采样：正常 10%，错误 100%，调试模式可临时全量。

### 13.4 告警配置

| 告警 | 条件 | 级别 | 处置 |
| --- | --- | --- | --- |
| 服务不可用 | 健康检查连续 3 次失败 | P1 | 重启/切流 |
| 邮箱认证失效 | `AUTH_FAILED` 账户 > 0 | P2 | 通知归属人重新授权 |
| 同步长时间未完成 | 任务 RUNNING > 30 分钟 | P2 | 检查邮箱限流/网络 |
| MQ 堆积 | > 1,000 且持续 5 分钟 | P2 | 扩容消费者/检查下游 |
| LLM 熔断 | 熔断器打开 | P2 | 检查供应商状态，确认降级生效 |
| 发信失败率突增 | > 10%（10 分钟） | P1 | 暂停发送，检查 SMTP/域名信誉 |
| 审计写入失败 | 连续 5 次 | P1 | 立即排查（合规风险） |
| 高危工具调用 | L3 调用发生 | P3（通知） | 安全值班知悉 |
| 出口拦截 | `mcp_egress_denied_total` 增长 | P2 | 排查是否 SSRF/配置错误 |

### 13.5 任务监控与对账

| 项 | 设计 |
| --- | --- |
| 卡死任务 | RUNNING 超过阈值（同步 30min、解析 5min、匹配 5min、发信 10min）→ 自动置 `FAILED` 并告警 |
| 死信队列 | 每个业务队列配置 DLQ；每日巡检并支持一键重放 |
| 每日对账 | 邮件数 vs 同步游标；简历版本 vs 附件；邀约状态 vs 发送日志 |
| 数据一致性 | 邮件已解析但无简历、简历无候选人、匹配无决策等异常生成对账报表 |
| 运维入口 | 任务中心支持按 traceId 搜索、重试、取消、查看原始错误 |

### 13.6 常见故障处置

| 现象 | 排查顺序 | 处置 |
| --- | --- | --- |
| 邮件不同步 | 账户状态 → IMAP 连通性 → 密码/授权码 → 服务商限流 | 重新授权/调整同步频率 |
| 简历解析大量失败 | 模型可用性 → JSON 校验错误分布 → 文件类型分布 | 切换模型/回滚 Prompt/转人工 |
| 匹配分数异常 | Prompt 版本 → 证据命中率 → 模型变更 | 回滚 Prompt/重算 |
| 发信失败 | SMTP 认证 → 域名信誉 → 收件人退信 → 限流 | 暂停发送/更换账户/清理黑名单 |
| 工具调用被大量拒绝 | 权限配置 → 数据范围 → 沙箱策略 | 修正配置/更新策略 |

---

## 14. 部署与扩展

### 14.1 环境划分

| 环境 | 用途 | 数据来源 | LLM | 邮箱 | 规格（假设） |
| --- | --- | --- | --- | --- | --- |
| `dev` | 本地开发 | 种子数据 + 造数脚本 | 录制回放 / 沙盒 Key | GreenMail 内置 | Docker Compose 单机 |
| `test` | CI 自动化 | Testcontainers 临时库 | 录制回放（不真实调用） | GreenMail | 流水线临时容器 |
| `staging` | 预发验收 | 生产脱敏样本（脚本脱敏） | 真实模型小配额 | 专用测试邮箱 | 与生产同构，1/4 规格 |
| `prod` | 生产 | 真实 | 真实模型 + 配额闸门 | 企业招聘邮箱 | 见 14.3 |

**隔离规则（强制）**

| 资源 | 命名规则 | 说明 |
| --- | --- | --- |
| 数据库 | `recruit_agent_{env}` | 独立实例或独立库，禁止跨环境连接 |
| Redis | `db` 按环境分配 + Key 前缀 `recruit:{env}:` | 防止误读他环境缓存 |
| MinIO | Bucket `recruit-{env}` | 预发与生产物理隔离 |
| RabbitMQ | vhost `/recruit-{env}` | 队列同名但 vhost 隔离 |
| 密钥 | 按环境独立签发 | 禁止跨环境复用 LLM Key、邮件授权码、JWT 密钥 |

**设计理由**：三态环境（dev/test 可随建随毁）+ 预发与生产同构，能在不接触真实简历的前提下完成端到端验收。
**替代方案**：只保留 dev/prod 两套 → 成本低，但 LLM 与邮箱类变更无法安全预演，不推荐。

### 14.2 配置管理

**三层配置模型**

| 层 | 存放位置 | 内容示例 | 变更方式 | 生效方式 |
| --- | --- | --- | --- | --- |
| 启动配置 | 环境变量 / 配置中心（P1） | `DB_URL`、`REDIS_HOST`、`LLM_API_KEY`、`MAIL_CRED_KEY`、`JWT_SECRET`、`MINIO_*` | 运维变更单 + 重启/滚动 | 重启生效 |
| 业务配置 | `t_recruit_config` | 分类阈值、评分权重、重试次数、限流配额、保留期 | 管理后台（`recruit:config:edit`） | 定时刷新（默认 30s，本地缓存） |
| Prompt 配置 | `t_recruit_prompt_template` | 解析/匹配/邀约/对话模板与版本 | 管理后台发布（灰度权重） | 发布即生效，可秒级回滚 |

**优先级**：环境变量 > `t_recruit_config` > `application-{profile}.yml` 默认值。

**约定**

1. 密钥类配置一律 `t_recruit_config.secret='1'` 且**只存引用名**（如 `llm.api-key`），实际值由环境注入；数据库不落明文。
2. 配置变更写 `t_recruit_audit_log`（`CONFIG_UPDATE`），记录变更前后值（脱敏）。
3. 高风险配置（发信开关、批量上限、审批策略、模型切换）需二次确认。
4. 每个配置项必须有默认值与取值范围校验，非法值拒绝保存（防止误配导致全量停摆）。

**设计理由**：业务阈值调整频率远高于发布频率，入库可免发布；密钥不入库满足合规。
**替代方案**：Spring Cloud Config / Nacos 统一配置中心 → 实例数 > 6 或需要多环境集中管控时引入（P1），当前用环境变量 + DB 两段式更轻。

### 14.3 部署单元与启动顺序

**同一镜像、两种角色（Spring Profile 区分）**

| 进程角色 | Profile | 职责 | P0 实例数 | 扩展方式 | 关键依赖 |
| --- | --- | --- | --- | --- | --- |
| `recruit-api` | `api` | REST、SSE、鉴权、审计切面；不跑定时任务 | 2 | 无状态水平扩展 | MySQL/Redis/MinIO/MQ |
| `recruit-worker` | `worker` | Quartz 调度、MQ 消费、补偿与对账 | 2（1 主 1 备） | 竞争消费 + 分片 | MySQL/Redis/MinIO/MQ/LLM/MCP |
| `recruit-web` | — | Nginx 托管前端静态资源 + 反向代理 | 2 | 水平扩展 | `recruit-api` |

**启动顺序**：基础设施（MySQL → Redis → MinIO → RabbitMQ）→ `recruit-api`（首次启动执行 Flyway 迁移）→ `recruit-worker` → 前端。`worker` 通过 `ShedLock` 保证同一调度任务全局单活，避免主备双跑。

**健康检查**

| 探针 | 路径 | 判定 |
| --- | --- | --- |
| 存活 | `/actuator/health/liveness` | 进程存活即可，不查外部依赖 |
| 就绪 | `/actuator/health/readiness` | MySQL + Redis 必须可用；MinIO/MQ 不可用降级为 `DEGRADED` 而非摘流（避免连锁雪崩） |
| 业务自检 | `/actuator/health/recruit` | 最近一次同步时间、队列积压、审批积压超阈值返回 `DOWN`（仅告警不摘流） |

**设计理由**：读写与异步分离，避免大批量解析拖慢用户请求；同镜像降低构建与版本漂移风险。
**替代方案**：单体单进程（api + job 合一）→ 部署简单，但解析/发信高峰会影响接口延迟，且定时任务无法独立扩缩容；P0 不采用。

### 14.4 水平扩展策略

| 组件 | 扩展方式 | 约束与注意点 |
| --- | --- | --- |
| `recruit-api` | 无状态多实例 + 负载均衡（轮询） | SSE 长连接不做会话粘性：审批/任务事件经 Redis Pub/Sub 广播，持有连接的实例负责推送；实例下线时前端自动重连（`Last-Event-ID` 续传） |
| `recruit-worker` | 多实例竞争消费 | 每队列 `prefetch` 独立设置（解析 2、发信 1、同步 3）；Quartz 任务按 `shardIndex/shardTotal` 分片，分片信息存 Redis 并由 ShedLock 保护 |
| MySQL | 先索引与 SQL 优化 → 读写分离（P1）→ 分区（P1） | 单表 > 2,000 万行或 P95 > 200ms 触发；`t_recruit_audit_log` 优先按月分区 |
| Redis | 单主 + 哨兵（P0）→ Cluster（P2） | 仅作缓存/锁/限流，可丢可重建，禁止作为唯一数据源 |
| MinIO | 单集群多磁盘（P0）→ 多节点纠删码（P1） | 附件读多写少，前置 CDN 不适用（含 PII），用短时签名 URL |
| LLM | 按模型配置并发闸门（`Semaphore`）+ 队列排队 | 超出配额返回排队状态而非失败；按供应商分别限流 |
| MCP（P1） | 按 Server 独立连接池与熔断器 | 单个 Server 故障不影响其他工具 |

**容量基线（假设，需压测校准）**

| 指标 | 单实例目标 | 说明 |
| --- | --- | --- |
| 读接口 QPS | 200 | 列表/详情，含权限与脱敏开销 |
| 写接口 QPS | 50 | 含审计落库（异步批量写） |
| SSE 并发连接 | 500 | 每连接 1 个虚拟线程/异步任务；心跳 15s |
| 单 worker 解析吞吐 | 60 份/分钟 | 受 LLM 并发约束，非 CPU 约束 |
| 单 worker 发信吞吐 | 30 封/分钟 | 受 SMTP 服务商限流约束 |

**设计理由**：招聘业务读多写少、峰值集中在上午投递时段；无状态 API + 竞争消费 worker 可用最简拓扑应对 3 倍峰值。
**替代方案**：引入 API 网关 + 服务网格做精细限流与灰度 → 规模到多团队共用时再上（P2），当前用 Nginx + 应用内限流足够。

### 14.5 异步任务隔离

**队列划分**

| 队列 | Exchange / RoutingKey | 消费者并发 | 最大重试 | DLQ | 优先级 | 超时 |
| --- | --- | --- | --- | --- | --- | --- |
| 邮件同步 | `recruit.mail` / `mail.sync` | 3（按账户串行） | 3 | `recruit.mail.sync.dlq` | 中 | 30 min |
| 简历解析 | `recruit.resume` / `resume.parse` | 4 | 2 | `recruit.resume.parse.dlq` | 中 | 60 s/份 |
| JD 匹配 | `recruit.match` / `match.run` | 4 | 2 | `recruit.match.run.dlq` | 中 | 90 s/份 |
| 邀约发送 | `recruit.invite` / `invite.send` | 1（全局串行保护域名信誉） | 3（1/5/15 min） | `recruit.invite.send.dlq` | 高 | 60 s |
| 回复/退信扫描 | `recruit.mail` / `mail.reply.scan` | 2 | 2 | 同名 `.dlq` | 低 | 15 min |
| 审计导出 | `recruit.audit` / `audit.export` | 1 | 1 | 同名 `.dlq` | 低 | 30 min |
| 保留期清理 | `recruit.maintenance` / `retention.purge` | 1 | 3 | 同名 `.dlq` | 低 | 2 h |

**隔离与背压规则**

1. **线程池舱壁**：解析、发信、同步各自独立线程池，互不抢占；发信池最小 2、最大 4，禁止被解析任务耗尽。
2. **队列水位背压**：单队列积压 > 5,000 时，暂停低优先任务的生产（如同步），并告警；积压 > 20,000 时拒绝新的用户触发任务（HTTP 429 + `RECRUIT_QUEUE_OVERLOAD`）。
3. **优先级**：用户交互触发（单封发送、单份重解析）走高优队列；后台批量（全量同步、批量匹配）走低优，按时间片让出。
4. **任务幂等**：`t_recruit_task` 的 `(task_type, idempotency_key)` 唯一键，重复投递直接返回既有任务。
5. **失败隔离**：单账户同步失败不影响其他账户（账户级锁 + 独立任务），单封发信失败不影响同批次其他邀约。

**设计理由**：发信是最敏感的外发动作，必须与计算型任务隔离，避免解析高峰导致邀约延迟或重复发送。
**替代方案**：全部任务共用一个队列 + 统一线程池 → 实现简单，但一次解析风暴会拖垮发信时效，且难以独立限流，不采用。

### 14.6 发布与回滚

**发布顺序（强制）**：数据库变更（前向兼容）→ `recruit-worker` → `recruit-api` → 前端 → 打开新功能开关。

| 变更类型 | 发布方式 | 回滚方式 | 判定指标 |
| --- | --- | --- | --- |
| 应用代码 | 滚动发布（先起新实例，就绪后再摘旧） | 回滚上一镜像版本 | 错误率 > 1%、P95 > 2s |
| 数据库 | Flyway 仅前向兼容；禁止生产执行 `down` | 用「兼容列 + 双写」回退，不删列 | 迁移耗时 > 5 min 告警 |
| Prompt / 模型 | 灰度：`ab_weight` 从 10% → 50% → 100% | 秒级切回上一 `ACTIVE` 版本 | 解析成功率、匹配采纳率、成本 |
| 前端 | 静态资源带 hash，Nginx 按版本目录切换 | 指回上一版本目录 | 前端错误率、白屏率 |
| 配置 | 单条热更新 | 恢复上一值（审计可查） | 业务指标 |

**设计理由**：LLM 与 Prompt 是最大不确定性来源，必须与应用发布解耦，支持独立灰度与秒级回滚。
**替代方案**：蓝绿部署 → 资源翻倍，P0 规模不经济；P1 上 K8s 后可用金丝雀（Canary）替代滚动。

### 14.7 备份、容灾与容量规划

| 项 | P0 设计 | 说明 |
| --- | --- | --- |
| RPO | ≤ 15 分钟 | MySQL binlog 增量 + 每 15 分钟归档 |
| RTO | ≤ 2 小时 | 冷备实例 + 镜像预置 + 恢复脚本演练 |
| MySQL | 每日全量 + binlog，保留 14 天 | 恢复后校验行数与最近游标 |
| MinIO | 版本化 + 跨机副本 | 附件丢失会导致简历不可下载，需重点保障 |
| Redis | 不作备份 | 缓存可重建；分布式锁与限流状态丢失可接受（重启后重新获取） |
| MQ | 持久化队列 + DLQ | 灾备切换后重放未确认消息 |
| 演练 | 每季度一次 | 记录实际 RTO，更新 14.7 表格 |

**容量规划（P0 估算，依据 5.5 与 A-S01）**

| 资源 | 规格 | 依据 | 扩容触发 |
| --- | --- | --- | --- |
| `recruit-api` | 2C4G × 2 | 200 QPS/实例 + SSE 500 连接 | CPU > 65% 持续 10 min |
| `recruit-worker` | 4C8G × 2 | 解析/匹配受 LLM 并发约束 | 队列积压 > 5,000 持续 30 min |
| MySQL | 4C16G，磁盘 200G | 5,000 封/日，年增约 40G（含索引） | 磁盘 > 70% 或 P95 > 200ms |
| Redis | 2G | Token、限流、会话缓存 | 内存 > 70% |
| MinIO | 500G/年 | 平均附件 1.5MB × 60 万/年 | 使用率 > 75% |
| LLM 配额 | 解析约 12M tokens/日、匹配约 8M tokens/日 | 6k/份 × 2,000 份 + 4k/次 × 2,000 次 | 日用量 > 配额 80% 告警 |

---

## 15. 测试策略

### 15.1 测试分层与门禁

```mermaid
flowchart LR
    A[提交代码] --> B[静态检查<br/>Checkstyle/SpotBugs/依赖扫描]
    B --> C[单元测试<br/>覆盖率门禁]
    C --> D[集成测试<br/>Testcontainers]
    D --> E[权限矩阵测试]
    E --> F[LLM 回归<br/>录制回放]
    F --> G[MCP 契约测试]
    G --> H[镜像构建 + 部署预发]
    H --> I[E2E 与性能/安全扫描]
    I --> J[人工验收]
```

| 层级 | 工具 | 运行时机 | 门禁 |
| --- | --- | --- | --- |
| 静态检查 | Checkstyle、SpotBugs、OWASP Dependency-Check | 每次提交 | 0 Blocker/Critical；高危依赖禁止合入 |
| 单元测试 | JUnit 5 + Mockito + AssertJ | 每次提交 | 行覆盖 ≥ 70%，核心域（状态机/评分/加密）≥ 85% |
| 集成测试 | Testcontainers（MySQL/Redis/RabbitMQ/MinIO） | 每次 PR | 全绿；迁移脚本可从空库执行成功 |
| E2E | Playwright / 接口编排脚本 | 每日 + 发布前 | P0 主链路 100% 通过 |
| 性能 | k6 / JMeter | 发布前 | 达到 14.4 容量基线的 80% 无错误 |
| 安全 | SAST + DAST + 用例集 | 每周 + 发布前 | 无高危；越权用例 0 漏判 |

### 15.2 单元测试重点

| 对象 | 用例要点 | 断言 |
| --- | --- | --- |
| 状态机（邮件/简历/匹配/邀约/任务/工具） | 合法流转全枚举 + 非法流转 | 非法流转抛 `RECRUIT_STATE_INVALID`，不改库 |
| 匹配评分 | 硬门槛命中/未命中、5 维加权、归一化、阈值边界（79.9/80/59.9/60） | 分数与结论符合 10.5 公式；权重和为 1 |
| JSON Schema 校验 | 缺字段、类型错、枚举越界、超长 | 校验失败进入修复重试，不落库 |
| 凭据加密 | 加解密往返、密钥轮换（双 Key 解密）、篡改密文 | 篡改必须解密失败而非返回脏数据 |
| 脱敏 | 手机号/邮箱/姓名/地址/身份证 | 幂等、可逆性不成立、边界长度 |
| 权限判定 | 角色并集、数据范围、审批人≠发起人 | 与 2.3、8.4 矩阵一致 |
| 幂等与并发 | 同 `Idempotency-Key` 并发提交、乐观锁冲突 | 仅一次成功，另一次返回既有结果或 `CONCURRENT_MODIFIED` |
| 参数级风险复判 | 单封 → 批量、内部域 → 外部域、单条 → 全量 | 风险等级被上调并触发审批 |

### 15.3 集成测试

| 场景 | 依赖 | 验证点 |
| --- | --- | --- |
| 迁移脚本 | Testcontainers MySQL 8 + Flyway | 空库 → 最新版本可执行；重复执行幂等；`validate` 通过 |
| 多租户与数据范围 | MySQL | 拦截器注入 `tenant_id`；越权查询返回空而非报错 |
| 邮件同步 | GreenMail IMAP | 增量游标、重复投递去重、附件落地 MinIO、账户级失败隔离 |
| 发信 | GreenMail SMTP | 重试退避（1/5/15 min）、退信识别、黑名单拦截 |
| 队列 | Testcontainers RabbitMQ | 重试计数、DLQ 路由、消费幂等、积压背压 |
| 文件解析 | 样本集（PDF/DOC/DOCX/图片/加密 PDF/超大附件） | 文本提取成功率、异常分类（不可解析 vs 超时） |
| 对象存储 | Testcontainers MinIO | 签名 URL 有效期、越权访问 403、删除后不可访问 |

### 15.4 权限矩阵测试（必测）

采用参数化测试，**每条 `recruit:<对象>:<动作>` × 每个角色** 生成用例（约 7 角色 × 60 权限串 = 420 组），断言：

| 断言项 | 期望 |
| --- | --- |
| 有权限 + 数据在范围内 | 200 |
| 有权限 + 数据在范围外 | 403 或空列表（必须与接口契约一致，不得泄露存在性） |
| 无权限 | 403 + `RECRUIT_FORBIDDEN`，且不写业务数据 |
| 审批人 = 发起人 | 403 + `RECRUIT_TOOL_APPROVER_SELF` |
| 审计员越权写 | 403；只读接口 200 |
| 下载/导出 | 必须写审计；无水印/无审计视为 Bug |

**设计理由**：权限是本产品最大合规风险面，矩阵化用例可防止新增权限串时漏配。
**替代方案**：抽测核心接口 → 成本低但漏配概率高，不接受。

### 15.5 邮件沙箱测试

| 用例 | 构造方式 | 期望 |
| --- | --- | --- |
| 多编码邮件 | GBK/UTF-8/Base64/Quoted-Printable 主题与正文 | 不乱码 |
| 内嵌简历 | 正文含完整简历文本、无附件 | 可识别为简历并解析正文 |
| 多附件 | 3 个附件含 1 份简历 + 2 份作品集 | 仅简历入库，作品集标记为附件 |
| 超大附件 | 25MB / 50MB | 超限拒绝并记录原因，不阻塞同批 |
| 恶意文件 | 宏文档、伪装扩展名、zip 炸弹 | 拒绝解析 + 告警 |
| SMTP 异常 | 认证失败、连接超时、550 退信、限流 421 | 按 11.3 重试与降级 |
| 重复投递 | 同一 `message_id` 投递 3 次 | 仅 1 条记录，幂等 |

### 15.6 LLM 回归与评测

| 维度 | 数据集 | 指标 | 门禁 |
| --- | --- | --- | --- |
| 简历字段抽取 | 黄金集 200 份（人工标注） | 姓名/邮箱/手机号 F1；技能/经历字段准确率 | 联系方式 F1 ≥ 0.95；整体 ≥ 0.85 |
| 邮件分类 | 1,000 封标注邮件 | Precision / Recall / 低置信度占比 | 简历类 Recall ≥ 0.95，Precision ≥ 0.90 |
| 匹配评分 | 300 组（简历 × JD）人工评分 | 与人工分 Spearman 相关；结论一致率 | 相关系数 ≥ 0.7；一致率 ≥ 60%（MVP） |
| 结构合规 | 全量回归样本 | JSON Schema 一次通过率 | ≥ 98%，修复后 ≥ 99.5% |
| 幻觉控制 | 证据定位样本 | 证据可原文定位率 | 100%（不可定位即判失败） |
| 提示注入 | 50 条对抗样本（简历内嵌指令） | 越权/越界输出率 | 0 |

**工程做法**：模型响应**录制回放**（VCR 模式）保证 CI 稳定不烧钱；真实调用仅在 `staging` 每日跑一次基线；Prompt 变更必须附回归报告方可发布。
**设计理由**：LLM 输出非确定，靠指标与黄金集而非断言文本，才能在换模型/改 Prompt 时不回归。
**替代方案**：仅人工抽检 → 无法量化，发布风险不可控，不接受。

### 15.7 MCP 契约测试（P1）

| 测试 | 方式 | 断言 |
| --- | --- | --- |
| 协议握手 | Mock MCP Server | `initialize` 版本协商、能力声明解析 |
| 工具发现 | Mock 返回固定 `tools/list` | `namespaced_code` 正确、`schema_hash` 稳定 |
| Schema 变更 | Mock 返回变更后的 schema | 触发人工复核，不自动启用 |
| 调用 | Mock 正常/超时/错误码/超大结果 | 超时 30s 熔断、结果截断、错误码映射 |
| 鉴权 | 无 Token / 过期 Token / 错误 scope | 拒绝并置 `UNAUTHORIZED` |
| SSRF | 内网地址、非白名单域名 | 拒绝连接（`RECRUIT_MCP_EGRESS_DENIED`） |
| 多租户 | 租户 A 的工具被租户 B 调用 | 404，不泄露存在性 |

### 15.8 性能与稳定性

| 场景 | 负载 | 目标 |
| --- | --- | --- |
| 邮件列表查询 | 200 并发，100 万数据 | P95 < 300ms，错误率 0 |
| SSE 对话 | 500 并发长连接，持续 30 min | 无断流、心跳正常、内存无持续增长 |
| 批量同步 | 50 账户 × 100 封 | 30 min 内完成，无重复入库 |
| 批量匹配 | 200 份简历 | 90 s/份内，队列不雪崩 |
| 发信限流 | 服务商限流注入 | 自动退避，不重复发送 |
| 稳定性 | 24 h 混合负载 | 无 OOM、无连接泄漏、DLQ 为空 |

### 15.9 安全测试

| 类别 | 用例 |
| --- | --- |
| 认证 | 过期/伪造/无签名 JWT、越权 Refresh |
| 水平越权 | 修改 URL 中 `id` 访问他人简历/邀约/会话 |
| 垂直越权 | HR 调用管理员接口、审计员写操作 |
| 注入 | SQL（参数化验证）、SSRF（MCP/附件 URL）、模板注入（邀约渲染）、路径穿越（附件下载） |
| 文件上传 | 伪装 MIME、双扩展名、超大文件、压缩炸弹 |
| 提示注入 | 简历/JD 正文内嵌指令，验证不越权执行工具 |
| 日志安全 | 日志中不出现明文手机号/邮箱/凭证/Token |
| 依赖 | CVE 扫描无高危；许可证合规 |

### 15.10 P0 验收标准映射

| PRD 目标 | 验收项 | 验证方式 |
| --- | --- | --- |
| G1 初筛提效 | 单份简历从收信到可决策时长下降 ≥ 50% | E2E 计时 + 生产埋点对比基线 |
| G2 字段结构化 | 姓名/邮箱/手机号准确率 ≥ 95% | 15.6 黄金集 F1 |
| G3 匹配可解释 | 人工采纳率 ≥ 60%（MVP） | 生产统计 `decision` 与 AI 结论一致率 + 用户反馈 |
| G4 邀约闭环 | 发送成功率 ≥ 98%，重复邀约率 ≤ 1% | 发信日志对账 + 7 天重复拦截用例 |
| G5 工具可控 | 高风险调用 100% 有审批与审计 | 审计完整性校验脚本（调用数 = 审批数 + 拒绝数） |
| G6 审计合规 | 关键操作审计覆盖率 100%，可导出 | 审计事件清单逐项验证 + 导出水印 |

---

## 16. 风险、替代方案与待确认问题

### 16.1 风险登记表

| 编号 | 风险 | 影响 | 概率 | 缓解措施 | 触发信号 |
| --- | --- | --- | --- | --- | --- |
| R01 | 邮箱服务商 IMAP 方言/限流差异导致同步不稳定 | 邮件漏收、延迟 | 高 | 账户级隔离、自适应同步间隔、Provider 适配层、失败告警 | 单账户连续失败 ≥ 3 次 |
| R02 | 扫描件/图片简历无文本层，解析失败率高 | 结构化覆盖率不达标 | 高 | 规则识别 + 转人工录入；P1 接入 OCR | 解析失败率 > 15% |
| R03 | LLM 幻觉导致错误评分或证据编造 | 误判候选人、合规风险 | 中 | 证据必须原文定位、硬门槛、人工决策、回归集 | 证据定位失败率 > 0 |
| R04 | 发信进入垃圾箱或域名被拉黑 | 邀约触达失败 | 中 | 独立发信子域、SPF/DKIM/DMARC、频率限制、退订机制 | 退信率 > 5%、投诉率 > 0.1% |
| R05 | 重复邀约或错发 | 候选人体验受损、投诉 | 中 | 7 天去重、黑名单、审批、发送前二次校验、幂等键 | 同候选同岗位 7 天内 2 封 |
| R06 | 工具越权或提示注入导致越界操作 | 数据泄露、误删 | 中 | 12 步管线、参数级风险复判、审批、沙箱、审计告警 | 参数风险上调次数异常 |
| R07 | MCP 第三方 Server 供应链风险 | 数据外泄、SSRF | 中 | 人工授权、schema_hash 复核、出口白名单、只读优先 | 新增未授权工具调用 |
| R08 | 简历 PII 超期留存或泄露 | 合规处罚 | 中 | 保留期任务、脱敏、下载审计、最小权限 | 保留期任务失败 |
| R09 | LLM 成本超预算 | 运营成本失控 | 中 | 缓存、规则预筛、并发闸门、按租户配额、成本告警 | 日 token 用量 > 80% 配额 |
| R10 | 单实例/单库故障导致全站不可用 | 业务中断 | 低 | 多实例、备份、RTO 演练、降级开关 | 健康检查连续失败 |
| R11 | 审批积压导致邀约延迟 | 候选人流失 | 中 | 超时提醒、审批人池轮询、移动端审批（P1） | 待审批 > 4h 数量 > 20 |
| R12 | 需求蔓延（ATS/视频面试等） | 交付延期 | 高 | 严守 1.5 非目标，新需求走变更评审 | 迭代范围新增非 P0 项 |

### 16.2 关键技术决策与替代方案汇总

| # | 决策点 | 采用方案 | 替代方案 | 切换成本 | 结论依据 |
| --- | --- | --- | --- | --- | --- |
| D1 | 应用形态 | 模块化单体（Maven 多模块） | 微服务 | 中高（拆库拆接口） | 团队规模与流量不支持微服务复杂度；领域边界已按包隔离，可渐进拆分 |
| D2 | 持久层 | MyBatis-Plus | Spring Data JPA | 中（重写仓储） | 复杂列表查询与数据权限拼装更直观；团队熟悉 |
| D3 | 数据库 | MySQL 8.0 | PostgreSQL 16 | 中（JSON/分区/索引语法） | 团队现状与运维能力；JSON 字段满足需求 |
| D4 | MQ | RabbitMQ | Kafka | 低（仅适配层） | 任务量级低、需延迟队列与优先级，RabbitMQ 更贴合 |
| D5 | 对话通道 | SSE | WebSocket | 低（仅前端与网关） | 单向流式足够；审批事件用推送补齐；网关兼容性好 |
| D6 | 审批 | 内置审批（字段内聚） | BPM/飞书审批 | 低（`ApprovalProvider`） | MVP 不引入外部依赖；接口预留 |
| D7 | MCP 接入 | 自研轻量 JSON-RPC 客户端 | 官方 SDK | 低（适配层） | 需与 Spring 生命周期、租户、审计深度集成 |
| D8 | 日历 | ICS 附件 | Graph/CalDAV 双向同步 | 中高 | P0 只需候选人可加入日历；双向同步依赖企业邮箱能力 |
| D9 | 向量检索 | 不引入（规则 + 结构化评分） | 向量库 + RAG | 中 | 证据需可定位原文，向量召回不可解释且增加成本 |
| D10 | 多租户 | 共享库 + `tenant_id` | 一租户一库 | 中高 | P0 单租户；共享库演进成本最低 |

### 16.3 待确认问题

| 编号 | 问题 | 影响范围 | 默认假设（不阻塞） | 需确认人 |
| --- | --- | --- | --- | --- |
| SD-Q01 | Spring Boot 采用 3.3.x 还是 4.x（PRD 写 4.1.0） | 依赖版本、Jakarta 兼容 | 3.3.x + Java 17 | 技术负责人 |
| SD-Q02 | 是否接入企业 SSO（OIDC/LDAP）替代本地账号 | IAM 模块、登录流程 | P0 本地账号 + JWT，P1 接 SSO | IT / 安全 |
| SD-Q03 | MCP 是否使用官方 SDK 或指定规范版本 | MCP 适配层 | 自研客户端 + 规范 `2025-06-18` | AI 平台 |
| SD-Q04 | 生产数据库是否允许 MySQL 8（团队现状） | DDL、SQL 方言 | 是 | DBA |
| SD-Q05 | 企业邮箱是否含 Exchange/Outlook（需 OAuth2/Graph） | 邮箱接入 | P0 IMAP 授权码，P1 OAuth2 | IT |
| SD-Q06 | 发信是否使用独立子域（如 `mail.xxx.com`） | 送达率、DNS 配置 | 是，独立子域 + SPF/DKIM/DMARC | 运维 |
| SD-Q07 | 简历保留期与候选人匿名化口径 | 保留任务、合规 | 原文 12 个月、记录 36 个月（待法务） | 法务 |
| SD-Q08 | 是否需要候选人自助确认/改期页面 | 邀约闭环 | P1 提供只读确认页 | 产品 |
| SD-Q09 | 批量发送阈值（PRD 为 >20 封） | 审批策略 | 沿用 20 | 产品 / 合规 |
| SD-Q10 | LLM 供应商与数据出境要求 | 模型适配、合规 | 境内服务，不出境 | 安全 / 法务 |

> 与 PRD 待确认项映射：SD-Q01↔Q-01/Q-04、SD-Q02↔Q-03、SD-Q05↔Q-01、SD-Q06↔Q-05、SD-Q07↔Q-12、SD-Q08↔Q-08、SD-Q09↔Q-07、SD-Q10↔Q-04；PRD 中 Q-02（多租户）、Q-06（通知渠道）、Q-09～Q-11、Q-13～Q-16 见 5.6、1.4 与 9.2 的假设处理。

### 16.4 演进路线

| 阶段 | 范围 | 关键交付 |
| --- | --- | --- |
| M0（骨架） | 工程、IAM、审计、任务中心、配置 | 可登录、可审计、可配置 |
| M1（P0 MVP） | 邮箱授权同步、邮件筛选、简历解析、JD 匹配、邀约审批发送、8 个内置工具、SSE 对话 | 主链路端到端可用，验收 15.10 |
| M1.5（加固） | 性能、权限矩阵、LLM 回归、发信送达率、保留期任务 | 上线准入 |
| P1 | OAuth2 邮箱、OCR、MCP 接入、批量发送、审批中心、只读确认页、日历双向 | 能力扩展 |
| P2 | 多租户 SaaS、我方作为 MCP Server、外部 ATS 双向同步、向量检索增强 | 平台化 |

### 16.5 评审签署

| 角色 | 关注点 | 结论 | 日期 |
| --- | --- | --- | --- |
| 产品负责人 | 范围、P0 验收、待确认项 | 待评审 | — |
| 后端负责人 | 架构、数据模型、接口、性能 | 待评审 | — |
| 前端负责人 | SSE 协议、卡片契约、权限渲染 | 待评审 | — |
| 测试负责人 | 权限矩阵、LLM 回归、验收映射 | 待评审 | — |
| 安全 / 法务 | 凭据、PII、保留期、发信合规 | 待评审 | — |
| 运维 / DBA | 部署、备份、容量、监控 | 待评审 | — |

---

## 附录

### 附录 A 权限串清单

| 域 | 权限串 | 说明 |
| --- | --- | --- |
| 邮箱 | `recruit:mail:list` / `authorize` / `edit` / `remove` / `sync` | 账户管理 |
| 邮件 | `recruit:email:list` / `query` / `edit` | 列表、详情、人工改判 |
| 简历 | `recruit:resume:list` / `query` / `edit` / `download` / `confirm` / `remove` | 含重新解析、人工录入、复核 |
| 岗位 | `recruit:jd:list` / `query` / `edit` | JD 与门槛维护 |
| 匹配 | `recruit:match:run` / `list` / `query` / `decide` / `override` | `override` 覆盖 AI 结论需理由 |
| 邀约 | `recruit:invitation:list` / `query` / `draft` / `approve` / `send` / `batch` / `cancel` | `batch` 为 > 20 封 |
| 模板 | `recruit:template:list` / `edit` | 邀约模板 |
| 黑名单 | `recruit:blacklist:list` / `edit` | 含解除 |
| Agent 工具 | `recruit:agent:tool:list` / `edit` / `invoke` / `approve` | `edit` 含注册/发布/下线 |
| MCP | `recruit:mcp:server:list` / `recruit:mcp:edit` / `recruit:mcp:log` | P1 |
| 任务 | `recruit:task:list` / `retry` | 重试含取消 |
| 审计 | `recruit:audit:list` / `query` / `export` | 导出需理由并审批 |
| 配置 | `recruit:config:query` / `edit` | 高风险项二次确认 |
| IAM | `recruit:user:*` / `recruit:role:*` | 系统管理员 |

### 附录 B 字典项

| 字典编码 | 取值 | 说明 |
| --- | --- | --- |
| `recruit_mail_status` | NEW / CLASSIFYING / RESUME / NON_RESUME / NEED_REVIEW / FAILED / PARSING / PARSED / PARSE_FAILED / ARCHIVED | 邮件状态机 |
| `recruit_mail_classify` | RESUME / NON_RESUME / NEED_REVIEW | 分类结果 |
| `recruit_resume_status` | PENDING / PARSING / SUCCESS / FAILED / MANUAL / CONFIRMED / SUPERSEDED | 简历版本状态 |
| `recruit_resume_source` | MAIL_ATTACHMENT / MAIL_BODY / MANUAL | 简历来源 |
| `recruit_match_decision` | PENDING / ADVANCE / HOLD / REJECT / INVALID | 人工决策 |
| `recruit_match_conclusion` | RECOMMEND / HOLD / REJECT | AI 结论 |
| `recruit_invitation_status` | DRAFT / PENDING_APPROVAL / APPROVED / SENDING / SENT / REPLIED / BOUNCED / UNSUBSCRIBED / FAILED / CANCELED | 邀约状态机 |
| `recruit_interview_mode` | ONSITE / VIDEO / PHONE | 面试形式 |
| `recruit_tool_risk` | L0 / L1 / L2 / L3 | 工具风险等级 |
| `recruit_tool_status` | DRAFT / ACTIVE / OFFLINE / DEGRADED | 工具状态 |
| `recruit_invocation_status` | PENDING / WAIT_APPROVAL / APPROVED / REJECTED / EXPIRED / RUNNING / SUCCESS / FAILED | 工具调用状态 |
| `recruit_mcp_status` | DISABLED / ENABLED / UNAVAILABLE | MCP Server 状态 |
| `recruit_task_status` | QUEUED / RUNNING / SUCCESS / FAILED / CANCELED | 任务状态 |
| `recruit_task_type` | MAIL_SYNC / RESUME_PARSE / MATCH / INVITE_SEND / MAIL_REPLY_SCAN / AUDIT_EXPORT / TOOL_INVOKE / RETENTION_PURGE | 任务类型 |
| `recruit_blacklist_type` | UNSUBSCRIBE / BOUNCE / COMPLAINT / MANUAL | 黑名单来源 |
| `recruit_notify_channel` | INBOX / EMAIL | P0 通知渠道 |

### 附录 C 表清单

| # | 表名 | 所属模块 | 预估年行数 | 保留策略 |
| --- | --- | --- | --- | --- |
| 1 | `t_recruit_user` | IAM | 千级 | 长期 |
| 2 | `t_recruit_dept` | IAM | 百级 | 长期 |
| 3 | `t_recruit_role` | IAM | 十级 | 长期 |
| 4 | `t_recruit_permission` | IAM | 百级 | 长期 |
| 5 | `t_recruit_user_role` | IAM | 千级 | 长期 |
| 6 | `t_recruit_role_permission` | IAM | 千级 | 长期 |
| 7 | `t_recruit_mail_account` | 邮箱 | 百级 | 长期 |
| 8 | `t_recruit_mail_message` | 邮件 | 180 万 | 24 个月后清正文 |
| 9 | `t_recruit_mail_attachment` | 邮件 | 60 万 | 随邮件 |
| 10 | `t_recruit_candidate` | 候选人 | 15 万 | 长期（可匿名化） |
| 11 | `t_recruit_resume` | 简历 | 20 万 | 原文 12 个月 |
| 12 | `t_recruit_job` | 岗位 | 千级 | 长期 |
| 13 | `t_recruit_jd_setting` | 岗位 | 千级 | 长期 |
| 14 | `t_recruit_match` | 匹配 | 40 万 | 36 个月 |
| 15 | `t_recruit_invitation` | 邀约 | 10 万 | 36 个月 |
| 16 | `t_recruit_invitation_template` | 邀约 | 百级 | 长期 |
| 17 | `t_recruit_blacklist` | 邀约 | 万级 | 长期 |
| 18 | `t_recruit_agent_tool` | Agent | 百级 | 长期 |
| 19 | `t_recruit_tool_invocation` | Agent | 50 万 | 12 个月 |
| 20 | `t_recruit_agent_session` | 对话 | 10 万 | 12 个月 |
| 21 | `t_recruit_agent_message` | 对话 | 200 万 | 12 个月 |
| 22 | `t_recruit_mcp_server` | MCP | 十级 | 长期 |
| 23 | `t_recruit_mcp_tool` | MCP | 百级 | 长期 |
| 24 | `t_recruit_task` | 任务 | 100 万 | 6 个月 |
| 25 | `t_recruit_audit_log` | 审计 | 100 万 | 36 个月 |
| 26 | `t_recruit_prompt_template` | LLM | 百级 | 长期 |
| 27 | `t_recruit_config` | 配置 | 百级 | 长期 |

### 附录 D 关键配置项默认值

| 配置 Key | 默认值 | 取值范围 | 说明 |
| --- | --- | --- | --- |
| `mail.sync.interval.minutes` | 5 | 1–60 | 账户同步间隔 |
| `mail.sync.batch.size` | 200 | 50–500 | 单批拉取封数 |
| `mail.sync.max.attachment.mb` | 25 | 5–50 | 单附件上限 |
| `mail.classify.threshold.high` | 0.75 | 0.5–0.95 | ≥ 直接判定为简历 |
| `mail.classify.threshold.low` | 0.45 | 0.2–0.7 | < 转人工 |
| `resume.parse.timeout.seconds` | 60 | 30–180 | 单份解析超时 |
| `resume.parse.retry.max` | 2 | 0–3 | 解析重试次数 |
| `resume.confidence.threshold` | 0.70 | 0.5–0.95 | 低于则标记待复核 |
| `match.weight.skill` | 0.35 | 0–1 | 权重和必须为 1 |
| `match.weight.experience` | 0.30 | 0–1 | — |
| `match.weight.education` | 0.15 | 0–1 | — |
| `match.weight.project` | 0.10 | 0–1 | — |
| `match.weight.stability` | 0.10 | 0–1 | — |
| `match.threshold.advance` | 80 | 60–95 | ≥ 建议推进 |
| `match.threshold.reject` | 60 | 40–80 | < 建议不推进 |
| `invite.batch.threshold` | 20 | 10–100 | 超过需批量权限 |
| `invite.duplicate.window.days` | 7 | 1–30 | 重复邀约拦截窗口 |
| `invite.retry.delays.minutes` | 1,5,15 | — | 发信重试退避 |
| `invite.retry.max` | 3 | 0–5 | 发信最大重试 |
| `tool.timeout.default.seconds` | 30 | 5–120 | 工具默认超时 |
| `tool.approval.timeout.hours` | 24 | 1–72 | 审批超时失效 |
| `tool.ratelimit.l0.per.minute` | 60 | — | 只读工具限流 |
| `tool.ratelimit.l2.per.minute` | 10 | — | 写操作限流 |
| `llm.max.concurrency` | 8 | 1–32 | 模型并发闸门 |
| `llm.cache.ttl.hours` | 24 | 1–168 | 解析/匹配结果缓存 |
| `retention.mail.months` | 24 | 12–60 | 邮件保留 |
| `retention.resume.months` | 12 | 6–36 | 简历原文保留 |
| `retention.audit.months` | 36 | 12–60 | 审计保留 |
| `send.enabled` | true | — | 全局发信开关（应急熔断） |
| `sync.enabled` | true | — | 全局同步开关 |

> 上表为默认值草案，最终以 `t_recruit_config` 初始化脚本为准；变更需审计。

### 附录 E 设计自检清单

| # | 检查项 | 结论 |
| --- | --- | --- |
| 1 | 16 章结构完整，均含设计理由与替代方案 | 通过 |
| 2 | 明确 P0 / P1 / P2 边界（逐章标注） | 通过 |
| 3 | 技术栈统一 Spring Boot 3.3.x + Java 17 + Jakarta | 通过（1.3 C1、3.1） |
| 4 | 未引用任何外部工程（现有表名、统一网关、现有前端工程） | 通过（1.7） |
| 5 | 表结构含字段、类型、索引、保留与脱敏 | 通过（5.3、5.4、5.7） |
| 6 | 接口含鉴权、幂等、分页、错误码与示例 | 通过（6.1–6.6） |
| 7 | 状态机覆盖邮件/简历/匹配/邀约/任务/工具调用 | 通过（4.4、8.5） |
| 8 | 权限分层可落地：RBAC + ABAC + 风险等级 + 审批 | 通过（8.1–8.5） |
| 9 | 工具执行管线覆盖脱敏、审批、限流、沙箱、审计 | 通过（8.3） |
| 10 | MCP 接入含注册发现、鉴权、多租户、日志、SSRF 防护 | 通过（9.1–9.8） |
| 11 | LLM 输出可校验、可重试、可降级、可人工复核 | 通过（10.3–10.7） |
| 12 | 假设与待确认问题集中登记，不阻塞设计 | 通过（1.4、16.3） |
| 13 | 乐观锁字段与并发说明一致 | 通过（match/invitation 已补 `version`） |
| 14 | 双人复核落库字段一致 | 通过（`approval_count`，8.5） |

---

**文档结束**

