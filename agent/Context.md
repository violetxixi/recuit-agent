# 项目概览 Context

> 供其他 agent 快速了解本项目。每 5 轮对话更新一次。

## 项目定位
企业招聘邮箱监理筛选及面试智能体（Agent-first 产品）。从零搭建，一个功能一个 spec 迭代。

## Agent 定位与能力边界（P0，2026-11-28）
- **主入口**：登录默认进入 `/llm/chat`；岗位/简历/匹配/邀约/模型/工具等管理页是治理与兜底，不是主操作路径。
- **两条原则**：① Agent 是主入口；② 人类管理台可以写，Agent 写操作必须先确认且可追溯（修正原 SSD「管理台不写」的理想化约束）。
- **能力边界矩阵**：

| 业务域 | Agent 只读 | Agent 写（需确认） | 仅管理台 |
| --- | --- | --- | --- |
| 邮件 | listMails / searchMails / getMailDetail / listUserMailboxes / listMailboxMails / listMailClassifications / getMailClassificationDetail / getMailClassifyStats | markMailRead / markMailUnread / classifyMail / reviewMailClassification | 邮箱绑定/解绑、IMAP 配置、验证码 |
| 简历 | listResumes / getResumeDetail | reparseResume / updateResumeFields / importResumeFromMail | 批量上传、删除简历文件 |
| 招聘流程 | listJobs / listMatchResults / listInterviewInvitations | 暂不开放（发起匹配、发送/取消邀约走页面） | 岗位增删改、触发匹配、邀约取消/重发 |
| 任务 | getTaskStatus | — | 任务列表、取消任务 |
| 通用/管理 | — | — | 模型管理、工具目录、分类管理、记忆清空/导出、评测标注 |
| 多 Agent | askMailAgent / askClassifyAgent / askResumeAgent / askRecruitFlowAgent（默认关闭） | — | — |

## P1 工具面治理（2026-11-28）
- `AgentToolCatalog` 作为代码侧唯一真源：25 个工具的所属域、风险级别、是否写操作、是否需确认、默认超时。
- `AgentIntentRouter` 轻量规则路由：明显单域请求只绑定该域工具（4~8 个）；多域无法消歧时回退全量，保证不因路由答不上来。
- `AgentChatService` 代理缓存键改为「模型 + 路由结果」，避免上一轮的工具集合污染下一轮。
- `agent_tool.enabled` 在**绑定前按域过滤**（整域停用则 Bean 不下发），单工具停用仍由 `AgentToolExecutor` 执行期拦截。
- 委派工具接入 `ToolSwitch` 与统一评测日志；`agent.subagent.delegation-enabled` 默认改为 `false`，先用评测证明收益再打开。
- Flyway **V20** 给 `agent_tool` 增加 `risk_level / write_operation / need_confirm / timeout_ms`；启动时 `AgentToolMetadataChecker` 校验「@Tool 注解 / 代码目录 / 数据库」三方一致，不一致只告警不阻断启动。
- 评测「是否写操作」改为从 `AgentToolCatalog.writeTools()` 派生，删除硬编码名单。

## P2 任务与确认闭环（2026-11-28）
- `tool_call_log` 增加 `session_id`（V21）并建立索引；聊天页可查询某会话的完整工具执行轨迹。
- 新增 `GET /eval/trace?sessionId=`：按当前用户 + 会话隔离，返回工具、读写类型、成功、耗时、用户输入。
- 写操作统一确认门禁：`ToolConfirmationService` 对 `needConfirm=true` 的 7 个写工具生成 `NEED_CONFIRM`，不直接执行。
- 待确认动作保存在内存 `PendingActionRegistry`（TTL 默认 300s，按「会话 + 工具 + 参数签名」去重，批量标记多封邮件会生成多张卡片），支持页面刷新后按会话恢复；后端重启后失效。
- 新增 `/agent/confirmations` 查询、确认、取消接口；确认时恢复发起时的登录上下文并重放动作。
- SSE 新增 `tool_start / tool_end / confirm_required` 事件；聊天页展示确认卡片与「执行轨迹」抽屉。
- 局限：确认动作未落库、未使用 Redis，属于单实例最小闭环；跨实例/重启恢复需升级为「工具编码 + 参数 JSON + 分发器」。

## P3 评测与多 Agent 决策（2026-11-28）
- 新增 `agent_eval_case`（V22）黄金用例表，内置 50 条（每域 10 条）覆盖邮件/分类/简历/招聘流程/任务五域。
- 新增 `POST /eval/golden/run`：不调用 LLM，只验证 `AgentIntentRouter` 是否把正确域的工具下发给模型；输出工具可用率、精确命中率、回退数、错误域用例。
- 评测看板新增「黄金用例」区块，可一键运行并查看回归失败项。
- 多 Agent 决策：`delegation-enabled` 默认 `false`；是否开启由黄金用例 + 真实工具选择准确率共同决定，不再默认叠加委派层。

## P4 记忆与 MCP 收口（2026-11-28）
- 记忆新增 `WORKING`（当前任务工作记忆）类型：每个会话一条，随每轮更新「最近任务 / 最近结果 / 相关实体」，注入时优先展示；历史细节仍由 `SHORT_TERM` 保留。
- 会话摘要未单独实现（P4 中为可选）；工作记忆承担当前任务快照职责。
- MCP 明确定位为「协议实验」：`instructions`、`mcp://server/info` 返回 `experimental=true / capabilityScope=protocol-demo`，不承载业务 Agent 工具。
- 后续 P5 个人工具扩展已将 MCP 客户端能力用于业务工具接入（仅 Streamable HTTP），原 `com.recruit.mcp` 服务端实现保持不变。

## P5 个人工具扩展（2026-11-28，V24）
- **模块**：`com.recruit.personaltool`（config/entity/mapper/dto/support/service/controller），与现有业务域解耦；全部数据按 `user_id` 严格隔离，ROOT 不能访问他人个人工具。
- **三类工具**：
  - `HTTP`：配置化外部接口（method/url/headers/query/bodyTemplate + 响应 JSONPath 提取）；鉴权支持 NONE/BEARER/API_KEY/BASIC/OAUTH2 client_credentials（令牌内存缓存）。
  - `MCP`：自实现 JSON-RPC 2.0 Streamable HTTP 客户端，支持 initialize、notifications/initialized、tools/list 分页、tools/call、SSE 响应、会话失效自动重连；先登记服务器并「同步工具」，再创建 MCP 类型个人工具。
  - `FUNCTION`：受限表达式 DSL（`{{args.x}}`、`{{#if}}/{{else}}/{{/if}}`、`|json`/`|url` 过滤器 + JSONPath），不执行任意脚本、不引入新依赖。
- **Flyway V24**：`personal_tool`、`personal_mcp_server`、`personal_mcp_tool`、`personal_tool_call_log`（含用户维度唯一键与日志时间索引）。
- **统一调度**：`PersonalToolDispatcher` 统一参数校验/默认值、有界线程池（4/64）+ 超时、异常归一化、SSE 工具事件、异步调用日志；写操作走 `PendingActionRegistry` 确认门禁（`NEED_CONFIRM`）。
- **安全**：`OutboundUrlGuard` 默认禁止回环/内网地址与自动重定向（`personal-tool.allow-private-network` 可放开）；凭据 AES/GCM 加密，返回前端仅 `****`，回传 `****` 视为不修改；工具编码禁止与 `AgentToolCatalog` 内置工具重名。
- **Agent 接入**：`PersonalToolProvider implements ToolProvider`，每轮按当前登录用户下发启用工具（单轮上限 20），执行回调统一调度层；`AgentChatService` 同步/流式均绑定，且代理缓存键加入 `userId`，避免共享模型下跨用户串用个人工具。
- **接口**（前缀 `/recruit/personal-tools`）：工具 CRUD/启停/测试；`/mcp-servers` CRUD/测试连接/同步工具/远端工具启停；`/logs` 分页查询（均按 JWT 用户隔离）。
- **前端**：`api/personalTool.ts` + `views/PersonalTools.vue`（工具列表 / MCP 服务器 / 调用日志三页签，类型化抽屉表单、测试对话框、远端工具 Schema 查看），路由 `/personal-tools`，侧边栏「个人工具」。
- **配置**：`personal-tool.max-tools-per-user=50`、`max-exposed-tools=20`、`allow-private-network=false`、`default-timeout-ms=15000`、`max-timeout-ms=120000`、`max-response-bytes=1MB`、`call-log-enabled=true`、`cache-ttl-ms=10000`。
- **测试**：`JsonPathLiteTest`、`TemplateRendererTest`、`ParamValidatorTest`、`FunctionToolHandlerTest`、`HttpApiToolHandlerTest`（JDK HttpServer）、`McpJsonRpcClientTest`（含 SSE/JSON-RPC error）、`PersonalToolDispatcherTest`（参数/确认/超时/异常）、`PersonalToolServiceTest`（隔离/脱敏/MCP 参数推导）、`PersonalMcpServerServiceTest`、`PersonalToolProviderTest`。

## 技术栈
- **后端**：Java 17、Spring Boot 3.3.5、Spring Security 6.2、MyBatis-Plus 3.5.7、JJWT 0.12.6、LangChain4j 1.0.0（`langchain4j-open-ai`，走 `ChatModel` API）
- **数据库**：MySQL 8（宿主机 3307 → 容器 3306，root/root，库名 `recruit`）、Redis 7（6379，AOF），由 `docker-compose.yml` 编排；**Flyway 10.10** 版本化迁移（`src/main/resources/db/migration/V1~V25`）
- **前端**：Vue 3 + Vite 5 + Element Plus + TypeScript + Pinia + Vue Router + Axios，目录 `d:\本地项目仓库\agent\frontend`（与后端 `agent\agent` 同级），Vite proxy `/recruit → http://localhost:8080`
- **通信**：REST（`/llm/chat` 同步返回）+ SSE 流式（`/llm/chat/stream`，事件 meta/token/done/error；`/llm/chat/stream/demo` 为自测端点）
- **Flyway 迁移**：`src/main/resources/db/migration/V1~V24`（V11 = AI 面试邀约，V12 = Agent 分层记忆，V13 = 分类/简历 Agent 工具，V14 = 邮箱概览与分类工具，V15 = 招聘流程只读工具，V16 = 邮件分类导入简历，V17 = 异步任务，V18 = 多Agent编排工具，V19 = 工具调用日志，V20 = 工具治理元数据，V21 = 工具调用会话归集，V22 = 黄金用例，V23 = 记忆配置，V24 = 个人工具扩展，V25 = 邀约方式/地点/备注/确认截止）

