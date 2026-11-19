#!/usr/bin/env bash
# DSH 迁移包 · Android / LSP(AegisCore) 工具链自动安装
# 用法：
#   bash tools/install-toolchain.sh              # 全自动（apt + 本地件）
#   bash tools/install-toolchain.sh --no-apt     # 只铺本地件，不联网
#   bash tools/install-toolchain.sh --no-verify  # 装完不自检
# 幂等：已装的会跳过；失败项会列出来，不影响其他项。
set -uo pipefail

SRC="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-/root/android-sdk}"
LOG="$SRC/toolchain-install-$(date +%Y%m%d_%H%M%S).log"
USE_APT=1; VERIFY=1
for a in "$@"; do
  case "$a" in
    --no-apt) USE_APT=0 ;;
    --no-verify) VERIFY=0 ;;
    -h|--help) sed -n '2,9p' "$0"; exit 0 ;;
  esac
done

log()  { printf '[toolchain] %s\n' "$*"; }
warn() { printf '[toolchain][warn] %s\n' "$*"; }
have() { command -v "$1" >/dev/null 2>&1; }
need_root() { [ "$(id -u)" = 0 ] || { warn "需要 root"; exit 2; }; }

exec > >(tee -a "$LOG") 2>&1
need_root
log "包目录：$SRC   SDK：$SDK   日志：$LOG"

FAILED=()

# ---------------------------------------------------------------- 1. 本地件
log "== 1/4 铺本地件到 $SDK =="
mkdir -p "$SDK"
if [ -d "$SRC/toolchain" ]; then
  cp -a "$SRC/toolchain/." "$SDK/" 2>/dev/null || true
fi
[ -f "$SDK/r8.jar" ]          && log "   r8.jar 就位"        || warn "   缺 r8.jar（d8 包装器会跳过）"
[ -f "$SDK/xposed-stub.jar" ] && log "   xposed-stub.jar 就位" || true

# 本地 deb 兜底安装（apt 不可用时）
install_local_debs() {
  shopt -s nullglob
  local debs=("$SDK"/*.deb)
  shopt -u nullglob
  [ ${#debs[@]} -eq 0 ] && return 0
  log "   本地 deb：${#debs[@]} 个"
  for d in "${debs[@]}"; do
    dpkg -i "$d" >/dev/null 2>&1 || warn "   deb 安装失败：$(basename "$d")"
  done
  apt-get -f install -y >/dev/null 2>&1 || true
}
install_local_debs

# ------------------------------------------------------- 2. apt 安装系统件
if [ "$USE_APT" = 1 ] && have apt-get; then
  log "== 2/4 apt 安装系统件（首次较慢，约 200MB）=="
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -y >/dev/null 2>&1 || warn "   apt update 失败，继续用现有索引"
  PKGS=(openjdk-17-jdk-headless apktool aapt zipalign apksigner adb smali android-sdk-build-tools)
  for p in "${PKGS[@]}"; do
    if dpkg -s "$p" >/dev/null 2>&1; then log "   已装 $p"; continue; fi
    log "   安装 $p"
    apt-get install -y --no-install-recommends "$p" >/dev/null 2>&1 \
      || { warn "   $p 安装失败（可能需要联网/换源）"; FAILED+=("apt:$p"); }
  done
else
  log "== 2/4 跳过 apt（--no-apt 或无 apt-get）=="
fi

# ---------------------------------------------------- 3. d8 包装器（r8.jar）
log "== 3/4 生成 d8 包装器 =="
if [ -f "$SDK/r8.jar" ]; then
  cat > /usr/local/bin/d8 <<EOF
#!/bin/sh
# 由 DSH 迁移包生成：r8.jar 里的 D8
exec java -cp "$SDK/r8.jar" com.android.tools.r8.D8 "\$@"
EOF
  chmod +x /usr/local/bin/d8
  log "   /usr/local/bin/d8 -> r8.jar"
else
  warn "   无 r8.jar，d8 未生成"
fi

# 常用路径
export ANDROID_SDK_ROOT="$SDK"
grep -q "ANDROID_SDK_ROOT=$SDK" /root/.bashrc 2>/dev/null \
  || printf '\nexport ANDROID_SDK_ROOT=%s\nexport PATH="$PATH:/usr/local/bin"\n' "$SDK" >> /root/.bashrc

# -------------------------------------------------------------- 4. 自检
if [ "$VERIFY" = 1 ]; then
  log "== 4/4 自检 =="
  check() { # name cmd [arg...]
    local name="$1"; shift
    if command -v "$1" >/dev/null 2>&1; then
      local v; v="$("$@" 2>&1 | head -1 | tr -d '\r')"
      printf '  [ok] %-12s %s\n' "$name" "${v:0:60}"
    else
      printf '  [!!] %-12s 缺失\n' "$name"; FAILED+=("bin:$name")
    fi
  }
  check java java -version
  check javac javac -version
  check apktool apktool --version
  check aapt aapt version
  check aapt2 aapt2 version
  check zipalign zipalign -h
  check apksigner apksigner --version
  check adb adb version
  check smali smali --version
  check baksmali baksmali --version
  check keytool keytool -help
  [ -x /usr/local/bin/d8 ] && printf '  [ok] %-12s %s\n' d8 "/usr/local/bin/d8" || { printf '  [!!] %-12s 缺失\n' d8; FAILED+=("bin:d8"); }
  [ -f "$SDK/r8.jar" ] && printf '  [ok] %-12s %s\n' r8.jar "$SDK/r8.jar" || FAILED+=("file:r8.jar")
  [ -f "$SDK/xposed-stub.jar" ] && printf '  [ok] %-12s %s\n' xposed-stub "$SDK/xposed-stub.jar" || true

  if [ ${#FAILED[@]} -eq 0 ]; then
    echo "RESULT: PASS"
  else
    echo "RESULT: PARTIAL — ${#FAILED[@]} 项未就绪：${FAILED[*]}"
    echo "  补法：换可用 apt 源后重跑本脚本，或 apt-get install -y <上面缺的包>"
  fi
else
  log "== 4/4 已跳过自检 =="
fi

log "完成。签名 keystore：$SRC/lsp/aegiscore-157-src/aegis.keystore"
log "构建说明：$SRC/lsp/README-BUILD.md"
