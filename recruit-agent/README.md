# recruit-agent · 企业招聘邮箱监理筛选及面试智能体（P0 可运行版）

依据 `docs/06-recruit-email-agent.md`（PRD v0.2）与 `docs/07-recruit-email-agent-ssd.md`（SSD v0.1）实现的第一版纵向切片。

## 能力范围（P0）

| 模块 | 已实现 |
| --- | --- |
| 邮箱账户 | IMAP 授权信息加密存储、连通性校验、启停/删除、手动与定时同步 |
| 邮件监理 | 增量同步、规则分类（简历/非简历/待复核）、人工改判、附件下载、时间线 |
| 简历解析 | PDF/DOCX/文本抽取、规则解析、LLM 可用时结构化增强、候选人去重、版本管理、人工复核 |
| 岗位与匹配 | JD 门槛、五维评分（技能/经验/学历/项目/稳定性）、证据片段、输入哈希去重、人工决策 |
| 面试邀约 | 草稿 → 审批（审批人≠发起人）→ 发送 → 重试 → 取消、7 天重复拦截、黑名单、ICS 日历附件 |
| Agent 治理 | 10 个内置工具（检索/详情/匹配/邀约/任务）、风险分级 L0–L3、单级/双人审批、限流、幂等、结果截断、审计 |
| 对话 | `/recruit/agent/chat` SSE：status / tool / approval_required / delta / card / done |
| 平台 | JWT 认证、RBAC、统一返回体、全局异常、审计查询、任务中心、运行期配置、Flyway 27 表 |

## 工程结构

```
recruit-agent/
├── recruit-common   统一返回/异常/加密/脱敏/审计注解
├── recruit-domain   实体、枚举、DTO
├── recruit-infra    MyBatis-Plus、JWT、IMAP/SMTP、LLM、存储、限流、MCP 桩
├── recruit-app      应用服务（编排/事务）
├── recruit-web      Controller、安全配置、SSE、Flyway 脚本
├── recruit-job      定时任务（同步、邀约重试、审批超时）
└── recruit-web-ui   Vue 3 + Element Plus 管理台
```

## 快速启动

### 1. 基础设施

```bash
docker compose up -d
```

启动 MySQL 8（3306，库 `recruit_agent`）、Redis 7（6379）、RabbitMQ（5672/15672）、MinIO（9000/9001）。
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

种子数据包含 1 个演示邮箱账户、3 封邮件、候选人「张三」、简历、岗位、86.5 分匹配记录、DRAFT 邀约，登录后即可看到完整链路。

## 可替换桩与开关

| 开关 | 默认 | 说明 |
| --- | --- | --- |
| `RECRUIT_MAIL_FAKE` | true | 模拟邮箱，不连接真实 IMAP/SMTP；填 false 后使用账户中的真实授权码 |
| `RECRUIT_LLM_ENABLED` | false | 为 false 时使用规则解析/评分；填 true 并配置 `RECRUIT_LLM_API_KEY` 后启用 LLM |
| `RECRUIT_SEND_ENABLED` | true | 发信总开关 |
| `RECRUIT_STORAGE_TYPE` | local | `local` 或 `minio` |
| `RECRUIT_LLM_BASE_URL` / `RECRUIT_LLM_MODEL` | DeepSeek | 任意 OpenAI 兼容 `/chat/completions` 服务 |

生产环境必须通过环境变量覆盖 `RECRUIT_JWT_SECRET`、`RECRUIT_CRYPTO_KEY`。

## 关键接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/recruit/auth/login` | 登录 |
| GET | `/recruit/mail/accounts` | 邮箱账户列表 |
| POST | `/recruit/mail/accounts/{id}/sync` | 手动同步 |
| GET | `/recruit/mails` | 邮件分页（关键词/分类） |
| POST | `/recruit/mails/{id}/parse` | 触发简历解析 |
| GET | `/recruit/resumes` | 简历列表 |
| POST | `/recruit/matches/run` | 运行匹配 |
| POST | `/recruit/matches/{id}/decision` | 人工决策 |
| POST | `/recruit/invitations/draft` | 创建邀约草稿 |
| POST | `/recruit/invitations/{id}/submit` | 提交审批 |
| POST | `/recruit/invitations/{id}/approve` | 审批 |
| POST | `/recruit/invitations/{id}/send` | 发送 |
| POST | `/recruit/agent/invoke` | 工具调用（受治理） |
| POST | `/recruit/agent/chat` | SSE 对话 |
| GET | `/recruit/tasks` | 任务中心 |

## P0 简化说明

- 邮箱以 IMAP 授权码为主，OAuth2、MCP 真实接入、OCR、日历双向同步属于 P1。
- 数据权限简化为：招聘专员仅见本人邮箱账户，管理员可见全量；部门级数据范围待 P1。
- 工具调用的审批为内置单级/双人审批，未接入外部工作流引擎。
- 对话在 LLM 未配置时使用规则意图与工具卡片，保证可演示、不阻断。
