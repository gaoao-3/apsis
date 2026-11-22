# KeyCode 架构设计

本文档描述 KeyCode 的运行时结构、协议与数据模型。目标读者是需要在 daemon 或客户端上继续开发的工程师。

- 客户端契约的唯一真相源：`daemon/src/types.ts`（daemon）与 `android/.../data/Models.kt`（客户端）。
- 两个文件必须同步修改，字段名一律 `camelCase`，SQL 列一律 `snake_case`，转换只发生在 `db.ts` 的 mapper 层。

---

## 1. 分层与职责

### 1.1 守护进程（`daemon/`，TypeScript，Node 直接运行）

| 模块 | 职责 | 不许做的事 |
|---|---|---|
| `index.ts` | 进程入口、`serve` / `pair` 子命令、HTTP+WS 服务器装配、优雅退出 | 业务逻辑 |
| `routes.ts` | REST 路由、鉴权中间件、参数校验、调用下层服务 | 直接操作 pi 进程 |
| `ws.ts` | 客户端注册、按线程订阅、广播（实现 `DaemonEventBus`） | 生成业务事件 |
| `pi/PiSessionManager.ts` | 线程 ↔ pi 进程的映射、`ensureSession`/`disposeSession`、空闲回收、对外 API | 直接处理 HTTP |
| `pi/handlers/*` | pi 事件处理器（生命周期 / 流式 / 工具 / 消息结束 / 交互），由 `PI_EVENT_HANDLERS` 查表分发 | 持有进程映射或启动子进程 |
| `pi/runtime.ts`、`pi/sessionState.ts` | 处理器可见的副作用接口（`PiEventRuntime`）与回合/会话状态、纯工具函数 | 访问网络或数据库本身 |
| `pi/turnCommit.ts`、`pi/usageTracker.ts`、`pi/streamFlush.ts` | 回合提交、用量归一、流式节流广播 | 处理 pi 原始事件分发 |
| `pi/PiRpcProcess.ts` | 单个 `pi --mode rpc` 子进程的 JSONL 分帧与请求/响应配对 | 知道线程概念 |
| `pi/todoProjector.ts` | 把 `todo` 工具调用投影成 Todo 列表 | 访问网络 |
| `db.ts` | SQLite schema、mapper、查询 | 发事件 |
| `git/GitService.ts` | git 子进程封装（status/diff/branch/worktree/commit） | 写业务状态 |
| `files/FileService.ts` | 目录浏览、读文件、搜索，带根目录沙箱 | 越出 `resolveInsideRoot` |
| `auth.ts` / `config.ts` | 配对码与 Token、环境变量与地址探测 | — |

**依赖方向**：`index → routes → services → db/types`。没有循环依赖（`project_report` 验证为 0 cycles）。

### 1.2 会话引擎分派（`engines.ts`）

`threads.engine` 决定会话由哪套引擎驱动：

| 引擎 | 实现 | 进程 | 协议 |
|---|---|---|---|
| `pi` | `pi/PiSessionManager.ts` | `pi --mode rpc` | 行分隔 JSON 请求/响应 |
| `agy` | `agy/AgySessionManager.ts` | `agy acp` | ACP（JSON-RPC 2.0 over stdio） |

`EngineRouter` 暴露与 `PiSessionManager` 同名的方法（`sendMessage` / `abortThread` /
`compactThread` / `clearThreadContext` / `updateModelAndThinking` / `respondUiRequest` /
`runBashCommand` / `getLiveStream` / `getAvailableThinkingLevels`），路由层只认这一层，
新增引擎不需要改 HTTP 接口。

agy 引擎的 ACP 映射：

| ACP | KeyCode |
|---|---|
| `agent_message_chunk` | liveStream.text |
| `agent_thought_chunk` | liveStream.thinking |
| `tool_call` / `tool_call_update` | `ToolCallRecord`（命令、状态、耗时、输出） |
| `usage_update` | 上下文占用 |
| `plan` | Todo 列表 |
| `session/request_permission` | `pending_requests` +「批准 / 拒绝」卡片 |
| `session/prompt` 的 `usage` | 消息 `usage` 与上下文统计 |

