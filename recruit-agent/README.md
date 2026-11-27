# recruit-agent · 企业招聘邮箱监理筛选及面试智能体（P0 + P1 可运行版）

依据 `docs/06-recruit-email-agent.md`（PRD v0.2）与 `docs/07-recruit-email-agent-ssd.md`（SSD v0.1）实现的纵向切片，v0.2 在 P0 闭环上补齐 P1 能力。

## 能力范围（P0 + P1）

| 模块 | 已实现 |
| --- | --- |
| 邮箱账户 | IMAP 授权信息加密存储、连通性校验、启停/删除、手动与定时同步 |
| 邮件监理 | 增量同步、规则分类（简历/非简历/待复核）、人工改判、附件下载（带水印）、时间线、入站回复与退订识别 |
| 简历解析 | PDF/DOCX/文本抽取、规则解析、LLM 可用时结构化增强、候选人去重、版本管理、人工复核、批量重新解析、图片简历 OCR（可配置 HTTP 服务） |
| 岗位与匹配 | JD 门槛维护、五维评分（技能/经验/学历/项目/稳定性）、证据片段、输入哈希去重、人工决策 |
| 面试邀约 | 模板 CRUD、草稿 → 审批（审批人≠发起人）→ 发送 → 重试 → 取消、7 天重复拦截、黑名单（退订自动拉黑/可解除）、ICS 日历附件、CalDAV/飞书/Graph 日历同步（可配置） |
| Agent 治理 | 11 个内置工具（检索/详情/匹配/邀约/任务/沙箱执行）、风险分级 L0–L3、单级/双人审批、限流、幂等、结果截断、审计 |
| 对话 | `/recruit/agent/chat` SSE：status / tool / approval_required / delta / card / done；对话内审批卡片、多会话重命名/删除、全局悬浮抽屉 |
| 审批中心（P1） | `t_recruit_approval` 统一待办，邀约与高风险工具共用；L2 单人、L3 双人、审批人≠发起人、超时自动取消 |
| 批量能力（P1） | 批量匹配（异步任务+进度）、批量创建邀约、批量发送（超 20 封需 `recruit:invitation:batch` + 二次确认） |
| 候选人确认页（P1） | 令牌访问 `/recruit/public/invitations/{token}`，支持参加/婉拒/改期并回写状态 |
| 邮件增强（P1） | 发件人/时间范围/附件/标签组合检索，邮件人工标签 |
| MCP 接入（P1） | Server 注册、健康检查、工具/资源/提示词发现与授权，授权后纳入 `mcp.SERVER.NAME` 统一治理，调用熔断与审计；支持 Streamable HTTP 与旧版 HTTP+SSE |
| 外部适配（P1） | 邮箱 OAuth2 授权码 + XOAUTH2（Google/M365，可配置）；图片简历 HTTP OCR 适配器；CalDAV/飞书/Microsoft Graph 日历同步 |
| 数据留存（P1） | 按配置月数匿名化邮件正文/简历原文，任务中心留痕，每日 03:10 自动执行 |
| 审计与合规 | 审计日志哈希链（prev_hash/entry_hash）、导出申请/审批/CSV·XLSX/7 天过期、审计告警、附件下载水印（fail-closed） |
| 平台 | JWT 认证、RBAC、统一返回体、全局异常、审计查询、任务中心、运行期配置、Flyway 29 表 + V2–V5 增量 |
| 加固（M1.5） | 登录 IP 限流与失败锁定、关键链路 Micrometer 指标、退信识别回写邀约、审批超时补偿 |

## 工程结构

```
recruit-agent/
├── recruit-common   统一返回/异常/加密/脱敏/审计注解
├── recruit-domain   实体、枚举、DTO
├── recruit-infra    MyBatis-Plus、JWT、IMAP/SMTP、OAuth2、MCP 客户端、LLM、存储、限流、OCR 适配
├── recruit-app      应用服务（编排/事务）
├── recruit-web      Controller、安全配置、SSE、Flyway 脚本（V1 + V2 + V3 + V4 + V5）
├── recruit-job      定时任务（同步、邀约重试、审批超时、留存清理）
└── recruit-web-ui   Vue 3 + Element Plus 管理台（15 个管理页 + 登录页 + 公开确认页 + 全局对话抽屉）
```

## 快速启动

### 1. 基础设施

```bash
docker compose up -d
```

