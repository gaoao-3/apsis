# Paseo 无界面 daemon（Docker）

Paseo 是一个 agent 开发环境（Claude Code / Codex / Copilot / OpenCode / Pi 的统一前端），
这里只部署**服务端**：daemon + 内置 Web UI，浏览器直接连自己的 daemon，不依赖 app.paseo.sh。

## 现状

| 项 | 值 |
|---|---|
| 镜像 | `ghcr.io/getpaseo/paseo:latest`（v0.16.0） |
| 容器 | `paseo`，`--restart unless-stopped`，健康检查通过 |
| 端口 | `6767`（宿主 → 容器） |
| Web UI | `http://127.0.0.1:6767/`，首次进入用密码登录 |
| 密码 | `~/.paseo/credentials.txt`（chmod 600） |
| 配置卷 | `~/paseo-home` → `/home/paseo` |
| 工作区 | `~/数据盘/projects` → `/workspace` |
| agent CLI | 镜像自带 0 个；已额外安装 `pi 1.5.2` |

## 重建

```bash
ops/paseo/up.sh          # 幂等：复用已有密码、重建容器、补装 pi
```

`docker rm` 之后容器可写层丢失，`pi` 需要重装 —— `up.sh` 已经代劳。

## 访问

- 本机：`http://127.0.0.1:6767`
- 局域网：`http://<LAN IP>:6767`（注意 ufw 默认只放行 22/2225/2666 与 tailscale0）
- Tailscale：`http://100.120.121.32:6767`（`tailscale0` 已放行，无需改 ufw）
- Android 调试机：`adb reverse tcp:6767 tcp:6767` 后用 `http://127.0.0.1:6767`

## 登录凭据

```bash
cat ~/.paseo/credentials.txt
```

## 接 agent

镜像里没有任何 agent CLI。已装 `pi`，但 pi 需要一个模型 provider 配置才能真正跑：

- 方案 A：在 Paseo 的 Web UI 里配置 provider / API key（推荐，隔离干净）
- 方案 B：把宿主的 `~/.pi` 挂进容器（`-v ~/.pi:/root/.pi`），直接复用现有配置

改完挂载后记得 `ops/paseo/up.sh` 重建，并同步更新本文件的「配置卷」一行。

## 常用排查

```bash
docker logs --tail 50 paseo
docker exec paseo pi --version
curl -sI http://127.0.0.1:6767/
```
