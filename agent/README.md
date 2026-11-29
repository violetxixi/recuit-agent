# recruit-agent（企业招聘邮箱监理筛选及面试智能体）

Agent-first 产品：用户通过对话窗口下达指令，Agent 自主规划、调用工具、执行任务，写操作前请人确认。

当前阶段：**最小骨架**，仅提供健康检查与统一基础设施，无业务表、无 Agent 相关类。

## 技术栈

- Java 17（运行时 17+，当前开发机为 JDK 21）
- Spring Boot 3.3.x
- MyBatis-Plus 3.5.x
- MySQL 8 / Redis 7（本地未启动也能启动应用）
- 前端（后续）：Vue 3 + Element Plus + Vite
- LLM：DeepSeek / OpenAI 兼容接口，支持同步返回与 SSE 流式输出

## 本地启动

### 前置条件

- JDK 17 及以上（`java -version` 验证）
- Maven 3.6+（`mvn -version` 验证）
- MySQL / Redis 可选：未启动时应用仍可启动，仅在首次真正访问对应资源时报错

### 启动依赖（可选，Docker）

项目根目录提供 `docker-compose.yml`，一键拉起 MySQL 8 + Redis 7：

```bash
docker compose up -d
```

- MySQL：宿主机 `3307` → 容器 `3306`，root 密码 `root`，自动建库 `recruit`
- Redis：宿主机 `6379` → 容器 `6379`，无密码，开启 AOF 持久化
- 停止：`docker compose down`（加 `-v` 会同时删除数据卷）

> 不用 Docker 也行：应用启动不校验连接，MySQL/Redis 未启动时仍能起来，仅首次真正访问对应资源时报错。

### 启动步骤

```bash
# 1. 编译
mvn clean compile

# 2. 启动（开发期推荐）
mvn spring-boot:run
```

或先打包再运行：

```bash
mvn clean package -DskipTests
java -jar target/recruit-agent-0.0.1-SNAPSHOT.jar
```

启动成功后日志可见：`Tomcat started on port 8080 (http) with context path '/recruit'`。

## 验证健康检查

```bash
curl http://localhost:8080/recruit/health
```

预期返回：

```json
{"status":"ok"}
```

## 本地 MCP 服务（Model Context Protocol）

内置一个基于 Spring MVC 的本地 MCP 服务，遵循 MCP **Streamable HTTP** 传输规范（JSON-RPC 2.0），
复用主应用端口与 context-path，不额外占用端口。

- **端点**：`http://localhost:8080/recruit/mcp`（`POST` 请求/通知，`DELETE` 结束会话）
- **端口与路径**：由 `server.port`（默认 8080）与 `server.servlet.context-path`（默认 `/recruit`）控制，修改后 MCP 地址随之变化
- **协议版本**：`2025-06-18`（同时兼容客户端请求的 `2025-03-26` / `2024-11-05`）
- **能力**：
  - Tools：`system_info`（服务信息）、`echo`（回显）、`current_time`（当前时间）
  - Resources：`mcp://server/info`（JSON）、`mcp://server/getting-started`（Markdown）
- **配置**：`application.yml` 的 `mcp.server.*`；`enabled=false` 可关闭，`require-session=true` 可强制会话校验，
  `auth-token` 非空时需在请求头携带 `X-MCP-Token`

### 启动

```bash
mvn clean compile
mvn spring-boot:run
```

看到 `Tomcat started on port 8080 (http) with context path '/recruit'` 即启动成功。

### 验证步骤（curl）

1）初始化（记录响应头中的 `Mcp-Session-Id`）：

```bash
curl -i -X POST http://localhost:8080/recruit/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1.0"}}}'
```

预期返回 `result.protocolVersion`、`result.capabilities.tools/resources`、`result.serverInfo`。

2）发送 initialized 通知（预期 HTTP 202、无响应体）：

```bash
curl -i -X POST http://localhost:8080/recruit/mcp \
  -H "Content-Type: application/json" \
  -H "Mcp-Session-Id: <上一步返回的会话ID>" \
  -d '{"jsonrpc":"2.0","method":"notifications/initialized"}'
```

