#!/usr/bin/env bash
# Apsis daemon 的统一验证入口：必须显式选择 Node >= 24，不能依赖沙盒/宿主默认 node。
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

node_bin="${KEYCODE_NODE_BIN:-}"

nvm_dir="${NVM_DIR:-$HOME/.nvm}"
if [[ -z "$node_bin" && -d "$nvm_dir/versions/node" ]]; then
  # NVM 按版本号倒序取最新安装版本，后面还会再校验主版本号。
  node_bin="$(find "$nvm_dir/versions/node" -mindepth 3 -maxdepth 3 -type f -path '*/bin/node' 2>/dev/null | sort -Vr | head -n 1 || true)"
fi

if [[ -z "$node_bin" ]]; then
  node_bin="$(command -v node || true)"
fi

if [[ -z "$node_bin" || ! -x "$node_bin" ]]; then
  echo "找不到可执行的 Node.js；请通过 KEYCODE_NODE_BIN 指定 Node >= 24。" >&2
  exit 1
fi

if ! "$node_bin" -e 'const major = Number(process.versions.node.split(".")[0]); if (major < 24) process.exit(1)' ; then
  echo "Node.js 版本过低：$("$node_bin" --version)，Apsis daemon 测试需要 Node >= 24。" >&2
  echo "可设置 KEYCODE_NODE_BIN=/path/to/node24 后重试。" >&2
  exit 1
fi

echo "Using Node.js $("$node_bin" --version): $node_bin"
"$node_bin" node_modules/typescript/bin/tsc --noEmit
"$node_bin" --test src/*.test.ts src/agents/*.test.ts src/pi/*.test.ts src/agy/*.test.ts src/channels/*.test.ts src/files/*.test.ts src/git/*.test.ts src/harness/*.test.ts src/preview/*.test.ts src/terminal/*.test.ts src/externalSessions/*.test.ts src/scheduler/*.test.ts src/acp/*.test.ts src/themes/*.test.ts src/titles/*.test.ts src/web/*.test.ts
