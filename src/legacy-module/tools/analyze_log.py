#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""护航音轨日志分析器（姐姐用）。

用法:
    python3 tools/analyze_log.py                # 默认读 /sdcard/Download/DSH-Go/hdaudio.log
    python3 tools/analyze_log.py 路径            # 指定日志
    python3 tools/analyze_log.py 路径 --tail 200 # 只看最后 200 行

输出：一句话结论 + 关键计数 + 下一步建议。
"""
import os
import re
import sys
from collections import Counter, OrderedDict

DEFAULT = "/sdcard/Download/DSH-Go/hdaudio.log"
DIRS = ["/sdcard/Download/DSH-Go", "/storage/emulated/0/Download/DSH-Go", "/sdcard/Download"]

CONFETTI = {
    "attach": re.compile(r"====== attach"),
    "hook_ok": re.compile(r"钩子成功 (\d+) 个"),
    "new_rec": re.compile(r"new AudioRecord"),
    "new_track": re.compile(r"new AudioTrack"),
    "set_mode": re.compile(r"setMode\((\d+)\)"),
    "block_sco": re.compile(r"拦 (startBluetoothSco|startBluetoothScoOn|stopBluetoothSco|stopBluetoothScoOn|setBluetoothScoOn)"),
    "block_dev": re.compile(r"setCommunicationDevice -> "),
    "comm_blocked": re.compile(r"\^ 拦下"),
    "mic": re.compile(r"\^ (音源|换成机身麦)"),
    "track": re.compile(r"usage \d+ -> MEDIA|streamType VOICE_CALL -> MUSIC"),
    "devices": re.compile(r"设备表藏掉"),
    "err": re.compile(r"钩子异常|失败"),
    "dev": re.compile(r"设备 id="),
}


def find_log(arg):
    if arg and os.path.isfile(arg):
        return arg
    if os.path.isfile(DEFAULT):
        return DEFAULT
    for d in DIRS:
        p = os.path.join(d, "hdaudio.log")
        if os.path.isfile(p):
            return p
    return None


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    tail = 0
    if "--tail" in sys.argv:
        i = sys.argv.index("--tail")
        if i + 1 < len(sys.argv):
            try:
                tail = int(sys.argv[i + 1])
            except ValueError:
                tail = 0
    path = find_log(args[0] if args else None)
    if not path:
        print("没找到日志文件。可能原因：")
        print("  1) 模块没装/没在 LSPosed 里勾上微信；")
        print("  2) 微信没有文件权限，本 App 也没授权「所有文件访问」；")
        print("  3) 日志开关 log_file=0。")
        return 2

    with open(path, "r", encoding="utf-8", errors="replace") as f:
        lines = f.read().splitlines()
    if tail > 0:
        lines = lines[-tail:]

    c = Counter()
    procs = OrderedDict()
    attach_lines = []
    err_lines = []
    dev_lines = []
    for ln in lines:
        for k, rx in CONFETTI.items():
            if k == "hook_ok":
                m = rx.search(ln)
                if m:
                    c["hook_ok"] = max(c["hook_ok"], int(m.group(1)))
                continue
            if k == "set_mode":
                m = rx.search(ln)
                if m:
                    c["set_mode"] += 1
                    c["mode_" + m.group(1)] += 1
                continue
            if rx.search(ln):
                c[k] += 1
        if CONFETTI["attach"].search(ln):
            attach_lines.append(ln)
            m = re.search(r"attach ([\w.]+)", ln)
            if m:
                procs[m.group(1)] = procs.get(m.group(1), 0) + 1
        if CONFETTI["err"].search(ln):
            err_lines.append(ln)
        if CONFETTI["dev"].search(ln):
            dev_lines.append(ln)

    print("日志: %s  (%d 行)" % (path, len(lines)))
    print("-" * 46)
    print("注入进程: %s" % (", ".join("%s×%d" % (k, v) for k, v in procs.items()) or "无"))
    print("钩子装上了: %s 个" % (c["hook_ok"] or "?"))
    print("新建录音对象: %d   新建播放对象: %d" % (c["new_rec"], c["new_track"]))
    print("setMode 调用: IN_COMMUNICATION×%d / NORMAL×%d / 其他×%d"
          % (c["mode_3"], c["mode_0"], c["set_mode"] - c["mode_3"] - c["mode_0"]))
    print("拦 SCO: %d   拦通信设备: %d   麦克风改写: %d   音轨改写: %d   设备表: %d"
          % (c["block_sco"], c["comm_blocked"], c["mic"], c["track"], c["devices"]))
    if c["err"]:
        print("异常/失败行: %d（下面列前 10 条）" % c["err"])
        for ln in err_lines[:10]:
            print("   ! " + ln)

    print("-" * 46)
    verdict = []
    tencent = [k for k in procs if k.startswith(("com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim"))]
    if not procs:
        verdict.append("没有任何进程被注入 → 模块没装好，或 LSPosed 作用域没勾微信/QQ。")
    elif not tencent:
        verdict.append("只注入了别的小程序（%s），微信/QQ 还没被注入 → LSPosed 作用域里勾上微信、QQ，然后强制停止微信再打开。" % ", ".join(procs))
    if procs and not c["hook_ok"]:
        verdict.append("注入了但没看到钩子报告 → 版本对不上（旧包），重新装 v0.2。")
    if tencent and c["hook_ok"] and c["new_rec"] == 0 and c["new_track"] == 0:
        verdict.append("注入了、钩子也在，但通话时没有 AudioRecord/AudioTrack 构造 → 微信 VoIP 很可能走 native(OpenSL)，Java 层拦不到；下一步要加 native 钩或系统侧钩。")
    if c["new_rec"] and c["mic"] == 0:
        verdict.append("有 AudioRecord 但没改写音源 → 检查 force_mic 开关、以及当时是否连着蓝牙耳机（only_a2dp=1 时没耳机就完全放行）。")
    if tencent and c["block_sco"] and not c["new_track"]:
        verdict.append("SCO 拦住了但没看到播放侧改写 → 说明只保住了音频路由，检查 voice_to_media。")
    if not verdict:
        verdict.append("看起来正常：注入、钩子、拦截都有记录。")
    for v in verdict:
        print("→ " + v)

    if dev_lines:
        print("-" * 46)
        print("设备表样本（最后 5 条）:")
        for ln in dev_lines[-5:]:
            print("   " + ln)
    return 0


if __name__ == "__main__":
    sys.exit(main())
