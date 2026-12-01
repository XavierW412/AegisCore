# AegisCore（护航音轨）

让微信 / QQ / 腾讯会议 语音、视频通话时**不把蓝牙耳机切成通话模式**（HFP/SCO），耳机继续留在高清媒体路（A2DP / LHDC / LDAC），收音走**机身麦克风**——就是「游戏里开麦、耳机里还是立体声」的效果。

一个 LSPosed / Xposed 模块，主要在**系统层**拦截音频路由切换；App 层钩子作为可选补充。

- 只装用户区，不改 `/system` 只读分区
- 需要 Android 11+（minSdk 26 起可装，实际验证在 Android 11–17）、Xposed API 93+
- 主要在 realme GT7 / ColorOS 17 上验证；类 AOSP / ColorOS / realme UI 反馈较好，其他 ROM 需自行确认
- 不收集、不上传任何数据，日志只写本机

## 它做什么

| 层 | 要勾的作用域 | 管什么 |
|---|---|---|
| 系统层 | 系统框架（`android`） | 拦 App 把整机切进通话模式（`setMode(MODE_IN_COMMUNICATION)`）、拦 `startBluetoothSco` / `setBluetoothScoOn`、拦 `setCommunicationDevice` / `setCommunicationRouteForClient` 把蓝牙钉成通话设备、看门狗把被顶回来的通话模式拉回普通 |
| App 层 | 对应 App（可选） | 录音音源改机身麦、播放用途改媒体、设备表藏掉经典 SCO |

微信 / QQ / 腾讯会议 的语音引擎走 native，App 层那三项对它们本来就不起作用；勾了只多一分被环境检测的面。**默认只推荐勾「系统框架」+「AegisCore」自己**。

## 主要特性

- **只拦经典 SCO（type=7）**：不碰 LE Audio 的 `BLE_HEADSET(26)` / `BLE_SPEAKER(27)`，LC3 本来就是双向高清
- **假装成功**：拦下设备类请求时回 `true`，不让 App 以为自己没占到耳机而转头外放
- **通话模式拉回**：App 把整机切成通话模式后，看门狗拉回 `MODE_NORMAL`，媒体流不断
- **收音可选**：强制机身麦克风（`force_mic`）、播放用途改媒体（`voice_to_media`）
- **允许外放开关**：想主动免提就打开，尊重用户选择
- **音量不再跳**：通话中不做 16 档量化，挂断也不回写媒体音量（7.8 起）
- **真电话放行**：`mode=2` 的真电话一律不干预，避免接电话没声音
- **日志与诊断**：App 内可看拦截计数、设备状态、生成诊断报告

## 安装

1. 安装 APK（[官方模块仓库](https://github.com/Xposed-Modules-Repo/io.github.asdling246085_sudo.aegiscore)下载，或自己构建）。
2. LSPosed → 模块 → 启用 **AegisCore**。
3. 作用域只勾两项：`系统框架`、`AegisCore`。
4. 打开 AegisCore → 说明页 → 授予「所有文件访问」（Android 11+ 写日志/配置镜像需要）。
5. 重启手机，让系统框架钩子重新加载。

## 从源码构建

只用 `aapt2` + `javac` + `d8` + `apksigner` 的裸工具链，不依赖 Gradle / Android Studio。

```bash
# 一次性准备工具链（Debian/Ubuntu，需要联网）
bash tools/install-toolchain.sh          # 装 JDK17、aapt2/apksigner/zipalign、android.jar、xposed-stub
. tools/env.sh                           # 导出 SDK / JAVA_HOME / AJAR / D8 等变量

# 构建主线
cd src/aegiscore && bash build.sh
# 产物: build/AegisCore-signed.apk
```

`tools/env.sh` 支持用环境变量覆盖默认路径（`SDK`、`JAVA_HOME`、`AJAR`、`D8`、`APKSIGNER`），换机器时改这几项即可。

**签名**：本仓库不含作者的签名密钥。首次构建时 `build.sh` 会自动生成一把自用 `aegis.keystore`（口令 `android`）——它签出来的包**无法覆盖升级**官方发布版，需要先卸载官方包。想用自己的密钥，把 `aegis.keystore` 换成你的即可。

## 目录结构

```
src/
  aegiscore/        主线源码（7.x，当前发布版 7.9.1 / versionCode 7901）
  baseline-157/     1.5.7 基线（含 Integrity 自检 + R8 加固链）
  legacy-module/    1.1.3 手写原稿（历史快照，缺后续类型，编译不通过）
  zygisk/           Zygisk 原生探针（需 NDK 交叉编译）
  ainject/          App 进程注入辅助（需 NDK）
  hdaudio/          独立的高清音频实验分支（历史快照）
tools/              构建、对齐、签名校验、dex 审计、日志分析脚本
docs/               构建说明、版本对照、更新说明、编译缺口记录
```

主线 Java 包名为 `com.dsh.aegiscore`；上架 LSPosed 官方仓库的那份使用 `io.github.asdling246085_sudo.aegiscore`（仓库规则要求 `io.github.<用户名>` 前缀），由 `tools/build-lsposed-variant.sh` 只替换应用 ID 生成，代码完全一致。

## 关键实现位置

| 文件 | 作用 |
|---|---|
| `src/aegiscore/src/com/dsh/aegiscore/HookMain.java` | 模块入口、目标进程判定、按配置决定是否注入 |
| `AudioHooks.java` | App 层钩子：录音音源、播放用途、设备枚举过滤 |
| `SystemHooks.java` | 系统层钩子：`setMode` / SCO 请求 / 通信设备 / 通话看门狗 |
| `AudioPolicy.java` | 纯函数策略：哪些 SCO 请求要拦、哪些通信设备要拦 |
| `BtState.java` | 蓝牙与音频设备状态缓存（2 秒 tick） |
| `Cfg.java` / `SelfTestActivity.java` | 配置读写与自检界面 |

## 常见问题

**Q：装上没反应？**
先看作用域是否勾了「系统框架」；再看 App 内日志有没有「拦住 … 的 SCO 请求」。没有说明钩子没进 system_server，检查 LSPosed 是否正常、模块是否启用、有没有重启。

**Q：微信视频通话还是外放 / 切窄带？**
先确认开关（拦通信设备、允许外放）。7.9.1 修了视频路径的外放请求与通信设备列表处理；仍异常请附诊断报告、ROM 版本、微信版本、耳机型号。

**Q：普通电话接不到声音？**
真电话已放行；若仍异常，先关模块确认，再反馈。

**Q：和别的音频模块冲突吗？**
会。同时装其他改音频路由的模块（音量管理、音效增强、通话录音类）可能互相顶，建议只留一个。

## 许可

[MIT](LICENSE)。

模块修改系统音频路由，属于侵入性操作，请自行评估风险。出现异常先关模块再排查。

## 相关

- 发布与更新：[LSPosed 模块仓库](https://github.com/Xposed-Modules-Repo/io.github.asdling246085_sudo.aegiscore)
- 问题反馈：本仓库 Issues
