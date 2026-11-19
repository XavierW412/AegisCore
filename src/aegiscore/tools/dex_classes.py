#!/usr/bin/env python3
"""按类导出方法签名集合，用于比对两个 dex 有没有丢方法。
用法: python3 tools/dex_classes.py A.apk B.apk [--named-only]
"""
import sys, zipfile, struct

def uleb(b, o):
    r = 0; s = 0
    while True:
        x = b[o]; o += 1; r |= (x & 0x7f) << s
        if not x & 0x80: return r, o
        s += 7

def load(p):
    d = zipfile.ZipFile(p).read('classes.dex')
    n, off = struct.unpack_from('<II', d, 0x38)
    ss = []
    for i in range(n):
        so, = struct.unpack_from('<I', d, off + 4 * i)
        _, q = uleb(d, so); e = d.index(b'\x00', q)
        ss.append(d[q:e].decode('utf-8', 'replace'))
    tn, toff = struct.unpack_from('<II', d, 0x40)
    ty = [ss[struct.unpack_from('<I', d, toff + 4 * i)[0]] for i in range(tn)]
    pn, poff = struct.unpack_from('<II', d, 0x48)
    protos = []
    for i in range(pn):
        si, ri, pi = struct.unpack_from('<III', d, poff + 12 * i)
        params = []
        if pi:
            sz, = struct.unpack_from('<I', d, pi)
            params = [ty[struct.unpack_from('<H', d, pi + 4 + 2 * k)[0]] for k in range(sz)]
        protos.append(ty[ri] + '(' + ''.join(params) + ')')
    mn, moff = struct.unpack_from('<II', d, 0x58)
    meth = []
    for i in range(mn):
        ci, pi, ni = struct.unpack_from('<HHI', d, moff + 8 * i)
        meth.append((ty[ci], protos[pi], ss[ni]))
    cn, coff = struct.unpack_from('<II', d, 0x60)
    out = {}
    for i in range(cn):
        ci = struct.unpack_from('<I', d, coff + 32 * i)[0]
        cdata, = struct.unpack_from('<I', d, coff + 32 * i + 24)
        name = ty[ci]
        s = set()
        if cdata:
            o = cdata
            sf, o = uleb(d, o); inf, o = uleb(d, o)
            dm, o = uleb(d, o); vm, o = uleb(d, o)
            for _ in range(sf): _, o = uleb(d, o); _, o = uleb(d, o)
            for _ in range(inf): _, o = uleb(d, o); _, o = uleb(d, o)
            for kind, cnt in (('D', dm), ('V', vm)):
                idx = 0
                for _ in range(cnt):
                    diff, o = uleb(d, o); idx += diff
                    _, o = uleb(d, o)
                    _, o = uleb(d, o)
                    s.add((kind, meth[idx]))
        out[name] = s
    return out

def main():
    a = load(sys.argv[1]); b = load(sys.argv[2])
    named_only = '--named-only' in sys.argv
    print(f"类数 {len(a)} / {len(b)}")
    only_a = sorted(k for k in set(a) - set(b) if not (named_only and '$' in k))
    only_b = sorted(k for k in set(b) - set(a) if not (named_only and '$' in k))
    if only_a: print("\n只在 A 的类:", *only_a, sep="\n  ")
    if only_b: print("\n只在 B 的类:", *only_b, sep="\n  ")
    for k in sorted(set(a) & set(b)):
        if named_only and '$' in k: continue
        ga = {m[1] for m in a[k]}; gb = {m[1] for m in b[k]}
        if ga != gb:
            print(f"\n{k}  (方法 {len(ga)} -> {len(gb)})")
            for m in sorted(ga - gb): print("   -", m[2], m[1])
            for m in sorted(gb - ga): print("   +", m[2], m[1])

if __name__ == '__main__':
    main()
