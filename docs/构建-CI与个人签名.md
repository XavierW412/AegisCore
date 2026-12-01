# 在 GitHub Actions 上出包（本机不装工具链）

这个仓库的作者是在一台 arm64 Linux 构建机上用 `/root/android-sdk` 那套自制工具链编译的，
那套东西（`r8.jar`、`xposed-stub.jar`、arm64 的 aapt2）**没有进公开仓库**。
所以本地直接跑 `tools/install-toolchain.sh` 只能得到 `RESULT: PARTIAL`。

本仓库现在改成：**编译全部在 GitHub Actions 的 runner 上跑**，本机只要有 git 和浏览器。

## 流水线

`.github/workflows/build.yml`：

1. `actions/setup-java@v4` → Temurin JDK 17
2. `sdkmanager` 装 `platforms;android-35`、`platforms;android-30`、`build-tools;34.0.0`
3. `tools/ci/setup-sdk-layout.sh` → 用软链接把官方 SDK 摆成 `tools/env.sh` 期望的布局
   （`$SDK/android-35/`、`$SDK/android-11/`、`$SDK/r8.jar`、`$SDK/root/usr/bin/aapt2`、
   `$SDK/root/usr/share/java/apksigner.jar`），**不改作者原来的 `env.sh` / `build.sh`**
4. `tools/xposed-stub/build.sh` → 编译自写的 Xposed API 桩（见下）
5. 从 secret `AEGIS_KEYSTORE_B64` 取签名密钥放到 `src/aegiscore/aegis.keystore`
6. `src/aegiscore/build.sh` → javac → d8 → aapt2 → 对齐 → 签名
7. 传成 artifact；打 `v*` tag 时再发一个 Release

触发方式：push 到 `main`、推 `v*` tag、或手动 `workflow_dispatch`。

## Xposed API 桩

模块代码要 `import de.robv.android.xposed.*`，但官方的 `api-82.jar` 不在仓库里。
`tools/xposed-stub/src/` 下手写了编译用的最小桩：

- `de.robv.android.xposed.XposedBridge`（`log` / `hookMethod` / `hookAllMethods` / `hookAllConstructors`）
- `de.robv.android.xposed.XC_MethodHook`（含 `MethodHookParam`）
- `de.robv.android.xposed.XposedHelpers`（`findClass` / `callMethod` / `callStaticMethod` / `getIntField` …）
- `de.robv.android.xposed.IXposedHookLoadPackage`
- `de.robv.android.xposed.callbacks.XC_LoadPackage`
- `android.app.AndroidAppHelper`（Xposed 放在 `android.app` 包下的那个）

桩只参与编译：d8 用 `--classpath` 引它，**不会进 dex**；真机上这些类由 LSPosed 提供。

## 个人签名

作者没公开 `aegis.keystore`，`build.sh` 在缺密钥时会临时生成一把。所以：

- 想让自己的版本能**覆盖升级**，就得固定用同一把密钥
- 做法：`keytool` 生成一把（口令 `android`、alias `aegis`，与 `build.sh` 里写死的一致），
  base64 后存成仓库 secret `AEGIS_KEYSTORE_B64`

```bash
keytool -genkeypair -keystore aegis.keystore -storepass android -keypass android \
  -alias aegis -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AegisCore Personal"
base64 -w0 aegis.keystore | gh secret set AEGIS_KEYSTORE_B64 --repo <你的 fork>
```

密钥本体别提交进仓库（`.gitignore` 已经挡了 `*.keystore`），本地留一份备份。

签名不同 ⇒ **装不上官方签名包**，得先卸载官方版再装自己的。
另外自用包里的「检查更新」指向作者服务器（`update_url`），用之前把它清空。

## 装到手机

```bash
adb install -r AegisCore-signed.apk
```

或从 Release 页面下载 APK 手动装。之后照旧：LSPosed 启用模块，作用域勾「系统框架」+「AegisCore」，重启。
