# AegisCore v5.8 —— 源码编译说明

## 目录

    src/                 模块源码（com/dsh/aegiscore/）
    res/values/          字符串数组（xposed_scope 作用域）
    assets/xposed_init   模块入口（com.dsh.aegiscore.HookMain）
    assets/qr_donate.png 「请我喝水～」赞赏码（说明页用，720x720）
    AndroidManifest.xml  versionCode 580 / versionName 5.8
    build.sh             一键编译脚本
    tools/align_apk.py   resources.arsc 对齐（4 字节）
    aegis.keystore       签名（storepass/keypass 均为 android，alias aegis）

## 编译依赖（2026-11-14 重建，/tmp 被清过，别再放 /tmp）

    /root/jdk-17.0.21+9/bin/javac               JDK 17（Temurin，aarch64）
    /root/android-sdk/android-35/android.jar    编译期 android.jar（javac / d8 用）
    /root/android-sdk/android-11/android.jar    打包期（aapt2 link 只认 platform-30 的 jar）
    /root/android-sdk/r8.jar                    d8（java -cp r8.jar com.android.tools.r8.D8）
    /root/android-sdk/root/usr/bin/aapt2        Debian aapt 包解出的 arm64 二进制
    /root/android-sdk/root/usr/share/java/apksigner.jar
    /root/android-sdk/xposed-stub.jar           自写 Xposed API stub（源：/root/android-sdk/stub/src）

    export LD_LIBRARY_PATH=/root/android-sdk/root/usr/lib/aarch64-linux-gnu/android:/root/android-sdk/root/usr/lib/aarch64-linux-gnu

老 aapt（v0.2）不认 vector drawable；aapt2 2.19 读不了 android-35 的 resources.arsc，
两者都只能用 android-11(API30) 的 jar 做 link。zipalign 缺 libzopfli，用 tools/align_apk.py 代替。

## 一条命令

    bash build.sh

流程：javac（-source 8 -target 8）→ d8 → aapt2 compile/link → python 追加 classes.dex
→ tools/align_apk.py（resources.arsc 必须 STORED 且 4 字节对齐，否则 Android 11+
装机报 `Failure [-124]`）→ apksigner sign → apksigner verify。
产物：build/AegisCore-signed.apk
## 换版本号

改 AndroidManifest.xml 的 versionCode/versionName，以及 DiagReport.java 的 VERSION，
然后重新 build。升级必须沿用本目录的 aegis.keystore，换签名会装不上（要先卸载）；没带 keystore 时 build.sh 会自动用同样口令重新生成一个。