## 已完成功能
1. 最小骨架：启动类、`GET /recruit/health`、`Result<T>`、全局异常处理器、application.yml
2. docker-compose：MySQL + Redis
3. LLM 多模型管理：
   - 表 `llm_model_config`（**不再预置任何模型**，共享模型由 ROOT 录入、私有模型由用户录入）
   - CRUD、activate 切换（**按用户独立激活**，表 `user_active_model`）、`/llm/models/test` 连接测试、`/llm/chat` 同步对话
   - apiKey 用 **AES/GCM/NoPadding** 加密存库（随机 IV，输出 Base64(IV+密文+tag)），返回脱敏 `****`；前端回传 `****` 视为不修改密钥
   - 对话走 LangChain4j `ChatModel`，每次调用按当前用户解析模型并构建实例（已移除全局内存缓存，避免多用户串扰）
   - 连接测试仍用 `LlmClient`（RestClient 调 `/models`，不消耗 token）
4. **账号认证体系**（阶段①，2026-11-27）：
   - 表 `sys_user`（启动时 `UserInitializer` 自动建表 + 幂等播种 root 用户）
   - 注册（`/auth/register`）、登录（`/auth/login`）、刷新（`/auth/refresh`，可选轮换 refresh）、登出（`/auth/logout`）
   - **Spring Security + JJWT 双 token**：access 30min / refresh 7d；无状态（STATELESS，禁用 session/csrf）
   - Redis 黑名单（基于 jti，不是 token 全文）+ refresh 重放防御（校验 refresh jti 必须是该 userId 当前生效的）
   - 过滤器 JwtAuthFilter 挂 SecurityFilterChain 内（不是 Servlet 外层），写入 SecurityContext；`/auth/**` + `/health` 匿名放行，其余须 authenticated
   - 系统内部参数（不暴露前端）：`jwt.secret`、`jwt.access-ttl`、`jwt.refresh-ttl`、`jwt.refresh-rotate`、`jwt.root-password`；`llm.encrypt-key`（AES 加密模型 apiKey）
5. **模型分类管理**（阶段②，2026-11-27）：
   - 表 `sys_category`（启动时 `CategoryInitializer` 自动建表 + 预置 4 条：聊天/代码生成/嵌入向量/图像生成）
   - `llm_model_config` 加 `category_id` 列（ALTER TABLE 幂等），实体加非 DB 字段 `categoryName` 动态关联填充
   - 分类 CRUD（`GET/POST/PUT/DELETE /categories`）：所有人可读，写操作在 Controller 里 `ensureRoot()` 校验 role（非 ROOT → 403 BusinessException）
   - 删除分类时校验是否被模型引用（`@Select countModelsRef`，引用数 > 0 拒绝）
   - `GET /llm/models?categoryId=` 可选筛选
   - 新增/更新模型时 `categoryId` 可选，非空则校验分类存在，不存在抛 400
6. **模型可见性与角色权限**（阶段③→阶段⑥，2026-11-27 重构）：
   - 枚举 `ModelScope` 只剩两类：`PLATFORM`（系统共享）/ `PRIVATE`（私有）；`BUILTIN` 已移除，`model_type` 列已由 V4 删除
   - **权限矩阵**：
     - list：所有角色一致 —— 共享模型 + 本人私有（ROOT 也看不到他人私有，严格隔离）
     - getById/checkVisibility：共享全员可见；私有仅创建者可见，其他角色（含 ROOT）403
     - create：USER 强制 PRIVATE；ROOT 不传 scope 默认 PLATFORM（共享），显式 PRIVATE 则为自己私有；非法 scope → 400
     - update/delete/checkOwnership：共享模型仅 ROOT 可操作；私有模型仅创建者本人可操作（ROOT 也不行）
     - delete：系统默认共享模型（is_active=1）不可删除；删除时级联清理 `user_active_model` 中引用该模型的记录
     - activate：先 checkVisibility + 状态校验，再 upsert 当前用户的 `user_active_model`；ROOT 激活共享模型时同步系统默认 `is_active`
     - chat/getCurrent：优先当前用户激活模型（校验可见/启用），否则回退系统默认共享模型；调用前统一做可见性校验
     - test：连接测试临时调用，不做可见性限制（不依赖 DB 记录）
   - 技术选型：**Service 层做行级权限**（不用 Spring Security @PreAuthorize，因为行级需要查 model 的 created_by/scope），Security 只负责 authentication

**测试汇总**：Mockito 单测全绿（JwtUtil 8、UserServiceImpl 16、AesEncryptor 4、CategoryService 7、LlmModelService **32**、EmailBindService 13、MailboxTools 8、ToolCategoryService 8、AgentChatService 8、ConversationServiceImpl 19）。`LlmModelIntegrationTest` / `ToolCatalogIntegrationTest` / `ConversationIntegrationTest` 需要真实 MySQL，本地未起中间件时会失败，属预期。

## 阶段⑧ 对话数据持久化（2026-11-27）
- **Flyway V6**（`V6__add_chat_conversation_tables.sql`）：
  - `chat_session`：user_id、title、status(ACTIVE/ARCHIVED)、message_count、last_message_preview、last_message_at、version、create/update_time；索引 `(user_id, update_time)`、`(user_id, status)`；CHECK 约束限定 status
  - `chat_message`：session_id、user_id、role(USER/ASSISTANT/SYSTEM/TOOL)、content(MEDIUMTEXT)、create/update_time；索引 `(session_id, id)`、`(user_id, create_time)`；CHECK 约束限定 role
- **MyBatis-Plus 插件**：新增 `com.recruit.common.config.MybatisPlusConfig`，启用分页（selectPage 生成 LIMIT 并回填 total）+ 乐观锁（只对带 @Version 的实体生效）
- **分层**：`ConversationService`（接口）→ `ConversationServiceImpl`（QueryWrapper 参数化、归属校验、DataAccessException 转 BusinessException）；Controller 与未来聊天编排只依赖接口，Mapper 不对外暴露
- **接口**（前缀 `/recruit/conversations`，均需登录，userId 一律取 JWT）：
  - `POST /` 新增会话（可带第一条 USER 消息）；`GET /` 当前用户会话分页（page/size/status/startTime/endTime）；`GET /{id}` 详情（含全部消息）；`PUT /{id}` 改标题/状态；`DELETE /{id}` 删会话+消息
  - `GET /{id}/messages` 消息分页；`POST /{id}/messages` 追加；`PUT /{id}/messages/{messageId}` 改内容；`DELETE /{id}/messages/{messageId}` 删单条
- **一致性**：消息计数用 `message_count = message_count + 1` / `GREATEST(...-1,0)` SQL 原子更新；会话元信息更新用 @Version 乐观锁，冲突提示刷新；非本人会话统一 403
- **对话持久化已接入 Agent**：`AgentChatService.chat(model, prompt, sessionId)` 在调用模型前后自动写入用户消息与助手回复；`POST /llm/chat` 入参新增可选 `sessionId`，返回体改为 `{sessionId, reply}`（首次不传则后端自动建会话；新建会话失败降级为不落库，指定会话的越权/不存在直接报错）；前端 `Chat.vue` 已适配：左侧历史会话列表 + 进入页面自动加载最近会话的全部消息（按 id 正序翻页拉全量）+ 点击会话切换 + 标题栏「新对话」重置；新增 `frontend/src/api/conversation.ts` 封装 `GET /conversations` 与 `GET /conversations/{id}/messages`
- **测试**：`ConversationServiceImplTest` 19 个 Mockito 用例（CRUD/分页/时间解析/403/乐观锁冲突/角色校验）；`AgentChatServiceTest` 8 个（工具循环 + 持久化：新会话/续会话/落库降级）；`ConversationIntegrationTest` 连真实 MySQL 验证全生命周期 + 10 线程 × 10 条并发追加后计数与实际消息数一致

## 阶段⑨ 多邮箱绑定（2026-11-28，V7）
- `user_mailbox` 去掉 `user_id` 唯一约束，新增 `is_default`（每人最多一个默认邮箱）；`uk_mailbox_email` 保证一个邮箱只能绑定一个账号
- 单用户最多 5 个邮箱；绑定/解绑/设为默认均需发往目标邮箱的验证码（用途 BIND/UNBIND/DEFAULT 隔离）
- 解绑默认邮箱后自动把最早绑定的剩余邮箱提升为默认；一个不剩时仅 Agent 邮件功能不可用
- 任一已验证邮箱可作为登录账号（`/auth/login` 的 username 含 `@` 即走邮箱登录）
- IMAP 配置仍只作用于默认邮箱；Agent 邮件工具（`MailboxTools`）只读默认邮箱

## 阶段⑩ 独立邮件同步模块（2026-11-28，V8）—— 仅用户页面可用，Agent 无权访问
- **模块边界**：新包 `com.recruit.mailsync`（entity/mapper/dto/service/controller），`com.recruit.agent` 零引用；由 `AgentMailIsolationTest` 扫描源码守护
- **Flyway V8**：
  - `user_mailbox` 增 `uid_validity` / `last_uid` / `sync_status` / `sync_error` / `last_sync_at`
  - 新表 `mail_message`：`user_id` + `mailbox_id` + `folder(INBOX)` + `uid` 唯一键 `uk_mail_uid`；`subject/snippet` 明文（搜索用），`body_cipher` 为 AES/GCM 密文；`FULLTEXT(subject,snippet) WITH PARSER ngram`；索引 `(user_id, mailbox_id, received_at)`