引擎切换（`POST /api/threads/:id/engine`）：

- 停掉旧引擎子进程，清掉它自己的会话句柄（`piSessionFile` / `agySessionId`）
- 把最近 40 条消息压成摘要写进 `threads.context_seed`，新引擎建立会话时
  以系统提示注入（agy：`session/new` 的 `_meta.antigravity.systemPrompt.append`；
  pi：`--append-system-prompt`），注入后立即清空，不重复
- pi 与 agy 的模型命名空间不同，切换时把 pi 的选择存进 `pi_provider` / `pi_model_id`，
  切回 pi 时还原，切到 agy 时让它自己挑默认模型

回合看门狗（`pi/turnWatchdog.ts`）：

provider 抛错时 pi 有时不会发 `agent_end` / `agent_settled`，线程就会永久卡在 `running`。
守护进程每 45s 检查一次「静默超过 `KEYCODE_TURN_STALL_MS`（默认 120s）且没有等用户确认」的
在线会话，问一次 `get_state`：

| 形态 | 判断 | 处理 |
|---|---|---|
| 回合卡在中途 | `activeTurn != null` 且 `isStreaming === false` | 提交已有文本、标 `error`、发 `settled` |
| 回合结束事件丢失 | `activeTurn == null` 但状态仍是 `running` | 恢复为 `idle` |
| 只是慢 | `isStreaming === true` | 刷新活跃时间，不动 |
| 等用户确认 | 有 pending request | 不动 |

agy 侧同理，但阈值放宽到 `max(3×stallMs, 10min)`，并跳过有待确认权限的会话。

两个必须注意的点：

1. `session/new` 的 `cwd` **不会**给进程 chdir，实际执行目录是子进程的 cwd，所以按会话工作目录启动。
2. ACP 没有 steering / 压缩：跑着时的消息排队到下一轮，压缩提示改用清空上下文。

agy 终端沙盒边界（`--sandbox` / `auto` 模式的前提）：

| 维度 | 事实 | 后果 |
|---|---|---|
| 网络命名空间 | 独立 netns：DNS 解析失败（`EAI_AGAIN`）、任意公网 IP 报 `Network is unreachable`、宿主机 `127.0.0.1` 上的服务（mihomo、KeyCode 3888）不可见 | 只能走 agy 注入的 HTTP(S) 代理 |
| 出网白名单 | 代理按 `read_url(<domain>)` 放行，子域自动继承，未列域名一律 403 | 非 HTTP 协议（SSH、docker、数据库、adb）**不可能**在沙盒内跑通，只能 `BypassSandbox` 或配 `command(...)` 规则到沙盒外执行 |
| `$HOME` | 沙盒内是只含 `.gemini` / `.gitconfig` / `.nvm` 的只读视图 | 工具必须靠 `buildShadowEnv` 桥接的环境变量（`GRADLE_USER_HOME`、`npm_config_cache`、`GOCACHE`…）定位缓存，别指望写 `$HOME` |
| 宿主目录 | `write_file(...)` 授权的宿主路径按真实路径挂载为 rw（`~/.gradle`、`~/.android`、`~/.npm`、`~/.cache`…），但影子 HOME 里指向它们的软链在沙盒内是断链 | 缓存走环境变量，不要走 `~/.xxx` 软链 |
| 配置时效 | 语言服务器常驻，权限配置在进程启动时快照 | 改完白名单必须重起 agy 进程 |

沙盒内物理上做不到的那几类命令走 `command(...)` 放行（`SANDBOX_COMMAND_ALLOWLIST`：
`ssh` / `scp` / `rsync` / `git` / `adb` / `docker` / `docker-compose` / `systemctl`）。
实测效果：agent 先在沙盒里失败，然后带 `BypassSandbox: true` 重试，**该申请被自动批准**，
命令落到宿主机执行，全程不出现权限卡片。刻意不含 `sudo` 与任何包管理器——那等于取消沙盒。

