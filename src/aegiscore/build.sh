#!/usr/bin/env bash
# 2026-11-14 重写：/tmp 被清过一次，Android SDK 工具链换成常驻路径 /root/android-sdk
# 依赖：JDK 17 (/root/jdk-17.0.21+9)、aapt2/zipalign/apksigner (Debian 包解包)、r8.jar、xposed-stub.jar
set -e
PROJ="$(cd "$(dirname "$0")" && pwd)"
# 2026-11-17 整理：工具链统一由 tools/env.sh 提供（原脚本各自写死 /tmp/sdk，重启即失效）
for e in "$PROJ/../../tools/env.sh" "$PROJ/../tools/env.sh" /root/workspace/aegiscore/tools/env.sh; do
  [ -f "$e" ] && { . "$e"; break; }
done
KS=$PROJ/aegis.keystore
# 公开仓库不含作者签名密钥：缺 aegis.keystore 时自动生成一把自用密钥
# （只影响签名身份，不影响功能；与作者发布版签名不同，无法覆盖升级官方包）
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias aegis \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AegisCore Debug, O=Local" >/dev/null 2>&1 \
    && echo "== 已生成自用签名密钥 $KS"
fi
cd "$PROJ"
rm -rf build && mkdir -p build/classes build/dex
echo "== javac"
javac -source 8 -target 8 -encoding UTF-8 -nowarn -bootclasspath "$AJAR" -cp "$API" -d build/classes \
  $(find src -name '*.java' ! -name '*.bak_*') >/tmp/aegis_javac.log 2>&1 || { echo "JAVAC 失败："; grep -A3 "error:" /tmp/aegis_javac.log | head -40; exit 1; }
if grep -q "error:" /tmp/aegis_javac.log; then echo "JAVAC 失败："; grep -A3 "error:" /tmp/aegis_javac.log | head -40; exit 1; fi
echo "== d8"
java -cp "$D8" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJAR" --classpath "$API" \
  --output build/dex $(find build/classes -name '*.class')
echo "== aapt2"
"$A2" compile --dir res -o build/res.zip
"$A2" link -o build/base.apk -I "$AJAR_LINK" --manifest AndroidManifest.xml -A assets build/res.zip
python3 - <<'PY'
import zipfile
z = zipfile.ZipFile('build/base.apk', 'a', zipfile.ZIP_STORED)
z.write('build/dex/classes.dex', 'classes.dex')
z.close()
PY
echo "== align"
python3 tools/align_apk.py build/base.apk build/aligned.apk
echo "== sign"
java -jar "$APKSIGNER" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 26 --v1-signing-enabled true --v2-signing-enabled true \
  --out build/AegisCore-signed.apk build/aligned.apk
java -jar "$APKSIGNER" verify --min-sdk-version 26 build/AegisCore-signed.apk >/dev/null && echo "SIGN OK"
ls -l build/AegisCore-signed.apk
md5sum build/AegisCore-signed.apk
echo "BUILD OK"