- **同步算法**：读 UIDVALIDITY → 变化或手动全量则清空该邮箱本地副本并从 UID 1 重扫；否则从 `last_uid+1` 开始，200 封一批推进；upsert 幂等；同一邮箱用 `ConcurrentHashMap` 锁互斥
- **接口**（前缀 `/recruit/mail-sync`，全部需登录，userId 只取 JWT）：
  - `GET /accounts` 邮箱同步状态与本地邮件数；`POST /accounts/{mailboxId}/sync?full=false` 手动增量/全量
  - `GET /accounts/{mailboxId}/messages?keyword&page&size` 分页搜索；`GET /messages/{id}` 详情（解密正文、标记本地已读）；`DELETE /messages/{id}` 删本地副本
  - 全部做行级校验：邮箱/邮件不属于当前用户 → 403
- **定时**：`MailSyncScheduler` `@Scheduled(fixedDelay=900000)`（15 分钟）遍历已验证且配置了 IMAP 的邮箱做增量；`RecruitApplication` 已加 `@EnableScheduling`
- **前端**：`src/api/mailSync.ts` + `src/views/MailSync.vue`（左侧邮箱+状态+增量/全量按钮，右侧邮件表格搜索分页，详情抽屉），路由 `/mail-sync` 与侧边栏「邮件同步」
- **测试**：`MailSyncServiceTest`（增量起点、UIDVALIDITY 变化触发全量、手动全量、重复 UID 幂等、越权 403、正文加解密、按邮箱隔离查询）+ `AgentMailIsolationTest`（Agent 包不得引用同步模块）
- **已知限制**：IMAP 配置接口仍只作用于默认邮箱，因此默认邮箱可同步；其余邮箱需先有 IMAP 凭据才能同步（如需按邮箱独立配置，需单独扩展 spec）
- **踩坑修复**：①同步互斥锁内必须**重新 selectById** 读取邮箱状态——锁外读到的旧 `uid_validity` 会让定时任务误判首次同步，清空本地副本后重扫，页面出现"同步中 + 本地 0 封"；②同步接口前端超时单独放宽到 300s（默认 15s 会误判失败）；③页面存在 `SYNCING` 时每 3s 轮询账号状态，完成/失败后自动刷新邮件列表


## 阶段⑪ 自动化邮件分类（简历识别）+ 人工审核 + 标注回流（2026-11-28，V9）
- **模块**：新包 `com.recruit.mailclassify`（entity/mapper/dto/service/controller/config）。分类服务只依赖 mailsync 的数据表；同步模块通过 `MailSyncedEvent` 事件通知分类模块，**不反向依赖**，保持包级单向。
- **Flyway V9**（`V9__add_mail_classification.sql`）：
  - `mail_message` 增 `attachment_names`（逗号分隔，分类的附件维度）
  - `mail_classification`：`mail_id` 唯一；快照 subject/from/attachment；`ai_is_resume`（初步）/`is_resume`（最终，待审核为 NULL）/`confidence`/`judge_source`(RULE/LLM/NONE)/`reason`/`matched_rules`(JSON)/`status`(AUTO_APPROVED / PENDING_REVIEW / MANUAL_APPROVED / MANUAL_REJECTED)/`model_id`/`cost_ms`/`synced_to_resume`/review_by/review_time；索引 `(user_id,status)`、`(user_id,create_time)`、mailbox
  - `mail_classification_label`：标注回流（AUTO=模型标注 / MANUAL=人工真值），含 mailbox_id 便于全量重扫清理
- **判定链路**：`ResumeRuleEngine` 规则预筛（主题/正文/附件名与扩展名/发件人/营销负向）→ 分数 ≥0.85 直接简历、≤0.15 直接非简历；中间态才调分类专用模型，要求严格 JSON（isResume/confidence/reason），置信度 ≥0.75 自动通过，否则转人工；无模型/超时/非法 JSON/队列满 全部降级 PENDING_REVIEW，绝不强制分类
- **分类专用模型**：`mail.classify.model-id` 可指定分类使用的模型（当前配置 `qwen3-vl:4b`）；按 model_id 解析当前用户可见且启用的模型，未配置/停用/不存在/不可见时自动回退用户激活模型；通过 `LlmModelService.resolveVisibleModelForUser` 实现，不影响聊天等其他功能
- **触发**：`MailSyncService.doSync` 成功收尾收集本轮 mail_id 并发布 `MailSyncedEvent(userId, mailboxId, reset, mailIds)`；`MailClassifyService` 用 `@EventListener` 提交到专用线程池（默认 4 线程 / 500 队列），同步主流程零阻塞；全量重扫时按邮箱清理旧分类与标注
- **性能**：规则路径毫秒级；LLM 路径用 `ChatModelFactory.build(config, Duration)` 的固定超时实例（默认 15s，超时转人工），4 线程可支撑约 16 封/分钟（≥10 封/分钟）；每封记录 `cost_ms`
- **接口**（`/recruit/mail-classify`，全部需登录，userId 只取 JWT，行级隔离）：
  - `GET /?status=&page=&size=` 分类记录分页（默认前端看 PENDING_REVIEW）
  - `GET /stats` 自动通过/待审核/已审核/简历数 + 自动分类准确率（人工真值对比）+ 平均耗时
  - `GET /{id}` 详情（解密正文）；`POST /{id}/review {isResume}` 人工审核（仅 PENDING 可审核，更新状态、写 MANUAL 标注、`synced_to_resume=1`）
- **前端**：`api/mailClassify.ts` + `views/MailClassify.vue`（统计卡片、状态筛选、列表、详情抽屉、确认简历/非简历），路由 `/mail-classify` 与侧边栏「邮件分类」
- **测试**：`ResumeRuleEngineTest`（四维命中/营销负向/混合态/面试邀约/CV 英文附件）+ `MailClassifyServiceTest`（规则直判不调模型、LLM 低/高置信、非法 JSON、幂等跳过、审核落库+标注、重复审核拒绝、越权 403、统计准确率）
- **注意**：本地存量邮件（V9 之前同步的）没有 `attachment_names`，需全量重扫后分类的附件维度才完整；`mail.classify.llm-timeout-ms` 已由 2s 调整为 15s 以提高自动通过率，若模型仍频繁超时可继续调大（吞吐会相应下降），吞吐不足则调小

## 阶段⑳ 邮件分类 → 简历管理导入链路修复（2026-11-28，V16）
- **根因**：分类只写 `synced_to_resume` 标记，没有任何代码写入 `resume` 表；同步只保存附件名不存附件内容；109 封邮件仅 1 封有分类记录（存量未回溯）；唯一分类仍是 PENDING_REVIEW（LLM 超时）。
- **V16**：`mail_classification` 增加 `resume_id` / `import_status` / `import_error` / `import_time` + 索引；`resume` 增加 `source_mail_id` + `(user_id, source_mail_id)` 唯一索引，DDL 全条件化幂等。
- **`MailResumeImportService`**：分类自动通过（is_resume=1）或人工审核确认为简历后异步导入；按需用 `ImapMailClient.downloadAttachment(config, uid, fileName)` 回源 IMAP 下载（READ_ONLY）；只接受 pdf/doc/docx/jpg/jpeg/png，图片 <20KB 视为二维码跳过；复用 `ResumeService.importFromEmail` 落盘+解析；回写 import_status/resume_id；同邮件幂等。
- **触发与回溯**：`MailClassifyService.save()`（自动通过为简历）、`review()`（人工确认简历）触发导入；新增 `POST /mail-classify/backfill`：为历史未分类邮件补分类，并重试已判定为简历但未导入的记录（异步、不走全量同步）。
- **前端**：`MailClassify.vue` 新增「回溯补分类/补导入」按钮、列表「简历导入」状态列；详情展示导入状态、简历 id 与跳过/失败原因。
- **测试**：`MailResumeImportServiceTest`（无可用附件跳过、未配置 IMAP 失败、IMAP 附件缺失跳过、小图跳过、成功导入、幂等、非简历不处理）；`MailClassifyServiceTest` 新增自动通过/人工审核触发导入断言。

## 阶段⑲ 招聘流程只读工具接入聊天 Agent（2026-11-28，V15）
- **绑定方式**：`AgentChatService` 构造注入 `JobMatchTools`、`InterviewTools`，同步与流式两个 AiServices 代理均绑定 5 个工具包：
  `tools(mailboxTools, mailClassifyTools, resumeTools, jobMatchTools, interviewTools)`；工具总数 19，由 `AgentToolCatalogTest` 冻结基线守护（新增/改名必须同步基线、迁移与文档）。
- **新增只读工具（P0/A4 只读三件套）**：
  - `listJobs(keyword, limit)`：岗位 JD 列表（岗位 id/名称/部门/薪资/技能关键词/更新时间）
  - `listMatchResults(jdId, limit)`：简历-岗位匹配结果（总分、五维得分、总结摘要）
  - `listInterviewInvitations(status, limit)`：面试邀约列表（候选人/岗位/评分/状态/确认时段/预约时间/会议链接/失败原因）
  - 三者均为只读查询、按 JWT 用户隔离、单次最多 50 条；发起匹配/发送/取消邀约等写操作不开放。
- **系统提示词**（`MailAssistant.SYSTEM_PROMPT`）：工具类别扩展为四类，新增规则 9 —— 招聘流程仅支持查询，禁止声称能发起匹配/发送或取消邀约，引导用户到对应功能页面操作；规则 3 补充 `listJobs` 取 id。
- **V15**（`V15__add_recruit_flow_readonly_agent_tools.sql`）：新增顶级分类 `RECRUIT_FLOW`（招聘流程）+ 子分类 `JOB` / `MATCH` / `INTERVIEW`，播种 3 个工具元数据，全部幂等。
- **测试**：`JobMatchToolsTest`、`InterviewToolsTest`（工具 JSON 协议/参数边界/状态归一）、`AgentChatServiceTest`（构造参数与 19 工具绑定不变性）、`AgentToolCatalogTest`（工具名唯一、描述非空、冻结基线一致）。