白名单与挂载规则集中在 `daemon/src/agy/shadowHome.ts`（`SANDBOX_READ_DIRS` / `SANDBOX_WRITE_DIRS` /
`SANDBOX_READ_DOMAINS`），三层幂等合并进 `settings.json`、`config.json`（`userSettings.globalPermissionGrants`）
与 `default-cli-project.json`。改完跑一次 `cd daemon && npm run agy:sandbox-allowlist` 同步宿主全局。
`auto` 模式还额外要求宿主机允许非特权 userns（`kernel.apparmor_restrict_unprivileged_userns=0`），
不满足时 `isAgySandboxAvailable()` 会隐藏该模式。

### 1.3 客户端（`android/`，Kotlin + Compose）

- 单 Activity（`MainActivity`）+ Compose Navigation，路由在 `PredictiveBackNavHost` 中集中声明。
- `KeyCodeStore` 是**唯一状态源**（`StateFlow<KeyCodeUiState>`），所有网络调用与 WS 事件都只改这一个状态对象。
- 屏幕是纯展示层，只读 `store.state` 并调用 `store.xxx()`；组件层（`ui/components`）不持有业务状态。
- `PreferencesStore` 封装 DataStore；凭证变更会触发 WS 重连与保活服务同步。

---

## 2. 启动与生命周期

### 2.1 daemon 启动序列

```
main()
 ├─ loadConfig()                 # 环境变量 → 数据目录（自动 mkdir）
 ├─ new KeyCodeDatabase()        # PRAGMA WAL + foreign_keys，migrate()
 ├─ resetStaleRunningThreads()   # 上次异常退出遗留的 running/waiting → interrupted
 ├─ getOrCreateEnvironmentId()   # meta 表里的稳定 UUID，客户端用它识别宿主机
 ├─ new PiSessionManager()       # 启动 20 分钟空闲回收定时器
 ├─ Hono + createNodeWebSocket
│   └─ /ws           主事件通道（带 token）
 ├─ app.route("/", createApiRouter(...))
 └─ serve() → warmCatalog(homedir())   # 后台预热模型/命令目录
```

`SIGINT` / `SIGTERM`：`engines.shutdown()`（逐个 dispose）→ `server.close()`，2 秒后强制退出。

### 2.2 pi 会话生命周期

```
ensureSession(threadId)
 ├─ 已有存活进程且 cwd 未变 → 直接复用（刷新 lastActivityAt）
 ├─ 否则 dispose 旧进程
 ├─ 新建 PiRpcProcess，spawn: pi --mode rpc
 │    [--session-dir <sessionsDir>] [--session <file> | --session-id <id>]
 │    [--provider P --model M] [--thinking LEVEL]
 │    cwd = worktreePath（存在时）否则 cwd
 └─ 订阅 event / stderr / exit，注册进 sessions Map
```

- 空闲回收：每 60 秒扫描，非 `running`/`waiting` 且 20 分钟无活动 → `disposeSession`。会话文件已落 `sessions/`，下次 `ensureSession` 用 `--session` 恢复，因此回收不丢上下文。
- 进程退出：先 `commitActiveAssistantTurn()` 兜底提交未完成的回合，再标记线程状态并广播快照。
- `--no-session`（`ephemeral`）只用于 `warmCatalog` 的一次性探测进程。

### 2.3 一次发送的完整路径

```
POST /api/threads/:id/messages
 → PiSessionManager.sendMessage()
    ├─ 附件：图片读成 base64 → pi images；其他文件转成路径提示文本
    ├─ 写 user 消息到 DB，广播 message.committed
    ├─ 首个非空消息自动命名线程（"新会话" → 前 32 字）
    ├─ 线程 → running，广播 shell.snapshot
    └─ proc.call(command)  command ∈ { prompt, steer, follow_up }
          · 线程正在 running/waiting 时，普通输入自动降级为 steer
          · 以 "/" 开头的输入保持 prompt（斜杠命令）
```

