# 护航音轨 v0.4.1（HDAudio）

让微信 / QQ 通话时**不把蓝牙耳机切成通话模式**（HFP/SCO），音乐和视频继续走蓝牙高清（A2DP）；
通话收音改用**手机机身麦克风**——也就是"游戏里开麦、声音还在耳机"的效果。

真我 GT7 / ColorOS 17 / 临时 root 可用：模块只装用户区，不改 /system。

## 装法

1. 装 `HDAudio-v0.4.1.apk`。
2. LSPosed → 模块 → 勾上「护航音轨」→ 作用域里会看到**推荐作用域**（微信 / QQ / TIM / 护航音轨自己），一键全选就好。
3. 强制停止微信 / QQ（或重启手机），再打开。
4. 打开「护航音轨」App，点 **一键准备（杀微信/QQ → 重开 → 检查）**，它会自己杀进程、重新拉起、再检查有没有注入。
5. 还有这些按钮：
   - 点 **授予文件权限** → 允许「所有文件访问」（Android 11+ 写日志需要）。
   - 看「各进程状态」：微信、QQ 各自有一行「活着 ✓」说明注入成功；本 App 那行也会写一份。
   - 点 **跑一遍拦截测试**，看到「钩子生效 ✓」说明钩子真的在拦。
   - 点 **导出诊断报告**，生成 `hdaudio_report.txt`。

> 顺序建议：先勾作用域，再授权文件权限。微信自己大概率有文件权限，没有的话就靠本 App 转交写日志。

## 日志

- 日志：`/sdcard/Download/DSH-Go/hdaudio.log`（超过 512KB 自动改名 .old）
- 报告：`/sdcard/Download/DSH-Go/hdaudio_report.txt`
- 蓝牙探测：自检界面会显示「蓝牙：A2DP已连接(OPPO Enco Free4 #6022) SCO关」这样的行
- 各进程状态：`/sdcard/Download/DSH-Go/hdaudio_state_<进程名>.txt`（模块每 3 秒心跳一次）
- 配置：`/sdcard/Download/DSH-Go/hdaudio.conf`（改完几秒内生效，不用重启）

出问题就把 `.log` 和 `.txt` 一起发给姐姐，我能直接看：

```bash
python3 /root/workspace/hdaudio-module/tools/analyze_log.py
```

## 配置项（1 开 0 关）

| 键 | 默认 | 作用 |
|---|---|---|
| block_sco | 1 | 拦截 App 主动切蓝牙通话（SCO/HFP） |
| block_comm_device | 1 | 拦截把蓝牙耳机设成"通信用设备" |
| hide_sco_devices | 0 | 枚举设备时藏掉蓝牙通话设备（默认关：藏了有些 App 会以为没耳机） |
| force_mic | 1 | 录音钉到机身麦克风 |
| voice_to_media | 1 | 通话音轨改成媒体用途，留在 A2DP |
| keep_mode_normal | 0 | 连 setMode(IN_COMMUNICATION) 也改写（谨慎，可能让某些 App 录音异常） |
| only_a2dp | 1 | 只在连着蓝牙耳机时才动手，没耳机完全放行 |
| log_file | 1 | 写日志 |

## 已知边界

A2DP 本身**不能回传麦克风**，所以通话时一定是"耳机听 + 手机麦说"。
如果日志里只有注入记录、没有 AudioRecord/AudioTrack 构造，说明微信的 VoIP 走 native（OpenSL），
Java 层拦不到，需要下一步做 native 钩或系统侧钩。
