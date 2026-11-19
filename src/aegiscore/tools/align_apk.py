#!/usr/bin/env python3
# 把 resources.arsc 写成 STORED，并用 zip extra field 把它对齐到 4 字节
import sys, zlib, struct, zipfile

EXTRA_ID = 0x0000

def put(out, name_b, method, data):
    crc = zlib.crc32(data) & 0xFFFFFFFF
    if method == 0:
        comp = data
        size = len(data)
    else:
        co = zlib.compressobj(9, zlib.DEFLATED, -15)
        comp = co.compress(data) + co.flush()
        size = len(comp)
    offset = out.tell()
    extra = b''
    if name_b == b'resources.arsc':
        need = (-(offset + 30 + len(name_b) + 4)) % 4
        extra = struct.pack('<HH', EXTRA_ID, need) + b'\x00' * need
    flags = 0 if name_b == b'resources.arsc' else 0x0800  # 0x0800 = UTF-8 name
    out.write(struct.pack('<IHHHHHIIIHH', 0x04034b50, 20, flags, method, 0, 0, crc, size, len(data), len(name_b), len(extra)))
    out.write(name_b)
    out.write(extra)
    out.write(comp)
    return (name_b, method, crc, size, len(data), offset, len(extra))

def main(src, dst):
    zin = zipfile.ZipFile(src)
    out = open(dst, 'wb')
    recs = []
    for info in zin.infolist():
        if info.is_dir():
            continue
        data = zin.read(info.filename)
        name_b = info.filename.encode('utf-8')
        method = 0 if name_b == b'resources.arsc' else (info.compress_type if info.compress_type in (0, 8) else 8)
        recs.append(put(out, name_b, method, data))
    cd_off = out.tell()
    for name_b, method, crc, size, usize, offset, extralen in recs:
        flags = 0 if name_b == b'resources.arsc' else 0x0800
        out.write(struct.pack('<IHHHHHHIIIHHHHHII', 0x02014b50, 20, 20, flags, method, 0, 0, crc, size, usize, len(name_b), extralen, 0, 0, 0, 0, offset))
        out.write(name_b)
        out.write(b'\x00' * extralen)
    cd_size = out.tell() - cd_off
    out.write(struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, len(recs), len(recs), cd_size, cd_off, 0))
    out.close()
    zinc = zipfile.ZipFile(dst)
    for info in zinc.infolist():
        if info.filename == 'resources.arsc':
            print('resources.arsc: method=%d offset=%d aligned=%s' % (info.compress_type, info.header_offset + 30 + len(info.filename) + len(info.extra), (info.header_offset + 30 + len(info.filename) + len(info.extra)) % 4 == 0))

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
