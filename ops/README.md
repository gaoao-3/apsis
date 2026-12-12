# 运维资产

这些文件是**生产环境的实际配置副本**，用于在新机器上一键复刻部署。修改后请同步到 `~/.config/systemd/user/` 与 `~/.local/bin/`。

| 文件 | 安装位置 | 作用 |
|---|---|---|
| `keycode.service` | `~/.config/systemd/user/keycode.service` | daemon 主服务（`systemd --user`） |
| `keycode-logrotate.service` | `~/.config/systemd/user/` | 日志轮转 oneshot |
| `keycode-logrotate.timer` | `~/.config/systemd/user/` | 每天触发轮转 |
| `keycode-logrotate.sh` | `~/.local/bin/keycode-logrotate.sh`（`chmod +x`） | copytruncate 轮转脚本 |
| `Caddyfile.keycode` | `/etc/caddy/Caddyfile` | 公网 HTTPS 反向代理模板（自动 Let's Encrypt） |
| `enable-public-https.sh` | 就地执行（`sudo`） | 备用通道：一键开公网 HTTPS（acme.sh DNS-01 + Caddy + ufw），当前停用 |
| `keycode-cert-renew.sh` | `/usr/local/bin/`（`chmod +x`） | 证书续期脚本（配合上面的方案，当前未安装） |

## 安装

```bash
cd ops
cp keycode.service keycode-logrotate.service keycode-logrotate.timer ~/.config/systemd/user/
install -Dm755 keycode-logrotate.sh ~/.local/bin/keycode-logrotate.sh
systemctl --user daemon-reload
systemctl --user enable --now keycode.service
systemctl --user enable --now keycode-logrotate.timer
```

## 公网 HTTPS（已验证，当前停用）

> **现状：默认走 Tailscale 直连（手机实测 direct over IPv6，非 DERP 中继），公网口已全部关闭。**
> 下面是当时跑通的方案，留作备用通道的复刻步骤。

实测结论：电信家宽**封 80/443 入站**，Let's Encrypt 的 HTTP-01 / TLS-ALPN-01 一律超时；
非标端口可正常入站。可行组合是 **Cloudflare DNS-01（acme.sh）+ 非标端口 + Caddy**：

```
手机 ──HTTPS 12443──▶ 路由器(NAT 转发) ──▶ Caddy(LE 证书) ──▶ 127.0.0.1:3888 daemon
```

重新启用（约 2 分钟）：

```bash
sudo ./enable-public-https.sh kc.hina123.ggff.net 12443   # 证书 + Caddy + 续期 cron
# 再在路由器加一条 TCP 12443 → <本机内网IP>:12443
```

关闭（本次执行过的完整清理）：

```bash
sudo systemctl disable --now caddy
sudo rm -f /etc/cron.d/keycode-cert /usr/local/bin/keycode-cert-renew.sh /etc/caddy/ssl/kc.{crt,key}
sudo ufw delete allow 12443/tcp
# 路由器：删除 keycode-https* 端口映射
# Cloudflare：删除对应 A 记录；ddns-go 配置里移除该域名后 systemctl restart ddns-go
```

取舍：Tailscale 零暴露、E2E 加密、无证书与 DDNS 维护；公网口的唯一优势是
**手机不必装 App、不占 VPN 槽**，以及 Tailscale 不可达时的兜底。

## 为什么日志轮转不用 logrotate

1. 目标机器未安装 `logrotate`，安装需要 sudo；
2. **绝不能重启 `keycode.service`** —— 它持有所有正在运行的 `pi` 子进程，重启会杀掉在线会话（包括手机上的对话）。

因此采用 `copytruncate`：先复制再 `: > daemon.log`。systemd 以 `O_APPEND` 打开日志，截断后的下一次写入直接落在文件末尾，不会产生 NUL 空洞。

可调环境变量：`KEYCODE_LOG_MAX_BYTES`（默认 5 MiB）、`KEYCODE_LOG_KEEP`（默认 10 份）、`KEYCODE_LOG_ARCHIVE`（默认 `~/.keycode/logs`）。

## 注意

- `keycode.service` 里写死了 Node 路径（`~/.nvm/versions/node/vXX/bin/node`），换 Node 版本时记得同步 `Environment=PATH` 与 `ExecStart`。
- **`pi` 二进制必须由 `Environment=KEYCODE_PI_BIN` 钉死绝对路径**（`/home/hina/.pi/agent/bin/pi`）。
  PATH 里 `~/.nvm/.../bin/pi` 是 npm 全局装的旧版（0.73.1），加载扩展直接 `exit 1`、stdout 为空，
  `warmCatalog` 会静默失败 → `/api/catalog/refresh` 与 `/api/bootstrap` 永远返回空模型目录
  （表现为手机端「刷新不了模型」，上下文窗口退化 128k 兜底）。排查时先看 `daemon.log` 有无
  `Failed to load extension` / `Pi RPC timeout`。