启动 MySQL 8（宿主机 **3307** → 容器 3306，库 `recruit_agent`）、Redis 7（6379）、RabbitMQ（5672/15672）、MinIO（9000/9001）。
数据库表与种子数据由 Flyway 在应用启动时自动创建。

### 2. 后端

```bash
mvn -q clean package -DskipTests
java -jar recruit-web/target/recruit-agent.jar
```

或本地 IDE 直接运行 `com.recruit.RecruitApplication`。

- 服务地址：http://localhost:8080
- 健康检查：http://localhost:8080/recruit/actuator/health
- 接口文档：http://localhost:8080/recruit/swagger-ui.html
- 数据库迁移：V1 基线 + V2 P1（审批/确认页/标签）+ V3 P1 补全（MCP 资源/提示词、日历同步字段）+ V4 日历状态 + V5 P0 补全（审计哈希链/导出/告警、模板与页面权限、沙箱工具）

### 3. 前端

```bash
cd recruit-web-ui
npm install
npm run dev
```

访问 http://localhost:5173（已配置 `/recruit` 代理到 8080）。

### 演示账号

| 用户名 | 密码 | 角色 |
| --- | --- | --- |
| admin | Admin@123 | 系统管理员 |
| hr01 | Admin@123 | 招聘专员 |
| manager01 | Admin@123 | 招聘经理 |

种子数据包含 1 个演示邮箱账户、3 封邮件、候选人「张三」、简历、岗位、86.5 分匹配记录、DRAFT 邀约，以及一封已发送邀约（确认页令牌 `demo-confirm-token-0001`）。

确认页演示：登录后进入「面试邀约」点击「确认链接」复制，或直接访问
`http://localhost:5173/confirm/demo-confirm-token-0001`（无需登录）。

## 可替换桩与开关

| 开关 | 默认 | 说明 |
| --- | --- | --- |
| `RECRUIT_MAIL_FAKE` | true | 模拟邮箱，不连接真实 IMAP/SMTP；填 false 后使用账户中的真实授权码 |
| `RECRUIT_LLM_ENABLED` | false | 为 false 时使用规则解析/评分；填 true 并配置 `RECRUIT_LLM_API_KEY` 后启用 LLM |
| `RECRUIT_SEND_ENABLED` | true | 发信总开关 |
| `RECRUIT_STORAGE_TYPE` | local | `local` 或 `minio` |
| `RECRUIT_LLM_BASE_URL` / `RECRUIT_LLM_MODEL` | DeepSeek | 任意 OpenAI 兼容 `/chat/completions` 服务 |
| `RECRUIT_MAIL_OAUTH_ENABLED` | false | 开启 OAuth2 邮箱；还需配置 `RECRUIT_MAIL_OAUTH_CLIENT_ID/SECRET` 并打开库表配置 `mail.oauth.enabled` |
| `RECRUIT_OCR_ENABLED` | false | 图片简历 OCR；需同时设置 `RECRUIT_OCR_PROVIDER=http` 与 `RECRUIT_OCR_ENDPOINT` |
| `RECRUIT_CALENDAR_MODE` | none | `none` / `caldav` / `feishu` / `graph`；发送后写入外部日历，并定时拉取状态回写（graph 需配置 `RECRUIT_GRAPH_TENANT_ID/CLIENT_ID/CLIENT_SECRET/USER_ID`） |
| `RECRUIT_SANDBOX_MODE` | none | `none` / `docker`；启用容器级工具沙箱（禁网、只读、CPU/内存/进程限制），`recruit.sandbox.exec` 仅在此模式可执行 |

生产环境必须通过环境变量覆盖 `RECRUIT_JWT_SECRET`、`RECRUIT_CRYPTO_KEY`。