## 阶段⑱ 聊天 Agent 邮箱概览与邮件分类工具（2026-11-28，V14）
- **新增 3 个 @Tool**（`MailClassifyTools`，AiServices 自动注册，工具元数据由 V14 播种）：
  - `listUserMailboxes`：当前用户绑定邮箱列表（mailboxId、地址、是否默认、是否配置 IMAP、同步状态、最近同步时间、已同步邮件数），默认邮箱排最前。
  - `listMailboxMails`：按 mailboxId 查询该邮箱**本地同步副本**（mail_message）中的邮件，返回 mailId、主题、发件人、接收时间、附件名、已读、已有分类状态；支持 keyword 与 limit（默认 10、最大 50）。
  - `classifyMail`：对指定 mailId 立即执行简历分类（规则优先、必要时走当前用户激活模型，超时 30s、写操作不重试），返回 status/isResume/confidence/reason/matchedRules/modelId/costMs 与正文摘要；已分类直接返回现有结果（幂等，不覆盖人工审核）。
- **Service**（`MailClassifyService`）新增 `mailboxes()`、`syncedMails(mailboxId, keyword, page, size)`、`classifyAndDetail(mailId)`：邮箱/邮件均按 user_id + mailbox_id 校验归属（非本人 403）；邮件列表批量回填分类状态（一次 `IN mail_id` 查询）。
- **数据边界**：工具只读分类模块与本地同步副本的展示字段，不暴露 mail_message 正文密文/IMAP 凭据；正文仅在 `classifyMail` 结果中按需解密并截断。
- **V14**（`V14__add_mailbox_assist_agent_tools.sql`）：新增工具分类 `MAIL_ASSIST`（挂 MAIL 下，「邮箱与邮件概览」），播种 listUserMailboxes / listMailboxMails / classifyMail，全部幂等（ON DUPLICATE KEY UPDATE）。
- **测试**：`MailClassifyServiceTest` 新增邮箱列表计数/IMAP 标记、跨用户邮箱 403、邮件列表分类状态回填、跨用户邮件 403、已分类幂等；`MailClassifyToolsTest` 新增三个工具的 JSON 协议与非法 id 用例。

## 阶段⑰ Agent 分层记忆管理（2026-11-28，V12）
- **模块**：新包 `com.recruit.memory`（entity/mapper/dto/config/support/service/controller），与对话持久化、邮件、简历模块解耦；数据全部按 `user_id` 隔离（ROOT 也不能跨用户访问）。
- **Flyway V12**（`V12__add_agent_memory.sql`）：单表 `agent_memory` 三层记忆
  - `memory_type`：`SHORT_TERM`（短期对话）/ `LONG_TERM`（长期偏好）/ `KEY_FACT`（关键信息）
  - `content/keywords/importance(1-5)/permanent/access_count/last_access_time/expire_time/session_id`；索引 `(user_id, memory_type, update_time)`、`(user_id, session_id, create_time)`、`(memory_type, permanent, expire_time)`
- **写入（自动捕获）**：`MemoryExtractor` 纯规则抽取（不调模型，零额外耗时）——偏好句（以后/默认/优先/请记住…）→ LONG_TERM，重要度 4，强要求词（请记住/必须/固定/永远）→ 5 并自动永久保留；邮箱/手机号/姓名/岗位/公司/"我的X是Y" → KEY_FACT。每轮固定写一条短期记忆（用户输入 400 字 + 助手回复 600 字摘要），并按会话裁剪到最近 20 轮（`LIMIT N,1000` 直接删旧记录）。同类型同内容去重为"更新重要度/过期时间"，不重复插入。
- **检索（生成前注入）**：`AgentChatService.withMemory` 在调用模型前拼装记忆上下文（当前会话最近 6 轮短期 + 关键词匹配的长期偏好/关键信息各 8 条，支持关键词无命中时回退重要记忆；总字符上限 2000）；注入内容只进本次提示词，**落库仍是用户原始输入**。检索失败降级为空串。
- **异步与性能**：捕获/访问时间刷新提交到独立线程池 `memoryExecutor`（2 线程 / 500 队列 / DiscardPolicy），队列满直接丢弃，绝不阻塞或拖慢对话；`buildContext` 是 3 条带索引查询，毫秒级。
- **过期清理**：`MemoryCleanupScheduler` 每天 03:30 删除"非永久 + 90 天未访问"的 LONG_TERM（`expire_time` 在每次注入时顺延 90 天）；短期靠 20 轮裁剪；KEY_FACT 默认不过期；`permanent=1` 永不清理。
- **管理接口**（`/recruit/memories`，全部需登录，userId 只取 JWT，行级校验 403）：
  - `GET /` 分页（type/keyword）；`GET /{id}` 详情；`PUT /{id}` 编辑内容/重要度/永久标记；`DELETE /{id}` 删除
  - `GET /export` 导出全部（前端组装 JSON 文件下载）；`DELETE /` 清空全部并返回条数
- **前端**：`api/memory.ts` + `views/Memories.vue`（类型筛选/关键词搜索、分页表格、重要度星级、永久标记、编辑弹窗、导出/清空），路由 `/memories` 与侧边栏「记忆管理」。
- **测试**：`MemoryExtractorTest`（偏好/强偏好/实体/通用事实/助手复述/null 边界/条数上限/截断）+ `AgentMemoryServiceImplTest`（三层注入、关键词回退、短期裁剪、长期去重、403、参数边界、分页收敛、导出/清空/清理）+ `AgentChatServiceTest` 新增记忆注入与降级用例。

## 阶段⑯ SSE 流式对话（后端 → 前端逐 token 输出，2026-11-28）
- **后端**：
  - `POST /llm/chat/stream`（`produces=text/event-stream`），事件顺序 `meta → token… → done | error`；响应头 `Cache-Control: no-cache`、`Connection: keep-alive`、`X-Accel-Buffering: no`。
  - `ChatStreamSink` 解耦推送（meta/token/done/error/cancelled）；`AgentChatService.chatStream` 复用 `prepare` 占位落库语义，客户端断开时保存已生成部分并标注"（已停止生成）"。
  - `ChatModelFactory.buildStreaming` 基于 LangChain4j `OpenAiStreamingChatModel`（LRU 上限 32）；`StreamingMailAssistant`（AiServices + 流式模型 + 工具）返回 `TokenStream`。
  - 独立有界线程池 `chatStreamExecutor`（4/32）+ 心跳线程 `chatStreamHeartbeat`（15s 发 SSE 注释）；工作线程复制 `SecurityContext` 才能按当前用户落库。
  - `GET /llm/chat/stream/demo?chunks=&delayMs=`：不调模型，模拟不同返回速度验证前端解析完整性/顺序性。
- **CORS/压缩**：SecurityConfig 加 `.cors(withDefaults())` 复用 `WebMvcConfig` 规则（预检 OPTIONS 不再被 401）；`server.compression.mime-types` 故意不含 `text/event-stream`，避免 GZIP 缓冲导致流式阻塞。
- **前端**：`api/llm.ts chatStream()` 用 fetch + `ReadableStream` 解析 SSE（EventSource 不支持 POST/Authorization），支持 `AbortSignal` 中断、401 自动 refresh 后重试一次、非 2xx 透出后端 message；`Chat.vue` 逐 token 原地追加渲染（首字前三点动画 + 流式光标）、停止生成按钮、滚动 rAF 节流、流式期间跳过邮件卡片摘要加载。
- **兼容**：同步接口 `/llm/chat` 保留；`Chat.vue` 仍保留历史占位轮询（刷新续传）逻辑。
- **验证**：`curl -N http://localhost:8080/recruit/llm/chat/stream/demo?chunks=40&delayMs=120` 观察逐帧输出；前端对比首屏渲染时间。

## 阶段⑮ 聊天页邮件列表卡片化（2026-11-28）
- **问题**：Agent 回复中的邮件列表是 markdown 表格，`Chat.vue` 用 `white-space: pre-wrap` 原样渲染成竖线文本，杂乱且无法点击。
- **前端解析**（`Chat.vue`）：新增 `parseSegments`，只把表头同时包含「主题」与「发件人/发送者/发件邮箱」的 markdown 表格解析为 `mailTable` 片段，其他表格保持原文；兼容列顺序变化与缺列（序号缺失时点击提示无法打开详情）。
- **卡片 UI**：每封邮件一张卡片（头像首字 + 发件人 + 时间 / 主题 / 2 行摘要 / 已读未读 + 查看详情），`grid auto-fill minmax(260px,1fr)`，`@media(max-width:768px)` 降为单列；邮件气泡背景改为透明，白色卡片在灰色消息区上形成清晰层次；原有历史会话、占位轮询、Enter 发送等逻辑不变。
- **新增只读接口**（`MailboxMailController`，前缀 `/mailbox/mails`，需登录，userId 只取 JWT，全程 IMAP READ_ONLY）：
  - `GET /briefs?numbers=107,106`：批量补齐正文片段 `MailBrief`（去重、忽略非法值、单次≤50、单封失败跳过）
  - `GET /{messageNumber}`：邮件详情 `MailDetail`（正文 + 附件名）
- **复用**：`ImapMailClient.brief`（单连接批量读取 + `toSnippet` 压缩空白并截断 200 字符）、`MailboxTools.briefs/detail`（与 Agent 工具共用 `resolveConfig()`，异常统一转 `BusinessException`）。
- **前端 API**：`api/mailboxMail.ts`；卡片摘要懒加载（只请求未缓存序号，失败静默降级），点击卡片打开 `el-drawer` 详情。
- **注意**：与「独立邮件同步」本地缓存模块完全隔离，直接读取默认邮箱的实时邮件，不会改变已读状态。
- **兼容修复（2026-11-29）**：Agent 用 `listMailboxMails` 列表时表格首列是 `#`（1、2、3 行号），既不是 IMAP 序号也不是 mailId，导致点击提示"缺少序号"。现在：
  - `Chat.vue` 的 `MailRow` 增加 `mailId`，解析表头「邮件ID/mailId」；点击时 IMAP 序号走 `/mailbox/mails/{n}`，本地 mailId 走 `/mail-sync/messages/{id}` 本地副本详情（正文后端解密）。
  - 系统提示词新增规则 12、`listMailboxMails` 工具描述补充：表格必须保留「邮件ID」列并原样填 mailId，禁止用 `#`/1、2、3 代替。
  - 历史消息若未包含 mailId 仍无法打开，会提示重新让 Agent 列出邮件；新回复可正常点击。

