#!/usr/bin/env bash
# 护航音轨 构建脚本（aarch64 proot 环境，不用 gradle）
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
# 2026-11-17 整理：工具链统一由 tools/env.sh 提供（原脚本各自写死 /tmp/sdk，重启即失效）
for e in "$PROJ/../../tools/env.sh" "$PROJ/../tools/env.sh" /root/workspace/aegiscore/tools/env.sh; do
  [ -f "$e" ] && { . "$e"; break; }
done
KS=$PROJ/debug.keystore

cd "$PROJ"
rm -rf build
mkdir -p build/classes build/dex

echo "== javac =="
javac -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$AJAR" -cp "$API" \
  -d build/classes $(find src -name '*.java' -print)

echo "== d8 =="
java -cp "$D8" com.android.tools.r8.D8 \
  --release --min-api 26 --lib "$AJAR" \
  --output build/dex $(find build/classes -name '*.class' -print)

echo "== aapt =="
aapt package -f -M AndroidManifest.xml -A assets -I "$AJAR" -F build/base.apk
cp build/dex/classes.dex build/classes.dex
(cd build && aapt add base.apk classes.dex)

echo "== keystore =="
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias hdaudio -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=DSH HDAudio, OU=DSH, O=DSH, L=Local, C=CN" >/dev/null 2>&1
fi

echo "== sign =="
java -jar "$SIGNER" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 26 --v1-signing-enabled true --v2-signing-enabled true \
  --out build/HDAudio-signed.apk build/base.apk

java -jar "$SIGNER" verify --min-sdk-version 26 build/HDAudio-signed.apk || true
ls -l build/HDAudio-signed.apk
echo "BUILD OK"
