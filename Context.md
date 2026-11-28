# Context · 当前项目概览

> 供其他 Agent 快速了解项目。仅在缺乏上下文时读取。

## 项目

- 名称：recruit-agent（企业招聘邮箱监理筛选及面试智能体）—— **单体 Spring Boot + Vue 3 前后端分离，从零搭建的 MVP**
- 后端目录：`d:\本地项目仓库\agent\agent`
- 前端目录：`d:\本地项目仓库\agent\frontend`（同级并列，非后端子目录）
- 工作区根：`d:\本地项目仓库\agent\agent`
- 当前阶段：阶段①~④ 后端完成 + 阶段⑤ 前端对接（手写源码完成，待 npm install + 手动启动验证）

## 技术栈

- **后端**：Java 17 + Spring Boot 3.3.5 + Spring Security 6.2 + JJWT 0.12.6 + MyBatis-Plus 3.5.7 + LangChain4j 1.0.0 + MySQL 8 + Redis 7
  - 无 MQ / 无 Flyway / 无 OAuth2 / 无 SSE / 无审批中心 / 无邮箱模块
  - 包结构扁平：`com.recruit.{auth,category,common,controller,llm,user}`
- **前端**：Vue 3.5 + Vite 5 + Element Plus 2.8 + Pinia 2.3 + Vue Router 4.4 + Axios 1.7 + TypeScript
- **中间件**：docker-compose 起 MySQL（宿主机 3307→容器 3306，库 `recruit`，root/root）+ Redis（6379，AOF）

## 后端契约（已锁定，前端据此对接）

| 项 | 值 |
|---|---|
| Base URL | `http://localhost:8080/recruit`（context-path=/recruit） |
| 返回体 | `{ code: 0, message: "success", data: T }`（code=0 成功） |
| 401 | HTTP 401 + body.code=401（认证失败，Filter + Service 两层，自动跳登录） |
| 403 | HTTP 403 + body.code=403（授权失败，Service 层行级权限） |
| 认证头 | `Authorization: Bearer <accessToken>`（无 Cookie/CSRF，STATELESS） |
| 双 token | access 30min / refresh 7d（Redis 黑名单 + refresh 重放防御） |
| 默认种子账号 | `root` / `admin123`（启动时 UserInitializer 自动建表+播种） |

## 后端接口清单

| 方法 | 路径 | 认证 | 说明 |
|---|---|---|---|
| GET | `/health` | ❌ | 健康检查 |
| POST | `/auth/register` | ❌ | 注册（阶段⑤前端暂不用） |
| POST | `/auth/login` | ❌ | 登录，返回 accessToken+refreshToken+user |
| POST | `/auth/refresh` | ✅ | 用 refreshToken 换一对新 token |
| POST | `/auth/logout` | ✅ | 登出（refreshToken 作废 + access 加黑名单） |
| POST | `/auth/me` | ✅ | 当前用户信息 |
| GET | `/categories` | ✅ | 分类列表（所有人可读） |
| POST | `/categories` | ✅ | 新增分类（仅 ROOT） |
| PUT | `/categories/{id}` | ✅ | 修改分类（仅 ROOT） |
| DELETE | `/categories/{id}` | ✅ | 删除分类（仅 ROOT + 引用数=0） |
| GET | `/llm/models` | ✅ | 模型列表（后端自动按可见性过滤） |
| GET | `/llm/models/{id}` | ✅ | 模型详情（可见性校验） |
| POST | `/llm/models` | ✅ | 新增模型（USER 强制 PRIVATE，ROOT 可选 PLATFORM） |
| PUT | `/llm/models/{id}` | ✅ | 修改模型（所有权校验 + BUILTIN scope 双重 guard） |
| DELETE | `/llm/models/{id}` | ✅ | 删除模型（BUILTIN 全局禁止 + 所有权校验） |
| PUT | `/llm/models/{id}/activate` | ✅ | 激活为当前对话模型（**只做可见性，不做所有权**） |
| POST | `/llm/models/test` | ✅ | 临时连接测试（不查 DB，明文 apiKey） |
| POST | `/llm/chat` | ✅ | 调用当前激活模型对话（可见性兜底） |

## 模型可见性权限矩阵（阶段③核心）

| model_scope | 创建者 | 可见范围 | update/delete 权限 |
|---|---|---|---|
| BUILTIN | 系统种子（created_by=NULL） | 所有登录用户 | ❌ 全局禁止（model_type=BUILTIN guard） |
| PLATFORM | ROOT | 所有登录用户 | 创建者 ROOT + 所有 ROOT |
| PRIVATE | ROOT/USER | 仅创建者本人 | 创建者本人 + ROOT |

