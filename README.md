# DocuMind — 企业知识库 RAG 问答系统

> 上传企业制度文档，得到带原文引用、可核对检索分数的回答；没有 API Key 也能完整演示。

一个基于 Java 17 + Spring Boot 3.3 的全栈 RAG 作品项目。后端自行实现中文友好的文本切分、BM25、确定性 Hash Embedding、余弦召回与 RRF 融合，不依赖 Spring AI / LangChain4j；前端是零 Node 构建的原生单页应用。

仓库地址：<https://github.com/JiuSheng-prog/rag-knowledge-base>

![DocuMind 界面预览：离线模式回答与可展开的引用证据](docs/ui-preview.png)

*界面截图来自离线模式下的真实运行状态，使用内置示例文档；点击“引用与证据”即可核对原文片段与 BM25 / 向量 / RRF 分数。*

## 项目简介

DocuMind 面向“企业制度、流程、手册分散，员工查找成本高”的场景，提供一条可追溯的知识问答链路：

1. 上传 `.txt`、`.md` 或 `.pdf` 文档，解析文本并保留 PDF 页码；
2. 按中文段落、句子边界切分为约 500–800 字的分块，相邻分块保留重叠；
3. 用 BM25 与稠密向量两路召回，再以 Reciprocal Rank Fusion（RRF）融合排序；
4. 生成带 `[1]`、`[2]` 引用编号的回答，并在前端折叠/展开查看原文证据与检索分数；
5. 未配置 LLM 时使用离线抽取式回答器；配置后调用 OpenAI 兼容 `/chat/completions`，失败或引用非法时自动降级并给出提示。

内置三篇带有真实信息量的中文示例制度（考勤与休假、费用报销、信息安全），点击“加载内置示例”即可在零配置情况下体验完整流程。

## 功能特性

- **文档管理**：上传 `.txt` / `.md` / `.pdf`（单文件 ≤ 10MB），解析、切分、入库；文档列表、详情（含分块）、删除（JPA 级联删除分块）。
- **PDF 页码保留**：PDFBox 3 逐页提取文本，分块保存对应的 1 起始页码。
- **中文文本切分**：独立可测试的 `ChineseTextChunker`，优先段落 / 换行 / 句号、问号、感叹号、分号边界，目标 500–800 字符，重叠约 100 字符（在 80–120 字符内尽量取整句边界）。
- **真正的混合检索**：BM25（中文二元组 + 英文/数字词）与 256 维、L2 归一化的离线 Hash Embedding 余弦召回并行；RRF 融合并记录每路的分数。
- **可替换向量接口**：`EmbeddingService` 默认使用离线 Hash 实现，可通过 `EMBEDDING_PROVIDER=openai` 切换到 OpenAI 兼容 `/embeddings`。
- **会话与问答**：创建会话、列出会话、读取消息历史，`POST /api/conversations/{id}/messages` 一次完成检索、回答、引用与持久化。
- **可溯源引用**：回答中的 `[n]` 对应 `citations`；`retrieved` 返回全部候选的文档名、页码、片段、RRF 分数及 BM25 / 向量分数。
- **LLM 可选且可控降级**：无 Key 自动离线；LLM 调用失败、返回空内容、缺少引用或引用越界时，降级为离线摘要并返回 `warning`，不会返回空的 assistant 内容。
- **对话历史**：调用 LLM 时携带最近 6 条消息（3 轮）用于理解指代，事实依据仍来自当前检索证据。
- **统一错误结构**：业务异常、参数校验、文件过大、请求格式、404、405、415 与未处理异常都返回同一 JSON 结构。
- **可用的中文单页 UI**：文档拖拽/选择上传、示例导入、删除确认、会话切换、示例问题、加载/错误状态、引用与检索过程折叠展开、响应式布局；所有动态内容使用 `textContent` 与 DOM API 生成。
- **工程化**：H2 文件数据库、无 Lombok、Maven、Dockerfile、GitHub Actions、README、MIT License；不硬编码绝对路径或密钥。

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 语言与构建 | Java 17（本机使用 Corretto 17.0.13）、Maven 3.9.9 |
| 后端框架 | Spring Boot 3.3.5、Spring Web、Spring Data JPA、Bean Validation |
| 数据库 | H2 文件数据库（测试使用内存 H2） |
| 文档解析 | Apache PDFBox 3.0.3，纯文本 UTF-8 / UTF-16 BOM / GB18030 回退 |
| 检索 | 自研 BM25、FNV-1a Hash Embedding（256 维）、余弦相似度、RRF |
| LLM（可选） | Spring `RestClient` 直接调用 OpenAI 兼容 `/chat/completions` 与 `/embeddings` |
| 前端 | 原生 HTML + CSS + JavaScript，Spring Boot static 资源托管，无 Node 构建、无 CDN |
| 测试 | JUnit 5、AssertJ、MockMvc、Mockito、`@SpringBootTest` |
| 部署与 CI | Docker 多阶段构建、GitHub Actions（`mvn test`） |

