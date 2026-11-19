#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 APK 里的 resources.arsc 改成「不压缩 + 4 字节对齐」。

Android 11+ 且 targetSdk>=30 时，装包会检查：
  resources.arsc 必须是 STORED（不压缩）并且数据起始位置 4 字节对齐。
Debian 的 aapt 不会做这件事，所以自己重写 zip。
"""
import struct
import sys
import zlib
import zipfile

ALIGN_ME = "resources.arsc"
NEED_ALIGN = [ALIGN_ME]  # 需要 STORED + 对齐的条目


def write_zip(src, dst):
    zin = zipfile.ZipFile(src)
    out = open(dst, "wb")
    central = []
    offset = 0

    try:
        for info in zin.infolist():
            name = info.filename.encode("utf-8")
            data = zin.read(info.filename)
            raw_len = len(data)
            crc = zlib.crc32(data) & 0xFFFFFFFF
            align = info.filename in NEED_ALIGN

            if align:
                method = 0
                comp = data
            else:
                method = 8
                co = zlib.compressobj(9, zlib.DEFLATED, -15)
                comp = co.compress(data) + co.flush()

            extra = b""
            if align:
                base = offset + 30 + len(name)
                pad = (4 - (base % 4)) % 4
                if pad:
                    extra_len = pad if pad >= 4 else pad + 4
                    extra = struct.pack("<HH", 0, extra_len - 4) + b"\x00" * (extra_len - 4)
                elif False:
                    pass

            flags = 0
            header = struct.pack(
                "<IHHHHHIIIHH",
                0x04034B50,          # 本地文件头签名
                20,                  # version needed
                flags,
                method,
                info.date_time[3] * 2048 + info.date_time[4] * 32 + info.date_time[5] // 2,
                info.date_time[0] - 1980 << 9 | info.date_time[1] << 5 | info.date_time[2],
                crc,
                len(comp),
                raw_len,
                len(name),
                len(extra),
            )
            out.write(header)
            out.write(name)
            out.write(extra)
            out.write(comp)
            central.append((name, method, crc, len(comp), raw_len, offset, info))

            offset += 30 + len(name) + len(extra) + len(comp)

        cd_start = offset
        for name, method, crc, csize, usize, lho, info in central:
            out.write(struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50,          # 中央目录签名
                20,                  # version made by
                20,                  # version needed
                0,                   # flags
                method,
                info.date_time[3] * 2048 + info.date_time[4] * 32 + info.date_time[5] // 2,
                info.date_time[0] - 1980 << 9 | info.date_time[1] << 5 | info.date_time[2],
                crc,
                csize,
                usize,
                len(name),
                0,                   # extra len
                0,                   # comment len
                0,                   # disk start
                0,                   # internal attr
                0,                   # external attr
                lho,
            ))
            out.write(name)
        cd_size = out.tell() - cd_start
        out.write(struct.pack(
            "<IHHHHIIH",
            0x06054B50,
            0, 0,
            len(central), len(central),
            cd_size,
            cd_start,
            0,
        ))
    finally:
        out.close()
        zin.close()


def check(path):
    z = zipfile.ZipFile(path)
    ok = True
    for i in z.infolist():
        if i.filename in NEED_ALIGN:
            # 数据起始 = 本地头偏移 + 30 + 文件名 + extra
            hdr = z.fp.read(30) if False else None
        if i.filename == ALIGN_ME:
            with open(path, "rb") as f:
                f.seek(i.header_offset)
                h = f.read(30)
                nlen, elen = struct.unpack("<HH", h[26:30])
                data_off = i.header_offset + 30 + nlen + elen
            print("resources.arsc: method=%d offset=%d aligned=%s"
                  % (i.compress_type, data_off, data_off % 4 == 0))
            ok = ok and i.compress_type == 0 and data_off % 4 == 0
    return ok


if __name__ == "__main__":
    if len(sys.argv) < 3:
        print("usage: align_apk.py in.apk out.apk")
        sys.exit(2)
    write_zip(sys.argv[1], sys.argv[2])
    sys.exit(0 if check(sys.argv[2]) else 1)
