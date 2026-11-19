# 手写原稿 1.1.3（src/legacy-module）编译缺口

**结论：1.1.3 是中途快照，不是可构建的完整原稿。** 调用点写好了、被调用的实现还没落地（或复制粘贴留了重复声明）。所以它编不过不是构建链的问题，补工具链也编不过。

整理时修的：`DiagReport.java` 里一段字符串用了裸换行（不是 `\n`），已改成正常拼接，并把原本的 `%s/%d` 占位符填成真值（`Build.VERSION.*`、微信/QQ versionName）。修完错误从 10 条降到 19 条——说明后面还有一层缺口，与换行无关。

## 缺口清单（javac 实测，19 条 / 7 个文件）

### 一、同一作用域里重复声明（复制粘贴残留，纯删除即可）

| 文件:行 | 问题 |
|---|---|
| `Cfg.java:83` | `private static String sLastText` 声明了两次 |
| `SetupRunner.java:122` | `static void mirrorConf()` 定义了两次 |
| `SelfTestActivity.java:795` | `buildPanels()` 里 `StringBuilder sb` 重复声明 |

### 二、被调用但没有实现的方法

| 调用点 | 缺的符号 | 主线 7.9 里有对应实现 |
|---|---|---|
| `Cfg.java:51 / 56 / 106 / 111` | `readText(File)`、`apply(String)` | 有 |
| `AegisTile.java:17,30`、`SelfTestActivity.java:299,318` | `Cfg.readGameMode()` | 有 |
| `SelfTestActivity.java:1289` | `Cfg.readConfForApp()` | 有 |
| `SelfTestActivity.java:1292` | `Cfg.flagOf(String,String,boolean)` | 有 |
| `SelfTestActivity.java:143,1492` | `BtState.setAudioManager(AudioManager)` | 有 |
| `SystemHooks.java:82` | `PKGS` 常量/字段 | 有 |

### 三、整类缺失

| 调用点 | 缺的类 |
|---|---|
| `SelfTestActivity.java:1057` | `DiagBundle`（主线 7.9 有，1.1.3 没有） |

### 四、依赖侧

| 文件:行 | 问题 |
|---|---|
| `XposedHelpersCompat.java:3,14` | `de.robv.android.xposed.AndroidAppHelper` 在当前 xposed stub jar 里不存在 |

最后这条和源码无关，是 stub jar 的精简程度问题，主线不用这个类所以一直没暴露。

## 为什么没有强行补齐

要把 `readGameMode / readConfForApp / flagOf / setAudioManager / readText / apply / DiagBundle / PKGS` 全部补齐，最省事的做法是从主线 7.9 抄同名实现——但那样得到的就不是 1.1.3 了，而是"1.1.3 骨架 + 7.9 内脏"的混血。它会失去作为**历史参照物**的价值，而且谁也不知道 1.1.3 当时想怎么写这几个函数。

所以现状保持：**保留为历史原稿，标注不可构建。** 真要一份能跑的对照版本，另开 `src/legacy-module-fixed/` 副本去补，不污染原件。

## 三份源码的真实关系

| 目录 | 版本 | 来源 | 能否构建 |
|---|---|---|---|
| `src/legacy-module` | 1.1.3 (113) | **人手写**，中途快照 | ✗ 缺 19 处 |
| `src/baseline-157` | 1.5.7 (157) | APK 反编译 + 人工加固 | ✓ 含 R8 加固链 |
| `src/aegiscore` | 7.9 (7900) | 5.x 反编译稿 + 人工清理 | ✓ 重编与成品逐字节一致 |

手写原稿只有一份，就是 1.1.3；1.5.7 之后全部源自反编译。
