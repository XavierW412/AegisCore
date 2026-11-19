#!/usr/bin/env python3
"""用 build/mapping.txt 把反编译出来的小写类名/成员名换回原名。

用法：
    python3 tools/deobf.py <反编译输出目录> [mapping.txt]

反编译推荐：
    bash /tmp/jadx/bin/jadx -d out build/AegisCore-signed.apk

只改标识符，不动结构。mapping.txt 丢了就还原不出来，所以它是私钥。
"""
import re
import sys
from pathlib import Path

if len(sys.argv) < 2:
    sys.exit(__doc__)
root = Path(sys.argv[1])
mapping_path = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(__file__).resolve().parent.parent / "build" / "mapping.txt"

pairs = {}
cls_of = {}  # 混淆短名 -> 原类全名


def short_by_orig(orig):
    return orig.rsplit(".", 1)[-1]


with mapping_path.open(encoding="utf-8") as f:
    for line in f:
        line = line.rstrip("\n")
        m = re.match(r"^(\S+) -> (\S+):$", line)
        if m:
            orig, obf = m.group(1), m.group(2)
            pairs[obf] = orig
            if "/" not in obf:  # 同包，短名替换
                pairs[short_by_orig(obf)] = short_by_orig(orig)
            continue
        m = re.match(r"^    (\S+) (\S+)\((.*)\) -> (\S+)$", line)
        if m:
            pairs[m.group(4)] = m.group(2)
            continue
        m = re.match(r"^    (\S+) (\S+) -> (\S+)$", line)
        if m:
            pairs[m.group(3)] = m.group(2)

# 长的先替换，避免 a0 被 a 抢先
keys = sorted((k for k in pairs if k and k != pairs[k]), key=len, reverse=True)
pat = re.compile(r"\b(" + "|".join(re.escape(k) for k in keys) + r")\b")

changed = 0
for p in root.rglob("*.java"):
    src = p.read_text(encoding="utf-8", errors="replace")
    out = pat.sub(lambda mm: pairs[mm.group(1)], src)
    if out != src:
        p.write_text(out, encoding="utf-8")
        changed += 1
print("已还原 %d 个文件（mapping: %s）" % (changed, mapping_path))
print("注意：方法体里的行内注释 /* renamed from: x */ 会保留，那是原始对照。")
