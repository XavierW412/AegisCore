#!/usr/bin/env bash
# 把官方 Android SDK 摆成 tools/env.sh 期望的目录结构
#
# tools/env.sh 写死的是作者那台 arm64 构建机的布局：
#   $SDK/android-35/android.jar      编译期 android.jar（API 35）
#   $SDK/android-11/android.jar      aapt2 link 用的 android.jar（API 30）
#   $SDK/r8.jar                      d8 所在（com.android.tools.r8.D8）
#   $SDK/root/usr/bin/aapt2          aapt2 可执行文件
#   $SDK/root/usr/share/java/apksigner.jar
#
# 这里不改动 env.sh / build.sh（保持能直接合并上游），
# 而是在 CI 里用软链接把官方 SDK 的东西摆成上面那个布局。
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
BT="${BUILD_TOOLS_VERSION:-34.0.0}"
PLAT35="${PLATFORM_35:-android-35}"
PLAT30="${PLATFORM_30:-android-30}"

echo "[layout] SDK=$SDK build-tools=$BT"

need() { [ -e "$1" ] || { echo "[layout] 缺：$1" >&2; exit 2; }; }

# ---- android.jar（编译期 API 35 / 打包期 API 30）----
need "$SDK/platforms/$PLAT35/android.jar"
need "$SDK/platforms/$PLAT30/android.jar"
mkdir -p "$SDK"
ln -sfn "$SDK/platforms/$PLAT35" "$SDK/android-35"
ln -sfn "$SDK/platforms/$PLAT30" "$SDK/android-11"

# ---- r8.jar（d8）----
R8=""
for c in "$SDK/build-tools/$BT/lib/d8.jar" "$SDK/build-tools/$BT/lib/r8.jar" "$SDK/build-tools/$BT/d8.jar"; do
  [ -f "$c" ] && R8="$c" && break
done
if [ -z "$R8" ]; then
  echo "[layout] build-tools 里没有 d8/r8 的 jar，改从 Google Maven 取"
  R8_TMP="$(mktemp -d)/r8.jar"
  curl -fsSL -o "$R8_TMP" "https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.2.34/r8-8.2.34.jar"
  mkdir -p "$SDK/ci-lib"
  cp "$R8_TMP" "$SDK/ci-lib/r8.jar"
  R8="$SDK/ci-lib/r8.jar"
fi
cp -f "$R8" "$SDK/r8.jar"
echo "[layout] r8.jar  <- $R8"

# ---- aapt2 ----
AAPT2="$SDK/build-tools/$BT/aapt2"
need "$AAPT2"
mkdir -p "$SDK/root/usr/bin" "$SDK/root/usr/share/java"
ln -sfn "$AAPT2" "$SDK/root/usr/bin/aapt2"

# ---- apksigner ----
APKSIGNER=""
for c in "$SDK/build-tools/$BT/lib/apksigner.jar" "$SDK/build-tools/$BT/lib/apksigner/apksigner.jar"; do
  [ -f "$c" ] && APKSIGNER="$c" && break
done
if [ -z "$APKSIGNER" ]; then
  echo "[layout] build-tools 里没有 apksigner.jar" >&2
  exit 2
fi
cp -f "$APKSIGNER" "$SDK/root/usr/share/java/apksigner.jar"
echo "[layout] apksigner.jar <- $APKSIGNER"

echo "[layout] OK"
