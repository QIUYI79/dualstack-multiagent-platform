# 双栈多 Agent 智能业务助手平台

Java 业务底座 + Python 多 Agent 网关的双栈平台：Java 负责租户、权限、会话与审计，Python 负责 LangGraph 多 Agent 编排（路由 / RAG / 评审），服务间 HTTP 通信，前端只面对 Java。

与自研 Agent Runtime 项目 [agent-runtime-rag-platform](https://github.com/QIUYI79/agent-runtime-rag-platform) 分工互补：前者手搓底层循环证明原理，本项目用企业框架证明工程化落地。

## 当前状态

- **Day 1 已完成**：Java 业务服务骨架跑通并通过五条验收（见下）
- Day 2 进行中：Python FastAPI + LangGraph 骨架
- 后续：RAG Agent、Tool Agent、双栈打通（HMAC 内部签名 + trace 透传）、测试与 Docker Compose

## 技术栈

| 层 | 选型 |
|---|---|
| Java 业务服务 | JDK 17、Spring Boot 4.2.1、MyBatis-Plus 3.5.17、MySQL 8、JWT（jjwt）、BCrypt |
| Python Agent 网关 | Python 3.12、FastAPI、LangGraph、Chroma（建设中） |
| 部署 | Docker Compose（规划中） |

## Java 业务服务（java-service）

### 已实现

- **多租户注册/登录**：注册即建租户并初始化 ADMIN / MEMBER 角色与权限绑定；JWT 携带 userId / tenantId / roleId
- **RBAC 权限模型**：`sys_role` / `sys_permission` / `sys_role_permission` 三表，权限码 `chat:use`、`kb:upload`、`kb:delete`、`user:manage`；ADMIN 全有，MEMBER 仅 `chat:use`
- **注解式权限校验**：方法上标 `@RequirePermission("kb:upload")`，`AuthInterceptor` 统一拦截 `/api/**`：先验 JWT（401），再查角色权限集（403）
- **租户隔离**：tenant 只信 JWT 解析结果，请求体里的 tenantId 一律忽略；所有业务查询带 `tenant_id + user_id` 双条件，跨租户访问返回 404
- **会话与消息**：会话 CRUD、消息发送与历史查询，全部落 MySQL
- **统一返回 + 全局异常**：`ApiResponse<T>`、`BizException`、`@RestControllerAdvice`，参数校验失败返回 400

### 接口

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/auth/register` | 公开 | 注册租户 + 管理员 |
| POST | `/api/auth/login` | 公开 | 登录拿 JWT |
| POST | `/api/users` | `user:manage` | 建成员 |
| POST | `/api/kb/upload` | `kb:upload` | 文档上传（占位，待接 Python） |
| POST | `/api/conversations` | `chat:use` | 建会话 |
| GET | `/api/conversations` | `chat:use` | 我的会话列表 |
| DELETE | `/api/conversations/{id}` | `chat:use` | 删会话（校验归属） |
| POST | `/api/conversations/{id}/messages` | `chat:use` | 发消息 |
| GET | `/api/conversations/{id}/messages` | `chat:use` | 消息历史 |

### Day 1 验收（已实测通过）

1. 注册 ADMIN、建 MEMBER、登录拿 JWT
2. MEMBER 调 `kb:upload` 返回 403，RBAC 生效
3. 租户 B 查不到租户 A 的会话，伪造会话 id 返回 404
4. 请求体塞假 tenantId 无效，数据落 JWT 租户
5. 不带 token 访问 `/api/**` 返回 401

### 本地运行

1. MySQL 8 执行 `java-service/src/main/resources/db/schema.sql` 建库建表
2. 设置环境变量 `DB_PASSWORD` 为本地 MySQL 密码
3. 启动 `JavaServiceApplication`，服务监听 8080

## 架构规划

```mermaid
flowchart LR
    UI["前端"] -->|"JWT"| J["Java 业务服务 :8080<br/>鉴权 · RBAC · 租户隔离 · 会话落库"]
    J -->|"HTTP + HMAC 内部签名"| P["Python Agent 网关 :8000<br/>LangGraph: Router / RAG / Review"]
    J --> DB[("MySQL")]
    P --> CH[("Chroma 按租户隔离")]
    P --> LLM["LLM API"]
```

## 仓库结构

```text
dualstack-multiagent-platform/
├── java-service/     # Java：Spring Boot 业务底座
│   └── src/main/java/com/qiuyi/javaservice/
│       ├── common/ controller/ dto/ entity/ mapper/
│       └── security/ service/ config/
├── python-agent/     # Python：FastAPI + LangGraph（建设中）
└── README.md
```