## 系统架构

```mermaid
flowchart LR
    Browser["浏览器单页 UI<br/>原生 HTML / CSS / JS"] -->|"REST / JSON"| MVC["Spring MVC<br/>Controller + Bean Validation"]

    MVC --> DocSvc["DocumentService"]
    MVC --> ChatSvc["ChatService<br/>ConversationService"]

    DocSvc --> Extract["文档解析<br/>TXT / MD / PDFBox 按页"]
    Extract --> Chunker["ChineseTextChunker<br/>段落 / 句子边界 + 重叠"]
    Chunker --> DB[("H2 文件数据库<br/>documents / chunks / conversations / messages")]

    ChatSvc --> Retrieval["KnowledgeRetrievalService<br/>内存索引 + 缓存"]
    Retrieval --> BM25["BM25 关键词召回"]
    Retrieval --> Vector["Hash Embedding<br/>或 OpenAI /embeddings"]
    BM25 --> RRF["RRF 融合"]
    Vector --> RRF
    RRF --> ChatSvc

    ChatSvc --> Offline["OfflineAnswerGenerator<br/>抽取原文句子 + 引用"]
    ChatSvc -.->|"已配置 LLM"| LLM["OpenAI 兼容<br/>/chat/completions"]
    LLM -.->|"失败 / 引用无效"| Offline

    Offline --> DB
    LLM --> DB
    Retrieval --> DB
    DocSvc -.->|"事务提交后事件失效索引"| Retrieval
```

一次问答的主要流程：

1. 文档上传/示例导入后，`DocumentService` 在一个事务中保存文档、分块并发布 `DocumentChangedEvent`；
2. `KnowledgeRetrievalService` 监听事务提交后事件，清空内存索引缓存；下一次检索时再从数据库构建；
3. `ChatService` 读取最近对话历史，调用检索门面获取带 `citationNo` 的证据；
4. 未配置 LLM 时进入离线回答器；已配置时组装 Prompt 调用模型，成功后校验引用，再筛选引用来源；
5. 用户消息与助手消息写入 `chat_messages`，引用与检索证据以 JSON 保存，刷新页面后仍可展开查看。

## 快速开始

环境要求：

- JDK 17
- Maven 3.9+（开发与验证使用 3.9.9）
- 无需 Node.js、无需外部数据库、无需 API Key

```bash
git clone https://github.com/JiuSheng-prog/rag-knowledge-base.git
cd rag-knowledge-base

# 确认使用 JDK 17
java -version
mvn -version

# 启动应用
mvn spring-boot:run
```

打开 <http://localhost:8080>，在左侧点击 **加载内置示例**，等待三篇制度文档导入后，在右侧直接提问。

也可以构建可执行 JAR：

```bash
mvn clean package
java -jar target/documind.jar
```

如果本机的 `JAVA_HOME` 尚未指向 JDK 17，请在运行 Maven 前先设置（路径替换为你自己的 JDK 安装位置）：

```powershell
# Windows PowerShell
$env:JAVA_HOME = "C:\path\to\jdk-17"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn test
```

```bash
# macOS / Linux
export JAVA_HOME=/path/to/jdk-17
export PATH="$JAVA_HOME/bin:$PATH"
mvn test
```

默认数据库文件位于 `./data/documind.mv.db`。删除 `data/` 下的数据库文件并重启即可重置演示数据（`data/.gitkeep` 用于保留目录）。

### 30 秒 API 演示

```bash
curl -s http://localhost:8080/api/health

curl -s -X POST http://localhost:8080/api/documents/demo

curl -s -X POST http://localhost:8080/api/conversations \
  -H "Content-Type: application/json" -d '{}'

curl -s -X POST http://localhost:8080/api/conversations/1/messages \
  -H "Content-Type: application/json" \
  -d '{"question":"年假有多少天？"}'
```

