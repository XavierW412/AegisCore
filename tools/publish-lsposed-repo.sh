#!/bin/bash
# 把当前版本发布到 LSPosed 模块仓库（Xposed-Modules-Repo/<包名>）
# 用法:
#   GH_TOKEN=xxx bash tools/publish-lsposed-repo.sh            # 只发 Release
#   GH_TOKEN=xxx bash tools/publish-lsposed-repo.sh --submit    # 首次：先提 submission issue
# 需要: GH_TOKEN 具备 repo 权限（classic token 或 fine-grained 含 Contents/Issues 写权限）
set -euo pipefail

PKG="com.dsh.aegiscore"
REPO="Xposed-Modules-Repo/$PKG"
APK="${APK:-$(dirname "$0")/../releases/apk/AegisCore-v7.9.1.apk}"
VC="7901"; VN="7.9.1"
TAG="${VC}-${VN}"
HERE="$(cd "$(dirname "$0")/../releases/lsposed-repo" && pwd)"

: "${GH_TOKEN:?需要 GH_TOKEN}"
API="https://api.github.com"
auth=(-H "Authorization: Bearer $GH_TOKEN" -H "Accept: application/vnd.github+json" -H "X-GitHub-Api-Version: 2022-11-28")

[ -f "$APK" ] || { echo "找不到 APK: $APK"; exit 1; }
echo "APK: $APK ($(stat -c%s "$APK") 字节, md5 $(md5sum "$APK" | cut -d' ' -f1))"

# 1. 首次提交：在 submission 仓库开 issue，机器人会创建 <org>/<pkg> 并邀请你
if [ "${1:-}" = "--submit" ]; then
  echo "== 提交 submission issue"
  python3 - "$TAG" <<'PY' > /tmp/submit_body.json
import json,sys
body = """### 模块名称
AegisCore（护航音轨）

### 包名
`com.dsh.aegiscore`

### 说明
微信/QQ 语音、视频通话时不让蓝牙耳机切到 HFP/SCO，耳机留在 A2DP/LHDC 高清媒体路，收音走机身麦克风。作用域只需勾「系统框架」，已在 realme GT7 / ColorOS 17 验证。

### 其他
- 应用 ID 使用 `com.dsh.aegiscore`，域名 TXT 验证记录：`lsposed-modules-repo-verification=<GitHub 用户名>`（若无法验证请改用 io.github 前缀，见 issue 讨论）
- 版本 %s，APK 见 release
""" % sys.argv[1]
print(json.dumps({"title": "[submission] com.dsh.aegiscore", "body": body}, ensure_ascii=False))
PY
  curl -sS -X POST "${auth[@]}" -d @/tmp/submit_body.json \
    "$API/repos/Xposed-Modules-Repo/submission/issues" | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("html_url") or d)'
fi

# 2. 更新仓库的 SUMMARY / README（机器人建的仓库）
echo "== 更新 SUMMARY / README"
for f in SUMMARY README.md; do
  b64=$(base64 -w0 "$HERE/$f")
  sha=$(curl -sS "${auth[@]}" "$API/repos/$REPO/contents/$f" | python3 -c 'import json,sys
try: print(json.load(sys.stdin).get("sha",""))
except Exception: print("")')
  if [ -n "$sha" ]; then
    curl -sS -X PUT "${auth[@]}" "$API/repos/$REPO/contents/$f" \
      -d "{\"message\":\"update $f\",\"content\":\"$b64\",\"sha\":\"$sha\"}" >/dev/null && echo "  更新 $f"
  else
    curl -sS -X PUT "${auth[@]}" "$API/repos/$REPO/contents/$f" \
      -d "{\"message\":\"add $f\",\"content\":\"$b64\"}" >/dev/null && echo "  新建 $f"
  fi
done

# 3. 建 Release 并上传 APK（tag 格式: versionCode-versionName）
echo "== 创建 Release $TAG"
NOTES=$(python3 -c 'import sys;print(open(sys.argv[1],encoding="utf-8").read())' "$HERE/release-notes.md")
python3 - "$TAG" "$NOTES" <<'PY' > /tmp/rel.json
import json,sys
print(json.dumps({"tag_name":sys.argv[1],"name":sys.argv[1],"body":sys.argv[2]},ensure_ascii=False))
PY
REL=$(curl -sS -X POST "${auth[@]}" -d @/tmp/rel.json "$API/repos/$REPO/releases")
UP=$(echo "$REL" | python3 -c 'import json,sys
d=json.load(sys.stdin)
print(d.get("upload_url","").split("{")[0] or d)')
echo "  upload_url: $UP"
curl -sS -X POST "${auth[@]}" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @"$APK" "$UP?name=$(basename "$APK")&label=$(basename "$APK")" \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print("  资产:", d.get("name"), d.get("size"), "字节")'

echo "== 完成。仓库: https://github.com/$REPO  （模块页通常 3 个工作日内出现）"
