# AegisCore v1.5.7 —— 源码编译说明

## 目录

    src/                 模块源码（com/dsh/aegiscore/）
    res/values/          字符串数组（xposed_scope 作用域）
    assets/xposed_init   模块入口（com.dsh.aegiscore.HookMain）
    AndroidManifest.xml  versionCode 157 / versionName 1.5.7
    build.sh             一键编译脚本
    tools/align_apk.py   resources.arsc 对齐（4 字节）
    aegis.keystore       签名（storepass/keypass 均为 android，alias aegis）

## 编译依赖（build.sh 里用到的路径）

    /tmp/sdk/android-35/android.jar            编译期 android.jar（javac / d8 用）
    /tmp/sdk/android-11/android.jar            打包期（aapt 只吃 platform-30）
    /tmp/sdk/android-14/lib/d8.jar             d8（纯 Java，能跑在 aarch64）
    /tmp/sdk/android-14/lib/apksigner.jar      apksigner
    /tmp/sdk/lib/api-82.jar                    Xposed API

## 一条命令

    bash build.sh

流程：javac（-source 8 -target 8）→ d8 → aapt package → aapt add classes.dex
→ tools/align_apk.py（resources.arsc 必须 STORED 且 4 字节对齐，否则 Android 11+
装机报 `Failure [-124]`）→ apksigner sign → apksigner verify。
产物：build/AegisCore-signed.apk

## 换版本号

改 AndroidManifest.xml 的 versionCode/versionName，以及 DiagReport.java 的 VERSION，
然后重新 build。升级必须沿用本目录的 aegis.keystore，换签名会装不上（要先卸载）；没带 keystore 时 build.sh 会自动用同样口令重新生成一个。
