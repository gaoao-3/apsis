#!/usr/bin/env bash
# KeyCode 公网证书续期：acme.sh（Cloudflare DNS-01）→ /etc/caddy/ssl → reload caddy。
#
# 安装位置：/usr/local/bin/keycode-cert-renew.sh（root 执行）
# 触发：/etc/cron.d/keycode-cert（每天 4 次），或手动 `sudo keycode-cert-renew.sh`
#
# 为什么不用 acme.sh 自带的 crontab：它跑在普通用户下，既写不了 /etc/caddy/ssl，
# 也没权限 reload caddy。这里统一在 root 下用 `--home` 指向用户目录的 acme.sh。
set -euo pipefail

HOME_DIR=/home/hina
ACME="$HOME_DIR/.acme.sh/acme.sh"
DOMAIN=kc.hina123.ggff.net
SSL_DIR=/etc/caddy/ssl

# 避免 acme.sh 走本机代理（DNS 校验用的是 Cloudflare API，直连即可）
unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy ALL_PROXY all_proxy

"$ACME" --home "$HOME_DIR/.acme.sh" --cron --home "$HOME_DIR/.acme.sh" >/dev/null 2>&1 || true

"$ACME" --home "$HOME_DIR/.acme.sh" --install-cert -d "$DOMAIN" --ecc \
  --key-file "$SSL_DIR/kc.key" \
  --fullchain-file "$SSL_DIR/kc.crt" \
  --reloadcmd "systemctl reload caddy"

chown caddy:caddy "$SSL_DIR/kc.key" "$SSL_DIR/kc.crt"
chmod 600 "$SSL_DIR/kc.key"
chmod 644 "$SSL_DIR/kc.crt"