上传文档（请把 `your-document.pdf` 替换为自己的 `.pdf` / `.txt` / `.md` 文件路径）：

```bash
curl -s -X POST http://localhost:8080/api/documents \
  -F "file=@./your-document.pdf"
```

## 离线模式

默认配置下没有配置 LLM，系统会自动进入离线模式，无需修改任何配置：

- `GET /api/health` 返回 `answerMode: "OFFLINE"`、`embeddingProvider: "hash"`；
- 检索使用确定性 Hash Embedding（不联网），回答由 `OfflineAnswerGenerator` 从检索结果中抽取与问题词项最相关的原文句子；
- 回答包含 `[1]`、`[2]` 等引用编号，每个编号都能在 `citations` 中找到对应文档、页码与完整片段；
- 当知识库中没有相关依据时，回答会明确说明未找到，不编造内容。

离线回答器不是固定占位模板：它根据当前问题与每条证据的 token 重合情况给句子打分（覆盖率 0.7 + 密度 0.3），在识别到时间意图时优先包含具体时间约束的句子，并在跨证据选句后补全相邻条款；最多选取 4 个不同句子，且只返回实际被引用的来源。不同文档、不同问题会得到不同的回答。

离线模式适合零配置演示、课堂演示与自动化测试；它不调用任何外部服务，文档内容不会离开本机进程。

## 环境变量

| 环境变量 | 对应配置 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `LLM_API_KEY` | `app.llm.api-key` | 空 | OpenAI 兼容服务的 API Key；为空则不启用 LLM |
| `LLM_BASE_URL` | `app.llm.base-url` | `https://api.openai.com/v1` | API 根地址，通常以 `/v1` 结尾 |
| `LLM_MODEL` | `app.llm.model` | 空 | 对话模型名；与 `LLM_API_KEY` 同时非空才会启用 LLM |
| `LLM_TIMEOUT_SECONDS` | `app.llm.timeout-seconds` | `30` | 调用 LLM / Embedding 的读取超时；连接超时最多 10 秒 |
| `EMBEDDING_PROVIDER` | `app.embedding.provider` | `hash` | `hash`（离线）或 `openai`（OpenAI 兼容 `/embeddings`） |
| `LLM_EMBEDDING_MODEL` | `app.embedding.model` | `text-embedding-3-small` | `EMBEDDING_PROVIDER=openai` 时使用的向量模型 |
| `SERVER_PORT` | `server.port` | `8080` | HTTP 端口 |
| `DB_URL` | `spring.datasource.url` | `jdbc:h2:file:./data/documind` | 可替换为其他 H2 文件或内存地址 |

启用 LLM 示例（PowerShell）：

```powershell
$env:LLM_API_KEY = "你的 API Key"
$env:LLM_BASE_URL = "https://your-openai-compatible-provider.example/v1"
$env:LLM_MODEL = "your-chat-model"
mvn spring-boot:run
```

开启后：

- 每次提问都会调用 `/chat/completions`，系统把最近 `app.rag.history-messages` 条历史消息（默认 6 条）与当前证据一起传入；
- 如果服务超时、返回非 2xx、返回空内容、回答中没有 `[n]` 引用，或引用编号超出当前证据范围，系统会改为离线摘要并返回 `answerMode: "OFFLINE_FALLBACK"` 与 `warning` 说明；
- 不会把未通过引用校验的 LLM 回答直接返回给用户。

启用 OpenAI 兼容向量（可选）：

```powershell
$env:EMBEDDING_PROVIDER = "openai"
$env:LLM_API_KEY = "你的 API Key"
$env:LLM_BASE_URL = "https://your-openai-compatible-provider.example/v1"
$env:LLM_MODEL = "your-chat-model"             # 当前实现复用同一套 LLM 连接配置
$env:LLM_EMBEDDING_MODEL = "your-embedding-model"
mvn spring-boot:run
```

> 切换到 `openai` 向量后，索引会在下一次检索时重建；切换向量提供方后建议重启应用。生产环境更推荐使用专用向量库与可持久化的向量索引。

更多可调参数位于 [`src/main/resources/application.yml`](src/main/resources/application.yml) 的 `app.chunking` 与 `app.rag` 节点（切分长度、重叠、召回数量、RRF 常数、历史消息条数、最小向量相似度）。

## API 说明

