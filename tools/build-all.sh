#!/usr/bin/env bash
# AegisCore 一键体检：环境自检 + 各分支构建 + 产物摘要
#   用法：bash tools/build-all.sh            # 编主线 + 基线（plain）
#         bash tools/build-all.sh hard       # 基线再跑一遍 R8 加固版
# 逐分支构建不会因某个分支失败而中断，最后统一出报表。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
. "$ROOT/tools/env.sh" || exit 1

echo "== 环境自检 =="
aegis_check_env || { echo "环境不全，先跑 tools/install-toolchain.sh"; exit 1; }
echo "   SDK=$SDK  JAVA_HOME=$JAVA_HOME"
java -version 2>&1 | head -1

RESULT=()
run() { # $1=显示名 $2=目录 $3...=参数
  local name="$1" dir="$2"; shift 2
  printf '\n===== 构建 %s =====\n' "$name"
  if ( cd "$ROOT/src/$dir" && bash build.sh "$@" 2>&1 | tail -6 ); then
    local apk; apk=$(ls -t "$ROOT/src/$dir"/build/*.apk 2>/dev/null | head -1)
    if [ -n "$apk" ]; then
      RESULT+=("OK   $name  $(basename "$apk")  $(stat -c%s "$apk")B  $(md5sum "$apk" | cut -c1-12)")
    else
      RESULT+=("OK   $name  (无 apk 产物)")
    fi
  else
    RESULT+=("FAIL $name")
  fi
}

run "主线 aegiscore 7.9"   aegiscore
run "基线 157 (plain)"     baseline-157 plain
[ "${1:-}" = "hard" ] && run "基线 157 (R8)" baseline-157 hard

echo -e "\n===== 汇总 ====="
printf '%s\n' "${RESULT[@]}"
