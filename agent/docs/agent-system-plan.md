# 企业招聘智能体：Agent 体系与工具能力规划方案

> 适用范围：当前项目「企业招聘邮箱监理筛选及面试智能体」（后端 Spring Boot 3 + LangChain4j 1.0.0）。
> 本文档只做规划分析，不涉及代码改动。文中「现状」以当前工作区代码为准。

---

## 0. 现状速览（规划的事实基线）

| 维度 | 现状 |
| --- | --- |
| 对话入口 | `MailAssistant` / `StreamingMailAssistant`（LangChain4j AiServices 声明式，单 Agent） |
| 工具绑定 | 5 个工具包、19 个 `@Tool`，全部由 `AgentChatService` 统一挂载 |
| 工具清单 | `MailboxTools`(5)：listMails / searchMails / getMailDetail / markMailRead / markMailUnread<br>`MailClassifyTools`(7)：listUserMailboxes / listMailboxMails / classifyMail / listMailClassifications / getMailClassificationDetail / reviewMailClassification / getMailClassifyStats<br>`ResumeTools`(4)：listResumes / getResumeDetail / reparseResume / updateResumeFields<br>`JobMatchTools`(2 只读)：listJobs / listMatchResults<br>`InterviewTools`(1 只读)：listInterviewInvitations |
| 工具治理 | `AgentToolExecutor` 统一超时/重试/异常/统一 JSON；`tool_category`+`agent_tool` 表做目录元数据 |
| 记忆 | `memory` 模块：自动召回（拼提示词）+ 异步捕获，**不是可调用工具** |
| MCP | 独立协议通道（echo / current_time / system_info），与聊天 Agent 工具互不影响 |
| 未接入聊天的业务 | 岗位 JD 写入、简历-岗位匹配执行、面试邀约写操作、邮件同步触发、模型/工具目录管理 |

**结论**：当前是「单 Agent + 全量工具」形态。业务域已经清晰（邮箱 / 分类 / 简历 / 招聘流程），但聊天侧只覆盖了前三个域，且 16 个工具全量下发会随工具增长继续膨胀。

---

## 1. 全量任务场景梳理

### 1.1 任务清单（输入 / 输出 / 流程 / 依赖）

| ID | 任务场景 | 输入 | 输出 | 执行流程 | 依赖资源 |
| --- | --- | --- | --- | --- | --- |
| S1 | 实时邮件查询与筛选 | 关键词、发件人、日期范围、条数 | 邮件摘要列表（序号/主题/发件人/时间/已读） | 解析当前用户默认邮箱 IMAP 配置 → IMAP 只读检索 → 摘要化 | 邮箱绑定、IMAP 配置、网络 |
| S2 | 邮件详情查看 | 邮件序号 | 完整正文、收发件人、附件名、时间 | 同上，READ_ONLY 拉取单封 | IMAP |
| S3 | 邮件状态维护 | 邮件序号、已读/未读 | 操作结果 | IMAP STORE 标记 | IMAP（写） |
| S4 | 多邮箱与本地邮件浏览 | 无 / mailboxId、关键词 | 邮箱清单（默认/同步状态/邮件数）／本地已同步邮件列表 | 查 `user_mailbox` → 查 `mail_message` | 数据库、同步结果 |
| S5 | 邮件简历分类 | mailId；或直接查分类结果 | 是否简历、置信度、判定依据、状态 | 规则引擎 → 必要时活跃 LLM → 落 `mail_classification`（幂等） | 分类服务、LLM、加解密 |
| S6 | 分类人工审核 | 分类记录 id、是否简历 | 审核后状态 + 标注回流 | 校验归属与 PENDING_REVIEW → 更新状态 → 写标注表 | 数据库（写） |
| S7 | 分类效果统计 | 无 | 总数/自动通过/待审核/已审核/准确率/平均耗时 | 聚合查询 | 数据库 |
| S8 | 简历库管理 | 关键词、解析状态、简历 id、修正字段 | 简历摘要/详情/重解析结果 | 文件存储 → 文本抽取或图片识别 → 规则解析 → 落库 | 文件系统、LLM（图片）、数据库 |
| S9 | 岗位 JD 管理 | 关键词、JD 字段 | JD 列表/详情 | 关键词分页查询 | 数据库 |
| S10 | 简历-岗位匹配 | jdId、resumeIds（可选）、权重 | 五维评分、匹配点/不足、总分 | 加载 JD/简历 → 五维规则评分 → upsert → 触发邀约阈值判断 | 数据库、匹配服务、面试服务 |
| S11 | 面试邀约处理 | 状态、邀约 id | 邀约列表/详情/操作日志；取消/重发/重试结果 | 状态机流转 + 邮件发送 + 定时任务 | 数据库、邮件服务、调度器 |
| S12 | 对话上下文与长期记忆 | 用户输入、会话 id | 注入记忆后的提示词；本轮记忆沉淀 | 召回短期/长期/关键事实 → 拼提示词 → 异步抽取记忆 | 记忆模块、LLM |
| S13 | 系统配置（模型/工具目录/用户） | 管理表单 | 配置结果 | 管理后台 REST | **不进入 Agent 任务域** |
| S14 | 邮件同步（定时/手动） | mailboxId | 同步状态、增量结果 | IMAP 全量/增量拉取 → 幂等落库 → 发分类事件 | IMAP、锁、调度器 |