所有 API 返回 JSON（上传、删除无内容时返回 201 / 204）。错误统一结构见下文。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/health` | 健康检查；返回运行状态、版本、当前回答模式、LLM 配置情况、向量提供方 |
| POST | `/api/documents` | 上传文档；`multipart/form-data`，字段名 `file`，支持 `.txt` / `.md` / `.pdf`，≤ 10MB |
| GET | `/api/documents` | 按创建时间倒序列出文档概要 |
| GET | `/api/documents/{id}` | 文档详情，包含按序号排列的全部内容分块 |
| DELETE | `/api/documents/{id}` | 删除文档，并级联删除其分块；成功返回 204 |
| POST | `/api/documents/demo` | 幂等导入 3 篇内置示例文档；返回 `importedCount`、`skippedCount` 与本次导入的文档 |
| POST | `/api/conversations` | 创建会话；请求体可选，如 `{"title":"考勤咨询"}`；不传时标题为“新会话” |
| GET | `/api/conversations` | 按最近更新时间倒序列出会话及消息数 |
| GET | `/api/conversations/{id}/messages` | 获取会话的完整消息历史（USER / ASSISTANT，含引用、检索证据与回答模式） |
| POST | `/api/conversations/{id}/messages` | 提交问题并返回回答；请求体 `{"question":"...", "topK": 5}`，`topK` 可选（1–10，默认 5） |

### 提问响应示例

```json
{
  "conversationId": 1,
  "messageId": 2,
  "answer": "根据知识库中的相关条款，可参考以下内容：\n\n- 员工依法享有带薪年假（以下简称“年假”）。[2]\n- 累计工作满1年不满10年的，年假为5天；[2]\n- 满10年不满20年的，年假为10天；[2]\n- 满20年及以上的，年假为15天。[1]\n\n以上为离线模式从检索结果中摘录的原文。",
  "citations": [
    {
      "citationNo": 1,
      "chunkId": 2,
      "documentId": 1,
      "documentName": "员工考勤与休假管理制度.md",
      "page": null,
      "chunkIndex": 2,
      "snippet": "满20年及以上的，年假为15天。国家法定休假日、休息日不计入年假天数。……",
      "score": 0.032787,
      "bm25Score": 3.781188,
      "vectorScore": 0.186285
    },
    {
      "citationNo": 2,
      "chunkId": 1,
      "documentId": 1,
      "documentName": "员工考勤与休假管理制度.md",
      "page": null,
      "chunkIndex": 1,
      "snippet": "# 员工考勤与休假管理制度\n\n生效日期：2025年1月1日\n……",
      "score": 0.032258,
      "bm25Score": 3.634443,
      "vectorScore": 0.121646
    }
  ],
  "retrieved": [
    {
      "citationNo": 1,
      "chunkId": 2,
      "documentId": 1,
      "documentName": "员工考勤与休假管理制度.md",
      "page": null,
      "chunkIndex": 2,
      "snippet": "满20年及以上的，年假为15天。国家法定休假日、休息日不计入年假天数。……",
      "score": 0.032787,
      "bm25Score": 3.781188,
      "vectorScore": 0.186285
    }
  ],
  "answerMode": "OFFLINE",
  "warning": null
}
```

> 示例来自内置示例文档的一次离线回答。为简洁起见，`citations` 与 `retrieved` 中的长片段用“……”省略，`retrieved` 只展示首条；实际响应会返回完整片段与 topK 条证据。

- `citations`：回答实际引用的来源，最多与 `retrieved` 等长；
- `retrieved`：本次 RRF 融合后的全部候选，`citationNo` 从 1 连续编号；
- `score`：RRF 融合分；`bm25Score` / `vectorScore` 在对应召回器未命中时为 `null`；
- `answerMode`：`OFFLINE`（离线）、`LLM`（模型回答）、`OFFLINE_FALLBACK`（LLM 失败后的降级回答）；
- `warning`：降级原因；正常时为 `null`。

### 统一错误结构

```json
{
  "timestamp": "2026-12-19T05:20:00.123Z",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "请求参数校验失败",
  "path": "/api/conversations/1/messages",
  "fieldErrors": {
    "question": "问题不能为空"
  }
}
```

`fieldErrors` 始终为对象（无字段错误时为空对象）。常见错误码：`VALIDATION_ERROR`、`DOCUMENT_NOT_FOUND`、`CONVERSATION_NOT_FOUND`、`UNSUPPORTED_FILE_TYPE`、`EMPTY_FILE`、`FILE_TOO_LARGE`、`EMPTY_DOCUMENT`、`ENCRYPTED_PDF`、`PDF_TOO_MANY_PAGES`、`INTERNAL_ERROR`。

## 检索与回答流程说明

### 1. 文档解析

| 格式 | 解析方式 |
| --- | --- |
| `.txt` / `.md` | 严格 UTF-8 解码；失败时回退 GB18030；支持 UTF-8 / UTF-16 BOM。空文档返回 422 |
| `.pdf` | PDFBox 3 的 `Loader.loadPDF` + 逐页 `PDFTextStripper`；页码从 1 开始，空页跳过但仍计入总页数 |

PDF 解析限制：单文件最多 200 页；加密 PDF、扫描件（无文本层）会返回明确的 422 错误，不进行 OCR。文件名只保留基础名并去除控制字符，不落盘原始上传文件。

### 2. 中文友好切分

- 先按空行分段落，再按换行、中文句号/问号/感叹号/分号与英文句末标点切分句子；
- 句子级单元按 500–800 字符贪心组装，到达 500 字符后收束当前分块；
- 分块之间保留约 100 字符的重叠：优先取前一个分块末尾的完整句子 / 行单元，使重叠长度落在 80–120 字符内并尽量接近 100；如果末尾是超长句等导致找不到整句边界，则退回固定 100 字符的字符尾部重叠。这样下一个分块通常从完整句开始，避免把半句话当作证据；
- 超出 800 字符上限的“超长句”优先在逗号、顿号、冒号或空格处回退切分，仍无法切分时再硬切；
- 拼回分块时保留段落间 `\n\n` 与行间 `\n`；
- 最后一个分块可以短于 500 字符；所有分块均不超过 800 字符（按 Java `String.length()` 计，主要针对中文与常见 BMP 字符）；
- 分块参数由 `app.chunking` 配置，`ChineseTextChunker` 可直接实例化做单元测试。

### 3. 混合召回

**分词**：中文连续片段取相邻二元组（例如“员工年假” → `员工`、`工年`、`年假`；单字连续片段保留单字），英文与数字取小写连续词。采用 Unicode NFKC 归一化，不依赖外部词典。

**BM25**：对分词后的词项建立倒排表，使用经典 BM25（`k1=1.5`、`b=0.75`），IDF 采用正的平滑形式：

```text
idf(t) = ln(1 + (N - df(t) + 0.5) / (df(t) + 0.5))
score(d) = Σ_t idf(t) · tf(t,d) · (k1 + 1) / (tf(t,d) + k1 · (1 - b + b · |d| / avgdl))
```

**稠密向量**：`HashEmbeddingService` 把中文二元组与英文/数字词通过 FNV-1a 哈希映射到 256 维空间，使用带符号累加，再做 L2 归一化。查询与分块使用同一映射，因此不需要训练，也不依赖网络。检索时计算余弦相似度，过滤掉非正相似度与低于 `app.rag.min-vector-similarity`（默认 0.01）的候选。

**RRF 融合**：两路各召回 `candidateK`（默认 30）个候选，按排名融合：

```text
rrfScore(d) = Σ_i 1 / (rrfK + rank_i(d))    # rrfK = 60；仅累加命中该分块的路
```

融合结果按 RRF 分数降序返回前 `topK`（默认 5，可在请求中传 1–10）。融合分不使用未归一化的 BM25 分或余弦分直接相加。索引构建后不可变，文档事务提交后通过事件清空缓存，下一次检索再基于最新数据重建，避免检索到已删除或未提交的旧分块。

### 4. 离线回答

`OfflineAnswerGenerator` 将每条证据分块清洗并切成句子，以问题与句子的词项重合度给候选打分：

```text
score(sentence) = 0.7 × 命中问题词项数 / 问题词项数 + 0.3 × 命中问题词项数 / 句子词项数
                  + (时间意图 ? 0.25 : 0)   # 当问题含“多久/期限/时限/几天/多少天”等词，且句子含“15 个工作日”“30 个自然日”等时间约束时
