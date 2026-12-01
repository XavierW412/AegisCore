#!/usr/bin/env bash
# 编译 Xposed API 桩（xposed-stub.jar）
#
# 为什么需要：官方 xposed api-82.jar 没进这个公开仓库，
# 但 src/aegiscore 的代码要 import de.robv.android.xposed.*，
# 没有它 javac 过不了。桩只参与编译，不进 APK（d8 用 --classpath 引它）。
#
# 用法：
#   bash tools/xposed-stub/build.sh
# 需要：JDK 17 + android.jar（API 35）
set -euo pipefail

STUB="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-/root/android-sdk}"
AJAR="${AJAR:-$SDK/android-35/android.jar}"

if [ ! -f "$AJAR" ]; then
  echo "[stub] 缺 android.jar：$AJAR" >&2
  echo "[stub] 装法：sdkmanager \"platforms;android-35\"，或设 AJAR=... 指向已有的 jar" >&2
  exit 2
fi

OUT="$STUB/build"
rm -rf "$OUT"
mkdir -p "$OUT/classes"

echo "[stub] javac（bootclasspath=$AJAR）"
javac -source 8 -target 8 -encoding UTF-8 -nowarn \
  -bootclasspath "$AJAR" \
  -d "$OUT/classes" \
  $(find "$STUB/src" -name '*.java')

echo "[stub] jar"
rm -f "$STUB/xposed-stub.jar"
jar cf "$STUB/xposed-stub.jar" -C "$OUT/classes" .
ls -l "$STUB/xposed-stub.jar"

# tools/env.sh 里 API="$SDK/xposed-stub.jar"，顺手放一份到 SDK 根目录
if mkdir -p "$SDK" 2>/dev/null && cp -f "$STUB/xposed-stub.jar" "$SDK/xposed-stub.jar" 2>/dev/null; then
  echo "[stub] 已复制到 $SDK/xposed-stub.jar（env.sh 找的就是它）"
else
  echo "[stub][warn] 没能写进 $SDK/xposed-stub.jar，编译模块时记得设 API=$STUB/xposed-stub.jar"
fi
echo "[stub] OK -> $STUB/xposed-stub.jar"
