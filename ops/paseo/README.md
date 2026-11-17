# Paseo 无界面 daemon（宿主机原生）

> 目前跑在**宿主机原生**（npm 全局包 + systemd --user），不再是容器。
> 之前用 Docker 是为了「隔离」，结果踩了一串只有容器才会有的坑
> （模型列表为空、工作区看不见、插件 npm EACCES、git clone 超时），
> 换回原生后这些问题全部消失 —— 详见文末「为什么不再用 Docker」。

## 现状

| 项 | 值 |
|---|---|
| 安装 | `npm i -g @getpaseo/cli`（0.16.0，装在 `~/.local/share/pi-node/current/bin/paseo`） |
| 服务 | `systemd --user` 单元 `paseo.service`（`paseo daemon run`，开机自启、崩溃自动重启） |
| 监听 | `0.0.0.0:6767`（`daemon.listen`），ufw 只放行 tailscale0 |
| 访问 | 本机 `http://127.0.0.1:6767`；Tailscale `http://100.120.121.32:6767` |
| 鉴权 | 免密（安全边界＝ufw + tailnet） |
| 工作区 | 直接用宿主路径，例如 `/home/hina/数据盘/projects/keycode` |
| agent | 宿主已装 `pi`；`claude`/`codex`/`opencode` 未装，Paseo 里显示 unavailable 属正常 |
| 插件 | `pluginsEnabled: true`，已装 `better-paseo`（running） |
| 代理 | 单元里注入 `HTTP(S)_PROXY=127.0.0.1:7890`（git/npm 需要） |

## 常用命令

```bash
systemctl --user status paseo.service
systemctl --user restart paseo.service
paseo provider ls                 # pi 应为 available
paseo provider models pi          # 43 个模型
paseo workspace ls
paseo plugin ls
journalctl --user -u paseo.service -f
```

## 回滚到 Docker

容器还留着（已 `--restart no` 并停止），先停原生再起容器：

```bash
systemctl --user disable --now paseo.service
docker start paseo            # 端口会冲突，原生必须先停
```

彻底清理：`docker rm paseo`（配置卷 `~/paseo-home` 可保留）。

---

## 为什么不再用 Docker（四个坑）

最初用容器是为了隔离，结果每个坑都来自「容器 ≠ 宿主机」：

1. **pi 模型列表永远是空的** —— 容器的 `~/.pi/agent` 里只有空 `auth.json`，
   宿主的 `models.json`（magpie provider、43 个模型）根本不在里面。
2. **建不了工作区** —— App 的目录选择器从容器 `$HOME` 起浏览，
   项目挂在 `/workspace`（home 之外），点不到。
3. **插件装不上** —— 容器网桥下 `git clone` 要 **223s**（Paseo 超时 120s），
   走宿主代理 **4s**；另外用 root 执行 npm 把 `/home/paseo/.npm` 变成 root 所有，
   daemon（uid 1000）再跑 npm 直接 `EACCES`。
4. **每次都要手动同步** —— pi 配置、代理、npm 权限、挂载路径，重建一次补一次。

换成宿主机原生后：pi 的 provider/模型/凭据直接可用，工作区就是真实宿主路径，
git/npm 走宿主已有的代理，没有 uid 与挂载的错位。

## 附：旧 Docker 资产

`ops/paseo/up.sh` 仍保留（`--network host` + 代理注入 + pi 配置同步 + npm 缓存 chown），
需要回滚或参考时可用；运行前记得 `PASEO_NO_PASSWORD=1`（当前是免密模式）。
容器卷 `~/paseo-home` 里存着容器版的插件与配置。
