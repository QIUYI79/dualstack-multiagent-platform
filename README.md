# 方案 B：双栈多 Agent 智能业务助手平台（Java + Python + LangGraph）

> 状态：设计稿，未开工。先收 A（kb-qa 自研 Runtime），答辩结束后再按这份排期动工。
> 与 A 的分工：A 证明「手搓底层」——主循环自己写、不靠框架；B 证明「工程化落地」——Java 业务底座 + 框架编排多 Agent，两条线面试互补。

---

## 1. 一句话定位

**SpringBoot 3 业务底座（租户 / 权限 / 会话 / 日志）+ Python LangGraph 多 Agent 网关（路由 / RAG / 评审）**，
服务间 HTTP 通信，前端只面对 Java。

## 2. 技术栈

| 层 | 选型 |
|---|---|
| Java 业务服务 | JDK 17、Spring Boot 3.x、MyBatis-Plus、MySQL 8、WebClient（Spring WebFlux）、JWT 拦截器、全局异常 + 统一返回 `ResponseResult<T>` |
| Python Agent 网关 | Python 3.12、FastAPI、LangGraph、Pydantic、httpx、Chroma、OpenAI 兼容 LLM/Embedding、pytest |
| 部署 / 联调 | Docker Compose（mysql、business-service、agent-gateway）、Postman、README + 架构图 |

## 3. 仓库结构

```text
agent-platform/
├── business-service/          # Java：SpringBoot 3
│   └── src/main/java/com/xxx/platform/
│       ├── controller/  service/  mapper/  entity/  dto/
│       ├── interceptor/  context/  config/  exception/
├── agent-gateway/             # Python：FastAPI + LangGraph
│   └── app/
│       ├── main.py            # /v1/agent/chat、/v1/kb/documents
│       ├── graph/
│       │   ├── state.py       # AgentState TypedDict
│       │   ├── build.py       # StateGraph 编译
│       │   └── nodes/         # router.py / rag.py / tool.py / review.py
│       ├── services/          # kb_client.py、llm.py、vector_store.py
│       └── core/              # config.py、sign.py、trace.py
├── deploy/docker-compose.yml
└── README.md
```

## 4. 架构

```mermaid
flowchart LR
    UI["前端 / Postman"] -->|"JWT"| J["SpringBoot business-service :8080<br/>JWT 鉴权 · 租户拦截器<br/>会话与消息落库 · 统一返回"]

    J -->|"POST /v1/agent/chat<br/>X-Tenant-Id / X-User-Id / X-Trace-Id / X-Internal-Sign"| P["Python agent-gateway :8000<br/>FastAPI + LangGraph 状态图"]

    P --> R["Router Agent<br/>分流：rag / tool / refuse"]
    R -->|rag| RAG["RAG Agent<br/>检索 + 生成 + 引用"]
    R -->|tool| TOOL["Tool Agent<br/>calc / 业务查询回调"]
    R -->|refuse| REV["Review Agent"]
    RAG --> REV
    TOOL --> REV
    REV -->|"accept"| P
    REV -->|"retry（≤1 次）"| RAG
    REV -->|"refuse"| P

    P -->|"HTTP 回调：租户 / 用户数据"| J
    J --> DB[("MySQL<br/>tenant / app_user / conversation / chat_message / operation_log")]
    P --> CH[("Chroma<br/>按租户 collection")]
    P --> LLM["LLM / Embedding API"]
```

## 5. 多 Agent 设计（LangGraph 状态图）

### 5.1 状态定义

```python
class AgentState(TypedDict, total=False):
    question: str
    tenant_id: str
    user_id: str
    history: list[dict]        # [{role, content}]
    route: str                 # rag | tool | refuse
    hits: list[dict]           # 检索结果
    answer: str
    citations: list[int]
    verdict: str               # accept | retry | refuse
    attempts: int
    trace: list[dict]          # 每步记录：node / 输入摘要 / 输出摘要 / 耗时
```

### 5.2 节点与边