### 1.2 场景归域

- **邮件域**：S1、S2、S3、S4、S14（S14 只暴露"状态查询"，不暴露"触发同步"）
- **分类域**：S5、S6、S7
- **简历域**：S8
- **招聘流程域**：S9、S10、S11
- **通用能力（非任务域）**：S12 记忆、S13 管理后台

---

## 2. Agent 规划：4 个业务 Agent + 1 个总控

### 2.1 角色清单

| 编号 | Agent | 一句话职责 | 负责场景 | 明确不做 |
| --- | --- | --- | --- | --- |
| A0 | **总控编排 Agent**（Orchestrator） | 理解意图、选择子 Agent/工具、汇总结果、维护对话与记忆 | S12 + 跨域协调 | 不直接读写业务数据；不做权限判定以外的业务规则 |
| A1 | **邮件助理 Agent** | 邮件与邮箱的读取、检索、状态维护、同步状态查询 | S1–S4（S14 只读状态） | 不做分类判定、不改简历、不触发同步 |
| A2 | **邮件分类 Agent** | 简历邮件识别、人工审核、分类质量统计 | S5–S7 | 不读 IMAP 原始邮件、不改简历字段 |
| A3 | **简历解析 Agent** | 简历检索、详情核对、重新解析、字段人工修正 | S8 | 不做岗位匹配、不发面试邀约、不连接邮箱 |
| A4 | **招聘流程 Agent** | 岗位 JD、简历-岗位匹配、面试邀约状态与操作 | S9–S11 | 不做邮件原文检索、不改简历解析字段 |

**Agent 总数 = 5（含总控）**，每个业务 Agent 工具数控制在 4–7 个。

### 2.2 职责边界与协作关系

```
用户
 │
 ▼
A0 总控编排（意图识别 / 任务拆解 / 结果汇总 / 记忆注入）
 ├─▶ A1 邮件助理 ──(mailId)──▶ A2 分类 Agent
 ├─▶ A2 分类 Agent ──(分类结论/附件)──▶ A3 简历 Agent
 ├─▶ A3 简历 Agent ──(resumeId)──▶ A4 招聘流程 Agent
 └─▶ A4 招聘流程 Agent（JD → 匹配 → 邀约）
```

**跨域交接只传 id 与结论，不复制业务逻辑**：

- A1 → A2：`listMailboxMails` 返回 `mailId` → A2 `classifyMail(mailId)`
- A2 → A3：分类为简历后，附件入库属跨域动作，需 A0 编排（P2 再实现 `importResumeFromMail`）
- A3 → A4：`listResumes` 返回 `resumeId` → A4 `runMatch(jdId, resumeIds)`

### 2.3 数量取舍依据（为什么不更多、不更少）

