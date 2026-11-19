#!/usr/bin/env bash
# 构建「LSPosed 模块仓库」专用变体：应用 ID 改为 io.github.asdling246085_sudo.aegiscore
#
# 为什么需要：LSPosed 仓库的机器人只认两种应用 ID——自有域名的 TXT 记录，或 io.github.<用户名> 前缀。
# 我们没 dsh.com，原包名 com.dsh.aegiscore 会被自动判 invalid，所以上架版换 ID。
#
# 只改「App 身份」四处，Java 包名 / 类名 / 代码逻辑一律不动：
#   1. AndroidManifest.xml  package=           → 安装后看到的 applicationId
#   2. AndroidManifest.xml  provider authorities + LogSinkProvider.AUTHORITY + SystemHooks content:// 字面量
#      （必须改：两个包名同时装在一台机器上时，同 authority 会 INSTALL_FAILED_CONFLICTING_PROVIDER）
#   3. Cfg.SELF / HookMain 自身包名常量        → 自检与自身进程识别
#   4. assets/changelog.txt                    → 说明这是仓库变体
# 版本号跟随主线（versionCode / versionName 直接沿用主线的），只换 ID。
#
# 用法: bash tools/build-lsposed-variant.sh
# 产物: build-variant/lsposed/build/AegisCore-signed.apk
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/src/aegiscore"
VAR="$ROOT/build-variant/lsposed"
NEW="io.github.asdling246085_sudo.aegiscore"
OLD="com.dsh.aegiscore"

[ -d "$SRC" ] || { echo "找不到主线源码: $SRC"; exit 1; }

echo "== 复制主线源码 → $VAR"
rm -rf "$VAR"
mkdir -p "$VAR"
tar -C "$SRC" --exclude=./build --exclude='*.bak_*' -cf - . | tar -C "$VAR" -xf -

echo "== 改 App 身份"
sed -i "s/package=\"$OLD\"/package=\"$NEW\"/"                                "$VAR/AndroidManifest.xml"
sed -i "s/authorities=\"$OLD\.logsink\"/authorities=\"$NEW.logsink\"/"       "$VAR/AndroidManifest.xml"
sed -i "s/SELF = \"$OLD\"/SELF = \"$NEW\"/"                                  "$VAR/src/com/dsh/aegiscore/Cfg.java"
sed -i "s/\"$OLD\.logsink\"/\"$NEW.logsink\"/"                               "$VAR/src/com/dsh/aegiscore/LogSinkProvider.java"
sed -i "s#content://$OLD\.logsink#content://$NEW.logsink#"                   "$VAR/src/com/dsh/aegiscore/SystemHooks.java"
sed -i "s/\"$OLD\"/\"$NEW\"/g"                                               "$VAR/src/com/dsh/aegiscore/HookMain.java"

# changelog：保留主线正文，只把版本行换成仓库地址并加一行说明
VC=$(grep -oP 'android:versionCode="\K[0-9]+' "$VAR/AndroidManifest.xml" | head -1)
VN=$(grep -oP 'android:versionName="\K[^"]+' "$VAR/AndroidManifest.xml" | head -1)
python3 - "$VAR/assets/changelog.txt" "$VC" "$VN" "$NEW" <<'PY'
import sys
path, vc, vn, new = sys.argv[1:5]
lines = open(path, encoding="utf-8").read().splitlines()
body = lines[2:] if len(lines) > 2 else []
head = [
    vc,
    "https://github.com/Xposed-Modules-Repo/%s/releases" % new,
    "LSPosed 模块仓库发布版（应用 ID %s，功能与原版 %s 相同）。" % (new, vn),
    "",
]
open(path, "w", encoding="utf-8").write("\n".join(head + body) + "\n")
PY

echo "== 自检替换结果"
grep -n 'package=' "$VAR/AndroidManifest.xml" | head -1
grep -n 'authorities=' "$VAR/AndroidManifest.xml"
grep -n 'SELF = ' "$VAR/src/com/dsh/aegiscore/Cfg.java"
grep -n 'AUTHORITY = ' "$VAR/src/com/dsh/aegiscore/LogSinkProvider.java"
grep -n 'content://' "$VAR/src/com/dsh/aegiscore/SystemHooks.java" | head -2
grep -n 'PKGS = ' "$VAR/src/com/dsh/aegiscore/HookMain.java"
echo "-- AudioHooks 的类前缀过滤必须还是旧 Java 包名（不能改）"
grep -n 'startsWith("com.dsh.aegiscore")' "$VAR/src/com/dsh/aegiscore/AudioHooks.java" | head -2
echo "-- xposed_init 必须还是旧 Java 包名（类名没变）"
cat "$VAR/assets/xposed_init"

echo "== 编译"
bash "$VAR/build.sh"

APK="$VAR/build/AegisCore-signed.apk"
echo "== 产物"
ls -l "$APK"
echo "md5    $(md5sum "$APK" | cut -d' ' -f1)"
echo "sha256 $(sha256sum "$APK" | cut -d' ' -f1)"
echo "== badging"
"${A2:-aapt2}" dump badging "$APK" 2>/dev/null | grep -E "^package:|^application-label" || \
  /root/android-sdk/android-11/aapt dump badging "$APK" | grep -E "^package:|^application-label" || true
