# 双栈多 Agent 智能业务助手平台

Java 业务底座 + Python 多 Agent 网关的双栈平台：Java 负责租户、权限、会话与审计，Python 负责 LangGraph 多 Agent 编排（Router / RAG / Tool / Review），服务间 HMAC 签名通信，前端只面对 Java。

与自研 Agent Runtime 项目 [agent-runtime-rag-platform](https://github.com/QIUYI79/agent-runtime-rag-platform) 分工互补：前者手搓底层循环证明原理，本项目用企业框架证明工程化落地。

## 架构

```mermaid
flowchart LR
    UI["前端"] -->|"JWT"| J["Java 业务服务 :8080<br/>鉴权 · RBAC · 租户隔离 · 会话落库"]
    J -->|"HTTP + HMAC 签名 + trace 透传"| P["Python Agent 网关 :8000<br/>LangGraph: Router / RAG / Tool / Review"]
    J --> DB[("MySQL 8")]
    P --> CH[("Chroma 按租户 collection")]
    P --> LLM["LLM / Embedding / Rerank API"]
```

身份链：JWT 证明用户身份 → Java 从 JWT 注入 tenantId → HMAC 签名证明请求来自 Java → Python 按租户开独立 Chroma collection。外部直调 Python 不带签名一律 401。

## 技术栈

| 层 | 选型 |
|---|---|
| Java 业务服务 | JDK 17、Spring Boot 4.2.1、MyBatis-Plus 3.5.17、MySQL 8、JWT（jjwt）、BCrypt |
| Python Agent 网关 | Python 3.12、FastAPI、LangGraph、LangChain（文档加载/结构切分）、Chroma、bge-m3 Embedding、bge-reranker、DeepSeek-V3 |

## Java 业务服务（java-service）

- **多租户注册/登录**：注册即建租户并初始化 ADMIN / MEMBER 角色与权限绑定；JWT 携带 userId / tenantId / roleId
- **RBAC 权限模型**：`sys_role` / `sys_permission` / `sys_role_permission` 三表，权限码 `chat:use`、`kb:upload`、`kb:delete`、`user:manage`；ADMIN 全有，MEMBER 仅 `chat:use`
- **注解式权限校验**：方法上标 `@RequirePermission("kb:upload")`，`AuthInterceptor` 统一拦截 `/api/**`：先验 JWT（401），再查角色权限集（403）
- **租户隔离**：tenant 只信 JWT 解析结果，请求体里的 tenantId 一律忽略；所有业务查询带 `tenant_id + user_id` 双条件，跨租户访问返回 404
- **双栈对话**：`POST /api/chat` 新建/校验会话、消息落 MySQL、签名调用 Python 网关、回带 traceId
- **统一返回 + 全局异常**：`ApiResponse<T>`、`BizException`、`@RestControllerAdvice`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/auth/register` | 公开 | 注册租户 + 管理员 |
| POST | `/api/auth/login` | 公开 | 登录拿 JWT |
| POST | `/api/users` | `user:manage` | 建成员 |
| POST | `/api/chat` | `chat:use` | 双栈对话（调 Python Agent） |
| POST | `/api/kb/upload` | `kb:upload` | 文档入库（调 Python） |
| POST/GET | `/api/conversations` | `chat:use` | 建会话 / 我的会话列表 |
| GET/POST | `/api/conversations/{id}/messages` | `chat:use` | 消息历史 / 发消息 |

## Python Agent 网关（python-agent）

LangGraph 状态图，Router 模型分类三路分流：

- **Router**：规则短路（空问题）+ 模型分类 rag/tool/refuse，非法输出回落 rag
- **RAG**：一租户一 Chroma collection 物理隔离，LangChain MarkdownHeaderTextSplitter 按标题层级切分 + RecursiveCharacterTextSplitter 超长再切，PyPDFLoader/Docx2txtLoader/TextLoader 加载 md/txt/pdf/docx，MD5 内容哈希去重，bge-m3 向量检索 top10、bge-reranker 精排 top3，带引用编号生成
- **Tool**：模型转算术表达式，AST 白名单安全执行（不用 eval）
- **Review**：verdict 三态裁决 accept/retry/refuse；语义引用校验三层（编号存在 → 句中数字必须在被引原文出现 → bge 余弦相似度），不合格打回重答一次、再不过明确拒答，不把未校验答案给用户
- **验签**：`/v1/agent/chat`、`/v1/kb/documents` 先验 HMAC 签名（规范化：排序键 + 无空格 + UTF-8 原文），trace id 原样回带

## 验收（已实测通过）

1. 注册 ADMIN、建 MEMBER、登录拿 JWT；MEMBER 调 `kb:upload` 返回 403
2. 跨租户查不到会话、伪造 id 返回 404、请求体塞假 tenantId 无效、无 token 返回 401
3. 租户 1 入库员工手册后问年假带引用命中；租户 2 同问答没找到，隔离到向量库
4. 计算走 tool、知识库走 rag、闲聊走 refuse 三路分流
5. 双栈对话全链路：JWT → Java 落库 → HMAC 签名调 Python → 带引用答案 + trace 跨栈一致
6. 直调 Python 不带签名返回 401 bad signature
7. 文件上传入库两次，第二次 duplicate 去重生效
8. Docker Compose 三容器一键起，MySQL healthy
9. 语义校验自测四条全 PASS：真答案 0.9161 通过、改数字（5天→30天）0.8854 被数字比对拦截、张冠李戴 0.6005 拦截、带数字无引用拦截
10. 前端页面登录/上传/对话全流程，引用原文、verdict、trace 同屏展示

## 本地运行

Java 服务：

1. MySQL 8 执行 `java-service/src/main/resources/db/schema.sql` 建库建表
2. 设置环境变量 `DB_PASSWORD` 为本地 MySQL 密码
3. 启动 `JavaServiceApplication`，服务监听 8080，浏览器打开 http://127.0.0.1:8080 即前端页面（登录/上传/对话）

Python 网关：

```powershell
cd python-agent
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
$env:SILICONFLOW_API_KEY="你的key"
uvicorn main:app --port 8000
```

## 仓库结构

```text
dualstack-multiagent-platform/
├── java-service/     # Java：Spring Boot 业务底座
│   └── src/main/java/com/qiuyi/javaservice/
│       ├── common/ controller/ dto/ entity/ mapper/
│       └── security/ service/ config/
├── python-agent/     # Python：FastAPI + LangGraph
│   ├── main.py       # 状态图 + 验签接口
│   ├── rag.py        # LangChain 加载切分 / 向量检索 / rerank / 去重
│   ├── verify.py     # 语义引用校验（数字比对 + 余弦）
│   ├── test_verify.py# 校验自测与门槛校准
│   └── tools.py      # AST 白名单计算器
├── docker-compose.yml# MySQL + Java + Python 三容器一键起
└── README.md
```