| 备选方案 | 结论 | 原因 |
| --- | --- | --- |
| 单 Agent 挂全部工具（现状延续） | 仅作为现阶段过渡 | 工具已 16 个并将增至 25+；全量下发导致模型选择错误率上升、提示词膨胀、写操作误触发风险变大 |
| 8+ Agent（同步 Agent、记忆 Agent、模型管理 Agent…） | 不采用 | 同步是调度任务、记忆是横切能力、模型管理是 ROOT 后台职责，都没有独立"用户对话任务"，拆分只增加路由层级与延迟 |
| 按"读/写"拆 Agent | 不采用 | 同一业务域的读写强关联（先查 id 再操作），按读写拆会导致跨 Agent 往返，且权限差异应在工具层而非 Agent 层表达 |
| **按限界上下文拆 4 业务 Agent + 1 总控** | **采用** | 与现有代码模块一一对应（mailbox/mailclassify/resume/interview+resume.match），域内聚、域间低耦合，工具规模落在模型可靠区间 |

---

## 3. 工具能力清单

### 3.1 分类原则

- **基础通用工具**：与招聘业务无关、可被任意 Agent 复用（时间、当前用户信息、MCP 基础能力）。
- **业务专属工具**：只属于一个业务域，仅绑定给对应 Agent，避免跨界误调用。
- **管理类能力**：模型管理、工具目录维护、用户管理、邮箱绑定/解绑、记忆清空 —— **一律不开放给聊天 Agent**，保留在管理后台（ROOT/本人）。

### 3.2 基础通用工具

| 工具 | 功能 | 入参 | 出参 | 权限 | 现状 |
| --- | --- | --- | --- | --- | --- |
| `current_time` | 当前时间（可指定时区） | timezone? | ISO 时间 | 登录用户 | MCP 已有，聊天侧**暂不引入**（模型对本场景非必需） |
| `getCurrentUserProfile` | 当前登录用户 id/用户名/角色/默认邮箱摘要 | 无 | 用户摘要 | 登录用户 | **待建（可选）**，用于减少"我的邮箱是哪个"的追问 |
| `searchMemories` | 检索长期记忆 | 关键词、类型、条数 | 记忆条目 | 仅本人 | **暂不开放**：记忆由系统自动召回，显式开放会引入隐私与一致性风险 |

### 3.3 A1 邮件助理 Agent 工具

| 工具 | 读/写 | 功能 | 入参 | 出参 | 权限与约束 | 现状 |
| --- | --- | --- | --- | --- | --- | --- |
| `listMails` | 读 | 实时收件箱列表 | limit?≤50, offset? | count + 摘要列表 | 默认邮箱；IMAP 只读 | ✅ |
| `searchMails` | 读 | 关键词/发件人/日期筛选 | keyword?, from?, startDate?, endDate?, limit? | 摘要列表 | 日期 yyyy-MM-dd；只读 | ✅ |
| `getMailDetail` | 读 | 单封邮件完整内容 | messageNumber | 主题/正文/附件名 | READ_ONLY，不改已读 | ✅ |
| `markMailRead` / `markMailUnread` | 写 | 标记已读/未读 | messageNumber | 操作结果 | 写操作需用户确认；不重试 | ✅ |
| `listUserMailboxes` | 读 | 多邮箱清单与同步状态 | 无 | mailboxId/地址/默认/IMAP/同步状态/最近同步/邮件数 | 仅本人 | ✅ |
| `listMailboxMails` | 读 | 本地已同步邮件列表 | mailboxId, keyword?, limit? | mailId/主题/附件/已读/分类结论 | 仅本人 | ✅ |
| `getMailSyncStatus` | 读 | 单邮箱同步进度 | mailboxId | 状态/进度/最近同步时间 | 仅本人 | **待建（可选）**：`listUserMailboxes` 已覆盖主要字段，优先级低 |
| ~~`triggerMailSync`~~ | — | 触发同步 | — | — | **不开放**：耗时长（约 60s），走页面按钮/定时任务，避免阻塞对话 | — |

### 3.4 A2 邮件分类 Agent 工具