---

## 3. pi RPC 协议

`PiRpcProcess` 是一个很薄的 JSONL 传输层：

- **分帧**：按原始 UTF-8 buffer 中的 `\n` 切分（文档明确要求不能用 `readline`），去掉行尾 `\r`，忽略空行与非 JSON 行。
- **请求**：`{ id: "kc_<seq>", type: "<command>", ...params }`，`seq` 单调递增；默认 30 秒超时，超时 reject。
- **响应**：`{ type: "response", id, success, data | error }`，按 `id` 唤醒 pending Promise。
- **事件**：其余所有 JSON 行直接 `emit("event", msg)`，由 `PiSessionManager.handlePiEvent` 查表交给 `pi/handlers/*` 的具体处理器。
- **停止**：先 `stdin.end()`，1.5 秒后 `SIGTERM`。

使用的 **命令**：`get_available_models`、`get_commands`、`prompt`、`steer`、`follow_up`、`abort`、`compact`、`extension_ui_response`。

使用的 **事件**：

| pi 事件 | 处理 |
|---|---|
| `agent_start` | 线程 → running，广播快照 |
| `message_start` | 只对 `role=assistant` 开新回合（分配 `messageId`） |
| `message_update` | `text_delta` / `thinking_delta` 累加；顺带 ingest usage（不累计） |
| `tool_execution_start` | 建工具卡片（running），立刻 flush |
| `tool_execution_update` | 增量结果文本 |
| `tool_execution_end` | 标记 completed/error + 耗时；`todo` 工具额外投影 Todo 并广播 |
| `message_end` | 用完整 content 兜底校正文本；`stopReason=error` 记录错误；`tool_use` 时不提交（后续还有工具轮次），否则提交统一消息 |
| `agent_end` | 兜底提交、线程 → idle，广播快照 |
| `agent_settled` | 兜底提交、计算最终状态（idle / error / interrupted）、广播快照并发出 `thread.settled`（手机端通知） |
| `extension_ui_request` | 落 `pending_requests`、线程 → waiting、广播 `ui.request` + 通知 |
| `compaction_start/end` | 标记 `isCompacting`；结束时写一条 system 消息说明 token 变化 |
| `thinking_level_changed` | 更新线程 thinking 等级 |

### 3.1 回合提交策略（关键不变量）

一个用户输入可能触发多轮「模型输出 → 工具执行 → 再输出」。KeyCode 的取舍是：

- **DB 层只有一条 assistant 消息**（`activeTurn` 累积 text/thinking/toolCalls），避免手机端出现一串碎片气泡。
- 判定「回合结束」的条件：`message_end` 且 `stopReason` 不是 `tool_use`/`tool_calls`，或收到 `agent_end`/`agent_settled`。
- 流式渲染只走 `stream.delta`（携带 `liveStream` 全量快照），落库发生在 `message.committed`；两者不重叠。
- 提交后立刻广播一次 `stream.delta` 且 `liveStream = null`，客户端据此清空临时态。

### 3.2 流式节流

- `scheduleStreamFlush`：65 ms 合并窗口，期间多次 delta 只广播一次全量快照。
- `tool_execution_start/end` 会立即 `flushStreamNow`，因为工具卡片出现的时机对体感影响最大。
- 客户端侧还有第二层节流（分段渲染、静帧 WebView），见第 8 节。

### 3.3 用量与上下文

`ingestUsage` 是唯一的用量入口：

