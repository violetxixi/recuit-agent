# recruit-agent（企业招聘邮箱监理筛选及面试智能体）

Agent-first 产品：用户通过对话窗口下达指令，Agent 自主规划、调用工具、执行任务，写操作前请人确认。

当前阶段：**最小骨架**，仅提供健康检查与统一基础设施，无业务表、无 Agent 相关类。

## 技术栈

- Java 17（运行时 17+，当前开发机为 JDK 21）
- Spring Boot 3.3.x
- MyBatis-Plus 3.5.x
- MySQL 8 / Redis 7（本地未启动也能启动应用）
- 前端（后续）：Vue 3 + Element Plus + Vite
- LLM（后续）：DeepSeek（OpenAI 兼容接口），SSE 流式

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