| 工具 | 读/写 | 功能 | 入参 | 出参 | 权限与约束 | 现状 |
| --- | --- | --- | --- | --- | --- | --- |
| `classifyMail` | 写 | 对单封邮件立即分类 | mailId | 是否简历/置信度/依据/命中规则/正文摘要 | 幂等；不覆盖人工审核；需确认 | ✅ |
| `listMailClassifications` | 读 | 分类结果列表 | status?, limit? | 分类 id/主题/状态/置信度 | 状态枚举校验；仅本人 | ✅ |
| `getMailClassificationDetail` | 读 | 分类详情（含正文） | classificationId | 全部字段 + 正文（截断 2000 字） | 仅本人 | ✅ |
| `reviewMailClassification` | 写 | 人工审核 | classificationId, isResume | 更新后状态/标注 | 仅 PENDING_REVIEW；写操作需确认；不重试 | ✅ |
| `getMailClassifyStats` | 读 | 分类质量统计 | 无 | 数量/准确率/平均耗时 | 仅本人 | ✅ |
| ~~`reclassifyMail`~~ | — | 强制重分类 | — | — | **暂不开放**：会覆盖既有结论，与幂等/审核回流冲突，需另行设计 | — |

### 3.5 A3 简历解析 Agent 工具

| 工具 | 读/写 | 功能 | 入参 | 出参 | 权限与约束 | 现状 |
| --- | --- | --- | --- | --- | --- | --- |
| `listResumes` | 读 | 简历列表 | keyword?, parseStatus?, limit? | 简历 id/状态/关键字段 | 仅本人 | ✅ |
| `getResumeDetail` | 读 | 简历详情（结构化 + 原文） | resumeId | 全字段 + 原文（截断 3000 字） | 仅本人 | ✅ |
| `reparseResume` | 写 | 重新解析 | resumeId | 新解析结果 | 写操作需确认；图片走多模态模型，超时 120s；不重试 | ✅ |
| `updateResumeFields` | 写 | 人工修正字段 | resumeId + 9 个可选字段 | 更新后摘要 | 只覆盖非空字段；写操作需确认；工作年限 0~80 | ✅ |
| `importResumeFromMail` | 写 | 把分类为简历的邮件附件导入简历库 | mailId 或 classificationId | 新简历 id/解析状态 | 跨域（A2→A3）；需附件下载与去重 | **待建（P2）**，依赖附件存储能力 |
| ~~`uploadResume`~~ | — | 上传文件 | 文件二进制 | — | **不开放**：文件上传走 REST + 前端选择器 | — |

### 3.6 A4 招聘流程 Agent 工具

| 工具 | 读/写 | 功能 | 入参 | 出参 | 权限与约束 | 现状 |
| --- | --- | --- | --- | --- | --- | --- |
| `listJobs` | 读 | JD 列表 | keyword?, limit? | JD id/标题/部门/薪资/更新时间 | 仅本人 | ✅（P0） |
| `getJobDetail` | 读 | JD 详情 | jobId | 职责/要求/关键词/原文摘要 | 仅本人 | **待建** |
| `runMatch` | 写 | 执行简历-岗位匹配 | jdId, resumeIds? | 评分列表（总分倒序） | 写操作需确认；批量耗时受控（限条数）；不重试 | **待建** |
| `listMatchResults` | 读 | 匹配结果列表 | jdId?, limit? | 简历名/JD/五维分/总分 | 仅本人 | ✅（P0） |
| `getMatchResultDetail` | 读 | 单条匹配详情 | matchId | 五维分/匹配点/不足/总结 | 仅本人 | **待建** |
| `listInterviewInvitations` | 读 | 邀约列表 | status?, limit? | 邀约 id/候选人/状态/时间 | 仅本人 | ✅（P0） |
| `getInterviewInvitationDetail` | 读 | 邀约详情 + 操作日志 | invitationId | 状态机字段/日志 | 仅本人 | **待建** |
| `cancelInterviewInvitation` | 写 | 取消邀约 | invitationId | 新状态 | 写操作需确认 | **待建** |
| `resendInterviewInvitation` | 写 | 重发邀约邮件 | invitationId | 发送结果 | 写操作需确认；有频率限制 | **待建** |
| `retryInterviewInvitation` | 写 | 重试失败任务 | invitationId | 新任务状态 | 建议**仅管理端**，聊天侧暂不开放 | **待建（不推荐开放）** |
| ~~`confirm/reject`~~ | — | 候选人确认/拒绝 | token | — | **不开放**：候选人通过邮件匿名链接操作，非登录用户 | 已有 REST |

