# sl-mcp —— SnowLuma 的 MCP 适配器

把本机 QQ 机器人 **SnowLuma**（下称 sl）的 OneBot HTTP API 包成一个 **MCP stdio 服务**，让 pi 会话可以直接把文件或文本发到 QQ。

SnowLuma 本身不提供 MCP 端点，这里只是一层薄适配：`tools/call` → 一次 OneBot action。

## 工具

| 工具 | 作用 |
|---|---|
| `send_private_file` | 私聊发文件（`file_path`、可选 `name`、`user_id`） |
| `send_group_file` | 群文件（`group_id`、`file_path`、可选 `name`） |
| `send_private_message` | 私聊发文本（`message`、可选 `user_id`） |
| `send_group_message` | 群发文本（`group_id`、`message`） |
| `bot_info` | 当前机器人 QQ 与昵称（健康检查） |
| `list_friends` / `list_groups` | 查询可用 `user_id` / `group_id` |

`user_id` 省略时使用环境变量 `SL_DEFAULT_USER`；两者都缺会明确报错，不会瞎猜收件人。

## 安装（本机已配置）

```bash
pi mcp add sl \
  --env SL_DIR=/home/hina/SnowLuma \
  --env SL_DEFAULT_USER=3094274628 \
  --description "SnowLuma（QQ 机器人）转发：把本机文件/文本发到 QQ 私聊或群" \
  -- node /home/hina/数据盘/projects/keycode/ops/sl-mcp/server.mjs

pi mcp list        # 应显示 sl: connected, 7 tools
```

新会话启动后工具以 `mcp__sl__*` 暴露；当前已运行的会话需要重启或 `/reload` 才会出现。

## 环境变量

| 变量 | 默认 | 说明 |
|---|---|---|
| `SL_DIR` | `~/SnowLuma` | SnowLuma 安装目录 |
| `SL_CONFIG` | 自动扫描 `config/onebot_*.json` | 直接指定 OneBot 配置 |
| `SL_API_URL` | 取配置里的 `httpServers[0]` | 覆盖 API 地址，如 `http://127.0.0.1:3004` |
| `SL_TOKEN` | 取配置里的 `accessToken` | 覆盖 access token |
| `SL_DEFAULT_USER` | 无 | 私聊工具的默认 QQ |
| `SL_TIMEOUT_MS` | `120000` | HTTP 超时（大文件上传要留时间） |

访问 token 只在进程内从配置读取，不会写日志、不会出现在工具输出里。

## 排障

- `找不到 SnowLuma 的 onebot 配置` → `SL_DIR` 不对，或 SnowLuma 未生成 `config/onebot_*.json`
- `ECONNREFUSED` → SnowLuma 没启动，或 HTTP 服务端口与配置不一致
- `401/403` → `accessToken` 不匹配
- 文件发送失败 → SnowLuma 服务端必须能读到该路径；本适配器会把路径转成 `file://` URI，失败时自动用绝对路径重试一次
- 手工调试（不经过 pi）：

```bash
printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{}}}' \
  '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"bot_info","arguments":{}}}' \
| SL_DIR=/home/hina/SnowLuma node ops/sl-mcp/server.mjs
```

## 安全

- 只监听本机 HTTP（SnowLuma 配置默认 `127.0.0.1`），MCP 走 stdio，不额外开端口。
- 能调用该 MCP 的 agent 就等于拥有了「以机器人身份发 QQ」的能力，请只放在用户级 `~/.pi/agent/mcp.json`，不要写进项目配置。