## 阶段⑭ 对话刷新续传与模型失败兜底（2026-11-28）
- **问题**：生成过程中刷新页面或模型网关返回 524 时，助手消息未落库，历史记录只剩用户提问，看起来像"刷新后后端不回复"。
- **后端**：`AgentChatService.chat` 调模型前先写入 `ASSISTANT` 占位消息 `PENDING_REPLY="（正在生成回复…）"`，完成后原地更新（新增 `ConversationService.updateAssistantMessage`，同步刷新会话预览/时间）；空回复、`TimeoutException`、`InternalServerException`（含 Cloudflare 524）、未预期异常都会落库友好文案，不把底层异常细节写入对话。
- **前端**：`Chat.vue` 加载历史时识别末尾占位消息，每 3s 轮询（最长 5 分钟），生成完成后自动渲染并停止；等待期间禁用输入；历史分页 `MESSAGE_PAGE_SIZE` 改为 100（与后端单页上限一致），修复长会话翻页提前结束导致的历史缺失。
- **根因提示**：日志中模型 `apiBase` 为 `trycloudflare.com` 临时隧道，长时间生成会被网关以 524 切断；建议改用直连内网地址（Ollama/one-api）或更快的模型。

## 阶段⑬ 本地 MCP 服务（Model Context Protocol，2026-11-28）
- **模块**：`com.recruit.mcp`（config/model/registry/protocol/controller/tools/resources），不引入任何新依赖，复用 `spring-boot-starter-web` + Jackson。
- **传输**：Streamable HTTP（JSON-RPC 2.0），端点 `POST/GET/DELETE /recruit/mcp`，复用主端口 8080 与 context-path `/recruit`；initialize 下发 `Mcp-Session-Id`，通知返回 202，GET 按规范 405，DELETE 结束会话；仅接受单个 JSON-RPC 对象（不支持批量）。
- **协议方法**：initialize（版本协商 2024-11-05 / 2025-03-26 / 2025-06-18）、ping、tools/list、tools/call、resources/list、resources/templates/list、resources/read、prompts/list（空）、logging/setLevel；未知方法 -32601、参数 -32602、内部 -32603、资源不存在 -32002；工具业务错误用 `isError=true` 的 tool result 返回。
- **能力注册**：`McpTool` / `McpResource` 接口 + `McpRegistry` 自动收集所有 Spring Bean，重名启动即报错；新增能力只需新增 `@Component`。
- **内置能力**：工具 `system_info` / `echo` / `current_time`；资源 `mcp://server/info`（JSON）、`mcp://server/getting-started`（Markdown）。
- **配置**：`mcp.server.*`（enabled/name/version/protocol-version/instructions/endpoint/require-session/auth-token）；可选 `X-MCP-Token` 鉴权（避开 Authorization 与 JwtAuthFilter 冲突）；SecurityConfig 匿名放行 `/mcp`、`/mcp/**`。
- **配置注册**：`@ConfigurationPropertiesScan` 增加 `com.recruit.mcp.config`。
- **文档**：`README.md` 增加「本地 MCP 服务」章节（curl 全流程 + MCP Inspector 连接方式）。
- **测试**：`McpProtocolServiceTest`（initialize 协商、tools/list、tools/call 成功/非法时区/未知工具、resources 读/未知 URI、未知方法、ping、非法 jsonrpc、重名注册拒绝）。

## 阶段⑫ 招聘 JD 管理 + 简历解析 + 简历-岗位匹配（2026-11-28，V10）
- **模块**：新包 `com.recruit.resume`（entity/mapper/dto/support/service/controller），与 `mailclassify`、`agent` 完全独立；数据严格按 `user_id` 隔离，ROOT 也不能跨用户访问（越权统一 403）。
- **Flyway V10**（`V10__add_resume_job_match.sql`，因 V9 已被邮件分类占用）：
  - `job_description`：标题/部门/薪资/职责/要求/关键词/原文/来源（TEXT|FILE）
  - `resume`：文件元信息 + 解析状态（PENDING/PARSING/SUCCESS/FAILED）+ 结构化字段（姓名/手机/邮箱/工作年限/学历/院校/专业/工作经历/技能）+ raw_text
  - `match_result`：五维分 + 总分 + 匹配点/不匹配点/说明；`(resume_id, jd_id)` 唯一，重复匹配 upsert
  - `match_weight`：每用户一份五维权重（默认 15/20/35/15/15）
- **依赖**：`org.apache.pdfbox:pdfbox:3.0.3`（PDF）、`org.apache.poi:poi-ooxml:5.5.1`（docx）、`org.apache.poi:poi-scratchpad:5.5.1`（doc）；`application.yml` 新增 `spring.servlet.multipart`（20MB/60MB）与 `recruit.upload-dir: ./uploads`
- **文本抽取**：`DocumentTextExtractor` 按扩展名分发（PDFBox `Loader.loadPDF`、XWPF、HWPF、txt）；图片简历走 `ResumeImageRecognizer`（当前用户激活的多模态模型 + `ImageContent`，提示词要求逐字转写），不支持视觉时置 `parse_status=FAILED` 并保留人工修正入口
- **规则解析**：`ResumeRuleParser` 提取姓名（标签/首行）、手机、邮箱、学历（博/硕/本/大/高）、院校、专业、工作年限（显式写法优先，缺失时用工作经历年份跨度估算）、工作经历段落、技能（`SkillDictionary` 词典 + 显式技能行）
- **评分（纯规则）**：学历档位比较、年限比较、技能覆盖率、职责/要求文本 `TextSimilarity.f1`（中文 bigram + 英文词，停用虚词过滤）；总分 = Σ(维度分×权重)/Σ权重（归一化，不强制权重和为 100，至少一个 >0）
- **文件存储**：`ResumeFileStorage` 落盘 `uploads/resume/{userId}/{uuid}.{ext}`，只存相对路径；仅允许 pdf/doc/docx/jpg/jpeg/png；读取/删除做路径归一化防穿越
- **接口**（均需登录，userId 只取 JWT）：
  - `/jobs`：CRUD + `GET /jobs?keyword&page&size` + `POST /jobs/upload`（抽取文本不落库）
  - `/resumes`：`POST /resumes/upload`（multipart `files` 批量，逐文件独立失败）+ `PUT /{id}` 人工修正 + `POST /{id}/reparse` + `GET` 搜索/状态过滤 + 详情/删除
  - `/matches`：`GET/PUT /weights` 权重、`POST /run`（`resumeIds` 为空=全部已解析简历）、`GET` 结果分页（按总分倒序）、详情/删除
- **前端**：`api/jobs.ts`、`api/resumes.ts`、`api/matching.ts` + `views/Jobs.vue`、`views/Resumes.vue`、`views/Matching.vue`；路由 `/jobs`、`/resumes`、`/matching` 与侧边栏「岗位管理 / 简历管理 / 简历匹配」
- **测试**：`ResumeRuleParserTest`（核心字段/显式年限/空文本/学历档位）、`MatchServiceTest`（评分落库/越权 403/权重校验）、`JobDescriptionServiceTest`（新增/分页/403/删除级联）
- **注意**：图片简历识别速度与准确性取决于所选多模态模型；上传接口前端超时单独放宽到 300s；简历/ JD 文件落盘目录需可写

## 阶段⑬ AI 面试邀约（2026-11-28，V11）
- **模块**：新包 `com.recruit.interview`（config/entity/mapper/dto/meeting/service/controller），与 `resume`、`mailsync`、`mailclassify` 并列；数据按 `user_id` 隔离，ROOT 也不能跨用户访问。
- **Flyway V11**（`V11__add_interview_invitation.sql`）：
  - `interview_setting`：`user_id` 唯一 + `auto_invite_enabled` + `score_threshold`（用户覆盖系统默认 85 分）
  - `interview_invitation`：`(resume_id, jd_id)` 唯一（同简历同岗位只发一次）+ `token` 唯一；候选 3 时间段 JSON、确认下标、scheduled_start/end、预生成会议链接/编码、meeting_created_at、invite_sent_at、confirmed/rejected/cancelled_at、last_error
  - `interview_reminder_task`：`invitation_id` 唯一；状态 WAITING/RUNNING/SUCCESS/FAILED/CANCELLED；execute_at、retry_count、last_error
  - `interview_operation_log`：INVITE_CREATED / INVITE_SENT / INVITE_RESENT / CONFIRMED / REJECTED / MEETING_CREATED / REMINDER_SENT / RETRY / FAILED / CANCELLED / EXPIRED
- **状态流转**：`PENDING_CONFIRM → CONFIRMED → MEETING_CREATED`；`PENDING_CONFIRM → REJECTED / EXPIRED`；`CONFIRMED → CANCELLED / FAILED`；FAILED 可人工重试回 CONFIRMED。
- **自动触发**：`MatchService.run` 每次 upsert 匹配结果后调用 `InterviewInvitationService.tryAutoInvite`（try/catch 包裹，邀约失败不影响匹配）；读取用户阈值（默认 85），简历邮箱为空/未绑定默认邮箱/邮件未配置/已存在邀约 均跳过。
- **邀约内容**：候选人 = 简历邮箱；面试官 = 招聘方默认已验证邮箱；Agent = 当前用户激活模型 id（`resolveActiveModelForUser`，无模型则空）。HTML 邮件含面试说明、3 个时间段确认按钮、拒绝链接、预生成 Jitsi 会议链接；确认链接为匿名 token 链接（`GET /interviews/confirm?token=&slot=`、`/reject?token=`，已在 SecurityConfig 放行）。
- **会议**：`MeetingProvider` 抽象，默认 `JitsiMeetingProvider`（`https://meet.jit.si/recruit-interview-<uuid>`），邀约时预生成，开始前 10 分钟由 `InterviewScheduler` 调用 `ensureMeetingReady` 正式启用。
- **定时任务**：`InterviewScheduler` 每 60s（`fixedDelay`）执行：过期未确认 → EXPIRED；到期任务（面试开始前 10 分钟）→ 建会（MEETING_CREATED）+ 向候选人与面试官发提醒；失败按 1/5/15 分钟退避，达到 `interview.max-retry`（默认 3）后任务 FAILED、邀约（若未建会）FAILED；RUNNING 超 5 分钟视为僵尸任务重置 WAITING。任务认领用「WAITING→RUNNING」条件更新做轻量并发控制。
- **接口**（`/recruit/interviews`，登录）：`GET` 列表（status 过滤）、`GET/PUT /settings`、`POST /invite {matchId}` 手动补发、`GET /{id}`、`GET /{id}/logs`、`POST /{id}/resend|cancel|retry`；匿名：`GET /confirm`、`/reject` 返回 HTML 结果页。
- **前端**：`api/interviews.ts` + `views/Interviews.vue`（设置卡片、状态筛选、列表、详情抽屉含时间段/会议链接/失败原因/操作日志、重发/取消/重试），路由 `/interviews` 与侧边栏「面试邀约」。
- **配置**：`application.yml` 新增 `interview.*`（auto-invite-enabled、score-threshold、confirm-token-ttl-hours=168、meeting-advance-minutes=10、max-retry=3、retry-backoff-minutes=[1,5,15]、jitsi-base-url、public-base-url=`http://localhost:8080/recruit`）；`RecruitApplication` 已加 `com.recruit.interview.mapper` 与 `com.recruit.interview.config`。
- **测试**：`InterviewInvitationServiceTest`（低于阈值跳过、重复邀约跳过、达标创建+发信、确认生成定时任务、拒绝、越权 403）、`InterviewSchedulerTest`（建会+双向提醒、邮件失败退避重试、重试耗尽 FAILED、已取消邀约终止任务、过期处理）；`MatchServiceTest` 增加 `InterviewInvitationService` mock。
- **注意**：Jitsi 公共实例无需账号，会议室首个参与者加入时自动创建；确认链接默认 7 天有效，过期由调度器自动置 EXPIRED。