- `commitToTotals=false`（流式中间态）：只更新当前上下文占用与缓存命中率，不累加总量与成本。
- `commitToTotals=true`（`message_end` 带 usage）：累加线程总量、成本，并写入 `thread_context_stats`；同一份用量同时挂到这条 assistant 消息上，供气泡内展示 token 与成本。
- `contextWindow` 的解析顺序：`get_state.model.contextWindow`（pi 汇报的真实值，会话建立时与切换模型时刷新）→ 模型目录按 provider+id / id / 后缀 / 名称匹配 → 上一次已知值 → 128k 最后兜底。**未知绝不直接当 128k**，否则 1M 窗口的模型会把 24% 占用画成 100%。
- 缓存命中率 = `cacheRead / (input + cacheWrite + cacheRead)`，保留 3 位小数；累计值用累计分母重算，避免逐轮平均的偏差。

---

## 4. HTTP API

除 `/health`、`/api/pair/exchange` 外全部需要 `Authorization: Bearer kc_...`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/health` | 健康检查；返回 environmentId、hostname、可用地址 |
| POST | `/api/pair/create` | 生成配对码（需鉴权，供已配对设备再配一台） |
| POST | `/api/pair/exchange` | 配对码 → 设备 Token（限流，防爆破） |
| GET | `/api/bootstrap` | 一次拉全量：projects / threads / models / commands / prefs 元信息 |
| POST | `/api/catalog/refresh` | 重新探测模型与斜杠命令 |
| GET | `/api/antigravity/accounts` | Antigravity 账号列表（含健康状态与 token 更新时间） |
| GET | `/api/antigravity/models` | agy 模型目录（`?force=1` 跳过缓存） |
| GET | `/api/host/status` | 宿主机 CPU/内存/负载/uptime |
| GET | `/api/usage?days=N` | 按天/供应商/线程聚合的用量与成本 |
| GET | `/api/fs/browse` | 浏览宿主机目录（建项目用） |
| POST/DELETE | `/api/projects[/:id]` | 项目增删 |
| POST | `/api/threads` | 新建线程（可选 worktree 分支） |
| GET/PATCH/DELETE | `/api/threads/:id` | 详情（含消息、Todo、上下文、liveStream；`?limit=N` 只取最近 N 条，不带 limit 全量）/ 改标题、置顶、归档 / 删除 |
| GET | `/api/threads/:id/messages` | 按 `(before, beforeId)` 游标向前翻历史（单页上限 200） |
| POST | `/api/threads/:id/messages` | 发送消息（`mode`: auto/steer/follow_up，可带附件） |
| POST | `/api/threads/:id/abort` \| `/compact` \| `/clear` | 中断 / 压缩 / 清空上下文 |
| POST | `/api/threads/:id/model` | 切换 provider/model/thinking |
| POST | `/api/threads/:id/ui-response` | 应答 extension UI 请求 |
| POST | `/api/threads/:id/bash` | 一次性执行命令（非 PTY） |
| GET | `/api/threads/:id/git/status` \| `/diff` | Git 状态与差异 |
| POST | `/api/threads/:id/git/worktree` \| `/commit` | 创建 worktree / 提交 |
| GET | `/api/threads/:id/files/tree` \| `/content` \| `/search` | 文件树 / 内容 / 搜索 |
| POST | `/api/attachments` | 上传附件（JSON：`name` / `mimeType` / `dataBase64`） |

### 4.1 WebSocket 协议

连接 `/ws?token=...`（或 `Authorization` 头）。服务端只接受三种客户端消息：

- `{ type: "subscribe", threadId }` / `{ type: "unsubscribe", threadId }`
- `{ type: "ping" }` → `{ type: "pong", payload: { ts } }`

连接建立时立即推一次 `shell.snapshot`。服务端事件：

| 事件 | 广播范围 | payload |
|---|---|---|
| `shell.snapshot` | 全部 | `{ threads: ThreadSummary[] }`（未归档） |
| `stream.delta` | 订阅该线程 | `{ threadId, liveStream: LiveStreamState \| null }` |
| `message.committed` | 订阅该线程 | `{ threadId, message }`（user / assistant / system） |
| `todos.updated` | 订阅该线程 | `{ threadId, todos }` |
| `context.updated` | 订阅该线程 | `{ threadId, contextStats }` |
| `ui.request` | 订阅该线程 | `{ threadId, request }`（可为 null 表示已解决） |
| `thread.reset` | 订阅该线程 | `{ threadId }`（清空上下文后客户端重新拉详情） |
| `thread.settled` | 全部 | `{ threadId, kind: completed\|failed\|needs-input, title, body }` → 客户端发通知 |

`liveStream` 是**全量快照而非增量**，客户端直接替换；这让重连、丢包、乱序都不会造成文本错乱。


---

## 5. 数据模型（SQLite）

`~/.keycode/keycode.sqlite`，`journal_mode=WAL`、`foreign_keys=ON`。

| 表 | 主键 | 关键列 | 说明 |
|---|---|---|---|
| `meta` | `key` | `value` | 目前只存 `environment_id` |
| `pairing_tokens` | `token_hash` | `label`, `expires_at`, `used_at` | 一次性配对码，用后置 `used_at` |
| `devices` | `id` | `label`, `token_hash`(UNIQUE), `push_token`, `last_seen_at` | 已配对设备；Token 只存 sha256 |
| `projects` | `id` | `root_path`(UNIQUE), `default_provider`, `default_model_id` | 项目 = 一个根目录 |
| `threads` | `id` | `cwd`, `worktree_path`, `branch`, `status`, `pi_session_file`, `provider`, `model_id`, `thinking_level`, `pinned_at`, `archived_at` | 会话主体；`pi_session_file` 指向 sessions 下的 JSONL |
| `messages` | `id` | `role`, `text`, `thinking`, `tool_calls_json`, `attachments_json`, `usage_json` | 索引 `(thread_id, created_at)` |
| `thread_todos` | `thread_id` | `todos_json` | 每线程一份 Todo 快照 |
| `thread_context_stats` | `thread_id` | `context_json` | 上下文占用、缓存命中、累计成本 |
| `pending_requests` | `id` | `method`, `title`, `options_json` | 等待手机应答的 extension UI 请求 |
| `attachments` | `id` | `name`, `mime_type`, `size_bytes`, `path` | 文件实体在 `uploads/` |

线程状态机：`idle → running → (idle | error | interrupted | waiting)`。

- `waiting`：有 `pending_requests` 未应答。
- `interrupted`：用户 abort 或进程被杀。
- 启动时 `resetStaleRunningThreads()` 把遗留的 `running`/`waiting` 归零，避免 UI 永远转圈。

WAL 说明：daemon 长期运行会让 `-wal` 增长，`-shm` 属于正常伴随文件；备份前应 checkpoint（见 README）。

---

## 6. 鉴权与安全边界

```
pair 子命令
 └─ mintPairingToken()  → 12 位 base64url 大写码，DB 只存 sha256(code)，30 分钟过期