## 关键接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/recruit/auth/login` | 登录 |
| GET | `/recruit/mail/accounts` | 邮箱账户列表 |
| POST | `/recruit/mail/accounts/{id}/sync` | 手动同步 |
| GET | `/recruit/mails` | 邮件分页（关键词/分类） |
| POST | `/recruit/mails/{id}/parse` | 触发简历解析 |
| POST | `/recruit/mails/batch` | 邮件批量改判/打标签/归档 |
| GET | `/recruit/mails/attachments/{id}/download` | 下载附件（自动加操作人/工号/时间水印） |
| GET | `/recruit/dashboard/summary` | 工作台汇总 |
| GET/POST/PUT/DELETE | `/recruit/invitation-templates` | 邀约模板 CRUD |
| GET/POST | `/recruit/blacklist`，`/recruit/blacklist/{id}/release` | 黑名单查询/新增/解除 |
| GET | `/recruit/audits` | 审计日志（哈希链） |
| POST/GET | `/recruit/audits/exports` | 审计导出申请/列表 |
| POST | `/recruit/audits/exports/{id}/approve` | 审计导出审批 |
| GET | `/recruit/audits/exports/{id}/download` | 下载导出文件（7 天有效） |
| GET/POST | `/recruit/audits/alerts`，`/recruit/audits/alerts/{id}/handle` | 审计告警查询/处理 |
| GET | `/recruit/resumes` | 简历列表 |
| POST | `/recruit/resumes/batch-reparse` | 批量重新解析 |
| POST | `/recruit/resumes/ocr` | 图片简历 OCR |
| POST | `/recruit/matches/run` | 运行匹配 |
| POST | `/recruit/matches/{id}/decision` | 人工决策 |
| POST | `/recruit/invitations/draft` | 创建邀约草稿 |
| POST | `/recruit/invitations/{id}/submit` | 提交审批 |
| POST | `/recruit/invitations/{id}/approve` | 审批 |
| POST | `/recruit/invitations/{id}/send` | 发送 |
| POST | `/recruit/agent/invoke` | 工具调用（受治理） |
| POST | `/recruit/agent/chat` | SSE 对话 |
| PUT/DELETE | `/recruit/agent/sessions/{sessionNo}` | 会话重命名/删除 |
| GET | `/recruit/agent/sandbox` | 沙箱是否可用（不执行命令） |
| GET | `/recruit/approvals` | 统一审批列表 |
| POST | `/recruit/approvals/{id}/handle` | 审批通过/驳回 |
| POST | `/recruit/matches/batch` | 批量匹配（异步任务） |
| POST | `/recruit/invitations/batch-draft` | 批量创建邀约 |
| POST | `/recruit/invitations/batch-send` | 批量发送 |
| PUT | `/recruit/mails/{id}/tags` | 邮件标签 |
| GET | `/recruit/public/invitations/{token}` | 候选人确认页（免登录） |
| POST | `/recruit/public/invitations/{token}/respond` | 候选人反馈 |
| GET/POST | `/recruit/mcp/servers` | MCP Server 注册/列表 |
| POST | `/recruit/mcp/servers/{id}/discover` | 发现并登记工具/资源/提示词 |
| POST | `/recruit/mcp/tools/{id}/authorize` | 授权 MCP 工具 |
| GET | `/recruit/mcp/assets` | MCP 资产列表（TOOL/RESOURCE/PROMPT） |
| POST | `/recruit/mcp/assets/{id}/authorize` | 授权资源/提示词 |
| GET | `/recruit/mail/oauth/authorize-url` | 获取 OAuth2 授权链接 |
| POST | `/recruit/retention/purge` | 留存清理（dryRun 默认 true） |
| GET | `/recruit/tasks` | 任务中心 |

## P1 简化说明

- OAuth2 已实现授权码换取/刷新与 XOAUTH2 收发，但需真实 Google/M365 客户端凭据；未配置时接口明确报错，不影响 IMAP 授权码路径。
- MCP 仅实现 Client 角色与 Streamable HTTP/旧版 HTTP+SSE；STDIO 需独立沙箱，留待后续。资源/提示词仅做发现与授权登记，不参与工具执行。
- OCR 采用可配置 HTTP 适配器（`RECRUIT_OCR_PROVIDER=http` + `RECRUIT_OCR_ENDPOINT`）；未配置时图片简历提示人工补录。
- 日历同步已支持 CalDAV/飞书/Graph 发送写入与定时拉取状态回写；不解析参会人 RSVP 反向写入邀约确认状态。
- 批量发送按条循环执行，生产建议改投 MQ 削峰；批量匹配已异步执行并回写进度。
- 数据留存采用「匿名化」而非物理删除，避免误删；不可逆删除留待 P2。
- 数据范围已按角色 `data_scope` 生效（SELF/DEPT/DEPT_AND_CHILD/ALL），查询与详情均校验；跨部门共享策略留待 P2。
- 独立沙箱为可插拔执行器（Noop/Docker），默认关闭；`recruit.sandbox.exec` 为 L3 工具，需双人审批且 Docker 模式才可执行。
- 附件水印支持 PDF/DOCX/图片/文本；其他二进制类型按 fail-closed 拒绝下载，避免无水印文件流出。
