#!/usr/bin/env bash
# KeyCode daemon 日志轮转（copytruncate 方案）
#
# 为什么不用 logrotate:
#   1. 本机未安装 logrotate，安装需要 sudo；
#   2. 我们绝不能重启 keycode.service —— 它持有正在进行的 pi 会话子进程。
#
# 为什么 truncate 是安全的:
#   systemd 以 O_APPEND 打开 daemon.log，截断后下一次写入直接追加到文件末尾，
#   不会产生 NUL 空洞，也不需要重新打开 fd。
set -euo pipefail

LOG="${KEYCODE_LOG:-$HOME/.keycode/daemon.log}"
ARCHIVE_DIR="${KEYCODE_LOG_ARCHIVE:-$HOME/.keycode/logs}"
MAX_BYTES="${KEYCODE_LOG_MAX_BYTES:-5242880}"   # 5 MiB
KEEP="${KEYCODE_LOG_KEEP:-10}"                  # 保留最近 10 份

[ -f "$LOG" ] || exit 0

size=$(stat -c%s "$LOG")
if [ "$size" -lt "$MAX_BYTES" ]; then
  exit 0
fi

mkdir -p "$ARCHIVE_DIR"
stamp=$(date +%Y%m%d-%H%M%S)
base="$ARCHIVE_DIR/$(basename "$LOG").$stamp"
dest="$base"
n=1
while [ -e "$dest" ]; do
  dest="$base.$n"
  n=$((n + 1))
done

# 先复制再清空：复制期间 daemon 仍在追加，尾部少量重复是无害的。
cp --preserve=timestamps -- "$LOG" "$dest"
: > "$LOG"

# 只保留最近 KEEP 份归档
ls -1t "$ARCHIVE_DIR"/"$(basename "$LOG")".* 2>/dev/null | tail -n +$((KEEP + 1)) | while read -r old; do
  rm -f -- "$old"
done

echo "[keycode-logrotate] $stamp 轮转 ${size} 字节 -> $dest"
