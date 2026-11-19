package com.dsh.aegiscore;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.InputStream;
import java.security.MessageDigest;

import de.robv.android.xposed.XposedBridge;

/**
 * 加固自检：签名指纹 + classes.dex 摘要 + 调试器探测。
 *
 * 两道锁互相兜底：
 *  - 指纹锁：只认 aegis.keystore 签出来的包。别人改完重签，指纹一变就报警。
 *  - 摘要锁：assets/aegis_seal 存构建时算好的 classes.dex SHA-256。
 *    改 dex 里任何一条指令、重打包，摘要就对不上。
 *
 * 默认 fail-open（只记录不拦），因为宿主进程不能因为本模块自检失败被拖死。
 */
final class Integrity {

    /** aegis.keystore 的证书 SHA-256（小写十六进制）。改签名工具/换 keystore 时必须同步这里。 */
    static final String CERT_SHA256 = "9a46c596b56c945d18b4e6e8da1f2b0ca5f86ed3d5069741a5a47524973f82ff";

    /** 预先算好的 classes.dex 摘要，由 tools/seal.sh 构建时写入 assets/aegis_seal。 */
    private static final String SEAL_ASSET = "aegis_seal";

    static final String REPORT_FILE = "aegis_integrity.txt";

    private static volatile boolean sChecked;
    private static volatile boolean sOk = true;
    private static volatile String sDetail = "未检查";

    private Integrity() {
    }

    static boolean ok() {
        return sOk;
    }

    static String detail() {
        return sDetail;
    }

    /** 幂等；结果缓存，重复调用不再读盘。 */
    static void check(Context ctx) {
        if (sChecked) {
            return;
        }
        sChecked = true;
        StringBuilder sb = new StringBuilder();
        boolean pass = true;

        // 1) 签名指纹
        String cert = certSha256(ctx);
        if (cert == null) {
            pass = false;
            sb.append("签名读取失败\n");
        } else if (!CERT_SHA256.equalsIgnoreCase(cert)) {
            pass = false;
            sb.append("签名不符 expected=").append(CERT_SHA256).append(" actual=").append(cert).append('\n');
        } else {
            sb.append("签名 OK\n");
        }

        // 2) classes.dex 摘要
        String expect = readAsset(ctx, SEAL_ASSET);
        if (expect == null || expect.trim().length() != 64) {
            pass = false;
            sb.append("seal 缺失/损坏\n");
        } else {
            String actual = dexSha256(ctx);
            if (actual == null) {
                pass = false;
                sb.append("dex 读取失败\n");
            } else if (!expect.trim().equalsIgnoreCase(actual)) {
                pass = false;
                sb.append("dex 摘要不符 expected=").append(expect.trim()).append(" actual=").append(actual).append('\n');
            } else {
                sb.append("dex OK\n");
            }
        }

        // 3) 调试器
        if (android.os.Debug.isDebuggerConnected()) {
            sb.append("提示：调试器已连接\n");
        }
        // 4) 常见动态框架痕迹（仅提示，不算失败——本模块本来就靠 Xposed 跑）
        if (hookTrace() != null) {
            sb.append("提示：").append(hookTrace()).append('\n');
        }

        sOk = pass;
        sDetail = sb.toString().trim();
        log("自检 " + (pass ? "通过" : "失败") + " | " + sDetail.replace('\n', ' '));
        try {
            Sink.write(REPORT_FILE, "time=" + HdApp.now() + "\nresult=" + (pass ? "OK" : "FAIL") + "\n" + sDetail + "\n");
        } catch (Throwable unused) {
        }
    }

    private static void log(String s) {
        try {
            XposedBridge.log("[AEGIS-INTEGRITY] " + s);
        } catch (Throwable unused) {
        }
    }

    private static String hookTrace() {
        try {
            String[] marks = {"de.robv.android.xposed.XposedBridge", "com.saurik.substrate.MS$2"};
            for (String m : marks) {
                Class.forName(m, false, Integrity.class.getClassLoader());
            }
        } catch (Throwable unused) {
        }
        if (System.getProperty("frida") != null) {
            return "frida 属性存在";
        }
        return null;
    }

    private static String certSha256(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            PackageInfo pi;
            if (Build.VERSION.SDK_INT >= 28) {
                pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                if (pi.signingInfo == null) {
                    return null;
                }
                Signature[] arr = pi.signingInfo.getApkContentsSigners();
                if (arr == null || arr.length == 0) {
                    return null;
                }
                return sha256Hex(arr[0].toByteArray());
            }
            pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            Signature[] arr = pi.signatures;
            if (arr == null || arr.length == 0) {
                return null;
            }
            return sha256Hex(arr[0].toByteArray());
        } catch (Throwable th) {
            return null;
        }
    }

    private static String dexSha256(Context ctx) {
        try {
            return sha256Hex(openApk(ctx));
        } catch (Throwable th) {
            return null;
        }
    }

    /** 把自己 APK 读成字节。system_server 里的 ctx 是系统上下文，getPackageCodePath 指向 framework，
     *  所以统一走 PackageManager 取本包 sourceDir。 */
    private static byte[] openApk(Context ctx) throws Exception {
        PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
        String path = pi.applicationInfo.sourceDir;
        if (path == null) {
            path = pi.applicationInfo.publicSourceDir;
        }
        if (path == null) {
            throw new IllegalStateException("no sourceDir");
        }
        java.util.zip.ZipFile zf = new java.util.zip.ZipFile(path);
        try {
            java.util.zip.ZipEntry e = zf.getEntry("classes.dex");
            if (e == null) {
                throw new IllegalStateException("no dex");
            }
            InputStream in = zf.getInputStream(e);
            try {
                return readAll(in);
            } finally {
                in.close();
            }
        } finally {
            zf.close();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
        }
        return bo.toByteArray();
    }

    private static String readAsset(Context ctx, String name) {
        try {
            InputStream in = ctx.getAssets().open(name);
            try {
                return new String(readAll(in), "UTF-8");
            } finally {
                in.close();
            }
        } catch (Throwable th) {
            return null;
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Throwable th) {
            return null;
        }
    }
}
