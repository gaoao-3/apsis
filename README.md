<div align="center">

<img src="./docs/assets/apsis-icon.svg" width="96" height="96" alt="Apsis Logo" />

# Apsis

**把手机变成宿主机 AI 编程智能体与开发工作台的原生遥控中枢**

<sub>所有模型推理、文件读写、命令执行、Git 与多平台 VCS 操作都在你的开发机完成，手机端只负责高帧率呈现、审阅决策与实时协作</sub>

<br />

[![Release](https://img.shields.io/github/v/release/gaoao-3/apsis?display_name=tag&label=Release&style=flat-square&color=38BDF8)](https://github.com/gaoao-3/apsis/releases)
![Node](https://img.shields.io/badge/Node-%E2%89%A524-339933?style=flat-square&logo=node.js&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%E2%80%9336)-3DDC84?style=flat-square&logo=android&logoColor=white)
![Engines](https://img.shields.io/badge/Engines-Pi%20%C2%B7%20Agy%20%C2%B7%20Claude%20%C2%B7%20Codex-6366F1?style=flat-square)
![VCS](https://img.shields.io/badge/VCS-GitHub%20%C2%B7%20GitLab%20%C2%B7%20Forgejo-10B981?style=flat-square)
![License](https://img.shields.io/badge/License-Self--Hosted-1E293B?style=flat-square)

<br />

[定位与边界](#定位与边界) ·
[v0.10 核心能力](#核心能力全景) ·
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

| ✅ Apsis 是什么 | ❌ Apsis 不是什么 |
|---|---|
| 自托管的宿主机 AI 编程守护进程 + Android 原生遥控工作台 | 通用 SSH 终端客户端（终端聚焦于会话工作区与智能体协作） |
| `Node ≥ 24 + Hono + SQLite` 后端与 `Kotlin + Jetpack Compose` 客户端 | 多租户 SaaS 平台（一台开发机 = 一个独立环境，可配对多台移动设备） |
| 面向可信内网 / 内置 Tailscale 隧道的实时开发与代码审阅中枢 | 自建公网 TLS 网关（外部暴露由 Tailscale 或反代承担） |

---

## 核心能力全景

<table width="100%">
  <tr>
    <td width="50%" valign="top">
      <h3>🧠 多引擎编排与高密度会话体验</h3>
      <ul>
        <li><strong>四引擎统一调度</strong>：原生支持 <code>pi</code>、<code>agy</code>（Antigravity ACP / Hub，含多账号账号池与抽屉快捷切换）、<code>claude</code> 与 <code>codex</code>，同会话跨引擎/切模型自动生成无刷屏灰字交接提示并注入上下文摘要。</li>
        <li><strong>T3 风格收件箱与原生五态步骤清单</strong>：统一右侧状态槽（审批 / 输入 / 运行计时 / 未读完成）、状态过滤胶囊、项目 Favicon / 头像徽标、行密度自定义；支持 <code>pending / in_progress / completed / skipped / failed</code> 五态有序待办卡、分段进度条与执行树步骤快照。</li>
        <li><strong>流式协作与防丢失</strong>：运行中 <strong>Queue（排队）/ Steer（中途插话）</strong> 切换、队列内联编辑、持久化会话草稿、会话内搜消息、<strong>关键回复书签收藏与一键回跳</strong>。</li>
        <li><strong>自动化兜底</strong>：线程 Snooze 定时唤醒、触发 429 限流冷却自动续跑、回合看门狗与 3 页签用量复盘看板。</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🔀 多平台 VCS · PR & Issue 完整闭环</h3>
      <ul>
        <li><strong>三平台统一路由</strong>：按仓库远端自动分发 <strong>GitHub</strong>（<code>gh</code> / Token）、<strong>GitLab</strong>（REST v4，支持自建）与 <strong>Forgejo / Gitea</strong>（REST v1）。</li>
        <li><strong>跨项目 PR / MR 审阅</strong>：逐文件已阅追踪与新提交过期标、变更 Diff 行号边栏、<strong>轻点任意代码行添加 <code>path:L&lt;n&gt;</code> 行级批注</strong>，一键汇总提交 <em>Approve / Comment / Request Changes</em> 或交由 Agent 修复。</li>
        <li><strong>PR 状态与 CI 闭环</strong>：支持 <strong>Draft ↔ Ready</strong> 状态切换、讨论与说明页签（自动净化 HTML 表格/折叠块为原生 Markdown）、拉取剥离 ANSI 的 CI 失败日志及<strong>一键重跑失败 CI / Pipeline</strong>。</li>
        <li><strong>跨平台 Issues & 克隆导入</strong>：统一 Issues 收件箱（浏览 / 新建 / 评论 / 开关 / 一键 Worktree 交办），支持输入仓库链接直接 Clone 注册项目。</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🛠️ 统一工作区检查器 & 高级 Git</h3>
      <ul>
        <li><strong>三合一工作区检查器</strong>：<strong>文件 / Git 变更 / 实时 PTY 终端</strong>单容器秒切，避免频繁往返聊天页。</li>
        <li><strong>源码阅读与轻量操作</strong>：目录树浏览、全文 Grep、新建 / 重命名 / 安全删除、页内关键词查找高亮、输入行号跳转、轻点代码行一键引用回填聊天框。</li>
        <li><strong>高级 Git 工作流</strong>：文件/Hunk 级暂存与撤销、提交历史时间线与 Diff 审阅、分支筛选与安全删除、<strong>Stash 预览/应用/丢弃</strong>、<code>--amend</code>、防误撤软回退、<code>revert</code>、<code>cherry-pick</code>（冲突自动 abort）与 Worktree 隔离管理。</li>
        <li><strong>PTY 报错直连交办</strong>：交互式 <code>bash</code> / ConPTY 终端自动识别项目快捷命令，一键提取去 ANSI 的报错栈帧写入聊天框交办 Agent。</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>✨ 原生质感、离线语音与随时触达</h3>
      <ul>
        <li><strong>免 VPN 槽内置 Tailscale</strong>：集成 Go <code>tsnetbridge</code> 在 App 内直连 tailnet 并优选最快宿主机链路，支持多宿主机 1 秒切换与端口反代预览。</li>
        <li><strong>语音与系统级触达</strong>：支持 <code>sherpa-onnx</code> 端侧离线语音识别、Whisper API 与全双工语音通话；支持流体云实况胶囊、FCM 后台推送审批与桌面 LCD 小组件。</li>
        <li><strong>液态玻璃与交互主题引擎 v2</strong>：内置 8 套主题与自定义调色，支持共享视差底布、双层玻璃涟漪触控反馈、本地/在线主题包与图种卡一键导入，配合 120Hz 动态帧率与 ADPF 调度。</li>
        <li><strong>富文本与互动 Artifacts</strong>：离线渲染 Markdown、KaTeX 公式、Mermaid/SVG 图表、带 Motion Kit 的互动 HTML 页面产物、独立图片自动转可缩放 Artifact 预览器与分段选区复制。</li>
      </ul>
    </td>
  </tr>
</table>

---

## 支持的智能体引擎

| 引擎 | 底层协议 | 核心能力与特性 |
|---|---|---|
| **`pi`**（默认） | `pi --mode rpc`（JSONL） | 完整工具链、运行中 Steering 纠偏、上下文压缩、Thinking 档位、Todo 投影、扩展管理与自定义 API Provider |
| **`agy`** | ACP（JSON-RPC 2.0 over stdio）& Hub Connect-RPC | Antigravity 托管运行时、4 档运行模式（含沙盒）、原生 `/usage` 配额同步、`session/fork`、子代理树与 `apsis_*` MCP 工具桥（兼容旧 `keycode_*`） |
| **`claude`** | Claude Code CLI Harness | 复用宿主机 Claude Code CLI、流式输出、权限审批与模型/模式切换 |
| **`codex`** | OpenAI Codex CLI Harness | 复用宿主机 Codex CLI、流式输出、权限审批与工作区读写控制 |

> [!NOTE]
> 在会话内切换模型或驱动渠道时，守护进程会安全收尾旧进程，自动将近期对话压成上下文摘要注入新会话，并在时间线插入精简的灰字交接分隔符（连续切换自动合并 `A → C`，切回原值静默消除）。协议细节见 [架构文档](./docs/ARCHITECTURE.md)。

---

## 架构总览

```mermaid
flowchart LR
    subgraph Android["Android 原生客户端 · dev.apsis.app"]
        UI["Compose Screens\n(Home · Chat · PR/Issues · Inspector · Workshop)"]
        Store["StateFlow Store + DataStore\n(草稿 · 书签 · 离线待发箱 · 主题)"]
        Voice["Sherpa-ONNX 离线语音 / Whisper / Live Voice"]
        Net["HTTP · SSE · WebSocket\nTsnetTunnel (Go tsnet)"]
        UI <--> Store <--> Net
        Voice --> UI
    end

    subgraph Daemon["宿主机 Daemon · Node ≥ 24 + Hono (:3888)"]
        API["REST API · WS · SSE\nBearer Auth · Gzip · Cursor Paging"]
        Router["EngineRouter\n(pi · agy · claude · codex)"]
        VCS["VcsAdapterRouter\n(GitHub · GitLab · Forgejo)"]
        Workspace["Git · Files · PTY · Artifacts\nCron · Preview · Automation · FCM"]
        DB[("SQLite WAL\n~/.keycode/keycode.sqlite")]
        API --> Router
        API --> VCS
        API --> Workspace
        Router --> DB
        VCS --> DB
        Workspace --> DB
    end

    subgraph Agents["宿主机智能体进程"]
        Pi["pi --mode rpc"]
        Agy["agy acp / Hub"]
        Claude["claude CLI"]
        Codex["codex CLI"]
    end

    Net <-->|"直连 / 局域网 / 内置 Tailscale SOCKS5"| API
    Router --> Pi
    Router --> Agy
    Router --> Claude
    Router --> Codex
```

---

## 快速开始

### 1. 宿主机环境

- **Node.js ≥ 24**（守护进程直接运行 TypeScript 源码，无需预编译）
- **至少一个已就绪的智能体 CLI**（`pi` / `agy` / `claude` / `codex`），若使用 GitHub 集成建议安装并登录 `gh`

```bash
node -v
which pi && pi --version
```

### 2. 启动守护进程

```bash
cd daemon
pnpm install          # 或 npm install
npm start             # 生产模式：直接运行 src/index.ts
# 开发热重载：npm run dev
```

首次启动会自动初始化数据目录（默认兼容 `~/.keycode/`，可通过 `APSIS_HOME` 自定义），并打印监听地址：

```text
[Apsis Daemon] 已启动 · 环境=49819dd6 (host)
  → http://100.x.y.z:3888
  → http://192.168.x.y:3888
  → http://127.0.0.1:3888
```

### 3. 手机配对

```bash
cd daemon
node src/index.ts pair --label "我的手机"
```

终端会输出 **12 位配对码**（默认 30 分钟有效）、`apsis://pair?...` 深链与二维码。打开手机端「配对」页扫码或粘贴即可换取设备专属 Bearer Token（数据库仅存 `sha256` 摘要，可随时单设备吊销）。

### 4. 安装 Android 客户端

- **直接安装（推荐）**：前往 [GitHub Releases](https://github.com/gaoao-3/apsis/releases/latest) 下载最新的 `Apsis-v*.apk`（并可对照 `SHA256SUMS.txt` 校验）。
- **本地构建**（JDK 17+ & Android SDK）：`android/app/libs/` 下的 `tsnetbridge.aar` 与 `sherpa-onnx.aar` 不入库，请先按 [`tsnetbridge/README.md`](./tsnetbridge/README.md) 与 [`.github/workflows/build.yml`](./.github/workflows/build.yml) 准备对应 `.aar`。

```bash
cd android
./gradlew :app:assembleRelease   # 产物：app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug     # Debug 版带 .debug 后缀，可与正式版共存
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## 目录结构

```text
.
├── android/                          # Kotlin + Jetpack Compose 原生客户端 (applicationId: dev.apsis.app)
│   ├── app/src/main/java/dev/keycode/app/
│   │   ├── MainActivity.kt           # 单 Activity、深链路由、高刷与 ADPF 监控
│   │   ├── data/                     # StateFlow Store、API 客户端、模型、DataStore、内置 Tailscale
│   │   ├── service/                  # 前台保活、流体云实况通知、FCM 推送、应用内更新
│   │   ├── share/ / voice/ / widget/ # 系统分享入口、Sherpa-ONNX/Whisper 语音、桌面小组件
│   │   └── ui/
│   │       ├── screens/              # Home / Chat / PullRequests / WorkspaceInspector / Git / Files / Usage / Settings
│   │       ├── components/           # 液态玻璃、Markdown/KaTeX、Mermaid/SVG、Artifact 预览、工作区浮窗
│   │       └── theme/                # 调色板、Theme Workshop 引擎与帧率调度器
│   └── gradle/libs.versions.toml     # Android 依赖版本目录
├── daemon/                           # Node ≥ 24 + Hono + TypeScript 守护进程 (默认 :3888)
│   ├── builtin/skills/               # 内置技能（如 apsis-theme-maker），启动自动同步
│   ├── scripts/                      # test.mjs / test.sh 统一类型检查与全量单测脚本
│   └── src/
│       ├── index.ts / routes.ts      # CLI 入口（serve / pair）与 REST API
│       ├── ws.ts / sse.ts / auth.ts  # WS/SSE 广播回放、游标分页与配对鉴权
│       ├── db.ts / types.ts          # SQLite 访问层与前后端共享数据契约
│       ├── engines.ts / handoffNotice.ts  # 多引擎路由与无刷屏灰字交接
│       ├── pi/ / agy/ / agyHub/ / acp/ / harness/  # 四大智能体驱动与 apsis_* MCP 工具桥
│       ├── vcs/ / github/            # GitHub / GitLab / Forgejo 适配器、PR/Issues 收件箱
│       ├── git/ / files/ / terminal/ # 高级 Git / Worktree / Stash、沙箱文件操作、PTY 终端
│       ├── automation/ / scheduler/  # Snooze 唤醒、429 自动续跑与 Cron 定时巡检
│       ├── projects/ / preview/      # 项目 Favicon 探测、安全仓库克隆、本机端口反代预览
│       ├── themes/ / artifacts.ts    # Theme Workshop 服务与互动页面产物库
│       └── fcm.ts / update.ts        # Firebase 推送与 Daemon 自更新
├── tsnetbridge/                      # Go + gomobile 内置 Tailscale (userspace netstack)
├── docs/                             # 架构设计文档与矢量图标资源
├── ops/                              # systemd 单元、copytruncate 日志轮转与反代配置
└── .github/workflows/build.yml       # 自动校验、AAR 编译、R8 签名打包与 Release 发布流水线
```

---

## 配置与运维

<details>
<summary><strong>⚙️ 守护进程环境变量一览（优先 <code>APSIS_*</code>，完全兼容旧版 <code>KEYCODE_*</code>）</strong></summary>

> [!NOTE]
> 自 `v0.10.0` 起所有环境变量全面支持 **`APSIS_*`** 前缀，同时向下兼容原有 `KEYCODE_*` 变量与默认数据目录 `~/.keycode/`（及 `keycode.sqlite` / `keycode.service`），老宿主机升级零迁移成本。

| 变量（兼容旧名） | 默认值 | 说明 |
|---|---|---|
| `APSIS_HOME` (`KEYCODE_HOME`) | `~/.keycode` | 数据根目录（SQLite 数据库、会话、Worktrees、附件与主题包） |
| `APSIS_PORT` (`KEYCODE_PORT`) | `3888` | HTTP 与 WebSocket 监听端口 |
| `APSIS_HOST` (`KEYCODE_HOST`) | `0.0.0.0` | HTTP 服务监听地址 |
| `APSIS_PI_BIN` / `APSIS_AGY_BIN` / `APSIS_CLAUDE_BIN` / `APSIS_CODEX_BIN` | 同名命令 | 各类智能体 CLI 可执行文件路径 |
| `APSIS_AGY_AUTO_APPROVE` | 空 | 设为 `1` 时自动批准 `agy` 权限请求 |
| `APSIS_AGY_PROCESS_PER_SESSION` | 空 | 设为 `1` 时为每个 `agy acp` 会话启用独立进程隔离 |
| `APSIS_TURN_STALL_MS` | `120000` | 回合静默探查超时阈值（毫秒） |
| `APSIS_FCM_SERVICE_ACCOUNT` | `<dataDir>/fcm-service-account.json` | Firebase Admin SDK 服务账号 JSON 路径 |
| `APSIS_THEMES_DIR` | `<dataDir>/themes` | 宿主机 Theme Workshop 主题包目录 |
| `APSIS_UPDATE_REPO` | `gaoao-3/apsis` | 应用与守护进程检查更新的目标 GitHub 仓库 |
| `APSIS_TRUST_PROXY` | 空 | 设为 `1` 时信任反向代理传递的 `X-Forwarded-For` |

更多微调项（如空闲会话回收数、Prompt 超时、NPM 镜像源、自定义终端 Shell 等）见 [`daemon/src/config.ts`](./daemon/src/config.ts)。

</details>

<details>
<summary><strong>🩺 生产运维、日志轮转与 SQLite 备份（展开查看）</strong></summary>

### 服务管理（`systemd --user`）

```bash
systemctl --user status keycode.service      # 查看服务状态、内存与子进程树
systemctl --user restart keycode.service     # 重启守护进程（会中止活跃中的子进程）
tail -f ~/.keycode/daemon.log                # 实时查看日志输出
```

> [!WARNING]
> **重启服务会终止所有正在运行的 Agent 子进程与在线会话**。日志切割请始终使用 `copytruncate` 方案，避免误杀长任务。

### 日志轮转与数据备份

```bash
systemctl --user list-timers keycode-logrotate.timer
sqlite3 ~/.keycode/keycode.sqlite "PRAGMA wal_checkpoint(TRUNCATE);"
```

完整运维清单与排障手册见 [`ops/README.md`](./ops/README.md)。

</details>

---

## 构建与发布

<details>
<summary><strong>🚀 本地验证、R8 正式签名与自动发版流水线（展开查看）</strong></summary>

### 版本与验证基线

- **当前基线**：`v0.10.3`（`versionCode 128` · 包名 `dev.apsis.app`），维护于 [`android/app/build.gradle.kts`](./android/app/build.gradle.kts)。
- **Daemon 验证**（Node ≥ 24 类型检查 + 全量单测）：
  ```bash
  cd daemon && pnpm run typecheck && pnpm test
  ```
- **Android 单元测试与 R8 Release 验证**：
  ```bash
  cd android && ./gradlew :app:testDebugUnitTest :app:assembleRelease --no-daemon
  ```

### Release 签名与自动发版

- **签名配置**：依次读取环境变量（`APSIS_KEYSTORE_*` / 兼容 `KEYCODE_KEYSTORE_*`）或 `android/keystore.properties`、`~/.apsis/keystore.properties`、`~/.keycode/keystore.properties`。
- **GitHub Actions**（[`.github/workflows/build.yml`](./.github/workflows/build.yml)）：推送 `main` 且 `versionName` 尚无对应 tag 时，自动执行 Daemon 检查、现编 16 KB 页对齐 `tsnetbridge.aar`、构建 R8 签名 Release APK、抽取 `chore(release):` 更新日志并发布 `vX.Y.Z` GitHub Release。

</details>

---

## 深入阅读

- [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) — 分层架构、多引擎协议映射、SQLite 表设计与前后端同步机制
- [`ops/README.md`](./ops/README.md) — systemd 生产单元、copytruncate 日志轮转与排障记录
- [`tsnetbridge/README.md`](./tsnetbridge/README.md) — 内置 Tailscale（userspace netstack）AAR 编译与调测说明
- [`daemon/src/types.ts`](./daemon/src/types.ts) & [`android/.../Models.kt`](./android/app/src/main/java/dev/keycode/app/data/Models.kt) — 前后端共享数据契约

## 许可

个人自托管项目，未提供开源许可证；使用或再分发前请确认已获得相应授权。
