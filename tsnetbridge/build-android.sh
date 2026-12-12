#!/usr/bin/env bash
# 构建内置 Tailscale 的 gomobile AAR，并校验 16 KB 页对齐。
#
# 为什么必须带 -Wl,-z,max-page-size=16384：
#   Android 15 起支持 16 KB 页，Android 16 的 Pixel 等机型已经是 16 KB 页内核。
#   此时 .so 的 LOAD 段必须是 16 KB（0x4000）对齐，否则系统会弹「应用兼容性」警告，
#   未来在只支持 16 KB 的设备上会直接拒绝加载。gomobile 默认按 4 KB 对齐，
#   所以这里显式把链接器的 max-page-size 提到 16384，CI（.github/workflows/build.yml）
#   用的是同一条命令。
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"

: "${ANDROID_HOME:=/opt/android-sdk}"
: "${ANDROID_NDK_HOME:=${ANDROID_HOME}/ndk/27.1.12297006}"
export ANDROID_HOME ANDROID_NDK_HOME

go_bin="$(go env GOPATH)/bin"
export PATH="${PATH}:${go_bin}"
if ! command -v gomobile >/dev/null 2>&1; then
  echo "缺少 gomobile，先执行：go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init" >&2
  exit 1
fi

out="../android/app/libs/tsnetbridge.aar"

gomobile bind -target=android/arm64 -androidapi 26 \
  -ldflags="-extldflags=-Wl,-z,max-page-size=16384" \
  -o "${out}" keycode/tsnetbridge

echo "==> 校验 ${out} 里的 libgojni.so 段对齐"
check_dir="$(mktemp -d)"
trap 'rm -rf "${check_dir}"' EXIT
unzip -q -o "${out}" 'jni/*/libgojni.so' -d "${check_dir}"
so="$(find "${check_dir}" -name 'libgojni.so' | head -n 1)"
aligns="$(readelf -lW "${so}" | awk '/LOAD/{print $NF}' | sort -u | tr '\n' ' ')"
echo "    LOAD 段对齐: ${aligns}"
case "${aligns}" in
  *0x4000*) ;;
  *)
    echo "错误：仍是 4 KB 对齐（${aligns}），16 KB 页设备会拒绝加载。" >&2
    exit 1
    ;;
esac
echo "==> OK: $(ls -lh "${out}" | awk '{print $5}') ${out}"