3）发现工具：

```bash
curl -X POST http://localhost:8080/recruit/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'
```

4）调用工具：

```bash
curl -X POST http://localhost:8080/recruit/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"echo","arguments":{"message":"hello mcp"}}}'
```

5）读取资源：

```bash
curl -X POST http://localhost:8080/recruit/mcp \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":4,"method":"resources/read","params":{"uri":"mcp://server/info"}}'
```

> `GET /recruit/mcp` 按规范返回 405（本服务无服务端主动推送）；`DELETE /recruit/mcp` 用于结束会话。
> 本地默认 `require-session: false`，除 initialize 外的请求可不带会话头，方便调试。

### 使用 MCP Inspector 验证

```bash
npx @modelcontextprotocol/inspector
```

浏览器打开 Inspector 页面，Transport 选择 **Streamable HTTP**，URL 填 `http://localhost:8080/recruit/mcp`，
点击 Connect 后可在 Tools / Resources 面板看到并调用上述能力。仅支持 stdio 的客户端（如 Claude Desktop）
需借助 `mcp-remote` 之类的桥接工具指向该 HTTP 端点。

## SSE 流式对话

对话接口支持流式返回，前端逐 token 实时渲染。

- **流式接口**：`POST /recruit/llm/chat/stream`，请求体与同步接口一致（`{"prompt":"...","sessionId":123}`），
  需携带 `Authorization: Bearer <accessToken>`。
- **事件顺序**：`meta`（会话 id）→ `token`（增量文本，可多次）→ `done`（完整回复）或 `error`（错误文案）。
- **响应头**：`Content-Type: text/event-stream;charset=UTF-8`、`Cache-Control: no-cache`、`Connection: keep-alive`、
  `X-Accel-Buffering: no`；`server.compression.mime-types` 不包含 `text/event-stream`，避免压缩缓冲阻塞分片。
- **保活**：服务端每 15s 发送 SSE 注释 `:ping`，防止代理空闲超时。
- **取消**：前端调用 `AbortController.abort()` 中断后，后端保存已生成内容并标注"（已停止生成）"。

### 验证 1：不调用模型的自测流

```bash
curl -N "http://localhost:8080/recruit/llm/chat/stream/demo?chunks=40&delayMs=120"
```

预期逐个输出 `event:token` 帧（约 120ms 一片），最后输出 `event:done`。
调整 `chunks` / `delayMs` 可模拟不同返回速度，用于验证前端接收完整性、顺序性与首屏渲染速度。

### 验证 2：真实模型流式对话

```bash
curl -N -X POST http://localhost:8080/recruit/llm/chat/stream \
  -H "Content-Type: application/json" \
  -H "Accept: text/event-stream" \
  -H "Authorization: Bearer <accessToken>" \
  -d '{"prompt":"列出我最近收到的 3 封邮件"}'
```

> 同步接口 `POST /recruit/llm/chat` 保留兼容，返回 `{ sessionId, reply }`。

## 项目结构

```
recruit-agent/
├── pom.xml
├── docker-compose.yml
├── README.md
└── src/main/
    ├── java/com/recruit/
    │   ├── RecruitApplication.java        # 启动类
    │   ├── common/
    │   │   ├── Result.java                # 统一返回体 code/message/data
    │   │   ├── BusinessException.java     # 业务异常
    │   │   └── GlobalExceptionHandler.java# 全局异常处理器
    │   └── controller/
    │       └── HealthController.java      # GET /recruit/health
    └── resources/
        └── application.yml
```

## 配置说明

- `application.yml` 中 MySQL 默认 `root/root`、端口 `3307`、库名 `recruit`；Redis 默认 `localhost:6379`。
- 如需修改，直接改 `application.yml` 或用启动参数覆盖，例如：
  ```bash
  mvn spring-boot:run -Dspring-boot.run.arguments="--spring.datasource.password=你的密码"
  ```