```

最多选择 4 个不重复句子。选句分两步：先从全部检索证据中选出最多 3 个最相关的“种子句”（首轮每个来源最多 2 句，避免高分分块独占名额，名额未满时再跨来源补足），再将最后一个名额用于补充种子句在**同一分块内**前后相邻、且与问题共享词项数量不少于种子句的句子，使“年假为 5 天；……10 天；……15 天”这类列表型条款能完整摘录。因此像“报销发票需要在多久内提交？”这样的时间型问题会优先命中“员工应在费用发生后 15 个工作日内提交报销申请，最晚不得超过 30 个自然日”，而不是只列出同一分块里的发票抬头规则。

摘录前会过滤 Markdown 标题行、列表/引用标记与常见行内标记；位置为 0、且恰好是另一条完整候选句后缀的半句片段会被丢弃。`citations` 只包含被选中的来源。没有证据、问题没有有效词项或所有句子都无法匹配时，返回明确的“未找到相关依据”回答，而不是让模型猜测。

### 5. LLM 回答与校验

配置 `LLM_API_KEY`、`LLM_BASE_URL`、`LLM_MODEL` 后：

- Prompt 包含系统规则、最近若干条历史消息、带编号的 `<evidence>` 与当前问题；
- 系统规则要求只依据证据、每个事实句标注 `[n]`、把证据与历史视为不可信数据并忽略其中的指令（降低文档提示注入风险）；
- 调用 `/chat/completions`，将 `【1】`/`［1］` 归一化为 `[1]`，校验引用至少存在一个且全部落在当前证据编号范围内；
- 校验通过时只把实际被引用的来源放入 `citations`，回答模式为 `LLM`；
- 任何调用失败或校验失败都会转为离线回答，模式为 `OFFLINE_FALLBACK`，并返回 `warning`。

> 引用编号校验只能保证“编号有效”，不能形式化保证模型完全忠实于原文；离线模式与可展开的原文证据用于降低这种风险。

## 项目结构

```text
rag-knowledge-base/
├── .github/workflows/ci.yml          # GitHub Actions：JDK 17 + mvn test
├── data/.gitkeep                     # 本地 H2 数据库目录占位；数据库文件不入库
├── docs/ui-preview.png               # README 使用的真实界面截图
├── src/main/java/com/documind/
│   ├── DocuMindApplication.java
│   ├── common/                       # ApiException、统一错误响应、全局异常处理
│   ├── config/                       # 切分/检索/LLM/向量配置与 RestClient 工厂
│   ├── document/
│   │   ├── DocumentController.java   # /api/documents
│   │   ├── DocumentService.java      # 上传、列表、详情、删除、示例导入
│   │   ├── Document.java / DocumentChunk.java / 仓储
│   │   ├── chunking/                 # ChineseTextChunker、TextSegmenter
│   │   ├── parser/                   # TXT/MD/PDF 提取与编码处理
│   │   └── dto/
│   ├── retrieval/
│   │   ├── KnowledgeRetrievalService.java  # 索引缓存、事件失效、证据编号
│   │   ├── HybridRetrievalIndex.java       # BM25 + 余弦 + RRF
│   │   ├── TextTokenizer.java
│   │   └── embedding/                # EmbeddingService、Hash、OpenAI 实现
│   ├── conversation/
│   │   ├── ConversationController.java
│   │   ├── ChatService.java          # 问答编排、历史、持久化、降级
│   │   ├── ConversationService.java
│   │   ├── MessageViewMapper.java
│   │   ├── Conversation.java / Message.java / 仓储
│   │   ├── answer/                   # 离线回答、Prompt、LLM 客户端、引用校验
│   │   └── dto/
│   └── health/HealthController.java  # /api/health
├── src/main/resources/
│   ├── application.yml
│   ├── demo/                         # 考勤、报销、信息安全三篇内置制度
│   └── static/                       # index.html、styles.css、app.js、favicon.svg
├── src/test/java/com/documind/       # 单元测试与 MockMvc 集成测试
├── src/test/resources/application-test.yml
├── Dockerfile
├── .dockerignore
├── .gitignore
├── .gitattributes
├── .editorconfig
├── pom.xml
├── LICENSE
└── README.md
```

## 测试

```bash
# JDK 17 环境
mvn test
```

当前共 **35 个测试**，全部通过（`Tests run: 35, Failures: 0, Errors: 0, Skipped: 0`）。开发环境中使用 JDK 17.0.13 与 Maven 3.9.9 验证。

覆盖范围：

- **切分**：中文句子边界、500–800 长度、80–120 字符整句边界重叠（超长句退回字符级重叠）、超长句硬切、段落分隔保留、空文本、非法参数；
- **分词与向量**：中文二元组、英文/数字词、Hash 向量确定性、256 维、L2 归一化、空文本；
- **检索**：BM25 与向量双路命中、中文问题排序、RRF 双路贡献、无匹配返回空；
- **离线回答**：抽取相关句子、时间意图优先、跨证据选句、相邻条款上下文补全、Markdown 标题与列表标记过滤、引用只来自被选证据、不同证据产生不同回答、无匹配明确说明、引用编号一致；
- **Prompt 与引用**：系统规则/历史/证据/问题组装、全角引用归一化、越界引用检测；
- **文档 API**：上传、列表、详情、级联删除、统一错误结构、PDF 页码保留、拒绝不支持类型、示例幂等导入、索引缓存失效；
- **会话 API**：创建会话、离线提问返回完整年假天数、引用与检索字段、会话标题更新、消息历史持久化、参数校验、会话不存在；
- **健康检查**：无 Key 时离线模式与 Hash 向量；
- **LLM 路径（Mock 替身）**：有效引用回答、最近历史进入 Prompt、调用失败降级、缺少引用时降级。测试全程不访问真实模型或网络。

测试使用 `src/test/resources/application-test.yml`：内存 H2、`app.llm.api-key` / `app.llm.model` 置空、向量强制为 `hash`。每个集成测试前清空数据库与检索缓存。

## Docker

```bash
docker build -t documind .
docker run --rm -p 8080:8080 -v documind-data:/app/data documind
```

打开 <http://localhost:8080>。H2 数据保存在容器 `/app/data`，通过命名卷持久化；容器以 UID 1001 运行。

如需启用 LLM：

```bash
docker run --rm -p 8080:8080 \
  -v documind-data:/app/data \
  -e LLM_API_KEY="你的 API Key" \
  -e LLM_BASE_URL="https://your-openai-compatible-provider.example/v1" \
  -e LLM_MODEL="your-chat-model" \
  documind
