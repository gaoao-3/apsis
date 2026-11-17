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
    -p "$PORT:6767" \
    "${password_env[@]}" \
    -e PASEO_WEB_UI_ENABLED=true \
    -v "$HOME_DIR:/home/paseo" \
    -v "$WORKSPACE:/workspace" \
    ghcr.io/getpaseo/paseo:latest >/dev/null

echo "等待 daemon 起来…"
for _ in $(seq 1 30); do
    if curl -fsS -o /dev/null "http://127.0.0.1:$PORT/"; then break; fi
    sleep 2
done

echo "安装 agent CLI：$PI_PKG"
docker exec paseo npm install -g "$PI_PKG" >/dev/null
docker exec paseo pi --version

echo
echo "Web UI: http://<本机 IP>:$PORT"
echo "密码:   $CREDS"