### 3.7 明确不进入工具层的管理能力

| 能力 | 归属 | 原因 |
| --- | --- | --- |
| 模型增删改、激活、连通性测试 | 管理后台（ROOT/本人） | 涉及密钥与全局配置，误调用影响面大 |
| 工具分类/工具元数据维护 | 管理后台（ROOT） | 属于 Agent 自身的配置面，不能由 Agent 改自己 |
| 用户管理、权限分配 | 管理后台（ROOT） | 安全边界 |
| 邮箱绑定/解绑/验证码 | 管理后台（本人） | 涉及邮箱所有权验证与密码加密 |
| 记忆清空/导出 | 管理后台（本人） | 隐私与不可逆操作 |
| 批量简历上传、批量匹配 | 前端 + REST | 文件流与长任务不适合工具调用 |

---

## 4. Agent ↔ 工具映射矩阵

| 工具 | A0 总控 | A1 邮件 | A2 分类 | A3 简历 | A4 招聘流程 |
| --- | :--: | :--: | :--: | :--: | :--: |
| listMails / searchMails / getMailDetail |  | ● |  |  |  |
| markMailRead / markMailUnread |  | ● |  |  |  |
| listUserMailboxes / listMailboxMails |  | ● | ○(只读邮列表用于定位 mailId) |  |  |
| classifyMail |  |  | ● |  |  |
| listMailClassifications / getMailClassificationDetail |  |  | ● |  |  |
| reviewMailClassification / getMailClassifyStats |  |  | ● |  |  |
| listResumes / getResumeDetail |  |  |  | ● | ○(匹配前只读校验) |
| reparseResume / updateResumeFields |  |  |  | ● |  |
| importResumeFromMail | ○(跨域编排) |  | ○(提供 mailId) | ●(执行导入) |  |
| listJobs / getJobDetail |  |  |  |  | ● |
| runMatch / listMatchResults / getMatchResultDetail |  |  |  |  | ● |
| listInterviewInvitations / getInterviewInvitationDetail |  |  |  |  | ● |
| cancel/resendInterviewInvitation |  |  |  |  | ● |
| 记忆召回/捕获（非工具） | ●(提示词级) |  |  |  |  |

图例：● 主要归属 / ○ 受限共享（仅只读或编排用途）

**映射约束**（落地时作为代码评审检查项）：

1. 一个工具最多归属一个 Agent，跨域共享只允许"只读"且需在描述中写明用途。
2. 写工具必须声明"调用前需用户确认"，且 `maxAttempts=1`。
3. 所有工具不接收 `userId`，身份只来自 JWT；ROOT 不跨用户。
4. 工具入参上限：单次列表 ≤50 条；正文/原文截断；禁止返回密钥类字段。

---

## 5. 落地优先级建议

### P0（现状收口，最低风险）—— 已完成
- 保持单 Agent，工具清单维持 19 个（16 个既有 + 3 个只读），新增工具按同一 `@Tool` 规范接入，不引入新框架。
- 统一工具调用审计：`AgentToolExecutor` 每次调用输出 tool 名、userId、成功/失败、耗时（已完成）。
- 写操作确认规则写入系统提示词（已完成）。
- 补 **A4 只读工具**：`listJobs`、`listMatchResults`、`listInterviewInvitations`（已完成，V15 登记工具目录）。

### P1（工具治理，投入小见效快）
- 让 `agent_tool.enabled` 真正生效：构建 AiService 时按启用清单裁剪工具（当前只做目录展示）。
- 意图路由：先用规则/关键词把请求分到"邮件 / 分类 / 简历 / 招聘流程"，只下发该域工具（16 → 4~7），降低误调用与 token。
- 统一长任务策略：匹配、同步、重解析均走"提交任务 + 查询状态"，聊天侧不阻塞等待。

### P2（多 Agent 落地）
- 拆分为 A0–A4 独立 `AiServices` 接口（各自 `@SystemMessage` + 工具子集），由 A0 做 agent-as-tool 编排。
- 实现跨域工具 `importResumeFromMail`（分类 → 简历库），补齐"邮件里的简历自动入库"闭环。
- 记忆深化：长期偏好（如"默认用某模型""审核阈值习惯"）注入 A0 提示词。