## 阶段⑦ 邮箱绑定 + Agent 邮件工具 + 工具分类体系（2026-11-27）
- **Flyway V5**（`V5__add_mailbox_and_tool_catalog.sql`）：
  - `user_mailbox`：user_id 唯一 / email 唯一 / verified / imap_host / imap_port / imap_ssl / imap_username / imap_password_cipher
  - `tool_category`：parent_id 自关联 + code（大写字母/数字/下划线，唯一）+ name/sort/description
  - `agent_tool`：tool_code（= @Tool 方法名，唯一）/ tool_name / category_id / description / enabled / sort
  - 播种：MAIL（邮箱工具）→ MAIL_QUERY（邮件查询）/ MAIL_ACTION（邮件操作），及 listMails / searchMails / getMailDetail / markMailRead / markMailUnread 五个工具元数据
- **邮箱绑定**（`com.recruit.mailbox`，接口前缀 `/user/email`，全部需登录，userId 只从 JWT 取）：
  - `POST /code` 发送验证码：Redis 键 `recruit:mail:code:{userId}`（值 `email|code`，TTL 300s）+ `recruit:mail:limit:{userId}`（60s SET NX 防刷）；邮箱全局唯一（被他人绑定 → 业务错误）
  - `POST /bind` 校验验证码并绑定/更换；更换邮箱会清空旧 IMAP 配置（UpdateWrapper 显式 set null）
  - `DELETE /` 解绑（幂等）；`GET /` 查询（未绑定 data=null，密码恒脱敏 ****）
  - `PUT /imap-config` 保存 IMAP 配置（密码复用 `AesEncryptor` AES/GCM 加密；`****`/空表示不修改）
  - `POST /imap-test` 连接测试（认证/网络失败返回 success=false，不抛 HTTP 错误）
  - 未配置 SMTP（`spring.mail.host` 为空）时走开发模式：验证码写日志且响应返回 `devCode`
- **Agent 邮件工具**（`ImapMailClient` + `MailboxTools`，LangChain4j `@Tool`）：
  - 基于 jakarta.mail/angus-mail 连真实 IMAP（IMAP 用户配置）；列表/详情 READ_ONLY（避免查看即已读），标记已读/未读才 READ_WRITE
  - 筛选：关键词（主题 OR 正文）、发件人、收件时间起止；返回结构化 JSON（`{success, data|message}`），任何异常都转为可读错误，不向模型抛栈
  - 工具使用**当前登录用户**的绑定邮箱与 IMAP 配置，不接收 userId，避免越权
- **工具分类体系**（`com.recruit.tool`，接口前缀 `/tools`）：
  - `GET /tools/categories` 分类树（每个节点带直属工具）；`GET /tools?categoryId=&enabledOnly=` 工具列表（按分类含子分类）
  - ROOT 可维护分类/工具（`POST/PUT/DELETE`），非 ROOT 写操作 403；删除保护（有子分类或有工具 → 拒绝）；父子环检测
- **Agent 对话编排**（`com.recruit.agent.service.AgentChatService`）：
  - `/llm/chat` 不再直接 `model.chat(prompt)`，而是走"工具调用循环"：把 `MailboxTools` 的 @Tool 定义随 `ChatRequest` 下发 → 模型返回 toolExecutionRequests → 按工具名分发执行 → 结果以 `ToolExecutionResultMessage` 回填 → 直到模型给出最终文本（最多 5 轮）
  - 系统提示词要求"邮件相关问题必须调用工具、禁止编造"，success=false 时转述 message
  - 模型超时（TimeoutException）转成友好提示，不抛 500
  - 注意：模型本身必须支持 function calling（如 qwen-plus/qwen2.5/DeepSeek/GPT），不支持工具的模型仍会凭空回答
- **超时配置（本地 7B/隧道链路必看）**：`ChatModelFactory` 模型请求超时 180s、`maxRetries=0`；前端 `api/llm.ts` 的 chat 单独设置 300s（其余接口仍 15s）。Cloudflare 临时隧道对代理请求有约 100s 上限，若长期超时建议直连 Ollama/one-api 地址或换更快的托管模型
- **前端**：新增 `api/email.ts`、`api/tool.ts`、`views/EmailBinding.vue`（绑定/更换/解绑 + IMAP 配置 + 60s 倒计时 + 开发模式 devCode 提示）、`views/AgentTools.vue`（分类树 + 工具列表 + 本地搜索）；路由 `/emails`、`/tools` 与侧边栏入口（所有登录用户可见）

## 阶段⑥ 模型体系改造（2026-11-27）
- **移除预置模型**：删除 `LlmModelInitializer`、`ModelType` 枚举、`LlmModelCache`、`llm.builtin` 配置与 `SeedModel`、实体 `modelType` 字段
- **数据库迁移 V4**：删除 `model_type='BUILTIN'` 的预置记录（保留用户自建模型，如 qwen2.5:7b）→ 旧 `BUILTIN` scope 迁移为 `PLATFORM` → 私有模型上的 `is_active` 清零 → 新建 `user_active_model` → 删除 `model_type` 列（全部 INFORMATION_SCHEMA 幂等判断）
- **共享模型统一入口**：沿用 `/llm/models` 系列接口，未新增路径；ROOT 新增默认 PLATFORM（共享），列表对所有用户返回共享模型（前端零改造）
- **按用户独立激活**：`user_active_model(user_id 唯一, model_config_id)`；用户激活只影响自己，未激活时回退 `is_active=1` 的系统默认共享模型
- **权限严格隔离**：私有模型对包括 ROOT 在内的其他所有用户 403；共享模型增删改仅 ROOT

## 阶段⑤（前端）+ 数据库迁移 + 身份链路修复（2026-11-27）
- `V1__init_all_tables.sql`（sys_user / sys_category / llm_model_config 全量列 + 索引）、`V2__insert_seed_data.sql`（4 条分类）、`V3__fix_llm_model_config_columns.sql`（旧表幂等补 model_scope/created_by/category_id 列）、`V4__remove_builtin_models_and_add_user_active_model.sql`（删预置模型、scope 迁移、用户级激活表、删 model_type）
- 两个 `ApplicationRunner` 只保留"运行时种子"（root 用户 BCrypt、分类兜底），不再播种模型；`@Order(0/1)`
- 前端页面：登录 / 注册（独立全屏，hideLayout）/ Layout 侧边栏 / 模型管理 / 分类管理 / 智能对话
- 请求层 `src/api/request.ts` 是唯一 axios 实例：注入 Bearer、code≠0 统一提示、401 自动 refresh + 队列防抖、refresh 失败强制登出
- **身份链路**：`POST /auth/login`、`POST /auth/refresh` 均返回 `user{id,username,role}`；新增 `GET /auth/me`（走 CurrentUserHolder + 查库取最新 role）
- **前端身份校准**：`stores/auth.ts` 的 `setUser` 忽略无效值（不会把 undefined 写进 localStorage）；`hydrate()` 在"有 token 但本地 user 缺失/无 role"时调 `/auth/me` 补齐；路由守卫 await hydrate 后再放行。**这是"ROOT 被前端误判为 USER、按钮全部禁用"的根因修复**

## 阶段规划（已完成）
- **阶段④收尾**（2026-11-27）：HTTP 状态码语义统一（401=认证 / 403=授权 / 200=业务正常）+ SecurityConfig.exceptionHandling 补齐 + GlobalExceptionHandler 按 BusinessException.code 映射 HTTP 状态码 + BUILTIN scope 双重保护（原 BUILTIN 不许改 / 新 scope 不许设 BUILTIN）+ 鉴权边界单测 4 个

## 关键环境坑
- 工作区路径含中文（`本地项目仓库`）→ Maven fork 子进程 classpath 损坏，已在 `spring-boot-maven-plugin` 设 `<fork>false</fork>`
- 沙箱会 `^C` 中断 mvn（退出码 3221225786）：必须加 `-B`，且把输出重定向到文件（`mvn.cmd -B -q clean test-compile *> build.log`），不要让 mvn 直接向终端刷输出
- `mvn test` 需加 `-DforkCount=0`（避免 surefire fork JVM 也踩中文路径坑）
- 不跑集成测试（`LlmModelIntegrationTest` 需 MySQL）；只跑 Mockito 单测
- MyBatis-Plus 在 Mockito 单元测试里 Lambda 包装器会抛 `can not find lambda cache`（MP 需要 Spring 容器初始化 Entity 元数据）→ 全项目统一改用 **QueryWrapper/UpdateWrapper + 字符串列名**（如 `"category_id"`、`"is_active"`），Service 层更稳、测试零配置
- MP 3.5.7 的 `TableInfoHelper.initTableInfo` 签名第一个参数是 `MapperBuilderAssistant`（不是 `GlobalConfig`），不要记错

