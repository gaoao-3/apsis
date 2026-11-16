# 运维资产

这些文件是**生产环境的实际配置副本**，用于在新机器上一键复刻部署。修改后请同步到 `~/.config/systemd/user/` 与 `~/.local/bin/`。

| 文件 | 安装位置 | 作用 |
|---|---|---|
| `keycode.service` | `~/.config/systemd/user/keycode.service` | daemon 主服务（`systemd --user`） |
| `keycode-logrotate.service` | `~/.config/systemd/user/` | 日志轮转 oneshot |
| `keycode-logrotate.timer` | `~/.config/systemd/user/` | 每天触发轮转 |
| `keycode-logrotate.sh` | `~/.local/bin/keycode-logrotate.sh`（`chmod +x`） | copytruncate 轮转脚本 |

## 安装

```bash
cd ops
cp keycode.service keycode-logrotate.service keycode-logrotate.timer ~/.config/systemd/user/
install -Dm755 keycode-logrotate.sh ~/.local/bin/keycode-logrotate.sh
systemctl --user daemon-reload
systemctl --user enable --now keycode.service
systemctl --user enable --now keycode-logrotate.timer
```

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
