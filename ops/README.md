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
- 服务使用 `Restart=always`，崩溃后 2 秒自动重启；调参请看 `daemon.log` 的最近一次启动块。

## 其它工具

| 目录 | 说明 |
|---|---|
| `sl-mcp/` | SnowLuma（QQ 机器人）的 MCP 适配器：让 pi 会话能把构建产物/日志直接发到 QQ。见 [sl-mcp/README.md](sl-mcp/README.md) |
