<div align="center">

# KeyCode

**把手机变成宿主机 AI 编程智能体的遥控器。**

跑在开发机上的 Node 守护进程 + 原生 Android Compose 客户端。
所有推理、文件读写、命令执行、Git 操作都发生在你的机器上，手机只负责显示与输入。

[架构文档](./docs/ARCHITECTURE.md) · [运维手册](./ops/README.md) · [Releases](https://github.com/gaoao-3/keycode/releases)

[![Release](https://img.shields.io/github/v/release/gaoao-3/keycode?display_name=tag&label=Release&color=2ea44f)](https://github.com/gaoao-3/keycode/releases)
[![Node](https://img.shields.io/badge/Node-%E2%89%A522.6-339933?logo=node.js&logoColor=white)](#2-启动守护进程)
[![Android](https://img.shields.io/badge/Android-26%2B-3DDC84?logo=android&logoColor=white)](#4-安装客户端)
[![License](https://img.shields.io/badge/License-Private-blue)](#许可)

</div>

---

## 目录

- [它是什么 / 不是什么](#它是什么--不是什么)
- [架构总览](#架构总览)
- [功能](#功能)
- [快速开始](#快速开始)
- [目录结构](#目录结构)
- [配置项](#配置项)
- [运维手册](#运维手册)
- [已知限制](#已知限制)
- [构建与发布](#构建与发布)
- [深入阅读](#深入阅读)

---

## 它是什么 / 不是什么

**是**：把 [`pi`](https://github.com/earendil-works/pi) 的 agent 能力接到手机上的自托管远程前端。
手机端不做推理，只做 UI + 客户端；每条会话由守护进程派生一个 `pi --mode rpc` 子进程驱动，
通过 HTTP / SSE / WebSocket 把流式输出、工具调用、Git 状态与终端镜像到手机上。

**不是**：

- ❌ 不是通用 SSH 客户端 —— 终端只是会话工作目录上的附加能力
- ❌ 不是多用户系统 —— 一台宿主机 = 一个 environment，可配多台设备
- ❌ 不内置 TLS —— 安全边界交给 Tailscale / WireGuard 等外部隧道

---

## 架构总览

```text
┌─────────────────────────────┐            ┌──────────────────────────────────────────┐
│  Android (Kotlin + Compose) │            │  Daemon (Node + Hono, 默认 :3888)        │
│                             │            │                                          │
│  MainActivity               │  HTTP/SSE  │  index.ts     入口：serve / pair         │
│   └─ KeyCodeStore (单一状态源)│  / WS     │  routes.ts    REST：线程/文件/Git/用量   │
│       ├─ KeyCodeApi (OkHttp) │◀──────────▶│  ws.ts        WS 订阅与广播（thread 粒度）│
│       └─ PreferencesStore    │            │  auth.ts      配对码 → 设备 Token        │
│  Screens: Home / Chat /      │            │  db.ts        SQLite（10 张表）          │
│  Git / Terminal / Files /    │            │  PiSessionManager                        │
│  Worktrees / Browser /       │            │   └─ PiRpcProcess ──▶ pi --mode rpc      │
│  Settings / Pairing          │            │  GitService / FileService / Terminal     │
└─────────────────────────────┘            └──────────────────────────────────────────┘
                                                        │
                                                        ▼
                                              ~/.keycode/
                                              ├─ keycode.sqlite   状态与历史
                                              ├─ sessions/        pi 会话 JSONL
                                              ├─ worktrees/       隔离检出
                                              └─ uploads/         附件
```

### 关键设计

| 决策 | 原因 |
|---|---|
| 每个线程一个子进程（pi JSONL RPC / agy ACP） | 会话隔离、可单独 abort，崩溃互不影响 |
| 引擎按会话分派（`threads.engine`） | pi 与 agy 共用同一套 HTTP/WS 接口与消息模型 |
| 事件双写：SQLite + SSE/WS 广播 | 冷启动可回放历史，前台可秒级增量渲染 |
| 消息按游标分页 + gzip 下发 | 千条会话打开只取最近 60 条，上滚再翻历史，9 MB → 66 KB |
| 配对码换 Bearer Token（`sha256` 落库） | 手机上无需保存宿主机账号，Token 可单独吊销 |
| 流式渲染做节流与「静帧」 | 手机 GPU 与 Compose 重组成本高 |
| WebView 只在需要时挂载 | 避免空闲时持续重绘 |

> 详细分层、数据模型与事件协议见 [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md)。

---

## 功能

### 会话与智能体

- 多项目 / 多会话，置顶、重命名、归档、按天自动归结
- 流式文本 + 可折叠的思考过程 + 工具调用卡片（参数、结果、耗时）
- 多轮工具调用与多阶段 thinking 合并为单条消息
- Todo 列表卡片、上下文占用与缓存命中率、单轮/累计用量与成本
- 中断、压缩上下文、清空上下文、切换模型与 thinking 等级
- 交互式确认（select / confirm / input / editor）在手机上应答
- 附件上传（图片等），支持图片输入模型
- 历史分页：打开只取最近 60 条，上滚自动/手动补 40 条/页，视口保持不动

### 会话引擎

| 引擎 | 协议 | 说明 |
|---|---|---|
| **pi**（默认） | `pi --mode rpc` | 原有引擎：steering、压缩上下文、thinking 档位、Todo 投影 |
| **agy** | ACP（`agy acp`） | 直连本机 Antigravity CLI：一个会话一个子进程，按影子 HOME 隔离账号，不经任何反代 |

agy 引擎的特点：

- 新建会话时可选引擎与 **Antigravity 账号**（每个影子 HOME 一份登录态，互不踢线）
- 已有会话可随时 **切换引擎**（pi ⇄ agy）：默认把最近 40 条对话压成摘要注入新引擎的系统提示，
  pi 侧的模型选择会被记住，切回来自动还原
- 工具调用、思考流、用量、上下文占用都映射到与 pi 相同的卡片与统计
- 权限请求（`session/request_permission`）会变成手机端的「批准/确认 / 拒绝」卡片
- ACP 没有 steering 与压缩：跑着时的消息排队到下一轮，`/compact` 会提示改用 `/clear`
- 被 Google 停用的账号会被标记并从选择器里隐藏（`~/.keycode/agy-account-health.json`）

### 工作区

- **Git**：状态、diff、分支列表、提交、创建 worktree 并隔离运行
- **文件**：目录树、内容查看、全文搜索（宿主侧执行）
- **终端**：真实 PTY 的 `bash`，双向流式，按线程工作目录打开
- **浏览器**：内置 WebView 浏览
- **HTML 预览**：Chromium WebView 渲染 agent 产出的页面，支持全屏与 JS console

### 客户端体验

- 7 套主题（T3 Code / T3 Chat / Grove / Ocean / Ember / Iris / Material You）+ 动态取色
- 玻璃拟态背景、弹性动效、可拖动滚动条、吸底与「回到底部」浮标
- Markdown 渲染（后台线程解析）、KaTeX 离线数学公式、代码块换行/横向滚动
- 后台保活前台服务 + 完成/异常/待确认通知（可分别开关）
- 扫码或深链配对，多宿主机保存与切换，连接延迟显示

---

## 快速开始

### 1. 宿主机准备

```bash
# 必要：Node ≥ 22.6（当前生产环境为 v26，直接运行 TypeScript，无需构建）
node -v

# 必要：pi CLI 在 PATH 中，且已配置好可用的 provider / model
which pi && pi --version
```

### 2. 启动守护进程

```bash
cd daemon
npm install          # 或 pnpm install
npm start            # 生产：直接跑 src/index.ts
# 或
npm run dev          # 开发：node --watch
```

首次启动会创建 `~/.keycode/`（SQLite、sessions、worktrees、uploads），并打印可用地址：

```text
[KeyCode Daemon] 已启动 · 环境=49819dd6 (hina-SER)
  → http://100.120.121.32:3888
  → http://192.168.1.141:3888
  → http://127.0.0.1:3888
```

### 3. 配对手机

```bash
cd daemon
node src/index.ts pair --label "我的手机"
```

终端会打印 **12 位配对码**、有效期（默认 30 分钟）以及 `keycode://pair?...` 深链。
手机端「配对」页扫码即可，也可手动输入地址 + 配对码。

配对成功后手机拿到 `kc_...` Bearer Token，之后所有 REST 与 WS 请求都带它。

### 4. 安装客户端

**直接下载**：[Releases 页](https://github.com/gaoao-3/keycode/releases) 取最新 APK，或：

```bash
# 最新版（0.9.17）
https://github.com/gaoao-3/keycode/releases/download/v0.9.17/KeyCode-v0.9.17-99a7cbc-release.apk
```

**自己构建**（需要 JDK 17+ 与 Android SDK）：

```bash
cd android
./gradlew assembleRelease      # 产物：app/build/outputs/apk/release/
./gradlew assembleDebug        # debug 后缀 .debug，可与正式版共存
adb install -r app/build/outputs/apk/release/app-release.apk
```

> 首次连接需在手机上允许 USB 调试，否则 `adb` 会显示 `unauthorized`。

---

## 目录结构

```text
keycode/
├── android/                     # Kotlin + Compose 客户端
│   ├── app/src/main/java/dev/keycode/app/
│   │   ├── MainActivity.kt       # 单 Activity，Compose Navigation 路由
│   │   ├── KeyCodeApp.kt         # Application，持有 KeyCodeStore
│   │   ├── data/                 # Store / API / 模型 / 偏好 / 终端客户端
│   │   ├── service/              # 前台保活 + 通知
│   │   └── ui/
│   │       ├── screens/          # Home / Chat / Git / Terminal / Files / ...
│   │       ├── components/       # 玻璃拟态、Markdown、HTML 预览、输入框、滚动条
│   │       └── theme/            # 调色板、主题预设、动效令牌
│   ├── app/src/main/assets/katex # 离线公式渲染资源
│   └── gradle/libs.versions.toml # 依赖版本集中管理
├── daemon/                      # TypeScript 守护进程
│   └── src/
│       ├── index.ts              # 入口：serve / pair，WS 主通道与终端通道
│       ├── routes.ts             # REST 路由（鉴权、线程、文件、Git、用量、附件）
│       ├── db.ts                 # SQLite 访问层（10 张表）
│       ├── auth.ts               # 配对码、Token、哈希
│       ├── config.ts             # 环境变量、数据目录、地址探测
│       ├── ws.ts / sse.ts        # WS 订阅广播 / SSE 流与事件回放
│       ├── types.ts              # 共享类型（前后端契约）
│       ├── pi/                   # RPC 进程、会话管理、事件处理器（handlers/）、用量与提交
│       ├── git/                  # Git 状态 / diff / worktree / commit
│       ├── files/                # 目录浏览、读取、搜索（根目录沙箱）
│       └── terminal/             # 真实 PTY 会话
├── docs/                        # 架构与运维文档
├── ops/                         # systemd 单元、日志轮转脚本与说明
└── dist/                        # APK 输出（git 忽略）
```

---

## 配置项

守护进程只读环境变量，不读配置文件：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `KEYCODE_HOME` | `~/.keycode` | 数据根目录（SQLite / sessions / worktrees / uploads） |
| `KEYCODE_PORT` | `3888` | HTTP + WS 监听端口 |
| `KEYCODE_HOST` | `0.0.0.0` | 监听地址 |
| `KEYCODE_PI_BIN` | `pi` | `pi` 可执行文件路径或名称 |
| `KEYCODE_AGY_BIN` | `agy` | Antigravity CLI 路径（ACP 引擎用） |
| `KEYCODE_AGY_ACCOUNTS_DIR` | `~/.local/state/magpie-agy-bridge/accounts` | 每个账号一个影子 HOME 的目录 |
| `KEYCODE_AGY_ACCOUNT` | 空 | 默认 Antigravity 账号目录名 |
| `KEYCODE_AGY_AUTO_APPROVE` | 空 | 设为 `1` 时自动批准 agy 的工具权限请求 |
| `KEYCODE_TURN_STALL_MS` | `120000` | 回合静默多久后探查是否卡死（看门狗） |

客户端配置全部存在 Android DataStore（`PreferencesStore`）中：连接凭证、主题、字号、
通知开关、工具显示模式、代码换行、流式显示模式、自动归档天数、worktree 策略等。

---

## 运维手册

### 服务管理

当前生产部署（`systemd --user`）：

```bash
systemctl --user status keycode.service      # 状态 / 内存 / 子进程
systemctl --user restart keycode.service     # 重启（会杀掉所有正在跑的 pi 会话！）
tail -f ~/.keycode/daemon.log                # 当前为 append 文件输出
```

> ⚠️ **重启 daemon 会终止所有在线会话**，包括正通过手机进行的对话。

### 日志轮转

`daemon.log` 由 `keycode-logrotate.timer` 每天轮转一次（copytruncate，**不重启服务**）：

```bash
systemctl --user list-timers keycode-logrotate.timer
systemctl --user start keycode-logrotate.service   # 立即执行一次
ls ~/.keycode/logs/                                # 归档（保留最近 10 份）
```

阈值 5 MiB，可通过 `KEYCODE_LOG_MAX_BYTES` / `KEYCODE_LOG_KEEP` / `KEYCODE_LOG_ARCHIVE` 覆盖，
脚本与说明见 [`ops/`](./ops/README.md)。

### 备份

- **代码**：私有仓库 `origin`（`git push` 即可）
- **运行数据**：`~/.keycode/keycode.sqlite*` + `~/.keycode/sessions/`
- **历史 APK**：GitHub Releases（不入库），本地归档 `~/数据盘/backups/keycode-apk/`

备份 SQLite 时建议先 `sqlite3 keycode.sqlite "PRAGMA wal_checkpoint(TRUNCATE);"`，
或直接停服复制（注意上面的重启风险）。

### 排查：上下文占用显示 100%

如果「上下文与缓存详情」里出现 `217.8K / 128.0K`、占用恒为 100%，说明 daemon 的
**模型目录是空的**（首次冷启动 `get_available_models` 超时，旧版本只试一次就标记为已加载），
窗口只能退回 128k 兜底，而该模型真实窗口可能是 1M。

- **立即修复（不重启）**：在 App 的模型选择里刷新一次，或 `POST /api/catalog/refresh`，
  下一轮对话的占用就会算对
- **当前版本已修**：warmCatalog 会重试 3 次（15s / 30s / 45s），并且窗口以 pi `get_state`
  汇报的真实值为准，不再依赖目录是否加载成功

---

## 已知限制

1. **无内置 TLS**：Bearer Token 明文走 HTTP，请只在可信网络（Tailscale / 局域网）使用。
2. **单环境多设备**：`environmentId` 标识一台宿主机，跨机器需分别配对。
3. **Node 版本耦合**：daemon 直接运行 `.ts`（Node 类型擦除），需 Node ≥ 22.6。
4. **单进程事件循环**：所有 pi 子进程的 stdout 解析都在主线程，线程极多时需考虑限流。
5. **大会话按需分页**：消息层已做游标分页；`/api/bootstrap` 仍返回全部未归档线程摘要。

---

## 构建与发布

### 版本

- 当前客户端：`versionName 0.9.17` / `versionCode 57`
- 版本号维护在 `android/app/build.gradle.kts` 的 `defaultConfig` 中
- 提交信息遵循 `type(scope): 摘要` 风格，摘要写清用户可见的变化

### 本地验证基线

```bash
# daemon
cd daemon && npx tsc --noEmit && node --test src/*.test.ts src/pi/*.test.ts

# 客户端
cd android && ./gradlew testDebugUnitTest assembleDebug assembleRelease lintDebug
```

### 签名

Release 正式签名位于 `~/.keycode/keycode-release.jks`，通过
`~/.keycode/keystore.properties` 或环境变量
（`KEYCODE_KEYSTORE_PATH` / `KEYCODE_KEYSTORE_PASSWORD` / `KEYCODE_KEY_ALIAS` / `KEYCODE_KEY_PASSWORD`）
提供，本地与 CI 产物签名一致。未配置时回退 debug 签名，仅供本地验证。

### CI / 发版

**自动发包**：改完 `versionCode` / `versionName` 直接推 `main` 即可。

```
推 main → 读 versionName → tag v<version> 已存在？
                              ├─ 是 → 只跑 CI
                              └─ 否 → 构建 + 建 tag + 发布 Release
```

判定逻辑在 `release-plan` job（`.github/workflows/build.yml`）：

| 触发方式 | 行为 |
|---|---|
| push `main`，版本号对应的 tag 不存在 | **自动建 tag + 发包** |
| push `main`，tag 已存在 | 只跑 CI，不重复发包 |
| push `v*` tag | 用该 tag 发包（兼容旧流程） |
| 手动 `workflow_dispatch` | 勾选 `create_release` 才发包，tag 形如 `v0.9.18-<sha>` |
| Pull Request | 只跑 CI |

发一版完整流程：

```bash
# 1. 改 android/app/build.gradle.kts 的 versionCode / versionName
# 2. 提交并推送
git push origin main
# 3. 完事 —— CI 跑完自动出现在 Releases 页
```

需要手动指定 tag 时仍然可以：

```bash
git tag -a v0.9.x -m "KeyCode v0.9.x: ..."
git push origin v0.9.x
```

---

## 深入阅读

- [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md) — 分层设计、pi RPC 生命周期、WS 事件协议、
  SQLite 表结构、Android 状态管理
- [ops/README.md](./ops/README.md) — systemd 部署、日志轮转、备份细节
- `daemon/src/types.ts` — 前后端共享契约（改动从这里开始看）
- `android/.../data/Models.kt` — 客户端侧序列化模型

---

## 许可

个人自托管项目，未开源授权；请在使用前确认你有权分发与修改本仓库内容。
