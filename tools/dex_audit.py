#!/usr/bin/env python3
"""对比两个 APK 的 dex 字符串表 / 类定义，检查功能有没有被删。
用法: python3 tools/dex_audit.py OLD.apk NEW.apk
"""
import sys, zipfile, struct

def uleb(b, o):
    r = 0; s = 0
    while True:
        x = b[o]; o += 1
        r |= (x & 0x7f) << s
        if not x & 0x80: return r, o
        s += 7

def strings(d):
    n, off = struct.unpack_from('<II', d, 0x38)
    out = []
    for i in range(n):
        so, = struct.unpack_from('<I', d, off + 4 * i)
        _, p = uleb(d, so)
        e = d.index(b'\x00', p)
        out.append(d[p:e].decode('utf-8', 'replace'))
    return out

def classes(d):
    n, off = struct.unpack_from('<II', d, 0x60)
    si = None
    names = []
    s = strings(d)
    for i in range(n):
        cidx, = struct.unpack_from('<I', d, off + 32 * i)
        names.append(s[cidx])
    return names

def load(p):
    z = zipfile.ZipFile(p); d = z.read('classes.dex')
    return d, set(strings(d)), set(classes(d))

if __name__ == '__main__':
    a, b = sys.argv[1], sys.argv[2]
    da, sa, ca = load(a)
    db, sb, cb = load(b)
    print(f"OLD {a}: dex={len(da)}B strings={len(sa)} classes={len(ca)}")
    print(f"NEW {b}: dex={len(db)}B strings={len(sb)} classes={len(cb)}")
    gone_c = sorted(ca - cb)
    new_c = sorted(cb - ca)
    print(f"\n-- 消失的类 {len(gone_c)}")
    for c in gone_c: print("   ", c)
    print(f"-- 新增的类 {len(new_c)}")
    for c in new_c: print("   ", c)
    gone_s = sorted(sa - sb)
    new_s = sorted(sb - sa)
    print(f"\n-- 消失的字符串 {len(gone_s)}")
    for s in gone_s: print("   ", s)
    print(f"-- 新增的字符串 {len(new_s)}")
    for s in new_s: print("   ", s)
