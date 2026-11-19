#!/usr/bin/env bash
# AegisCore 构建脚本
#   bash build.sh          加固构建（R8 混淆 + 签名/摘要自检 + 对齐签名）
#   bash build.sh plain    明文构建（不混淆，只带摘要自检，用于对比排查）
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
MODE="${1:-hard}"
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-arm64
export PATH=$JAVA_HOME/bin:$PATH
cd "$PROJ"

# 自检锚点 1：证书指纹。从 keystore 直接算，换签名时源码会自动跟着变
if [ -f "$KS" ]; then
  CERT="$(keytool -exportcert -keystore "$KS" -storepass android -alias aegis 2>/dev/null | sha256sum | cut -d' ' -f1)"
  if [ -n "$CERT" ]; then
    python3 - "$CERT" <<'EOF'
import re, sys
p = "src/com/dsh/aegiscore/Integrity.java"
s = open(p).read()
s2 = re.sub(r'CERT_SHA256 = "[^"]*"', 'CERT_SHA256 = "%s"' % sys.argv[1].lower(), s)
if s2 != s:
    open(p, "w").write(s2)
    print("== cert pinned:", sys.argv[1].lower())
EOF
  fi
fi

rm -rf build && mkdir -p build/classes build/dex build/ap
echo "== javac"
javac -source 8 -target 8 -encoding UTF-8 -bootclasspath "$AJAR" -cp "$API" -d build/classes $(find src -name '*.java') >/tmp/aegis_javac.log 2>&1 || { echo "JAVAC 失败："; cat /tmp/aegis_javac.log; exit 1; }
if grep -q "error:" /tmp/aegis_javac.log; then echo "JAVAC 失败："; grep -A2 "error:" /tmp/aegis_javac.log; exit 1; fi
grep -v "^Note:" /tmp/aegis_javac.log || true

ASSETS=build/ap
cp -r assets/. "$ASSETS"/

if [ "$MODE" = "plain" ]; then
  echo "== d8 (plain)"
  java -cp "$D8" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJAR" --output build/dex $(find build/classes -name '*.class')
  OUT=build/AegisCore-plain.apk
else
  echo "== R8 混淆"
  cat > build/rules.pro <<'RULES'
-dontwarn **
-keepattributes Signature,InnerClasses,EnclosingMethod
# Manifest / xposed_init 直接引用的类，名字不能动
-keep class com.dsh.aegiscore.HookMain { *; }
-keep class com.dsh.aegiscore.HdApp { *; }
-keep class com.dsh.aegiscore.SelfTestActivity { *; }
-keep class com.dsh.aegiscore.AegisTile { *; }
-keep class com.dsh.aegiscore.LogSinkProvider { *; }
# 钩子回调的父类型，Xposed 反射实例化时按名加载
-keep class com.dsh.aegiscore.SafeHook { *; }
# HookState 字段由状态文件/诊断按名读，不能改名
-keepclassmembers class com.dsh.aegiscore.HookState { *; }
# 常量池里的字符串保留（包名白名单、authority、配置键全靠它）
-keepclassmembers class com.dsh.aegiscore.** { static final java.lang.String *; }
# 主类名压平到 a.*，反编译看不到 org 结构
-repackageclasses 'a'
-allowaccessmodification
-printmapping build/mapping.txt
RULES
  (cd build/classes && jar cf ../in.jar .)
  java -Xmx2g -cp "$D8" com.android.tools.r8.R8 --release --min-api 26 \
      --lib "$AJAR" --lib "$API" --pg-conf build/rules.pro --output build/dex build/in.jar
  OUT=build/AegisCore-signed.apk
fi

# 自检锚点 2：classes.dex 摘要，随包放进 assets
echo "== seal"
python3 - "$PWD/build/dex/classes.dex" "$ASSETS/aegis_seal" <<'EOF'
import hashlib, sys
h = hashlib.sha256(open(sys.argv[1], 'rb').read()).hexdigest()
open(sys.argv[2], 'w').write(h + "\n")
print("seal:", h)
EOF

echo "== aapt"
aapt package -f -M AndroidManifest.xml -S res -A "$ASSETS" -I "$AJAR_PKG" -F build/base.apk
cp build/dex/classes.dex build/classes.dex
(cd build && aapt add base.apk classes.dex >/dev/null)
echo "== align"
python3 tools/align_apk.py build/base.apk build/aligned.apk
echo "== sign"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias aegis -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=DSH Aegis, OU=DSH, O=DSH, L=Local, C=CN"
fi
java -jar "$SIGNER" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --min-sdk-version 26 --v1-signing-enabled true --v2-signing-enabled true --out "$OUT" build/aligned.apk
java -jar "$SIGNER" verify --min-sdk-version 26 "$OUT" >/dev/null && echo "SIGN OK"
echo "== 校验 seal 与 dex"
python3 tools/verify_seal.py "$OUT"
ls -l "$OUT"
echo "BUILD OK ($MODE)"