- 服务使用 `Restart=always`，崩溃后 2 秒自动重启；调参请看 `daemon.log` 的最近一次启动块。
- 服务重启会杀掉在线会话（见上文「为什么日志轮转不用 logrotate」）。**改配置优先 `daemon-reload` +
  热路径生效**；确实要重启时，先确认 `threads` 表里没有 `running` 会话、`pgrep -af "pi --mode rpc"`
  无存活子进程。

## 变更记录

### 2026-12-12 · 模型目录空白修复 + 渠道统一

**症状**：手机端「刷新模型列表」无效，`/api/bootstrap` 的 `models` 恒为空。

**根因**：daemon 按 PATH 找到 `~/.nvm/versions/node/v26.13.1/bin/pi`（npm 全局旧版 0.73.1），
它加载扩展失败、`exit 1`、stdout 为空 → `warmCatalog` 三轮重试全废、静默保留空缓存。
管理的正确版本 `/home/hina/.pi/agent/bin/pi`（1.7.0）实测 `get_available_models` 正常返回。

**处置**：
1. `Environment=KEYCODE_PI_BIN=/home/hina/.pi/agent/bin/pi` 钉死，并把 `~/.pi/agent/bin` 置于 PATH 首位；
   Node 路径由 `v26.10.0` 校正为实际运行的 `v26.13.1`，补齐 6 条 proxy 环境变量（线上早已存在，旧文件缺失）。
2. 移除 npm 全局的旧版 `@mariozechner/pi-coding-agent@0.73.1` 及 12 个重复扩展包
   （pi 的 `getNpmInstallPath()` 优先托管路径 `~/.pi/agent/npm/node_modules`，全局那套从未被加载）。
   归档于 `~/backups/pi-global-archive-20261212.tar.zst`（2.1G → 294M）。
3. 托管扩展统一升级到 latest：`@cortexkit/pi-magic-context` 0.49.90→0.49.135、`pi-lens` 4.5.3→4.6.1、
   `@narumitw/pi-plan-mode` 0.62.0→0.66.0、`@narumitw/pi-btw` 0.63.9→0.67.0、`pi-hashline-edit-pro` 7.2.0→7.2.1。
   注：`pi-tool-display@0.5.0` 的 peer 只声明到 `^0.80.0`（上游已停更），升级需 `--legacy-peer-deps`，其自身安装未受影响。

**结果**：`/api/catalog/refresh` 返回 26 模型 / 41 命令，日志无 `Failed to load` / `RPC timeout`。

### 2026-12-12 · 移除 Kimi 渠道

全链路清除，26 → 17 个模型：

| 位置 | 删除内容 |
|---|---|
| `~/.pi/agent/auth.json` | `kimi-coding` OAuth 凭据（type/access/refresh/expires） |
| `~/.pi/agent/models-store.json` | 独立 Kimi 渠道 6 模型：k3、k3-256k、k3.1-pro、k3.1-pro-highspeed、kimi-for-coding、kimi-for-coding-highspeed |
| `~/.pi/agent/models.json`（magpie） | 借道 WorkBuddy 的 3 个：`workbuddy/kimi-k3.1-pro`、`workbuddy/kimi-k3-1`、`workbuddy/kimi-k2.8-preview` |

注意两类是**不同链路**：前两者是 Kimi 官方 OAuth 渠道；后者走本机 magpie(`127.0.0.1:3425`) 中转、
借 WorkBuddy 账号额度。仅删其一会出现「渠道没了但选择器里还有 kimi」的错觉。

`settings.json` 的 `defaultModel=workbuddy/deepseek-v4.1-flash` 不受影响。

备份：`models.json.bak-kimi-magpie-<ts>`、`auth.json.bak-kimi-removal-<ts>`、`models-store.json.bak-kimi-removal-<ts>`。
回滚单个扩展：`cd ~/.pi/agent/npm && npm install <pkg>@<版本> --legacy-peer-deps`。

## 其它工具

| 目录 | 说明 |
|---|---|
| `sl-mcp/` | SnowLuma（QQ 机器人）的 MCP 适配器：让 pi 会话能把构建产物/日志直接发到 QQ。见 [sl-mcp/README.md](sl-mcp/README.md) |
