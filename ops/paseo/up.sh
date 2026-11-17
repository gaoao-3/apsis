#!/usr/bin/env bash
# 重建 Paseo 无界面 daemon（Docker），并把 pi CLI 补进容器。
#
# 背景：官方镜像只带 daemon + 内置 Web UI，不含任何 agent CLI；
# pi 是 `npm install -g` 装进容器可写层的，容器被 rm 之后会丢，
# 所以「重建」统一走这个脚本，别手敲 docker run。
set -euo pipefail

PORT="${PASEO_PORT:-6767}"
HOME_DIR="${PASEO_HOME_DIR:-$HOME/paseo-home}"
WORKSPACE="${PASEO_WORKSPACE:-$HOME/数据盘/projects}"
CREDS="${PASEO_CREDS:-$HOME/.paseo/credentials.txt}"
PI_PKG="${PI_PKG:-@earendil-works/pi-coding-agent@1.5.2}"
# 宿主 pi 的配置目录：容器里 pi 的 auth/models 默认是空的，
# 不同步过来 Paseo 的 pi provider 就没有任何模型可选。
PI_CONFIG_SRC="${PI_CONFIG_SRC:-$HOME/.pi/agent}"
# 宿主机上的 HTTP 代理：容器用 host 网络后可以直接走 127.0.0.1:7890。
# 直连 GitHub 拉插件仓库要 200s+（Paseo 的 git 超时是 120s），走代理 4s。
PROXY="${PASEO_PROXY:-http://127.0.0.1:7890}"
NO_PROXY_LIST="${PASEO_NO_PROXY:-localhost,127.0.0.1,::1,100.64.0.0/10,192.168.0.0/16,.local}"

mkdir -p "$HOME_DIR" "$(dirname "$CREDS")"
if [ ! -f "$CREDS" ]; then
    pw=$(openssl rand -base64 24 | tr -dc 'A-Za-z0-9' | head -c 20)
    lan_ip=$(hostname -I | awk '{print $1}')
    printf 'PASEO_PASSWORD=%s\nURL=http://%s:%s\n' "$pw" "$lan_ip" "$PORT" >"$CREDS"
    chmod 600 "$CREDS"
    echo "已生成密码：$CREDS"
fi
password=$(grep -oP '(?<=^PASEO_PASSWORD=).+' "$CREDS" || true)

# PASEO_NO_PASSWORD=1 → 不设口令（配合 ufw 只放行 tailscale0，手机端免密直连）。
password_env=(-e "PASEO_PASSWORD=$password")
if [ "${PASEO_NO_PASSWORD:-0}" = "1" ]; then
    password_env=()
fi

docker rm -f paseo >/dev/null 2>&1 || true
docker run -d --name paseo --restart unless-stopped \
    --network host \
    -e "HTTP_PROXY=$PROXY" -e "HTTPS_PROXY=$PROXY" -e "ALL_PROXY=$PROXY" \
    -e "http_proxy=$PROXY" -e "https_proxy=$PROXY" -e "all_proxy=$PROXY" \
    -e "NO_PROXY=$NO_PROXY_LIST" -e "no_proxy=$NO_PROXY_LIST" \
    "${password_env[@]}" \
    -e PASEO_WEB_UI_ENABLED=true \
    -v "$HOME_DIR:/home/paseo" \
    -v "$WORKSPACE:/workspace" \
    -v "$WORKSPACE:/home/paseo/projects" \
    ghcr.io/getpaseo/paseo:latest >/dev/null

echo "等待 daemon 起来…"
for _ in $(seq 1 30); do
    if curl -fsS --noproxy "*" -o /dev/null "http://127.0.0.1:$PORT/"; then break; fi
    sleep 2
done

echo "安装 agent CLI：$PI_PKG"
docker exec paseo npm install -g "$PI_PKG" >/dev/null
# 上面是以 root 装的，npm 缓存会变成 root 所有，daemon（用户 paseo）之后
# 装插件时 npm 会 EACCES —— 装完统一 chown 回 1000。
docker exec -u root paseo chown -R 1000:1000 /home/paseo/.npm /home/paseo/.cache 2>/dev/null || true
docker exec paseo pi --version

echo "同步 pi 配置（auth/models/settings）…"
if [ -d "$PI_CONFIG_SRC" ]; then
    for f in auth.json models.json models-store.json; do
        if [ -f "$PI_CONFIG_SRC/$f" ]; then
            docker cp "$PI_CONFIG_SRC/$f" "paseo:/home/paseo/.pi/agent/$f"
        fi
    done
    if [ -f "$PI_CONFIG_SRC/settings.json" ] && command -v node >/dev/null; then
        trimmed=$(mktemp)
        node -e '
const fs = require("fs");
const src = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
const keep = {};
for (const k of ["defaultModel", "defaultProvider", "httpProxy"]) if (k in src) keep[k] = src[k];
process.stdout.write(JSON.stringify(keep, null, 2));
' "$PI_CONFIG_SRC/settings.json" >"$trimmed" || true
        if [ -s "$trimmed" ]; then
            docker cp "$trimmed" paseo:/home/paseo/.pi/agent/settings.json
        fi
        rm -f "$trimmed"
    fi
    docker exec -u root paseo chown -R 1000:1000 /home/paseo/.pi/agent 2>/dev/null || true
    docker restart paseo >/dev/null
    echo "pi 配置已同步并重启 daemon"
fi

echo
echo "Web UI: http://<本机 IP>:$PORT"
echo "密码:   $CREDS"
