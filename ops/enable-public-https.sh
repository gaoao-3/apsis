#!/usr/bin/env bash
# 一键开启 KeyCode 公网 HTTPS。
#
# 本机实测结论：运营商封了 80/443 入站，Let's Encrypt 的 HTTP-01 / TLS-ALPN-01 一律超时，
# 所以这里改用 **Cloudflare DNS-01**（acme.sh）+ **非标端口**，全程不需要 80/443。
#
# 用法：
#   sudo ./ops/enable-public-https.sh <域名> [对外端口]
#   例：sudo ./ops/enable-public-https.sh kc.hina123.ggff.net 12443
#
# 前置：
#   1. 域名已有一条 A 记录指向本机公网 IPv4（ddns-go 可负责自动更新）；
#   2. Cloudflare API Token 能从 ddns-go 的配置里读到（/root/.ddns_go_config.yaml 的 dns.secret），
#      也可以通过 CF_Token 环境变量显式传入；
#   3. 路由器上有 TCP <端口> → 本机内网 IP:<端口> 的端口映射。
set -euo pipefail

DOMAIN="${1:-}"
PORT="${2:-12443}"
if [[ -z "$DOMAIN" ]]; then
  echo "用法: sudo $0 <域名> [对外端口]" >&2
  exit 1
fi
if [[ $EUID -ne 0 ]]; then
  echo "需要 root：请用 sudo 运行" >&2
  exit 1
fi

USER_NAME="${SUDO_USER:-$(id -un 1000)}"
USER_HOME="$(getpasswd_home() { getent passwd "$1" | cut -d: -f6; }; getpasswd_home "$USER_NAME")"
ACME="$USER_HOME/.acme.sh/acme.sh"
CADDYFILE=/etc/caddy/Caddyfile
SSL_DIR=/etc/caddy/ssl
BACKUP_SUFFIX="bak-$(date +%Y%m%d-%H%M%S)"

CF_TOKEN="${CF_Token:-$(grep -A3 'name: cloudflare' /root/.ddns_go_config.yaml 2>/dev/null | grep -oE 'secret: .*' | sed 's/secret: //' || true)}"
if [[ -z "$CF_TOKEN" ]]; then
  echo "找不到 Cloudflare Token：请设置 CF_Token 环境变量，或确认 ddns-go 仍在用 cloudflare" >&2
  exit 1
fi

echo "==> 域名 $DOMAIN / 端口 $PORT / 服务用户 $USER_NAME"

# 1. acme.sh（DNS-01，不占任何入站端口）
if [[ ! -x "$ACME" ]]; then
  echo "==> 安装 acme.sh 到 $USER_HOME/.acme.sh"
  sudo -u "$USER_NAME" curl -fsS --noproxy '*' https://get.acme.sh | sudo -u "$USER_NAME" sh -s -- --nocron
fi
unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy ALL_PROXY all_proxy
CF_Token="$CF_TOKEN" "$ACME" --home "$USER_HOME/.acme.sh" --set-default-ca --server letsencrypt >/dev/null
CF_Token="$CF_TOKEN" "$ACME" --home "$USER_HOME/.acme.sh" --issue --dns dns_cf -d "$DOMAIN" --keylength ec-256
"$ACME" --home "$USER_HOME/.acme.sh" --install-cert -d "$DOMAIN" --ecc \
  --key-file "$SSL_DIR/kc.key" --fullchain-file "$SSL_DIR/kc.crt" \
  --reloadcmd "systemctl reload caddy"
chown caddy:caddy "$SSL_DIR/kc.key" "$SSL_DIR/kc.crt"
chmod 600 "$SSL_DIR/kc.key"; chmod 644 "$SSL_DIR/kc.crt"

# 2. 续期任务（root，能写 /etc/caddy/ssl 也能 reload caddy）
if [[ -x ./keycode-cert-renew.sh ]]; then
  install -Dm755 ./keycode-cert-renew.sh /usr/local/bin/keycode-cert-renew.sh
  cat > /etc/cron.d/keycode-cert <<CRON
SHELL=/bin/sh
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
26 3,9,15,21 * * * root /usr/local/bin/keycode-cert-renew.sh >/var/log/caddy/cert-renew.log 2>&1
CRON
  chmod 644 /etc/cron.d/keycode-cert
fi

# 3. Caddy 站点
[[ -s "$CADDYFILE" ]] && cp "$CADDYFILE" "$CADDYFILE.$BACKUP_SUFFIX"
install -d -o caddy -g caddy /var/log/caddy "$SSL_DIR"
cat > "$CADDYFILE" <<CADDY
https://$DOMAIN:$PORT {
	tls $SSL_DIR/kc.crt $SSL_DIR/kc.key
	encode zstd gzip
	reverse_proxy 127.0.0.1:3888 {
		flush_interval -1
	}
	log {
		output file /var/log/caddy/keycode.log {
			roll_size 20MiB
			roll_keep 5
		}
	}
}
CADDY
caddy validate --config "$CADDYFILE" --adapter caddyfile
systemctl enable --now caddy
systemctl restart caddy

# 4. 防火墙
ufw allow "$PORT"/tcp >/dev/null 2>&1 || true

cat <<EOF

完成。

手机 / 浏览器访问：https://$DOMAIN:$PORT
健康检查：        curl -I https://$DOMAIN:$PORT/health

还需要确认：路由器上 TCP $PORT → 本机内网 IP:$PORT 的端口映射存在。

回滚：
  cp $CADDYFILE.$BACKUP_SUFFIX $CADDYFILE && systemctl restart caddy
EOF