手机 POST /api/pair/exchange { code, deviceLabel }
 ├─ 限流中间件（同 IP 短时间多次失败即拒绝）
 └─ consumePairingToken()：校验未用 + 未过期 → 置 used_at
    → generateAccessToken()  "kc_" + 32 字节 hex，DB 存 sha256
    → registerDevice()
之后每个请求：Bearer token → sha256 → findDeviceByTokenHash() → 顺带刷新 last_seen_at
```

边界与取舍：

- 不存明文 Token，泄露数据库也无法直接使用。
- 配对码一次性、短时效，必须本地登录机器执行 `pair` 才能签发。
- **传输层没有 TLS**：Token 在 HTTP 明文头里。项目假设运行在 Tailscale / 局域网 / WireGuard 内。
- `FileService` 与终端的所有路径都必须经过 `resolveInsideRoot`，防止路径穿越。
- release APK 目前用 debug 签名，属于本地验证配置，不可对外分发。

---

## 7. 客户端状态管理

```
PreferencesStore (DataStore)
   │  credentials 变化
   ▼
KeyCodeStore
 ├─ collectLatest(prefs) → 更新 state.preferences
 ├─ connectAndBootstrap() → GET /api/bootstrap → threads/projects/models/commands
 ├─ WebSocket (OkHttp) → handleWsMessage() → _state.update { ... }
 ├─ ping 循环 → 测 RTT（state.latencyMs）与 host/status 刷新
 └─ reconnect：指数退避，最大 15s；仅在凭证未变时重试
