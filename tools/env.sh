#!/usr/bin/env bash
# AegisCore 统一构建环境（所有 build.sh 都 source 这个文件）
#   用法：. /root/workspace/aegiscore/tools/env.sh
#   想换 SDK 落点：export ANDROID_SDK_ROOT=/别的路径 再 source
# 由 2026-11-17 整理：原脚本各自写死 /tmp/sdk（重启即失效），统一到常驻 /root/android-sdk。

export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-/root/android-sdk}"
export SDK="$ANDROID_SDK_ROOT"

# ---- JDK 17：优先系统包，其次旧版 Temurin 落点
if [ -x /usr/lib/jvm/java-17-openjdk-arm64/bin/javac ]; then
  export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-arm64
elif [ -x /root/jdk-17.0.21+9/bin/javac ]; then
  export JAVA_HOME=/root/jdk-17.0.21+9
else
  echo "[env] 找不到 JDK 17：apt-get install -y openjdk-17-jdk-headless" >&2
fi
export PATH="$JAVA_HOME/bin:$PATH"

# ---- 编译 / 打包期 jar
export AJAR="$SDK/android-35/android.jar"          # javac / d8 用（API 35）
export AJAR_PKG="$SDK/android-11/android.jar"      # aapt link 用（API 30，aapt2 2.19 只认到它）
export AJAR_LINK="$AJAR_PKG"
export API="$SDK/xposed-stub.jar"                  # 自写 Xposed API stub（旧名 api-82.jar 指向同一文件）
export D8="$SDK/r8.jar"                            # d8 / R8 都在 r8.jar 里
export R8="$SDK/r8.jar"
export APKSIGNER="$SDK/root/usr/share/java/apksigner.jar"
export SIGNER="$APKSIGNER"
export A2="$SDK/root/usr/bin/aapt2"

# ---- 动态库（aapt2 依赖 deb 里的 libc++ 等）
export LD_LIBRARY_PATH="$SDK/root/usr/lib/aarch64-linux-gnu/android:$SDK/root/usr/lib/aarch64-linux-gnu:/usr/lib/aarch64-linux-gnu:${LD_LIBRARY_PATH:-}"

aegis_check_env() {
  local miss=0
  for p in "$AJAR" "$AJAR_PKG" "$API" "$D8" "$APKSIGNER" "$JAVA_HOME/bin/javac"; do
    [ -e "$p" ] || { echo "[env] 缺：$p" >&2; miss=1; }
  done
  command -v aapt    >/dev/null || { echo "[env] 缺 aapt（dpkg -i toolchain/aapt.deb）" >&2; miss=1; }
  command -v zipalign >/dev/null || true
  return $miss
}
