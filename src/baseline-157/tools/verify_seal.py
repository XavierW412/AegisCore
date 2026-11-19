#!/usr/bin/env python3
"""校验打出来的 APK：assets/aegis_seal 必须等于包内 classes.dex 的 SHA-256。

拆包重打包时最容易出的就是「seal 与 dex 不同步」，先在这里挡住。
没有 seal（明文构建）时跳过。
"""
import hashlib
import sys
import zipfile

apk = sys.argv[1]
with zipfile.ZipFile(apk) as z:
    names = set(z.namelist())
    if "assets/aegis_seal" not in names:
        print("seal: (无，明文构建)")
        sys.exit(0)
    if "classes.dex" not in names:
        sys.exit("seal 存在但包内没有 classes.dex")
    expect = z.read("assets/aegis_seal").decode().strip()
    actual = hashlib.sha256(z.read("classes.dex")).hexdigest()

if expect != actual:
    sys.exit("SEAL 不符 expected=%s actual=%s" % (expect, actual))
print("seal: OK %s" % actual)
