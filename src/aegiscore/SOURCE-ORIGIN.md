# 源码来源（重要，别自己骗自己）

本目录 `src/` **不是手写原稿**，是从 5.x 的 APK 用 jadx 反编译回来、再人工改的版本。

## 证据
- 20 个 .java 里有 19 个带 `/* loaded from: classes.dex */` 头注释
- 匿名类带 `// from class: com.dsh.aegiscore.SystemHooks.3` 之类的原始类编号
- `src/com/dsh/aegiscore/AudioHooks.java` 有 5 处 `/* JADX WARN: Code restructure failed ... */`（都在 `firstOf(int, boolean)` 前后）
- 变量名被还原成 `f` / `f2` / `i` / `str2` 这类，是 jadx 的典型产物

## 真正的原稿在哪
`/root/workspace/aegiscore-module`：18 个 .java，0 处反编译标记，但版本只到 **1.1.3**
（`android:versionCode="113"` / `versionName="1.1.3"`）。
5.x 才有的能力——`strategy_pin`、`replaceBtScoStreamWithVoiceCall`、
`setCommunicationDevice` 拦截的后续改动、`mirrorVolume` 音量联动——这一版里都没有。

## 反编译风险审计（2026-11-14）
| 检查项 | 结果 |
|---|---|
| `JADX WARN: code lost` | 仅 AudioHooks 5 处，人工核对 `firstOf()` 的 try/finally + ThreadLocal 逻辑完整等价 |
| switch fallthrough / `// fallthrough` | 0 |
| `Objects.requireNonNull` 误插 | 0 |
| 标签 goto 死循环 | 0（命中只是注释里的文字） |
| `(ClassLoader) null` 强转 | 1 处，`XposedHelpers.findClass(str, (ClassLoader) null)`，语义正确 |

结论：这份反编译代码能编、能跑（5.7 / 5.8 在手机上实测有效），但**可读性和可维护性差**，
改逻辑时容易踩到 jadx 的奇怪写法。

## 2026-11-14 晚：已做的修复（5.8.1）
- 清掉所有 jadx 标记注释（`loaded from: classes.dex`、`from class:`、`JADX INFO/WARN`），20 个文件
- `AudioHooks.firstOf(int, boolean)` 整段重写：`armed` 门闩 + try/finally 恢复 ThreadLocal，去掉 5 处 `code lost`
- 补回被我误删的两个工具入口：「立即启动接管」（清熔断，发 `cmd=on-<ts>`）、「查音频符号（免重启）」，收进「更多自检」二级菜单
- 验证手段：`tools/dex_classes.py A.apk B.apk --named-only`（按类比方法签名）、`tools/dex_audit.py`（字符串表比对）
- 5.7 → 5.8.1 的差异只剩：`SelfTestActivity` 多了 `showConfTools` / `showMoreChecks`、`SystemHooks.mirrorVolume(Object, boolean)` 变成 `(Object, boolean, int)`；其余 132 个具名类方法集合完全一致

## 以后怎么收拾
1. 低风险：删标记注释、`f`/`i` 改回可读名、每个文件顶部写用途 —— 不动逻辑，改完重新编。
2. 中风险：把 `Cfg` / `HLog` / `HookState` / `XposedHelpersCompat` / `R` 这几个小文件，用 1.1.3 的手写版当底重新对齐。
3. 高风险：整份从 1.1.3 手写版重写 5.x —— 不推荐，除非要大改架构。