activate / chat 只做 checkVisibility（"可见就能用"），不做 checkOwnership。

## 前端结构（`d:\本地项目仓库\agent\frontend`）

```
frontend/
  package.json / vite.config.ts / tsconfig.json / index.html
  src/
    main.ts, App.vue
    types/index.ts                ← 全局 Result<T> / LoginData / CurrentUser
    api/
      request.ts                  ← 唯一 axios 实例 + Authorization 拦截器 + 401 自动 refresh + 错误统一 toast
      auth.ts                     ← /auth/login, me, refresh, logout
      llm.ts                      ← /llm/models CRUD + activate + test + chat
      category.ts                 ← /categories CRUD
    stores/auth.ts                ← Pinia，accessToken / refreshToken / userInfo，localStorage 持久化
    router/index.ts               ← 路由守卫检查登录态
    views/
      Login.vue                   ← 登录页（root/admin123）
      Register.vue                ← 注册页（username/password，成功自动登录）
      Layout.vue                  ← 侧边栏（智能对话 / 模型管理 / 分类管理 ROOT 可见）+ 顶栏 + 退出
      Chat.vue                    ← 智能对话（同步，当前激活模型 + 打字动画 + 403 缓存污染兜底）
      LlmModels.vue               ← 模型管理表格（CRUD + 激活 + 连接测试）
      Categories.vue              ← 分类管理表格（ROOT 才显示写按钮）
```

**API 分层铁律**：页面组件只 import `api/*.ts` 的方法，不直连 axios。`request.ts` 是全项目唯一的 axios 实例。

## Vite 代理（避免 CORS）

```ts
// vite.config.ts
server.proxy['/recruit'] = { target: 'http://localhost:8080', changeOrigin: true }
```
前端同源发 `/recruit/**` → Vite 代理到后端 `http://localhost:8080/recruit/**`，浏览器零 CORS。

后端 WebMvcConfig（`com.recruit.common.config.WebMvcConfig`）也放开了 dev 跨域双重保险（`allowedOriginPatterns: *`）。

## 运行

```bash
# 1. 启动中间件
cd d:\本地项目仓库\agent\agent
docker compose up -d

# 2. 启动后端（新终端）
cd d:\本地项目仓库\agent\agent
mvn.cmd spring-boot:run        # 或 java -jar target/recruit-agent-0.0.1-SNAPSHOT.jar
# 控制台看到 "Started RecruitApplication" + "UserInitializer 已建表播种" + "LlmModelInitializer 已建表播种"

# 3. 启动前端（新终端）
cd d:\本地项目仓库\agent\frontend
npm.cmd install --no-audit     # 首次装依赖（沙箱可能杀，手动在本地跑）
npm.cmd run dev
# 浏览器打开 http://localhost:5173 → 登录 root / admin123
```

## 环境坑（务必避免）

- **工作区路径含中文**（`本地项目仓库`）→ Maven fork 子进程 classpath 损坏 → `spring-boot-maven-plugin` 已设 `<fork>false</fork>`
- **沙箱杀 mvn/npm**（退出码 3221225786）→ mvn 加 `-B` + 输出重定向到文件；npm install 建议手动在本地跑，不依赖沙箱
- **测试 LambdaQueryWrapper** 抛 `can not find lambda cache` → 全项目 Service 统一用 QueryWrapper/UpdateWrapper + 字符串列名
- **JJWT 0.12.6**：构建时 `Keys.hmacShaKeyFor(raw)`，解析时 `.verifyWith(signingKey)`；Claims 里 userId 可能是 Integer 需 `Number.longValue()`
- **ChatModel**：langchain4j 1.0.0 用 `dev.langchain4j.model.chat.ChatModel`（不是旧 ChatLanguageModel）

## 已知简化 / 后续

- 阶段①~④ 后端完整可编译，**52 个 Mockito 单测全过**（EXIT=0）
- 阶段⑤前端 **16 个源码文件**（手写完成），**未在沙箱跑过 npm install**（长耗时命令不稳定），需用户手动本地验证
- 聊天为**同步单轮**（后端 `POST /llm/chat` 纯文本返回）——无流式 / 无 Markdown / 无多会话历史 / 无多轮上下文
- 注册页已实现（`/register`），后端 DTO RegisterRequest 只有 username/password
- IMAP 邮箱抓取、简历解析、智能匹配——**这些业务核心功能完全未开始**，当前只有"账号认证 + LLM 多模型管理 + 前端管理台"