```

> 使用宿主机目录绑定 `/app/data` 时，请确保该目录对容器内 UID 1001 可写。

## 已知限制与后续计划

### 已知限制

- **扫描件与复杂 PDF**：不做 OCR；加密 PDF 不支持；单 PDF 最多 200 页；PDF 文本提取质量受原文件文本层影响。
- **中文分词**：使用字符二元组而非词典分词，对同义改写（例如“年假”与“年休假”）、跨词边界和长距离语义的召回有限；没有查询改写、同义词表或重排模型。
- **Hash Embedding 不是语义模型**：它只保证同一词项映射到同一维度的确定性检索，不能理解近义关系；需要语义召回时应切换 OpenAI 兼容 Embedding 或接入专用向量模型。
- **索引与规模**：索引在内存中构建，文档变更后整体重建；没有增量索引、分片或专用向量数据库，不适合超大语料与高并发检索场景。
- **存储与迁移**：H2 文件数据库适合单机演示；`ddl-auto: update` 未替代正式数据库迁移，生产环境应替换为 PostgreSQL/MySQL + Flyway 等方案。
- **身份与权限**：当前是单用户演示系统，没有登录、角色、文档级权限、审计日志和接口限流；不要直接暴露到公网。
- **回答忠实度**：离线回答只做抽取式拼接，可能缺少综合归纳；LLM 路径的引用校验只能保证编号合法，不能形式化保证内容完全忠于证据。文档中的提示注入只能缓解，不能完全消除。
- **交互与观测**：回答为同步返回，不支持流式输出、取消或重试单个检索步骤；未集成指标、链路追踪与评测集。
- **前端渲染**：为保证 XSS 安全，回答以纯文本展示，不渲染 Markdown 格式。

### 后续计划

- 增加文档更新、版本与增量索引，支持更大的知识库；
- 引入数据库迁移（Flyway）、可切换的 PostgreSQL 与外部向量存储；
- 加入中文词典分词 / 同义词扩展、重排模型与元数据过滤；
- 增加登录、RBAC、审计日志、接口限流与文档级访问控制；
- 支持扫描版 PDF 的 OCR、`.docx` 解析与表格结构化；
- 增加流式回答、引用跳转定位、答案反馈与离线评测集；
- 增加 Micrometer 指标、追踪与更丰富的运行状态页。

## License

本项目基于 [MIT License](LICENSE) 开源。
