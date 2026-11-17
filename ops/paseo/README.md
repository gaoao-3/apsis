# Paseo 无界面 daemon（Docker）

Paseo 是一个 agent 开发环境（Claude Code / Codex / Copilot / OpenCode / Pi 的统一前端），
这里只部署**服务端**：daemon + 内置 Web UI，浏览器直接连自己的 daemon，不依赖 app.paseo.sh。

## 现状

| 项 | 值 |
|---|---|
| 镜像 | `ghcr.io/getpaseo/paseo:latest`（v0.16.0） |
| 容器 | `paseo`，`--restart unless-stopped`，健康检查通过 |
| 网络 | `--network host`（bridge NAT 下 git clone 会卡死，见下） |
| 端口 | 6767 直接监听在宿主上 |
| Web UI | `http://127.0.0.1:6767/`，**当前免密**（`PASEO_PASSWORD` 已移除） |
| 防火墙 | ufw 只放行 `tailscale0` 上的 6767（局域网不可达） |
| 旧口令 | 仍留在 `~/.paseo/credentials.txt`，重启密码模式时复用 |
| 配置卷 | `~/paseo-home` → `/home/paseo` |
| 工作区 | `~/数据盘/projects` → `/workspace` **和** `/home/paseo/projects`（见下） |
| agent CLI | 镜像自带 0 个；已额外安装 `pi 1.5.2` |
| 出站代理 | `HTTP(S)_PROXY=http://127.0.0.1:7890`（`NO_PROXY` 排除 loopback/tailnet/内网） |

## 重建

```bash
ops/paseo/up.sh          # 幂等：复用已有密码、重建容器、补装 pi
```

`docker rm` 之后容器可写层丢失，`pi` 需要重装 —— `up.sh` 已经代劳。

## 访问

- 本机：`http://127.0.0.1:6767`
- 局域网：**默认不可达**（ufw 只放行 tailscale0）。需要时执行
  `sudo ufw allow from 192.168.1.0/24 to any port 6767 proto tcp`
- Tailscale：`http://100.120.121.32:6767`（`tailscale0` 已放行，无需改 ufw）
- Android 调试机：`adb reverse tcp:6767 tcp:6767` 后用 `http://127.0.0.1:6767`

## 鉴权

现在是**免密模式**，安全边界靠 ufw：只有 Tailscale 网内的设备能连 6767。

要恢复口令模式：

```bash
PASEO_NO_PASSWORD=0 ops/paseo/up.sh   # 复用 credentials.txt 里的口令
cat ~/.paseo/credentials.txt          # 客户端里填这个
```

> 注意：客户端（手机 App）连上后如果是 4401 `Password required`，就是这条。
> 换模式后 App 里要删掉旧服务器记录再重新添加，否则会一直带旧凭据重试。

## 接 agent

镜像里没有任何 agent CLI。已装 `pi`，但 pi 需要一个模型 provider 配置才能真正跑：

- 方案 A：在 Paseo 的 Web UI 里配置 provider / API key（推荐，隔离干净）
- 方案 B：把宿主的 `~/.pi` 挂进容器（`-v ~/.pi:/root/.pi`），直接复用现有配置

改完挂载后记得 `ops/paseo/up.sh` 重建，并同步更新本文件的「配置卷」一行。

## 插件安装踩过的坑

装插件（`设置 → 插件 → 插件来源` 或 `paseo plugin add`）时报
`Git command timed out after 120000ms`，有两个叠加原因：

1. **bridge 网络下 git clone 会卡死/极慢**：同一仓库直连 **223s**，走宿主代理 **4s**，
   而 Paseo 的 git 超时是 120s → 必然失败。
   解决：容器改用 `--network host` + 注入 `HTTP(S)_PROXY`。
2. **npm 缓存被 root 污染**：用 `docker exec`（root）装过全局包后，
   `/home/paseo/.npm` 变成 root 所有，daemon（uid 1000）装插件时 `npm` 报 `EACCES`。
   解决：`docker exec -u root paseo chown -R 1000:1000 /home/paseo/.npm /home/paseo/.cache`。

验证：`paseo plugin ls` 应显示 `better-paseo  running  yes`。

## pi 的模型列表刷新不出来

现象：Paseo 里 pi provider 刷新后模型列表是空的。

原因：容器里 `~/.pi/agent/auth.json` 是空对象、也没有 `models.json`，
pi 自己没有任何 provider/模型，Paseo 自然拿不到 catalog。

解决（已内置到 `up.sh`）：把宿主 `~/.pi/agent` 的
`auth.json` / `models.json` / `models-store.json` 拷进容器，并写一份
**精简版** `settings.json`（只保留 `defaultModel` / `defaultProvider` / `httpProxy`，
避免容器里去装一堆宿主才有的扩展），最后重启 daemon。

> 依赖 `--network host`：宿主自建 provider 的 `baseUrl` 是 `http://127.0.0.1:3425/v1`，
> 只有共享宿主网络栈时容器才够得着。

验证：

```bash
docker exec paseo sh -c 'pi -p --provider magpie --model deepseek-v4.1-flash "只回复 ok"'
```

## 「建不了工作区」

daemon 本身没坏——CLI 实测两条路都通：

```bash
docker exec paseo paseo workspace create --isolation local --path /workspace/keycode --title KeyCode
docker exec paseo paseo workspace create --isolation worktree --path /workspace/keycode --title "KeyCode WT"
```

真正的原因在 **App 的目录选择器**：它从容器内的 `$HOME` 开始浏览，
而项目最早只挂在 `/workspace`（home 之外），列表里根本点不到 → 看起来像「建不了」。

修法：同一个宿主目录再挂一份到 `$HOME` 下（`/home/paseo/projects`），
这样选择器里直接能看到 `projects/...`。`up.sh` 已经带上这条挂载。

## 常用排查

```bash
docker logs --tail 50 paseo
docker exec paseo pi --version
curl -sI http://127.0.0.1:6767/
```
