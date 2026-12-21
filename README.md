<div align="center">

<img src="./docs/assets/apsis-icon.svg" width="92" height="92" alt="Apsis Logo" />

# Apsis

**把手机变成宿主机 AI 编程智能体的原生遥控器**

<sub>原名 KeyCode · 所有推理、文件读写、命令执行与 Git 操作均在开发机完成，手机只负责实时呈现与交互</sub>

<br />

[![Release](https://img.shields.io/github/v/release/gaoao-3/apsis?display_name=tag&label=Release&style=flat-square&color=38BDF8)](https://github.com/gaoao-3/apsis/releases)
![Node](https://img.shields.io/badge/Node-%E2%89%A524-339933?style=flat-square&logo=node.js&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%E2%80%9336)-3DDC84?style=flat-square&logo=android&logoColor=white)
![Engines](https://img.shields.io/badge/Engines-Pi%20%C2%B7%20Agy%20%C2%B7%20Claude%20%C2%B7%20Codex-6366F1?style=flat-square)
![License](https://img.shields.io/badge/License-Self--Hosted-1E293B?style=flat-square)

<br />

[定位与边界](#定位与边界) ·
[核心亮点](#核心亮点) ·
[智能体引擎](#支持的智能体引擎) ·
[架构总览](#架构总览) ·
[快速开始](#快速开始) ·
[目录结构](#目录结构) ·
[配置与运维](#配置与运维) ·
[构建与发布](#构建与发布)

[架构文档](./docs/ARCHITECTURE.md) · [运维手册](./ops/README.md) · [内置 Tailscale](./tsnetbridge/README.md) · [Releases](https://github.com/gaoao-3/apsis/releases)

</div>

---

## 定位与边界

| ✅ 它是 | ❌ 它不是 |
|---|---|
| 自托管的宿主机 AI 编程代理与移动端遥控中枢 | 通用 SSH 终端客户端（终端仅作用于会话工作目录） |
| `Node + Hono + SQLite` 守护进程与原生 `Kotlin + Compose` 客户端 | 多租户 SaaS 系统（一台宿主机 = 一个独立 `environment`，可配多台设备） |
| 面向可信内网 / Tailscale 隧道的轻量实时控制面板 | 自建公网 TLS / 网关设施（安全边界由 Tailscale 或外部反代提供） |

---

## 核心亮点

<table width="100%">
  <tr>
    <td width="50%" valign="top">
      <h3>🧠 多引擎统一编排</h3>
      <ul>
        <li><strong>四引擎路由</strong>：统一调度 <code>pi</code>、<code>agy</code>（Antigravity ACP）、<code>claude</code> 与 <code>codex</code>，前端接口完全解耦。</li>
        <li><strong>无感跨引擎切换</strong>：支持同会话切换引擎/渠道并自动压入最近对话摘要，保留各自模型选择与上下文。</li>
        <li><strong>Antigravity 深度适配</strong>：单实例托管运行时、纯 ACP 登录态、原生 <code>/usage</code> 配额遥测、有效上下文校准与沙盒白名单同步。</li>
        <li><strong>长会话稳定保障</strong>：原生分叉、回合看门狗自动兜底、消息排队调度，以及本地历史会话与用量账本同步。</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>✨ 原生质感与主题工坊</h3>
      <ul>
        <li><strong>液态玻璃与动效</strong>：基于 <code>backdrop</code> 打造液态玻璃浮层、Y2K 亚克力气泡与自绘双色 SVG 图标。</li>
        <li><strong>8 套预设 + 自定义调色</strong>：内置 T3 Code / Graphite Pro / T3 Chat / Grove / Ocean / Ember / Iris / Material You，支持 OLED 纯黑与自定义字体。</li>
        <li><strong>Theme Workshop</strong>：支持本地仓库、在线订阅源与 <code>apsis://theme?...</code> / 图种卡一键导入，内置 <code>apsis-theme-maker</code> 技能。</li>
        <li><strong>高刷性能调度</strong>：120Hz 动态刷新率控制、ADPF 4-lane 线程调度与高负载静帧优化。</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>📱 随时随地交互体验</h3>
      <ul>
        <li><strong>免 VPN 槽内置 Tailscale</strong>：集成 Go <code>tsnetbridge</code>，在 App 内建网并自动优选最快宿主机地址，多宿主机 1 秒热切换。</li>
        <li><strong>端侧离线语音输入</strong>：集成 <code>sherpa-onnx</code> 本地语音识别与 Whisper API，支持连续语音转写。</li>
        <li><strong>系统级实况触达</strong>：流体云实时状态胶囊、FCM 后台推送通知（快捷回复/直接审批）与桌面 LCD 会话/配额小组件。</li>
        <li><strong>富文本与互动产物</strong>：后台解析 Markdown、KaTeX 离线公式、Mermaid/SVG 图表、互动 HTML Artifacts 与微信式长按分段选区。</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🛠️ 完整宿主机工作区</h3>
      <ul>
        <li><strong>Git 与 Worktree</strong>：文件/Hunk 级精准暂存与撤销、提交记录与 Diff 审阅、回合 Checkpoint 回滚及 Worktree 隔离开发。</li>
        <li><strong>沙箱文件与快捷脚本</strong>：目录树浏览、全文搜索、带乐观锁的安全编辑，自动探测项目快捷命令。</li>
        <li><strong>PTY 终端与端口反代</strong>：真实 <code>bash</code> 双向 PTY 终端，以及带防递归与敏感端口保护的宿主机 Web 服务预览代理。</li>
        <li><strong>定时巡检与更新中心</strong>：内置 Cron 定时任务与运行日志，一键检查并升级宿主机 Agent CLI、Pi 扩展及 Android 客户端。</li>
      </ul>
    </td>
  </tr>
</table>

---

## 支持的智能体引擎

| 引擎 | 底层协议 | 核心能力与特性 |
|---|---|---|
| **`pi`**（默认） | `pi --mode rpc`（JSONL） | 完整工具链、运行中 steering 纠偏、上下文压缩、thinking 档位、Todo 投影、扩展包管理与自定义 API Provider |
| **`agy`** | ACP（JSON-RPC 2.0 over stdio） | Antigravity 单实例托管运行时、4 档运行模式（含沙盒隔离）、原生 `/usage` 配额同步、`session/fork` 分叉与 `keycode_*` MCP 工具桥接 |
| **`claude`** | Claude Code CLI Harness | 复用宿主机 Claude Code CLI、流式输出、权限审批与模型/模式切换 |
| **`codex`** | OpenAI Codex CLI Harness | 复用宿主机 Codex CLI、流式输出、权限审批与工作区读写控制 |

> [!NOTE]
> 在会话内通过引擎切换面板改变驱动时，守护进程会安全终止旧引擎子进程，并将近期对话压成摘要写入 `threads.context_seed` 注入新引擎；若切往无 steering 能力的引擎（如 `agy`），运行期间发送的新消息会自动进入队列等待下一轮。更多协议细节见 [架构文档](./docs/ARCHITECTURE.md)。

---

## 架构总览

```mermaid
flowchart LR
    subgraph Android["Android 客户端 · dev.apsis.app"]
        UI["Compose Screens\n(Home / Chat / Git / Files / Workshop)"]
        Store["KeyCodeStore\n(单一状态源 StateFlow)"]
        Voice["Sherpa-ONNX 离线语音 / Whisper"]
        Net["KeyCodeApi · SseClient\nTsnetTunnel (Go tsnet)"]
        UI <--> Store <--> Net
        Voice --> UI
    end

    subgraph Daemon["宿主机 Daemon · Node + Hono (:3888)"]
        API["routes.ts / ws.ts / sse.ts\nBearer Auth · Gzip · Cursor Paging"]
        Router["EngineRouter\n(engines.ts)"]
        Workspace["Git · Files · PTY Terminal\nArtifacts · Cron · Preview · FCM"]
        DB[("SQLite (19 张表)\n~/.keycode/keycode.sqlite")]
        API --> Router
        API --> Workspace
        Router --> DB
        Workspace --> DB
    end

    subgraph Agents["宿主机智能体进程"]
        Pi["pi --mode rpc"]
        Agy["agy acp (托管运行时)"]
        Claude["claude CLI"]
        Codex["codex CLI"]
    end

    Net <-->|"HTTP / SSE / WebSocket\n(直连或内置 Tailscale SOCKS5)"| API
    Router --> Pi
    Router --> Agy
    Router --> Claude
    Router --> Codex
```

### 关键设计决策

| 决策 | 原因 |
|---|---|
| **每会话独立子进程** | 会话隔离、可单独中断，单个 Agent 进程崩溃不波及其他在线会话 |
| **`EngineRouter` 统一抽象** | `pi` / `agy` / `claude` / `codex` 共用同一套 HTTP/WS/SSE 接口与消息卡片模型 |
| **SQLite + SSE/WS 双写** | 冷启动即可回放完整历史，前台通过 WebSocket / SSE 秒级增量渲染 |
| **游标分页 + Gzip 下发** | 大会话打开默认仅拉取最近 60 条消息，上滑再分页补齐，显著降低首屏流量 |
| **配对码换 Bearer Token** | 手机端不存宿主机密码，Token 以 `sha256` 落库，支持单设备随时吊销 |
| **流式节流与按需 WebView** | 合并高频流式 delta 并对代码块/图表/WebView 做静帧与生命周期回收，保障 120Hz 流畅度 |

---

## 快速开始

### 1. 宿主机准备

- **Node.js ≥ 24**（守护进程直接运行 `.ts` 源码，无需预编译构建）
- **至少一个已配置可用的智能体 CLI**（例如 `pi`、`agy`、`claude` 或 `codex`）

```bash
node -v
which pi && pi --version
```

### 2. 启动守护进程

```bash
cd daemon
pnpm install          # 或 npm install
npm start             # 生产模式：直接运行 src/index.ts
# 或
npm run dev           # 开发模式：node --watch src/index.ts
```

首次启动会自动初始化 `~/.keycode/`（SQLite 数据库、会话日志、Worktrees、上传附件与主题目录）并输出监听地址：

```text
[Apsis Daemon] 已启动 · 环境=49819dd6 (hina-SER)
  → http://100.120.121.32:3888
  → http://192.168.1.141:3888
  → http://127.0.0.1:3888
```

### 3. 生成配对凭证

```bash
cd daemon
node src/index.ts pair --label "我的手机"
```

终端会打印 **12 位配对码**（默认 30 分钟有效）、`apsis://pair?...` 深链（亦兼容旧版 `keycode://pair?...`）及终端二维码。打开手机端「配对」页扫码或粘贴链接，即可换取 `kc_...` Bearer Token 完成绑定。

### 4. 安装 Android 客户端

- **直接安装（推荐）**：前往 [GitHub Releases](https://github.com/gaoao-3/apsis/releases/latest) 下载最新的 `Apsis-v*.apk`。
- **本地构建**（需 JDK 17+ 与 Android SDK）：
  - `android/app/libs/` 中的 `tsnetbridge.aar` 与 `sherpa-onnx.aar` 不入库，本地构建前请参考 [`tsnetbridge/README.md`](./tsnetbridge/README.md) 与 [`.github/workflows/build.yml`](./.github/workflows/build.yml) 准备对应 `.aar` 依赖。

```bash
cd android
./gradlew assembleRelease      # 产物：app/build/outputs/apk/release/app-release.apk
./gradlew assembleDebug        # Debug 版使用 .debug 后缀，可与正式版共存
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## 目录结构

```text
.
├── android/                          # Kotlin + Jetpack Compose 原生客户端 (dev.apsis.app)
│   ├── app/src/main/java/dev/keycode/app/
│   │   ├── MainActivity.kt           # 单 Activity、NavHost 路由、深链与刷新率监控
│   │   ├── KeyCodeApp.kt             # Application 与全局生命周期
│   │   ├── data/                     # KeyCodeStore / KeyCodeApi / Models / TsnetTunnel / 加密存储
│   │   ├── service/                  # 前台保活、流体云实况通知、FCM 推送、应用内更新
│   │   ├── share/                    # 系统分享接收入口 (ShareActivity)
│   │   ├── voice/                    # Sherpa-ONNX 离线识别与 Whisper 录音封装
│   │   ├── widget/                   # 桌面 LCD 会话与配额小组件
│   │   └── ui/
│   │       ├── screens/              # Home / Chat / Git / Files / Browser / ThemeWorkshop / Usage / Settings
│   │       ├── components/           # 液态玻璃、Markdown/KaTeX、Mermaid/SVG、Artifact 预览、浮动输入栏
│   │       └── theme/                # 调色板、主题包引擎、字体与 ADPF 调度器
│   └── gradle/libs.versions.toml     # Android 依赖版本目录
├── daemon/                           # Node + Hono + TypeScript 守护进程 (默认 :3888)
│   ├── builtin/skills/               # 内置技能（如 apsis-theme-maker），启动时自动同步到宿主目录
│   ├── scripts/test.sh               # Daemon 统一验证脚本（Node ≥ 24 类型检查 + 全量单测）
│   └── src/
│       ├── index.ts / routes.ts      # CLI 入口（serve / pair）与 REST API
│       ├── ws.ts / sse.ts / auth.ts  # WS/SSE 广播回放与配对鉴权
│       ├── db.ts / types.ts          # SQLite 访问层（19 张表）与前后端契约类型
│       ├── engines.ts                # EngineRouter 多引擎统一分派与跨引擎切换
│       ├── pi/                       # Pi RPC 进程、事件处理器、Todo 投影与看门狗
│       ├── agy/                      # Antigravity ACP 托管运行时、配额遥测、沙盒与 MCP 工具桥
│       ├── acp/ / harness/           # 通用 ACP 运行时封装与 Claude / Codex CLI Harness
│       ├── channels/ / agents/       # 渠道档案注册表与 Agent / Pi 插件统一更新
│       ├── git/ / files/ / terminal/ # Git 暂存与 Worktree、沙箱文件、PTY 终端
│       ├── preview/ / scheduler/     # 本机端口反代预览、Cron 定时巡检任务
│       ├── themes/ / artifacts.ts    # Theme Workshop 服务端目录与互动页面产物
│       └── fcm.ts / update.ts        # Firebase 推送与 Daemon 自更新
├── tsnetbridge/                      # Go + gomobile 内置 Tailscale (userspace netstack) 模块
├── docs/                             # 架构设计文档与品牌矢量图标资源
├── ops/                              # systemd 单元、copytruncate 日志轮转、Caddy HTTPS 与工具脚本
└── .github/workflows/build.yml       # 自动发版与 CI 构建流水线
```

---

## 配置与运维

<details>
<summary><strong>⚙️ 守护进程环境变量一览（展开查看）</strong></summary>

> [!NOTE]
> 为保证现有部署脚本、持久化数据目录与宿主机配置文件平滑兼容，宿主机数据目录（`~/.keycode/`）、systemd 服务名（`keycode.service`）及以下环境变量继续保留 `KEYCODE_*` 前缀。

| 变量 | 默认值 | 说明 |
|---|---|---|
| `KEYCODE_HOME` | `~/.keycode` | 数据根目录（`keycode.sqlite` / `sessions` / `worktrees` / `uploads` / `themes`） |
| `KEYCODE_PORT` | `3888` | HTTP 与 WebSocket 监听端口 |
| `KEYCODE_HOST` | `0.0.0.0` | HTTP 服务监听地址 |
| `KEYCODE_PI_BIN` | `pi` | `pi` CLI 可执行文件路径 |
| `KEYCODE_AGY_BIN` | `agy` | Antigravity CLI 可执行文件路径 |
| `KEYCODE_CLAUDE_BIN` | `claude` | Claude Code CLI 可执行文件路径 |
| `KEYCODE_CODEX_BIN` | `codex` | OpenAI Codex CLI 可执行文件路径 |
| `KEYCODE_AGY_AUTO_APPROVE` | 空 | 设为 `1` 时自动批准 `agy` 权限请求 |
| `KEYCODE_AGY_PROCESS_PER_SESSION` | 空 | 设为 `1` 时为每个 `agy acp` 会话启用独立 worker 进程隔离 |
| `KEYCODE_TURN_STALL_MS` | `120000` | 回合静默探查超时阈值（毫秒，看门狗用） |
| `KEYCODE_FCM_SERVICE_ACCOUNT` | `~/.keycode/fcm-service-account.json` | Firebase Admin SDK 服务账号 JSON 路径 |
| `KEYCODE_THEMES_DIR` | `~/.keycode/themes` | 宿主机 Theme Workshop 主题包目录 |
| `KEYCODE_TRUST_PROXY` | 空 | 设为 `1` 时信任反向代理传递的 `X-Forwarded-For` |

其余微调变量（如 `KEYCODE_MAX_IDLE_PI_SESSIONS`、`KEYCODE_MAX_IDLE_AGY_SESSIONS`、`KEYCODE_AGY_PROMPT_TIMEOUT_MS`、`KEYCODE_NPM_REGISTRY`、`KEYCODE_UPDATE_REPO` 等）见 [`daemon/src/config.ts`](./daemon/src/config.ts) 与对应服务源码。

</details>

<details>
<summary><strong>🩺 生产运维、日志轮转与 SQLite 备份（展开查看）</strong></summary>

### 服务管理（`systemd --user`）

```bash
systemctl --user status keycode.service      # 查看服务状态、内存与子进程树
systemctl --user restart keycode.service     # 重启 daemon（会终止正在运行的子进程！）
tail -f ~/.keycode/daemon.log                # 实时查看守护进程输出
```

> [!WARNING]
> **重启 `keycode.service` 会杀掉所有活跃中的 Agent 子进程与在线会话**。日志轮转请始终使用 `copytruncate` 方案，切勿通过重启服务切割日志。

### 日志轮转（无重启 `copytruncate`）

```bash
systemctl --user list-timers keycode-logrotate.timer
systemctl --user start keycode-logrotate.service
ls -lh ~/.keycode/logs/
```

默认每 5 MiB 触发归档、保留最近 10 份，可通过 `KEYCODE_LOG_MAX_BYTES` / `KEYCODE_LOG_KEEP` / `KEYCODE_LOG_ARCHIVE` 调整。完整部署清单与排障笔记见 [`ops/README.md`](./ops/README.md)。

### 数据备份

```bash
sqlite3 ~/.keycode/keycode.sqlite "PRAGMA wal_checkpoint(TRUNCATE);"
```

核心状态集中在 `~/.keycode/keycode.sqlite*` 与 `~/.keycode/sessions/`，执行 checkpoint 后即可安全快照备份。

</details>

---

## 构建与发布

<details>
<summary><strong>🚀 本地验证、Release 签名与自动发版流水线（展开查看）</strong></summary>

### 版本与验证基线

- **当前基线**：`v0.9.76`（`versionCode 116` · 包名 `dev.apsis.app`），维护于 [`android/app/build.gradle.kts`](./android/app/build.gradle.kts)。
- **Daemon 验证**（强制选择 Node ≥ 24 执行类型检查与全量单测）：
  ```bash
  bash daemon/scripts/test.sh
  ```
- **Android 单元测试**：
  ```bash
  cd android && ANDROID_HOME=/opt/android-sdk ./gradlew :app:testDebugUnitTest --no-daemon --max-workers=2
  ```

### Release 签名

正式签名配置依次读取环境变量（`KEYCODE_KEYSTORE_PATH` / `KEYCODE_KEYSTORE_PASSWORD` / `KEYCODE_KEY_ALIAS` / `KEYCODE_KEY_PASSWORD`）或 `android/keystore.properties` / `~/.keycode/keystore.properties`。未配置时会自动回退到 debug 签名以便本地验证。

### 自动发版（GitHub Actions）

[`.github/workflows/build.yml`](./.github/workflows/build.yml) 会在推送 `main` 时自动检测 `versionName` 是否已有对应 tag：

| 触发方式 | 行为 |
|---|---|
| `push main`（`versionName` 对应 `vX.Y.Z` tag 不存在） | 运行校验、现编 `tsnetbridge.aar`、构建签名 APK、自动建 tag 并发布 GitHub Release |
| `push main`（对应 tag 已存在） | 仅执行 CI 验证与构建，不重复发包 |
| `push v*` tag | 直接使用该 tag 发布 Release |
| `workflow_dispatch` | 可选同时产出 Debug APK 与创建临时 Release |
| Pull Request | 仅执行 Daemon 检查与 Android 构建校验 |

</details>

---

## 深入阅读

- [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) — 分层架构、引擎协议映射、SQLite 表设计与前后端同步机制
- [`ops/README.md`](./ops/README.md) — systemd 生产单元、copytruncate 日志轮转与排障记录
- [`tsnetbridge/README.md`](./tsnetbridge/README.md) — 内置 Tailscale（userspace netstack）AAR 编译与调测说明
- [`daemon/src/types.ts`](./daemon/src/types.ts) & [`android/.../Models.kt`](./android/app/src/main/java/dev/keycode/app/data/Models.kt) — 前后端共享数据契约唯一真相源

## 许可

个人自托管项目，未提供开源许可证；使用或再分发前请确认已获得相应授权。