```mermaid
stateDiagram-v2
    [*] --> router
    router --> rag: 知识库问答
    router --> tool: 需要计算 / 查业务数据
    router --> review: 空问题 / 越权 / 敏感
    rag --> review
    tool --> review
    review --> accept: verdict=accept
    review --> rag: verdict=retry 且 attempts < 1
    review --> refuse: verdict=refuse 或重试耗尽
    accept --> [*]
    refuse --> [*]
```

### 5.3 三个 Agent 的职责

| Agent | 做什么 | 关键点 |
|---|---|---|
| **RouterAgent** | 规则快判 + LLM 三分类：`rag` / `tool` / `refuse` | 规则先拦：空/超长/敏感词直接 refuse；含「计算、统计、多少」→ tool；其余 LLM 分类，输出非法时回退 `rag` |
| **RAG Agent** | 用 `tenant_id` 调 kb 检索 → 拼引用 → 生成 | 引用 `[n]` 只允许来自本次 hits；租户隔离由 `tenant_id` 透传，向量 collection 或 metadata filter 二选一 |
| **Tool Agent** | 调 `calc`（AST 白名单，禁用 eval），可选 `query_tenant_stats` 回调 Java 内部接口 | 参数用 Pydantic 校验；工具异常返回 `ERROR:` 文本给下一节点，不抛穿 |
| **ReviewAgent** | 规则校验：空答案、引用越界、无引用、拒答话术；不通过给理由 | `retry` 携带失败原因回 RAG 重检一次；再不过兜底拒答文案 |

## 6. Java 业务服务设计（business-service）

### 6.1 数据表

```sql
CREATE TABLE tenant (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  name        VARCHAR(64)  NOT NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE app_user (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  tenant_id     BIGINT       NOT NULL,
  username      VARCHAR(64)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(32)  NOT NULL DEFAULT 'MEMBER',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_tenant_user (tenant_id, username)
);

CREATE TABLE conversation (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  tenant_id   BIGINT       NOT NULL,
  user_id     BIGINT       NOT NULL,
  title       VARCHAR(128) NOT NULL DEFAULT '新会话',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_tenant_user (tenant_id, user_id)
);

CREATE TABLE chat_message (
  id              BIGINT PRIMARY KEY AUTO_INCREMENT,
  conversation_id BIGINT      NOT NULL,
  tenant_id       BIGINT      NOT NULL,
  role            VARCHAR(16) NOT NULL,        -- user / assistant
  content         TEXT        NOT NULL,
  citations       JSON        NULL,
  route           VARCHAR(16) NULL,            -- rag / tool / refuse
  trace_id        VARCHAR(64) NULL,
  created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_conv (conversation_id, id)
);

CREATE TABLE operation_log (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  tenant_id   BIGINT       NOT NULL,
  user_id     BIGINT       NULL,
  action      VARCHAR(64)  NOT NULL,           -- LOGIN / CHAT / UPLOAD_DOC ...
  detail      VARCHAR(512) NULL,
  trace_id    VARCHAR(64)  NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_tenant_time (tenant_id, created_at)
);
```

### 6.2 接口清单

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/register` | 注册（带租户） |
| POST | `/api/auth/login` | 登录 → JWT（payload 含 userId、tenantId） |
| GET | `/api/conversations` | 当前用户会话列表 |
| POST | `/api/conversations` | 新建会话 |
| DELETE | `/api/conversations/{id}` | 删除会话（校验归属） |
| GET | `/api/conversations/{id}/messages` | 历史消息 |
| POST | `/api/chat` | `{conversationId, question}` → 调 Python → 落库 → 返回 |
| POST | `/api/kb/documents` | 上传文档（multipart）→ 转发 Python 入库 |
| GET | `/api/kb/documents` | 文档列表（可选） |
| GET | `/internal/tenants/{id}/profile` | Python 回调用，校验内部签名 |

`POST /api/chat` 返回示例：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "messageId": 1024,
    "answer": "……[1]",
    "citations": [1],
    "route": "rag",
    "traceId": "tr_xxx"
  }
}
```

### 6.3 关键实现点

