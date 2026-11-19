# AegisCore Native — 设计（v1 待实现，探测版 v0.1 已就位）

## 目标（唯一）
通话时那条播放流仍然走 A2DP，但让它**记在"通话"音量名下**：
音量条/音量键只调通话，游戏与音乐走媒体条，两条互不影响；不改变音量数值、不改变音质。

## 两层分工
| 层 | 载体 | 管什么 |
| --- | --- | --- |
| Java | LSPosed（system_server + 本 App） | 不进通话模式、不开 SCO、不钉听筒/蓝牙通话设备、焦点让路、日志与界面 |
| Native | Zygisk（system_server） | 属性→流的映射：usage=VOICE_COMMUNICATION 的流记成 STREAM_VOICE_CALL |

两层互不依赖：Java 关掉时 native 仍只改"归属"，不会让声音变糊；native 关掉时 Java 照旧保持 A2DP。

## v0.1 探测版（已写）
- 只读：`/proc/self/maps` 找 `libaudiopolicy*` / `libaudioflinger*` 等，逐个 mmap 读 `.dynsym`，输出命中符号。
- 不 dlopen、不 hook、不写系统分区；结果写 `/data/adb/aegiscore-native/probe.txt`，开机 45 秒后由 `service.sh` 拷到 `/sdcard/Download/DSH-Go/aegiscore_probe.txt`。
- 自保护：`boots` 计数 > 5 直接跳过（防连环崩）。

## v1 正式版设计（等探测结果再定符号）
1. 符号解析：`dlopen(path, RTLD_NOW|RTLD_NOLOAD)` 已加载库 → `dlsym` 候选名：
   - `_ZN18AudioPolicyManager21getStreamForAttributesERK18audio_attributes_t`
   - `getOutputForAttr` 家族（含 mangled 变体）
   - 兜底：`pltHookRegister` 按符号名在已加载库上做 PLT hook。
2. 改写策略（最小改动）：
   - 只对 `usage == AUDIO_USAGE_VOICE_COMMUNICATION(2)` 生效；
   - 只对白名单 uid（微信/QQ/TIM/抖音/快手 + `apps_on` 自定义）生效；
   - 返回值改成 `AUDIO_STREAM_VOICE_CALL(0)`；其它一律原样返回。
3. 开关：`/data/adb/aegiscore-native/enable`（存在才生效，默认不存在＝不生效），删除后下次开机即停。
4. 熔断：`crashes` 计数，异常累积 > 3 就写 `disabled`，此后不再 hook。
5. 日志：`/data/adb/aegiscore-native/native.log`（每行带时间、pid、uid、原值→新值），由 `service.sh` 同步到 `/sdcard/Download/DSH-Go/`。

## 白名单同源（避免两层各写一份）
native 不另存名单，直接读 Java 层镜像的 `/data/misc/aegiscore/aegiscore.conf`：
- `apps_off=` 里的包一律不碰
- 内置 7 个：`com.tencent.mm`、`com.tencent.mobileqq`、`com.tencent.tim`、`com.ss.android.ugc.aweme`、`com.ss.android.ugc.aweme.lite`、`com.smile.gifmaker`、`com.kuaishou.nebula`
- `apps_on=` 追加自定义包；`apps_extra=` 追加
- 分身 uid（u999 → 1010366 这类）按 `uid % 100000` 反查主 uid 再用 `getPackagesForUid` 对上
文件不存在时按"内置 7 个全开、不跟拦系统内部"的默认跑。

## 每应用适配矩阵（验证口径）
| App | 走哪条路 | 判据 |
| --- | --- | --- |
| 微信 | setCommunicationDevice(听筒) + replaceBtScoStreamWithVoiceCall + setCommunicationRouteForClient | Java 日志「拦住…听筒/外放通信设备请求」；native 日志出现 `uid=10366 usage=2 -> stream=0` |
| QQ（含分身 u999） | setMode(3) + startBluetoothSco + 设备请求 | 分身 uid 1010365 也在 native 白名单里 |
| TIM | 同 QQ | 同上 |
| 抖音/快手（连麦直播） | 走 usage=2 的录音+播放 | 直播连麦时听感不被拉成窄带；音量条归通话 |
| 音乐/视频/游戏本体音 | usage=MEDIA/GAME | 不受影响（不在白名单或 usage≠2） |

## 自查清单（每次改完必跑）
- [ ] `bash build.sh` 通过；`nm -D` 里 `zygisk_module_entry` 是 C 符号
- [ ] zip 结构：`module.prop` + `zygisk/arm64-v8a.so` + `service.sh`
- [ ] `.so` 里没有 `system()` / fork，没有写 /system 的路径
- [ ] 关闭开关（删 `enable`）重启后行为与未装一致
- [ ] `boots` / `crashes` 计数生效（人为触发也能自停）
- [ ] App 侧 3.5.1 的功能自检 9 项仍全过（native 不影响 Java 层）

## v0.4：默认禁用 + 模块页即时开关
- zip 里带 `disable` 文件：装完在 KSU 管理器里是「已禁用」，点启用 → 下次重启才加载
  （zygiskd 只在开机时扫 /data/adb/modules/*/zygisk/*.so，热重启不重扫）
- `action.sh`：模块页「执行」按钮调用。开/关只改 `/data/adb/aegiscore-native/off` 这个文件，
  .so 进 system_server 时会检查它；有了就直接跳过，不做事。所以日常开关不需要重启。
- `uninstall.sh`：删 /data/adb/aegiscore-native 与 /data/local/tmp/aegiscore_probe.txt