## 协作约定
- 一个功能一个流程：用户一句话 → 写极简 spec（≤30 行）→ 用户确认 → 实现并编译通过 → 用户手动验证 → 下一功能
- 不主动扩大范围，spec 没写的不实现，不引入未讨论的框架
- 代码生成后不自动编译运行，只检查质量；编译验证用 `mvn.cmd -B -q ... *> build.log`
- 回复中文，代码注释写详细
- 新增 @ConfigurationProperties 包后，RecruitApplication 的 `@ConfigurationPropertiesScan` 要同步扩 basePackages
- **`@MapperScan` 必须精确到 mapper 子包**（当前为 `com.recruit.category.mapper` / `com.recruit.user.mapper` / `com.recruit.llm.mapper` / `com.recruit.mailbox.mapper` / `com.recruit.tool.mapper`）；曾误写成 `@MapperScan("com.recruit")`，MyBatis 把 service 层接口也注册成 Mapper Bean，导致 `UnsatisfiedDependencyException: expected single matching bean but found 2`
- **Flyway baseline 坑**：在非空库上首次启用 Flyway 时，`CREATE TABLE IF NOT EXISTS` 会因旧表存在被跳过，历史记录却照样写入 → 表结构仍是旧的。开发环境优先 `docker compose down -v` 删库重建；必须保留数据时写 ALTER 补丁脚本（参考 V3 用 INFORMATION_SCHEMA 判断）
- 排查"后端表现"类问题先用真实 HTTP 证据：`curl.exe` 传 JSON 时**必须用文件 `--data-binary @file.json`**，PowerShell 内联引号会被吞导致 JSON 解析失败（返回 500「系统繁忙」，属假故障）
- **避免 LambdaQueryWrapper/LambdaUpdateWrapper** 在 Service 层使用（测试不友好），统一用字符串列名的 QueryWrapper/UpdateWrapper

## 阶段⑬ 工具治理 + 多Agent + 评测治理（P1/P2/P3，2026-11-28）
- **P1 工具启停**：`ToolSwitch` 接口 + `DbToolSwitch`（读 `agent_tool.enabled`，30s 缓存 + 管理端变更 invalidate）；`AgentToolExecutor` 执行前拦截，`MailboxTools` 五个 IMAP 工具也接入，杜绝旁路；停用工具直接返回可读错误，不执行任何业务逻辑
- **P1 长任务统一**：`async_task` 表（V17）+ `AsyncTaskService`（独立线程池、同用户+类型+bizId 幂等、按类型看门狗超时、仅 PENDING 可取消）；新端点 `/mail-sync/accounts/{id}/sync-task`、`/resumes/{id}/reparse-task`、`/matches/run-task`，查询侧 `/tasks/{id}`、`/tasks`、`/tasks/{id}/cancel`；新增工具 `getTaskStatus`；旧同步/重解析/匹配接口保留兼容
- **P2 子 Agent 分层**：`com.recruit.agent.subagent` 下 `MailAgent / ClassifyAgent / ResumeAgent / RecruitFlowAgent` 四个 AiServices 接口 + `SubAgentFactory`（按当前用户激活模型构建、代理按模型实例 LRU 缓存 64、每域仅绑定本域工具）
- **P2 agent-as-tool 编排**：`AgentDelegationTools` 暴露 `askMailAgent / askClassifyAgent / askResumeAgent / askRecruitFlowAgent`；独立委派线程池（4 线程）避免与工具池自锁，复制 SecurityContext，超时由 `agent.subagent.timeout-seconds`（默认 120s）控制；`agent.subagent.delegation-enabled=false` 时不向主 Agent 下发委派工具（回退单 Agent）
- **P2 附件简历入库**：`MailResumeImportService` 在分类判定为简历后异步导入（附件名白名单 → IMAP 按 UID 回源下载 → `ResumeService.importFromEmail` 落盘解析 → 回写 `mail_classification.import_status/resume_id`）；新增工具 `importResumeFromMail` 支持人工/Agent 触发；`(user_id, source_mail_id)` 唯一索引保证幂等（V16）
- **P3 评测采集**：`tool_call_log` 表（V19）由 `AgentToolExecutor` 每次调用异步落库（工具、用户、本轮输入、读写标记、成功、耗时）；`AgentQueryContext` ThreadLocal 携带本轮用户输入，对话结束清理
- **P3 指标与看板**：`GET /eval/metrics`（工具选择准确率 / 长任务 P95 / 写操作误触发率）、`GET /eval/samples`、`POST /eval/samples/{id}/annotate`（写期望工具，回流准确率）；前端 `/eval` 评测看板（指标卡 + 样本筛选 + 标注弹窗）
- **新增迁移**：V16 邮件附件简历导入（含 resume.source_mail_id / 分类导入状态）、V17 异步任务、V18 多Agent编排工具（resume.source + 委派/入库工具注册）、V19 工具调用日志；V16/V18 使用 INFORMATION_SCHEMA 条件 ALTER，幂等可重复执行
- **启动注意**：重启后端自动执行 V16~V19；委派功能需当前用户已激活支持 function calling 的模型；评测日志在「评测看板」标注后才会产生准确率（未标注时准确率显示 0）

## 阶段⑰ 流式对话工具身份丢失修复（2026-11-28）
- **现象**：邮箱已绑定（`user_mailbox` 有 verified=1 且 is_default=1），但聊天问"我有几个邮箱"时 Agent 回答"请先登录邮箱账户"；`tool_call_log` 中该次 `listUserMailboxes` 记录 `user_id=NULL`、`success=0`
- **根因**：流式对话的工具调用发生在模型 HTTP 客户端回调线程（OkHttp/JDK HttpClient），`SecurityContextHolder` 是 ThreadLocal，回调线程没有登录上下文 → 工具内 `CurrentUserHolder.getUserId()` 为 null → 抛 401「未登录」
- **修复**：新增 `com.recruit.agent.service.ContextualStreamingChatModel`，包装 `StreamingChatModel`，在 `onPartialResponse/onCompleteResponse/onError` 回调外层还原发起对话时的 SecurityContext（含 AiServices 内部的"执行工具→再次请求模型"循环），执行后恢复原值；`AgentChatService.streamingAssistantOf` 改用包装模型，流式代理缓存键加入 `userId`
- **埋点**：`AgentToolExecutor` 在工具线程 userId 为 null 时告警（含线程名）；`AgentChatService.chatStream` 在 SSE 工作线程取不到用户时告警
- **回归用例**：`ContextualStreamingChatModelTest`（子线程回调模拟模型客户端）覆盖：回调线程能取到用户、`AgentQueryContext` 兜底可取本轮问题/会话、使用包装时快照身份、未登录时降级为 null

## 阶段⑱ 记忆双轨架构 + 配置中心（2026-11-28）
- **短期记忆内存层**：`ShortTermMemoryCache`（`userId:sessionId` → 最近 N 轮，synchronized + LinkedHashMap accessOrder）。三道防泄漏闸门：单会话轮数上限、TTL 空闲淘汰（默认 180 分钟）、总会话数 LRU（默认 500）；`MemoryCleanupScheduler` 每日兜底清扫
- **双轨读写**：`AgentMemoryServiceImpl.capture` 同时写库 + 写缓存；`buildContext` 的短期部分优先读缓存，未命中（重启/多实例/被淘汰）回落 `agent_memory`，行为与改造前一致
- **检索增强**：`loadRelevant` 增加轻量相关度打分（关键词命中率 70% + 重要度 30%），按 `retrieval-threshold`（0~100，默认 0=不过滤）过滤；全部低于阈值时保留原结果，避免"调高阈值后完全失忆"
- **配置中心**：V23 新增 `memory_config` 单行表；`MemorySettingsService` 提供 60 秒内存快照 + yml 兜底；`GET /memories/config`（登录用户可读）、`PUT /memories/config`（仅 ROOT，参数范围校验，保存后立即生效）
- **新增配置项**：`memory.short-term-ttl-minutes` / `memory.retrieval-threshold` / `memory.max-cached-sessions`（仅作 yml 兜底默认值，实际以 DB 为准）
- **测试**：`ShortTermMemoryCacheTest`（轮数上限、TTL 过期、LRU、空会话、清空、定时清扫）、`MemorySettingsServiceTest`（回退默认值、ROOT 更新立即生效、非 ROOT 403、越界校验、NULL 列补齐）；`AgentMemoryServiceImplTest` 构造参数已随之更新

## 阶段⑲ E2E 缺陷修复 D1/D2/D3（2026-11-28）
- **D1 流式中文乱码（含落库乱码）**：根因是 LangChain4j 1.0.0 的 `DefaultServerSentEventParser` 用 `new InputStreamReader(InputStream)`（未指定字符集）解析 SSE，中文 Windows（Java 17 默认 GBK）把 UTF-8 字节按 GBK 解码。修复：新增 `com.recruit.llm.support.Utf8SseHttpClientBuilder`，包装 JDK HttpClient 并把流式入口的 parser 强制替换为 UTF-8 版本；`ChatModelFactory.doBuildStreaming` 注入该 builder。同步接口用 `BodyHandlers.ofString()`（缺省 UTF-8）不受影响。
- **D2「停止生成」按钮常驻 / 输入框禁用**：前端 `chatStream` 原本要等服务端 EOF 才返回；`SseChatStreamSink` 的多线程写（模型回调线程 + 心跳线程）可能瞬时失败后永久置 `closed` 丢掉 `done`。修复：① `chatStream` 收到 `done/error` 立即退出读循环并主动 `reader.cancel()`；② 增加 90s 静默看门狗（后端心跳 15s/次）；③ `Chat.vue` 先复位 `loading/streaming` 再做后续刷新；④ sink 所有 emitter 写操作加锁，`done/error` 走 `sendTerminal`（即使此前被误标 closed 也补发）；⑤ `AgentChatService` 取消分支也补发 `done`。
- **D3「我有几个邮箱？」不调用工具**：日志确认该轮已下发 `listUserMailboxes`，但短期记忆把历史错误回答（"助手：请先登录邮箱账户…"）注入提示词，7B 模型原样复述。修复：`AgentMemoryServiceImpl.format` 的短期记忆只注入「用户：」部分，丢弃「助手：」部分，并在记忆头明确"禁止直接复述历史助手回答"；`MailAssistant` 规则 8 补充"我有几个邮箱/绑定了哪些邮箱/邮箱数量"必须调用 `listUserMailboxes`。
- **测试**：新增 `Utf8SseHttpClientBuilderTest`（UTF-8 SSE 解析回归）；`AgentMemoryServiceImplTest` 更新注入断言并新增"历史助手回答不注入"用例。按用户约定未自动编译/未运行测试类。