```

要点：

- 所有 WS 事件只更新 `activeThreadDetail`（当 `thread.id` 匹配时），其余线程靠 `shell.snapshot` 更新列表，避免全量重绘。
- 断线重连后走 `refreshBootstrap()` 重建状态，不依赖补发事件。
- `openThread(tid)` 拉完整详情（消息分页、Todo、上下文、liveStream），是「自愈」入口。
- 前台保活：`AgentKeepAliveService` 仅在有活动线程（`running`/`waiting`）且用户允许时启动。
- 通知：`thread.settled` → `NotificationHelper.postAgentAlert`，完成/异常/待确认可分别开关。

---

## 8. 性能设计（历史提交提炼）

| 问题 | 手段 | 版本 |
|---|---|---|
| 流式 Markdown 每帧重排 | 分段/节流渲染 + 后台线程解析 | v0.8.6–0.8.7 |
| HTML 卡片空闲重绘耗电 | 闲置时替换为缓存静帧，动画期间降级玻璃效果 | v0.8.7–0.8.9 |
| 进入线程即挂 WebView 卡顿 | 延迟挂载，进入会话不再预热 | v0.8.9 |
| 滚动条每帧重组 | 改到 draw 阶段绘制 | v0.8.6 |
| 列表滚动位置漂移 | 吸底意图 + 手动阅读保护 + 历史懒加载 | v0.8.2–0.8.3 |
| 碎片气泡 | 多轮工具/多阶段思考合并为单条消息 | v0.8.1 |

结论：**手机端的瓶颈是重组与 GPU 重绘，不是网络**。新增 UI 特性时优先考虑「是否每帧都在做这件事」。

---

## 9. 构建与发布

```bash
# daemon
cd daemon && npm install && npm run typecheck && npm start

# 客户端（需要 JDK 17+ 与 Android SDK）
cd android && ./gradlew assembleDebug        # debug 后缀 .debug，可与正式版共存
cd android && ./gradlew assembleRelease      # minify + shrinkResources，debug 签名
```

版本号维护在 `android/app/build.gradle.kts`：`versionCode` 单调递增，`versionName` 采用 `0.x.y`。历史 APK 不进入 Git，归档在 `~/数据盘/backups/keycode-apk/`。

依赖版本集中在 `android/gradle/libs.versions.toml`，新增依赖必须写进 catalog，不要在模块里写死版本。

---

## 10. 已知技术债与后续方向

1. **事件处理器已拆分**（`pi/handlers/*`，`handlePiEvent` 由 94 复杂度降为查表分发，`PiSessionManager` 977 → 505 行）。剩余热点是 `ensureSession`（复杂度 32，含进程引导 + 状态同步）与 `sendMessage`（复杂度 25，含附件组装 + 状态迁移），可继续按「进程引导」与「消息组装」拆出。
2. **`routes.ts` 单文件 756 行**：按领域（threads / git / files / usage）拆分路由更利于评审。
3. **大会话**：消息层已做游标分页（`?limit=N` + `/messages` 游标端点）与 gzip；`/api/bootstrap` 仍返回全部未归档线程摘要，摘要量大时可再分页。
4. **测试覆盖仍薄**：daemon 已有 `sse.test.ts`、`db.paging.test.ts` 等少量单测（`node --test`），仍建议补 `PiRpcProcess` 帧解析与 `ingestUsage` 纯函数测试；客户端优先对 Store 的 WS 事件归约做单测。
5. **单进程事件循环**：所有 pi 子进程的 stdout 解析都在主线程，线程数多时需考虑按会话分流或限制并发。
6. **无 TLS / 无多用户**：定位是个人自托管，若要多用户需引入账号体系与反向代理。
