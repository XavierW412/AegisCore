#!/bin/bash
# AegisCore Native 构建：用主机 clang 交叉编 aarch64（NDK 的 x86_64 clang 在 arm64 主机上跑不了）
set -e
PROJ="$(cd "$(dirname "$0")" && pwd)"
NDK=/tmp/ndk/android-ndk-r26d
SYSROOT=$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot
RES=$NDK/toolchains/llvm/prebuilt/linux-x86_64/lib/clang/17
OUT=$PROJ/build
rm -rf "$OUT"; mkdir -p "$OUT/zygisk"

CXX=${CXX:-clang++}
echo "== 编译 arm64-v8a.so =="
$CXX --target=aarch64-linux-android26 --sysroot="$SYSROOT" -resource-dir="$RES" -rtlib=compiler-rt \
  -fPIC -shared -O2 -Wl,-s -std=c++17 -fno-exceptions -fno-rtti -nostdlib++ \
  -Wall -Wextra -Wno-unused-parameter \
  -I"$PROJ/jni" \
  -o "$OUT/zygisk/arm64-v8a.so" "$PROJ/jni/probe.cpp" -llog

echo "== 打包 =="
cp "$PROJ/module.prop" "$OUT/module.prop"
cp "$PROJ/service.sh" "$OUT/service.sh"
cp "$PROJ/action.sh" "$OUT/action.sh"
cp "$PROJ/uninstall.sh" "$OUT/uninstall.sh"
cp "$PROJ/disable" "$OUT/disable"
chmod 755 "$OUT/service.sh" "$OUT/action.sh" "$OUT/uninstall.sh"
VER=$(grep '^version=' "$PROJ/module.prop" | cut -d= -f2)
ZIP="$PROJ/AegisCore-Native-$VER.zip"
python3 - "$OUT" "$ZIP" <<'PY'
import os, sys, zipfile
root, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for base, dirs, files in os.walk(root):
        for f in files:
            p = os.path.join(base, f)
            z.write(p, os.path.relpath(p, root))
print("zip:", out, os.path.getsize(out), "bytes")
PY
echo "BUILD OK: $ZIP"