## 阶段⑳ 面试邀约日程同步补齐 + AI 语音面试能力核查（2026-11-28）
- **面试邀约现状（已实现，无需重写）**：`com.recruit.interview` 已覆盖「候选人通知（HTML 邀约邮件）→ 时间协调（3 个候选时间段 + 匿名 token 确认/拒绝）→ 会议创建（Jitsi，开始前 10 分钟）→ 提醒通知（候选人 + 面试官双发）→ 状态机与全链路操作日志 → 失败退避重试 → 僵尸任务恢复」；接口 `/recruit/interviews/**`，匿名确认/拒绝已在 SecurityConfig 放行；Agent 侧仅有只读工具 `listInterviewInvitations`。
- **本次补齐「日程同步」缺口**：`InterviewMailService` 新增 iCalendar（RFC 5545）生成与 `.ics` 附件（`buildIcs` / `attachIcs`，UTC 时间、CRLF、会议链接写入 DESCRIPTION/LOCATION/URL、提前 N 分钟 VALARM）；新增 `sendConfirmed` 确认邮件；`InterviewInvitationService.confirm` 在确认成功后 best-effort 补发确认邮件（try-catch，失败只告警，不影响确认与定时任务）；`sendReminder` 同步附带 `.ics`。外部日历服务（CalDAV/飞书/Graph）仍未接入，当前采用「邮件附件一键入日历」的零依赖方案。
- **新增测试**：`InterviewMailServiceTest`（.ics 字段/链接/提醒、时间缺失返回空、结束时间兜底 1 小时）；按用户约定未自动编译/未运行测试类。
- **AI 语音面试核查结论：未实现，且设计要求中明确排除音视频面试**：
  - 代码库无 WebSocket 服务端（只有文本 SSE `/llm/chat/stream`）、无 `getUserMedia/MediaRecorder/SpeechRecognition/AudioContext`（前端）、无 ASR/TTS/audio/语音 相关实现或依赖；
  - 无面试会话/问答状态机/题库/录音转写表；仅有邀约调度表与操作日志；
  - `docs/09-recruit-email-agent-ssd-agent-runtime.md` 明确「本文不覆盖：招聘官网、Offer、背调、音视频面试」；
  - 多语言仅能靠文本 LLM 对话实现，不构成「语音面试」；智能提问引导、实时语音识别、面试过程记录均缺失。
- **并发结论**：100 人/小时 ≈ 0.028 QPS，面试邀约 REST 与定时任务无压力（任务按 `WAITING→RUNNING` 条件更新认领，单轮最多 20 个）；真正的瓶颈在 SMTP 与 LLM 匹配，不在邀约接口。实时语音面试若后续实现，需单独评估 WebSocket 长连接、STT/TTS 并发与外部服务配额。

## 阶段㉑ 面试邀约页面重设计与完整业务逻辑（2026-11-28）
- **数据库 V25**：`interview_invitation` 新增 `interview_mode`（ONLINE/ONSITE）、`location`、`note`、`expire_at`；全部条件化 ALTER，幂等可重复执行。
- **后端接口**：
  - `POST /interviews/invite` 扩展为统一请求：支持 `matchId` 或 `resumeId + jdId` 两种对象选择，支持 1-5 个自定义时间段、`interviewMode`、现场 `location`、`note`；后端完成归属/邮箱/默认邮箱/重复/时间段/地点/说明全量校验。
  - 新增 `GET /interviews/check`（重复邀约预校验）、`GET /interviews/stats`（状态统计）；`GET /interviews` 增加 `keyword` 候选人姓名/邮箱搜索。
  - `POST /interviews/{id}/resend` 扩展：待确认仅重发；已过期/已拒绝/已取消可传入新的候选时间段重新生成令牌与会议链接（未传则用默认时间段），旧链接失效并取消历史提醒任务；`cancel` 允许已建会状态。
  - 定时任务按 `interview_mode` 决定是否建会：现场面试直接发提醒；过期扫描改为优先 `expire_at`，历史数据回退 `create_time + TTL`。
- **邮件与日历**：邀约/确认/提醒三封邮件均按线上/现场展示会议链接或地点与补充说明；`.ics` 的 LOCATION/URL/DESCRIPTION 同步适配。
- **前端**：重写 `frontend/src/views/Interviews.vue`，包含状态统计卡片、候选人搜索、状态筛选、两步发起抽屉（岗位/候选人 → 方式/地点/时间段/说明）、重复邀约即时警告、详情抽屉（状态提示、时间段高亮、操作日志）、重发/重新邀约/取消/重试二次确认、30 秒静默轮询状态通知、768px 以下卡片式移动端布局；`api/interviews.ts` 增加 `createInterview/checkInterview/getInterviewStats` 与类型。
- **设计文档**：[docs/10-interview-invitation-redesign.md](file:///d:/本地项目仓库/agent/docs/10-interview-invitation-redesign.md)（业务流程、交互时序、组件结构、状态与校验分支、接口清单、响应式与验收要点）。
- **测试**：沿用既有 `InterviewInvitationServiceTest/InterviewSchedulerTest/InterviewToolsTest/InterviewMailServiceTest`；按用户约定未自动编译/未运行测试类。

## 阶段㉒ 邮件详情附件展示与全链路演示成片（2026-11-29）
- **后端**：`MailMessageDetailVO` 新增 `attachments: List<String>`；`MailSyncService.detail` 将 `mail_message.attachment_names`（逗号分隔）拆分为文件名列表返回，空值返回空列表。
- **前端**：`Chat.vue` 本地副本详情映射 `hasAttachment` 与 `attachments`，抽屉展示附件标签，空正文提示「该邮件无正文，内容见附件」；`api/mailSync.ts`、`api/mailboxMail.ts` 补齐类型。
- **演示成片**：`docs/企业招聘智能体-全链路演示视频.mp4`（1920×1080，4 分 30 秒），链路：查绑定邮箱 → 查最近邮件（卡片）→ 邮件详情抽屉 → 邮件分类/待审 → 附件导入简历（确认门禁）→ 简历完整度分析 → 岗位匹配（确认门禁 + 五维得分）→ 视频面试邀约（确认门禁 + 状态核对）→ 执行轨迹 → 片尾。
- **演示数据**：邮箱 `2046235880@qq.com`（111 封已同步）、邮件 219（代曜荣简历）、简历 id=3、岗位 id=2；成片期间曾清理 interview_invitation/reminder/operation_log、chat_session/chat_message、tool_call_log、agent_memory，保留邮箱、邮件、简历与匹配结果。

## 阶段㉓ AI 面试官 MVP（2026-11-29，V27）
- **数据库 V27**：新增 `ai_interview`（场次：token/状态/轮次/简历与岗位正文快照/四维评分/报告结论/链接有效期）与 `ai_interview_qa`（逐轮问答，唯一键 `interview_id + round_no`）；`invitation_id` 唯一，一份面试邀约对应一场 AI 面试。
- **后端（`com.recruit.interview.ai`）**：
  - 管理端（需登录）：`POST /interviews/{invitationId}/ai-interview` 创建或复用场次并返回候选人链接；`GET` 查询场次+问答+报告；`POST /cancel` 取消。
  - 候选人端（匿名，仅凭 token）：`GET /interviews/public/ai/{token}` 查询状态；`POST /start` 生成第 1 题；`POST /answer` 提交回答并推进/评分；`POST /finish` 提前结束评分。`SecurityConfig` 已放行 `/interviews/public/ai/**`。
  - 模型：按邀约归属用户 `resolveActiveModelForUser` + `ChatModelFactory.build` 出题与评分；固定轮数默认 6，结束时输出严格 JSON（专业能力/项目经验/沟通表达/岗位匹配各 0-25 + 总分 + 优点/风险/建议/总体评价）。
  - 容错：出题异常回退预置问题，评分异常回退 0 分并保留模型原始返回；作答使用 `answer IS NULL` 条件更新防重复提交；链接过期自动置 EXPIRED；管理操作按 `user_id` 行级隔离（越权 403）。
- **配置**：`interview.ai.total-rounds=6`、`token-ttl-hours=24`、`answer-max-length=2000`；`interview.candidate-page-base-url`（默认 `http://localhost:5173`）用于拼接候选人链接 `/interview/room?token=xxx`。
- **前端**：新增 `api/aiInterview.ts`、公开页面 `views/InterviewRoom.vue`（欢迎页 → 逐轮问答 → 评分报告，移动端适配），路由 `/interview/room` 标记 `public` 免登录；`Interviews.vue` 桌面表格/移动卡片/详情抽屉新增「AI 面试」入口，弹窗展示并复制候选人链接，已完成可打开报告抽屉查看四维得分与问答记录；公开请求通过 `skipAuth` 不携带 Authorization，避免残留过期 token 被判 401。
- **邀约邮件自动附带 AI 面试链接**：`AiInterviewService.ensureRoomUrlForInvitation` 在无 SecurityContext 的线程也可用（自动匹配场景），异常/未激活模型时降级返回 null 不阻断发信；`InterviewInvitationService.createInvitation` 与 `resend` 在发送邀约/重新邀约邮件前确保场次并传入链接；`InterviewMailService.sendInvitation` 新增三参重载，邀约 HTML 在视频会议/面试地点之后展示「AI 在线初面」入口按钮（2 参旧重载保留，不破坏历史调用）。
- **测试**：新增 `AiInterviewServiceTest`（无效 token、状态校验、过期、答满自动评分、评分解析失败兜底、越权 403、开始出题）；按约定未自动编译、未运行测试类。