- **租户拦截器**：解析 JWT → `TenantContext`（ThreadLocal）→ `finally` 清理；所有 SQL 由 MyBatis-Plus 租户插件统一追加 `tenant_id`，请求体和 Query 里出现 `tenant_id` 一律忽略/拒绝
- **统一返回 + 全局异常**：`ResponseResult<T>`、`BizException`、`@RestControllerAdvice`，错误码分段（4xx 业务 / 5xx 系统）
- **调用 Python**：WebClient，带 `X-Tenant-Id`、`X-User-Id`、`X-Trace-Id`、`X-Timestamp`、`X-Internal-Sign`；连接超时 3s、读超时 30s、失败重试 1 次（只对幂等）
- **鉴权边界**：`/api/**` 走 JWT；`/internal/**` 走内部签名，不对外暴露

## 7. 通信契约（Java ↔ Python）

| 头 | 说明 |
|---|---|
| `X-Tenant-Id` / `X-User-Id` | Java 从 JWT 解析后透传，Python 不信任请求体里的任何 tenant 字段 |
| `X-Trace-Id` | 一次请求一个，Java 生成，Python 透传到日志 / 返回 |
| `X-Timestamp` | 防重放，±60s 有效 |
| `X-Internal-Sign` | `HMAC-SHA256(secret, timestamp + "\n" + rawBody)`，双方共用一个 `INTERNAL_SECRET` |

`POST /v1/agent/chat` 请求：

```json
{
  "question": "CORS 是什么？",
  "history": [{"role": "user", "content": "..."}],
  "conversationId": 12
}
```

响应：

```json
{
  "answer": "……[1]",
  "route": "rag",
  "citations": [1],
  "sources": [{"chunkId": "1:10:0", "score": 0.25}],
  "verdict": "accept",
  "attempts": 1,
  "trace": [{"node": "router", "ms": 12}, {"node": "rag", "ms": 810}, {"node": "review", "ms": 3}]
}
```

## 8. 工程化与测试

- **Java**：JUnit — 租户拦截器（伪造 tenantId 无效）、登录鉴权、会话归属校验、统一返回格式；至少 1 个 MockMvc 的 `/api/chat` 测试（mock WebClient）
- **Python**：pytest — 状态图三个分支（rag / tool / refuse）、review 的 retry→拒答、引用越界、工具异常回填；`tenant_id` 不出现在模型可见 schema
- **跨服务**：一份 Postman collection 或 3 条契约测试（Java 起真实端口调 Python）
- **可观测**：`trace_id` 写进 Java 日志（MDC）和 Python 日志、`chat_message.trace_id`，两边能对上
- **Docker Compose**：`mysql` + `business-service` + `agent-gateway`，一条命令起

## 9. 开发排期（8 天，按顺序，不并行开新坑）

| Day | 任务 | 产出 / 验收 |
|---|---|---|
| 1 | Java 骨架：表结构、JWT、租户拦截器、统一返回、异常处理 | 登录 + 会话 CRUD 跑通，非法 tenant 拿不到数据 |
| 2 | Python 骨架：FastAPI + LangGraph 最简图（router→rag→review），单轮对话通 | `POST /v1/agent/chat` 返回答案 |
| 3 | RAG Agent：kb 检索 + 引用 + 租户隔离；文档上传入库链 | 上传文档能检索，引用合法 |
| 4 | Tool Agent（calc）+ ReviewAgent（三档裁决、retry 1 次、拒答兜底） | 三条分支都有 pytest |
| 5 | 双栈打通：`/api/chat` 调 Python → 落库 → 返回；trace 透传；内部签名 | 端到端一条链跑通 |
| 6 | 异常 / 超时 / 重试 / 限流 / 内部回调接口 | 断网超时返回业务错误而不 500 空白 |
| 7 | 测试补齐：JUnit + pytest + Postman，Docker Compose | 全部测试绿，compose 一键起 |
| 8 | README、架构图、演示脚本、面试话术 | 可演示、可投递 |

## 10. 验收标准（DoD）