### P3（评测与治理）
- 建立离线用例集（每域 10~20 条），度量：工具选择准确率、调用成功率、P95 耗时、写操作误触发率。
- 成本与限流：按用户/工具做 QPS 与并发上限；超时/队列满降级为可读提示（执行器已具备）。
- 人工审核回流闭环：审核标注 → 规则/阈值调优 → 准确率看板。

---

## 6. 规划合理性依据

1. **与代码结构同构**：Agent 边界 = 现有 Maven 包边界（mailbox / mailclassify / resume / interview+match），无跨包强耦合，落地时不需要重构业务层。
2. **工具规模可控**：每个业务 Agent 4–7 个工具，处于模型稳定选择区间；总控不下发业务工具，只做路由与汇总。
3. **权限天然分层**：读工具全员可用、写工具需确认、管理能力不开放 —— 与现有"JWT + 用户隔离 + ROOT 无越权"的安全模型一致。
4. **成本可控**：当前记忆模块已自动召回/捕获，不额外建 Agent；同步/批处理留在后台，不占用对话线程。
5. **可渐进演进**：P0 不改变现有架构即可上线；P1/P2 只在编排层与工具清单上演进，业务 Service 不动。

## 7. 可扩展空间

- **新增业务域**（背调、入职、人才库）：新增一个 `xxx.tool` 工具包 + 一个子 Agent + 一张映射表，不改 A0 以外的代码。
- **MCP 复用**：MCP 通道（echo/current_time/system_info）可按同一工具语义扩展，对外部 IDE/其他 Agent 暴露只读能力；聊天 Agent 与 MCP 保持"工具语义一致、权限各自校验"。
- **工具元数据驱动**：`tool_category` / `agent_tool` 已支持层级分类与启停，后续可直接作为"Agent 可用工具清单"的配置源（P1）。
- **评测扩展**：审计日志 + 标注回流可作为模型/提示词优化的训练与评测数据源。

---

## 8. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| 工具全量下发导致误调用 | 写操作误触发 | P1 按域裁剪 + 写操作确认 + 审计 |
| 长任务（匹配/重解析/同步）阻塞对话 | 超时、体验差 | 统一"任务化 + 状态查询"，聊天侧设超时上限 |
| 邮件正文/简历原文过长 | 上下文膨胀、成本上升 | 工具层截断（已实现 2000/3000 字） |
| 跨域工具（附件入库）涉及文件与去重 | 数据一致性 | P2 单独设计：附件定位、类型校验、去重键、失败转人工 |
| 循环依赖 | 启动失败 | 已在 `LlmModelServiceImpl` 用 `@Lazy` 断开（现状） |

---

## 9. 落地进度（P1 / P2 / P3 已实现）

### P1 工具治理
- `agent_tool.enabled` 全链路生效：`AgentToolExecutor` 统一拦截 + `MailboxTools` 显式校验，停用工具不执行任何业务逻辑；
- 长任务统一"提交-异步查询"：`async_task` + `AsyncTaskService` + `/tasks` 查询/取消接口，覆盖邮件同步、简历重解析、批量匹配；简历重解析工具改为返回 taskId，配合 `getTaskStatus` 跟进。

### P2 多 Agent
- 子 Agent 接口层：`MailAgent / ClassifyAgent / ResumeAgent / RecruitFlowAgent`，由 `SubAgentFactory` 按业务域绑定工具、按模型实例缓存；
- 编排：`AgentDelegationTools` 以 agent-as-tool 方式暴露四个委派工具，独立线程池 + 超时 + 身份透传，支持配置开关与单 Agent 回退；
- 附件简历入库：分类通过后异步导入，`importResumeFromMail` 支持手动触发，`(user_id, source_mail_id)` 唯一索引保证幂等。

### P3 评测治理
- 采集：`tool_call_log` 异步记录每次工具调用（含本轮用户输入），不阻塞业务；
- 指标：`GET /eval/metrics` 输出工具选择准确率、长任务 P95、写操作误触发率；
- 看板：`GET /eval/samples` + `POST /eval/samples/{id}/annotate`，前端 `/eval` 页面支持筛选、标注与指标刷新。

