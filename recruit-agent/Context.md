# recruit-agent 项目上下文

> 供其他 Agent 快速了解本项目。仅记录稳定信息，细节以 `docs/` 下文档为准。

## 项目定位

企业招聘邮箱监理筛选及面试智能体：授权企业招聘邮箱 → IMAP 同步 → 邮件监理筛选 → 简历解析 → JD 匹配 → 人工决策 → 面试邀约（审批后 SMTP 发送）；并提供受控 Agent 工具（风险分层/审批/审计/限流）与 MCP 接入（P1）。

**独立新项目**：独立代码库、独立数据库、独立部署，不复用任何现有系统的表、代码或账号体系。

## 文档

| 文件 | 说明 |
| --- | --- |
| `docs/06-recruit-email-agent.md` | PRD v0.2（11 章，含权限矩阵、P0 验收、假设与待确认） |
| `docs/07-recruit-email-agent-ssd.md` | SSD v0.1（16 章 + 附录 A–E：架构、选型、DDL、API、时序、工具权限、MCP、LLM、安全、部署、测试、风险） |

## 技术栈

- 后端：Spring Boot 3.3.x + Java 17（Jakarta），Maven 多模块
- 模块：`recruit-common` / `recruit-domain` / `recruit-infra` / `recruit-app` / `recruit-web` / `recruit-job`
- 前端（独立工程）：Vue 3.5 + Element Plus + Vite + Pinia
- 持久层：MyBatis-Plus 3.5.x；数据库 MySQL 8.0；迁移 Flyway 10
- 缓存/锁/限流：Redis 7；消息：RabbitMQ 3.13；定时：Quartz + ShedLock
- 对象存储：MinIO（S3 兼容，私有桶 + 短时签名 URL）
- 邮件：Jakarta Mail（IMAP 只读 + SMTP）；解析：PDFBox 3 / POI 5 / Tika / jsoup
- LLM：OpenAI 兼容接口（DeepSeek），JSON Schema 校验 + 修复重试 + 降级规则
- 对话：SSE（`/recruit/agent/chat`）
- MCP：P1，自研轻量 JSON-RPC 客户端（命名空间 `mcp.<serverCode>.<toolName>`）

## 命名规范

| 项 | 取值 |
| --- | --- |
| API 前缀 | `/recruit/**` |
| 表前缀 | `t_recruit_` |
| 包名 | `com.recruit` |
| 权限串 | `recruit:<对象>:<动作>` |
| 字典前缀 | `recruit_` |
| 菜单 ID | 1000–1999 |

## 数据库概览（27 张表）

- IAM（6）：`t_recruit_user` / `dept` / `role` / `permission` / `user_role` / `role_permission`
- 邮箱与邮件（3）：`mail_account` / `mail_message` / `mail_attachment`
- 候选人、简历、岗位（4）：`candidate` / `resume` / `job` / `jd_setting`
- 匹配与邀约（4）：`match` / `invitation` / `invitation_template` / `blacklist`
- Agent 与对话（5）：`agent_tool` / `tool_invocation` / `agent_session` / `agent_message`
- MCP（2）：`mcp_server` / `mcp_tool`
- 平台（4）：`task` / `audit_log` / `prompt_template` / `config`

多租户：P0 单租户，所有业务表带 `tenant_id BIGINT NOT NULL DEFAULT 0`，由 MyBatis 拦截器统一注入。
逻辑删除：`del_flag` + `deleted_seq`（删除时置 id），唯一键用 `(业务键, deleted_seq)`。

## 关键状态机

- 邮件：`NEW → CLASSIFYING → RESUME/NON_RESUME/NEED_REVIEW/FAILED → PARSING → PARSED/PARSE_FAILED → ARCHIVED`
- 简历：`PENDING/PARSING/SUCCESS/FAILED/MANUAL/CONFIRMED/SUPERSEDED`
- 匹配：`PENDING/ADVANCE/HOLD/REJECT/INVALID`
- 邀约：`DRAFT → PENDING_APPROVAL → APPROVED → SENDING → SENT → REPLIED/BOUNCED/UNSUBSCRIBED`
- 任务：`QUEUED → RUNNING → SUCCESS/FAILED/CANCELED`
- 工具调用：含 `WAIT_APPROVAL / APPROVED / REJECTED / EXPIRED`

## 关键阈值（默认值，见 SSD 附录 D）

- 邮件分类置信度：≥0.75 判定，0.45–0.75 转人工
- 匹配：硬门槛 + 5 维加权（技能 .35 / 经验 .30 / 学历 .15 / 项目 .10 / 稳定性 .10），推进 ≥80、不推进 <60
- 发信重试：1/5/15 分钟，最多 3 次；同候选同岗位 7 天去重
- 解析超时 60s、重试 2 次；工具超时 30s；审批超时 24h
- 工具限流：L0 60/min、L1 30/min、L2 10/min、L3 3/min；日配额 1000/500/200/50

## 权限分层

L0 只读 / L1 草稿计算 / L2 写操作外发（单级审批，审批人≠发起人）/ L3 批量删除外部写（双人复核）。
统一执行管线：可见性 → Schema → 脱敏 → ABAC → 参数级风险复判 → 审批 → 限流 → 幂等 → 沙箱 → 结果截断 → 审计。