- [ ] `docker compose up -d` 后：登录 → 建会话 → 提问（rag）→ 提问（tool）→ 无效问题（refuse）→ 看历史，全链路可演示
- [ ] 租户 A 的 JWT 拿不到租户 B 的会话 / 消息 / 文档（至少 2 个越权用例）
- [ ] Python 服务挂掉时，Java 返回明确业务错误码，不是 500
- [ ] JUnit ≥ 10 条、pytest ≥ 15 条全绿
- [ ] README 有架构图、启动步骤、接口表、demo 录屏/GIF
- [ ] 简历 3 条 bullet 可在 1 分钟内口述

## 11. 风险与避坑

1. **不要堆 Agent**：3 个够用；再加"总结 Agent、规划 Agent"只会让流程讲不清
2. **不要做成两个独立 demo**：Java 必须真的调 Python、真的落库；Python 必须真的用 Java 透传的 tenant
3. **Java 不写 AI 逻辑**：不调 LLM、不检索，只做业务与管控
4. **tenant_id 只信 JWT**：请求体/查询参数里的 tenant_id 一律不采信（这条直接复用 A 的经验）
5. **LangGraph 别讲神**：它解决状态流转和分支；你的价值在状态怎么划分、review 怎么兜底
6. **卡住 2 小时就先降级**：工具分支先做 calc，回调 Java 的 `query_tenant_stats` 可以砍
7. **时间盒**：每个 Day 结束必须有可运行的东西，不追求完美

## 12. README 大纲

1. 项目简介 + 架构图（上面第 4 节的图）
2. 技术栈
3. 快速开始（docker compose / 本地起 Java & Python / 环境变量）
4. 模块说明：Java 业务层、Python 多 Agent 网关、通信契约与签名
5. 接口文档（`/api/*` 表格 + 示例）
6. 多 Agent 状态图（第 5 节的 mermaid）
7. 测试方式（JUnit / pytest / Postman）
8. 亮点与可扩展（HITL 人工确认、换模型、多租户知识库）

## 13. 简历描述（成品，面试时按此讲）

- 搭建 Java + Python 双栈多 Agent 业务助手平台：SpringBoot 3 + MyBatis-Plus 实现 JWT 鉴权、租户拦截器与行级多租户隔离、会话与消息持久化、统一返回与全局异常；WebClient 调 Python Agent 网关，HMAC 内部签名 + 超时重试
- 基于 LangGraph 编排 Router / RAG / Review 三个 Agent 状态图：问题三分类分流、引用合法性校验、不通过 retry 回退重检（≤1 次）、失败兜底拒答；Chroma 按租户隔离知识库
- 端到端链路可演示：登录 → 会话 → 提问 → Agent → 落库；trace_id 跨 Java / Python 透传；JUnit + pytest 覆盖租户越权、三路分流、review 兜底

## 14. 面试话术（预埋）

| 追问 | 答法 |
|---|---|
| 为什么双栈，不一个 Python 全干？ | 租户、权限、事务、审计是 Java 成熟的那套；模型和 Agent 编排迭代快，放 Python 独立部署、独立扩容，两边互不拖累 |
| 为什么用 LangGraph，上个项目不是手搓的吗？ | 上个项目证明我懂底层循环；这个项目要状态分支、retry 回边、可恢复的图状态，用 LangGraph 省的是状态机样板代码，把精力放在节点划分和校验上。框架是工具选择，不是能力替代 |
| 多 Agent 怎么防止死循环？ | 图里只有一条回边 `review→rag`，由 `attempts < 1` 控制；其余分支都是单向到 END；节点内工具调用异常都回填文本，不抛穿 |
| 租户隔离怎么做的？ | 登录 JWT 带 tenantId → Java 拦截器放 TenantContext → MyBatis-Plus 租户插件统一加 `tenant_id`；传给 Python 走 header，Python 不信请求体里的 tenant；向量库用 metadata filter 或按租户 collection |
| ReviewAgent 能防幻觉吗？ | 不能完全防。它做规则级校验：空答案、引用越界、无引用；真正的幻觉靠"必须引用 + 资料不足就拒答"的 prompt 约束，以及 RAG 侧检索质量 |
| Python 挂了怎么办？ | Java 侧 WebClient 超时 30s，重试 1 次后返回明确错误码；会话里先存用户消息，失败标记状态，可重发 |