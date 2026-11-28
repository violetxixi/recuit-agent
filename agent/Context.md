# 项目概览 Context

> 供其他 agent 快速了解本项目。每 5 轮对话更新一次。

## 项目定位
企业招聘邮箱监理筛选及面试智能体（Agent-first 产品）。从零搭建，一个功能一个 spec 迭代。

## 技术栈
- **后端**：Java 17、Spring Boot 3.3.5、Spring Security 6.2、MyBatis-Plus 3.5.7、JJWT 0.12.6、LangChain4j 1.0.0（`langchain4j-open-ai`，走 `ChatModel` API）
- **数据库**：MySQL 8（宿主机 3307 → 容器 3306，root/root，库名 `recruit`）、Redis 7（6379，AOF），由 `docker-compose.yml` 编排；**Flyway 10.10** 版本化迁移（`src/main/resources/db/migration/V1~V8`）
- **前端**：Vue 3 + Vite 5 + Element Plus + TypeScript + Pinia + Vue Router + Axios，目录 `d:\本地项目仓库\agent\frontend`（与后端 `agent\agent` 同级），Vite proxy `/recruit → http://localhost:8080`
- **通信**：同步 REST（`/llm/chat` 同步返回纯文本，暂无 SSE）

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
- **判定链路**：`ResumeRuleEngine` 规则预筛（主题/正文/附件名与扩展名/发件人/营销负向）→ 分数 ≥0.85 直接简历、≤0.15 直接非简历；中间态才调当前用户激活模型，要求严格 JSON（isResume/confidence/reason），置信度 ≥0.75 自动通过，否则转人工；无模型/超时/非法 JSON/队列满 全部降级 PENDING_REVIEW，绝不强制分类
- **触发**：`MailSyncService.doSync` 成功收尾收集本轮 mail_id 并发布 `MailSyncedEvent(userId, mailboxId, reset, mailIds)`；`MailClassifyService` 用 `@EventListener` 提交到专用线程池（默认 4 线程 / 500 队列），同步主流程零阻塞；全量重扫时按邮箱清理旧分类与标注
- **性能**：规则路径毫秒级；LLM 路径用 `ChatModelFactory.build(config, Duration)` 的固定超时实例（默认 15s，超时转人工），4 线程可支撑约 16 封/分钟（≥10 封/分钟）；每封记录 `cost_ms`
- **接口**（`/recruit/mail-classify`，全部需登录，userId 只取 JWT，行级隔离）：
  - `GET /?status=&page=&size=` 分类记录分页（默认前端看 PENDING_REVIEW）
  - `GET /stats` 自动通过/待审核/已审核/简历数 + 自动分类准确率（人工真值对比）+ 平均耗时
  - `GET /{id}` 详情（解密正文）；`POST /{id}/review {isResume}` 人工审核（仅 PENDING 可审核，更新状态、写 MANUAL 标注、`synced_to_resume=1`）
- **前端**：`api/mailClassify.ts` + `views/MailClassify.vue`（统计卡片、状态筛选、列表、详情抽屉、确认简历/非简历），路由 `/mail-classify` 与侧边栏「邮件分类」
- **测试**：`ResumeRuleEngineTest`（四维命中/营销负向/混合态/面试邀约/CV 英文附件）+ `MailClassifyServiceTest`（规则直判不调模型、LLM 低/高置信、非法 JSON、幂等跳过、审核落库+标注、重复审核拒绝、越权 403、统计准确率）
- **注意**：本地存量邮件（V9 之前同步的）没有 `attachment_names`，需全量重扫后分类的附件维度才完整；`mail.classify.llm-timeout-ms` 已由 2s 调整为 15s 以提高自动通过率，若模型仍频繁超时可继续调大（吞吐会相应下降），吞吐不足则调小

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
