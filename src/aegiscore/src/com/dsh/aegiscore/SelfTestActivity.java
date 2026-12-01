package com.dsh.aegiscore;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.media.AudioAttributes;
import android.media.AudioTrack;
import android.media.AudioRecord;
import android.media.AudioFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.view.Display;
import android.view.MotionEvent;
import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.Locale;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.dsh.aegiscore.SetupRunner;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.Thread;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SelfTestActivity extends Activity {
    private static final int C_ACCENT = -7359745;
    private static final int C_BG_MID = -15855328;
    private static final int C_SUB = -6576706;
    private static final int C_TEXT = -1380615;
    private int currentTab;
    private AudioManager mAm;
    private BackdropView mBackdrop;
    private LinearLayout mBarOuter;
    private BlobsView mBlobs;
    private FrameLayout mBody;
    private TextView mHealth;
    private Switch mHeroSwitch;
    private View mIndicator;
    private TextView mLog;
    private LinearLayout mNav;
    private View[] mPanes;
    private View mQuick;
    private volatile boolean mRefreshing;
    private TextView mStatus;
    private TextView mTip;
    private static long sSysLayerStamp;
    private static String sSysLayerText;
    private static long sStatsStamp;
    private static String sStatsText;
    private boolean mResumed = true;
    private long mConfMod;
    private String mLogFilter = "";
    private final java.util.List<TextView> mChips = new java.util.ArrayList<>();
    private final java.util.List<String> mChipTokens = new java.util.ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final List<LinearLayout> mItems = new ArrayList();
    private final List<TextView> mIcons = new ArrayList();
    private final List<TextView> mLabels = new ArrayList();
    private final Runnable mRefreshTick = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            try {
                Cfg.maybeReload();
                SelfTestActivity.this.syncSwitch();
                SelfTestActivity.this.updateQuick();
            } catch (Throwable unused) {
            }
            SelfTestActivity.this.refresh();
            SelfTestActivity.this.mHandler.postDelayed(this, 3000L);
        }
    };

    @Override // android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        installCrashCatcher();
        try {
            buildUi();
        } catch (Throwable th) {
            showCrash(th);
            return;
        }
    }

    /** 更新说明只在「有新说明」时弹一次；取消不记账，下次进入还会弹。 */
    private void checkUpdateNotes() {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                showUpdateNotes(false);
            }
        });
    }

    /**
     * assets/changelog.txt 格式：
     *   第一行 版本号（跟 versionCode 对齐）
     *   第二行 网盘链接
     *   其余   更新说明正文
     */
    private String[] readNotes() {
        InputStream in = null;
        try {
            in = getAssets().open("changelog.txt");
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String all = sb.toString().trim();
            String[] lines = all.split("\n", 3);
            if (lines.length < 3) {
                return null;
            }
            return new String[]{lines[0].trim(), lines[1].trim(), lines[2].trim()};
        } catch (Throwable th) {
            return null;
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable unused) {
            }
        }
    }

    /** 「已经看过哪一版说明」记在 App 私有 SharedPreferences 里：
     *  conf 在 /sdcard 上，作用域存储下读不到时就会退回默认值，
     *  于是「一版只弹一次」失效、每次打开都弹。私有目录一定可读可写。 */
    /** 「跳过这版」也记在私有存储里：conf 在 /sdcard，作用域存储下读不到就会退回 0，跳过就失效。 */
    private int skipVersion() {
        try {
            int sp = getSharedPreferences(PREF_UI, 0).getInt("update_skip", 0);
            if (sp > 0) {
                return sp;
            }
        } catch (Throwable unused) {
        }
        try {
            String sk = Cfg.current().get("update_skip");
            return sk == null ? 0 : Integer.parseInt(sk.trim());
        } catch (Throwable unused2) {
            return 0;
        }
    }

    private void markSkipVersion(int vc) {
        try {
            getSharedPreferences(PREF_UI, 0).edit().putInt("update_skip", vc).commit();
        } catch (Throwable unused) {
        }
        try {
            HashMap<String, String> map = new HashMap<>();
            map.put("update_skip", String.valueOf(vc));
            Cfg.save(map);
        } catch (Throwable th) {
            HLog.d("记跳过版本失败: " + th);
        }
    }

    private int notesSeen() {
        try {
            int sp = getSharedPreferences(PREF_UI, 0).getInt(NOTES_KEY, 0);
            if (sp > 0) {
                return sp;
            }
        } catch (Throwable unused) {
        }
        try {
            String v = Cfg.current().get(NOTES_KEY);
            return v == null ? 0 : Integer.parseInt(v.trim());
        } catch (Throwable th) {
            return 0;
        }
    }

    private void markNotesSeen(int code) {
        try {
            getSharedPreferences(PREF_UI, 0).edit().putInt(NOTES_KEY, code).commit();
        } catch (Throwable unused) {
        }
        try {
            HashMap<String, String> map = new HashMap<>();
            map.put(NOTES_KEY, String.valueOf(code));
            Cfg.save(map);
        } catch (Throwable th) {
            HLog.d("记更新已读失败: " + th);
        }
    }

    /** 底部三按钮统一样式：同高、同宽、字距一致，弱化按钮只是小字半透明，不影响对齐。 */
    private TextView barBtn(float f, String str, int style, View.OnClickListener onClickListener) {
        TextView tv = new TextView(this);
        tv.setText(str);
        tv.setGravity(17);
        tv.setIncludeFontPadding(false);
        tv.setPadding(0, 0, 0, 0);
        tv.setSingleLine(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(22.0f * f);
        if (style == 2) {
            tv.setTextSize(13.5f);
            tv.setTextColor(0xFF0A0F14);
            tv.setTypeface(null, 1);
            bg.setColor(0xFF2E7DFF);
        } else if (style == 1) {
            tv.setTextSize(13.0f);
            tv.setTextColor(C_SUB);
            bg.setColor(536870911);
            bg.setStroke((int) (f * 1.0f), 654311423);
        } else {
            tv.setTextSize(12.0f);
            tv.setTextColor(C_SUB);
            tv.setAlpha(0.7f);
            bg.setColor(0);
        }
        tv.setBackground(bg);
        tv.setOnClickListener(onClickListener);
        return tv;
    }

    /** 三个按钮等宽排一行，末尾那个不留右边距，边缘跟卡片内边距对齐。 */
    private void barAdd(LinearLayout bar, View v, float f, boolean last) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (46.0f * f), 1.0f);
        if (!last) {
            lp.rightMargin = (int) (8.0f * f);
        }
        bar.addView(v, lp);
    }

    private void showUpdateNotes(boolean force) {
        final String[] notes = readNotes();
        if (notes == null) {
            if (force) {
                say("这一版没带更新说明");
            }
            return;
        }
        final int code;
        try {
            code = Integer.parseInt(notes[0]);
        } catch (Throwable th) {
            return;
        }
        if (!force && code <= notesSeen()) {
            return;
        }
        if (!force && mNotesShown) {
            return;
        }
        mNotesShown = true;
        final String url = notes[1];
        final float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "更新说明");
        TextView body = new TextView(this);
        body.setTextSize(12.5f);
        body.setTextColor(C_TEXT);
        body.setLineSpacing(f * 6.0f, 1.0f);
        body.setText(notes[2]);
        sheet.body.addView(body);
        // 一版只提醒一次：弹出来就记已读，之后想再看走「说明 → 更新说明」
        markNotesSeen(code);
        TextView later = barBtn(f, "知道了", 1, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        });
        TextView go = barBtn(f, "前往更新", 2, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                openUpdateUrl(url);
            }
        });
        barAdd(sheet.bar, later, f, false);
        barAdd(sheet.bar, go, f, true);
        barBottomFit(sheet, 0.34f, notes[2], 12.5f);
        sheet.dlg.show();
    }

    /** 联网问一句有没有新版：force=true 时不管 1 分钟节流，手动检查用。 */
    private void checkForUpdate(final boolean force) {
        Updater.check(this, force, new Updater.Cb() {
            @Override
            public void onResult(JSONObject info, String error, boolean forced) {
                if (info == null) {
                    if (forced) {
                        say("检查更新失败：" + (error == null ? "没连上" : error));
                    }
                    return;
                }
                final int latest = info.optInt("versionCode", 0);
                final String name = info.optString("versionName", "");
                final String url = info.optString("url", "");
                final String notes = info.optString("notes", "");
                int mine = Updater.ownVersionCode(SelfTestActivity.this);
                int skipped = skipVersion();
                if (latest == skipped && !forced) {
                    return;
                }
                if (latest <= mine) {
                    if (forced) {
                        say("已经是最新版本 v" + DiagReport.VERSION);
                    }
                    return;
                }
                showNewVersion(latest, name, url, notes, mine);
            }
        });
    }

    private void showNewVersion(final int latest, final String name, final String url, String notes, int mine) {
        final float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "发现新版本 v" + name);
        TextView body = new TextView(this);
        body.setTextSize(12.5f);
        body.setTextColor(C_TEXT);
        body.setLineSpacing(f * 6.0f, 1.0f);
        body.setText("当前 v" + DiagReport.VERSION + "（" + mine + "） → 最新 v" + name + "（" + latest + "）"
                + (notes.length() > 0 ? "\n\n" + notes : ""));
        sheet.body.addView(body);
        TextView later = barBtn(f, "稍后", 1, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        });
        TextView skip = barBtn(f, "跳过这版", 0, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                markSkipVersion(latest);
                sheet.dlg.dismiss();
            }
        });
        TextView go = barBtn(f, "前往更新", 2, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                openUpdateUrl(url);
            }
        });
        barAdd(sheet.bar, later, f, false);
        barAdd(sheet.bar, skip, f, false);
        barAdd(sheet.bar, go, f, true);
        barBottomFit(sheet, 0.36f, body.getText().toString(), 12.5f);
        sheet.dlg.show();
    }

    private void openUpdateUrl(String url) {
        if (url == null || url.length() == 0) {
            say("这一版还没放网盘链接");
            return;
        }
        Uri uri = Uri.parse(url);
        Intent view = new Intent(Intent.ACTION_VIEW, uri);
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String browser = pickBrowser();
        if (browser != null) {
            view.setPackage(browser);
        }
        try {
            startActivity(view);
            return;
        } catch (Throwable th) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable th) {
            say("打不开浏览器：" + th);
        }
    }

    /** 优先挑浏览器打开，别被网盘 App 抢走。 */
    private String pickBrowser() {
        String[] known = {"com.android.chrome", "com.android.browser", "com.quark.browser", "com.UCMobile", "com.tencent.mtt", "org.mozilla.firefox", "com.microsoft.emmx", "com.heytap.browser", "com.miui.browser", "com.vivo.browser", "com.huawei.browser", "com.baidu.searchbox"};
        try {
            List<android.content.pm.ResolveInfo> list = getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")), 0);
            Set<String> have = new HashSet<>();
            for (int i = 0; i < list.size(); i++) {
                have.add(list.get(i).activityInfo.packageName);
            }
            for (int i = 0; i < known.length; i++) {
                if (have.contains(known[i])) {
                    return known[i];
                }
            }
            for (String pkg : have) {
                String low = pkg.toLowerCase(Locale.ROOT);
                if (low.contains("browser") || low.contains("chrome") || low.contains("firefox") || low.contains("webview")) {
                    return pkg;
                }
            }
        } catch (Throwable th) {
        }
        return null;
    }

    private void installCrashCatcher() {
        final Thread.UncaughtExceptionHandler defaultUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override // java.lang.Thread.UncaughtExceptionHandler
            public void uncaughtException(Thread thread, Throwable th) {
                try {
                    Sink.write("aegiscore_crash.txt", SelfTestActivity.crashText(thread, th));
                } catch (Throwable unused) {
                }
                Thread.UncaughtExceptionHandler uncaughtExceptionHandler = defaultUncaughtExceptionHandler;
                if (uncaughtExceptionHandler != null) {
                    uncaughtExceptionHandler.uncaughtException(thread, th);
                }
            }
        });
    }

    public static String crashText(Thread thread, Throwable th) {
        StringBuilder sb = new StringBuilder("时间: ");
        sb.append(new Date());
        sb.append("\n线程: ");
        sb.append(thread == null ? "?" : thread.getName());
        sb.append("\n版本: ");
        sb.append(DiagReport.VERSION);
        sb.append("\n----\n");
        while (th != null) {
            sb.append(th.toString());
            sb.append('\n');
            for (StackTraceElement stackTraceElement : th.getStackTrace()) {
                sb.append("    at ");
                sb.append(stackTraceElement);
                sb.append('\n');
            }
            th = th.getCause();
        }
        return sb.toString();
    }

    private void showCrash(Throwable th) {
        try {
            Sink.write("aegiscore_crash.txt", crashText(Thread.currentThread(), th));
        } catch (Throwable unused) {
        }
        ScrollView scrollView = new ScrollView(this);
        TextView textView = new TextView(this);
        textView.setText("界面搭不起来：" + th + "\n\n" + crashText(Thread.currentThread(), th) + "\n（已写 aegiscore_crash.txt）");
        textView.setTextSize(12.0f);
        textView.setPadding(40, 60, 40, 40);
        scrollView.addView(textView);
        setContentView(scrollView);
    }

    private void buildUi() {
        float f = getResources().getDisplayMetrics().density;
        AudioManager audioManager = (AudioManager) getSystemService("audio");
        this.mAm = audioManager;
        if (audioManager != null) {
            BtState.setAudioManager(audioManager);
        }
        try {
            WindowManager.LayoutParams attributes = getWindow().getAttributes();
            float f2 = 0.0f;
            for (Display.Mode mode : getWindowManager().getDefaultDisplay().getSupportedModes()) {
                if (mode.getRefreshRate() > f2) {
                    f2 = mode.getRefreshRate();
                }
            }
            if (f2 > 60.0f) {
                attributes.preferredRefreshRate = f2;
                getWindow().setAttributes(attributes);
            }
        } catch (Throwable unused) {
        }
        try {
            getWindow().setStatusBarColor(0);
            getWindow().setNavigationBarColor(0);
            getWindow().getDecorView().setSystemUiVisibility(1792);
        } catch (Throwable unused2) {
        }
        FrameLayout frameLayout = new FrameLayout(this);
        BlobsView blobsView = new BlobsView(this);
        this.mBlobs = blobsView;
        frameLayout.addView(blobsView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        frameLayout.addView(linearLayout, new FrameLayout.LayoutParams(-1, -1));
        linearLayout.addView(header(f), new LinearLayout.LayoutParams(-1, -2));
        FrameLayout frameLayout2 = new FrameLayout(this);
        this.mBody = frameLayout2;
        linearLayout.addView(frameLayout2, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.mBody.setPadding(0, 0, 0, (int) (92.0f * f));
        FrameLayout frameLayout3 = this.mBody;
        View[] viewArr = {paneStatus(f), paneTools(f), paneLog(f), paneAbout(f)};
        this.mPanes = viewArr;
        for (View view : viewArr) {
            frameLayout3.addView(view, new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = -((int) (84.0f * f));
        LinearLayout linearLayout2 = (LinearLayout) navBar(f);
        this.mBarOuter = linearLayout2;
        linearLayout.addView(linearLayout2, layoutParams);
        setContentView(frameLayout);
        showTab(0);
        refresh();
        this.mBlobs.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (!SelfTestActivity.this.mResumed) {
                    SelfTestActivity.this.mHandler.postDelayed(this, 1500L);
                    return;
                }
                if (SelfTestActivity.this.mBackdrop != null) {
                    SelfTestActivity.this.mBackdrop.capture(SelfTestActivity.this.mBody);
                }
                SelfTestActivity.this.mHandler.postDelayed(this, 900L);
            }
        });
    }

    private View header(float f) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        int i = (int) (18.0f * f);
        linearLayout.setPadding(i, (int) (34.0f * f), i, (int) (10.0f * f));
        ImageView imageView = new ImageView(this);
        int i2 = (int) (46.0f * f);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(i2, i2));
        try {
            imageView.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName()));
        } catch (Throwable unused) {
        }
        linearLayout.addView(imageView);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setPadding((int) (f * 12.0f), 0, 0, 0);
        TextView textView = new TextView(this);
        textView.setText("AegisCore");
        textView.setTextSize(21.0f);
        textView.setTextColor(C_TEXT);
        textView.setTypeface(null, 1);
        TextView textView2 = new TextView(this);
        textView2.setText("通话保持蓝牙高清 · v" + DiagReport.VERSION);
        textView2.setTextSize(12.0f);
        textView2.setTextColor(C_SUB);
        linearLayout2.addView(textView);
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2);
        return linearLayout;
    }

    private ScrollView scroll(float f) {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        int i = (int) (14.0f * f);
        scrollView.setPadding(i, (int) (4.0f * f), i, (int) (f * 8.0f));
        scrollView.setVisibility(8);
        return scrollView;
    }

    private LinearLayout column(ScrollView scrollView) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        scrollView.addView(linearLayout, new FrameLayout.LayoutParams(-1, -2));
        return linearLayout;
    }

    private View paneStatus(float f) {
        ScrollView scroll = scroll(f);
        LinearLayout column = column(scroll);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = (int) (20.0f * f);
        column.addView(heroCard(f), layoutParams);
        LinearLayout card = card(column, "体检", f);
        TextView textView = new TextView(this);
        this.mHealth = textView;
        textView.setTextSize(13.0f);
        this.mHealth.setTextColor(C_TEXT);
        this.mHealth.setLineSpacing(5.0f * f, 1.0f);
        this.mHealth.setText("正在体检…");
        card.addView(this.mHealth);
        card.addView(row("重新体检", "系统层、注入、蓝牙、root 都看一遍", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.say("正在体检…（root 检查要等一两秒）");
                SelfTestActivity.this.healthAsync();
            }
        }));
        LinearLayout card2 = card(column, "进程明细", f);
        TextView textView2 = new TextView(this);
        this.mStatus = textView2;
        textView2.setTextSize(12.0f);
        this.mStatus.setTextColor(C_TEXT);
        this.mStatus.setLineSpacing(f * 4.0f, 1.0f);
        card2.addView(this.mStatus);
        return scroll;
    }

    private View heroCard(float f) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackground(glass(24.0f * f, 385875967, f));
        int i = (int) (16.0f * f);
        linearLayout.setPadding(i, i, i, i);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = (int) (20.0f * f);
        linearLayout.setLayoutParams(layoutParams);
        linearLayout.setElevation(0.0f);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText("通话时保持高清");
        textView.setTextSize(17.0f);
        textView.setTextColor(C_TEXT);
        textView.setTypeface(null, 1);
        final TextView textView2 = new TextView(this);
        textView2.setTextSize(12.0f);
        textView2.setTextColor(C_ACCENT);
        linearLayout3.addView(textView);
        linearLayout3.addView(textView2);
        linearLayout2.addView(linearLayout3, new LinearLayout.LayoutParams(0, -2, 1.0f));
        Switch r4 = new Switch(this);
        r4.setChecked(Cfg.readGameMode());
        this.mHeroSwitch = r4;
        LinearLayout linearLayout4 = new LinearLayout(this);
        linearLayout4.setGravity(16);
        linearLayout4.addView(r4);
        linearLayout2.addView(linearLayout4);
        linearLayout.addView(linearLayout2);
        TextView textView3 = new TextView(this);
        textView3.setTextSize(11.0f);
        textView3.setTextColor(C_SUB);
        textView3.setPadding(0, (int) (f * 8.0f), 0, 0);
        textView3.setText("刷视频、听歌照常走蓝牙高清；通话时用手机麦克风收音");
        linearLayout.addView(textView3);
        textView2.setText(r4.isChecked() ? "已开启" : "已关闭（系统默认）");
        r4.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
                textView2.setText(z ? "已开启" : "已关闭（系统默认）");
                if (z == Cfg.readGameMode()) {
                    return;
                }
                String str = SelfTestActivity.this.setGameMode(z);
                SelfTestActivity.this.updateQuick();
                SelfTestActivity.this.say(str);
            }
        });
        return linearLayout;
    }

    private View paneTools(float f) {
        ScrollView scroll = scroll(f);
        LinearLayout column = column(scroll);
        TextView textView = new TextView(this);
        this.mTip = textView;
        textView.setTextSize(12.0f);
        this.mTip.setTextColor(C_SUB);
        int i = (int) (14.0f * f);
        int i2 = (int) (10.0f * f);
        this.mTip.setPadding(i, i2, i, i2);
        this.mTip.setBackground(glass(18.0f * f, 318767103, f));
        this.mTip.setText("点下面的按钮，结果会显示在这里");
        LinearLayout card = card(column, "一键开关", f);
        View row = row(Cfg.readGameMode() ? "关闭高清通话" : "开启通话时保持高清", Cfg.readGameMode() ? "当前：开着 · 关掉就回到系统默认" : "当前：关着 · 打开后通话也保持高清", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                boolean readGameMode = Cfg.readGameMode();
                SelfTestActivity.this.say(SelfTestActivity.this.setGameMode(!readGameMode));
                SelfTestActivity.this.updateQuick();
                if (SelfTestActivity.this.mHeroSwitch != null) {
                    SelfTestActivity.this.mHeroSwitch.setChecked(!readGameMode);
                }
            }
        });
        this.mQuick = row;
        card.addView(row);
        card(column, "开始", f).addView(row("一键准备", "后台重启微信/QQ，不打开界面", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.oneClick();
            }
        }));
        LinearLayout card2 = card(column, "自检", f);
        card2.addView(row("一键自检（全套）", "录音改写 + SCO 拦截 + A2DP 路由一次跑完", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                if (SelfTestActivity.this.needRecordPermission()) {
                    SelfTestActivity.this.runAllChecks();
                }
            }
        }));
        card2.addView(row("读音量数值（媒体/通话）", "看两条流的当前值与上限，排查\"调节不明显\"", f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                volumeProbe();
            }
        }));
        card2.addView(row("更多自检", "A2DP 试路由 / 单项开麦自检 / 功能自检（全部）", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                SelfTestActivity.this.showMoreChecks();
            }
        }));
        card2.addView(row("一键恢复媒体路由", "声音没回到耳机时点一下：清挂起 + 停 SCO + 回普通模式", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.restoreRoute();
            }
        }));
        LinearLayout card3 = card(column, "设置与维护", f);
        card3.addView(row("精细设置", "拦 SCO / 换麦克风 / 播放改媒体…逐项开关", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.showSettings();
            }
        }));
        card3.addView(row("配置备份", "备份 / 恢复设置，收在二级菜单里", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                SelfTestActivity.this.showConfTools();
            }
        }));
        card3.addView(row("重启系统框架", "只重启系统服务，不重启手机，几秒生效", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.confirmRestartFramework();
            }
        }));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = i;
        layoutParams.bottomMargin = (int) (f * 8.0f);
        column.addView(this.mTip, layoutParams);
        return scroll;
    }

    // 手动把声音拉回耳机：App 只负责发命令，真正动手的是系统层
    private void restoreRoute() {
        try {
            HashMap<String, String> hashMap = new HashMap<>();
            hashMap.put("cmd", "restore-" + System.currentTimeMillis());
            String saved = Cfg.save(hashMap);
            if (saved == null) {
                say("没写成配置文件：先去「说明 → 授予所有文件访问」");
                return;
            }
            SetupRunner.mirrorConf();
            say("已发给系统层，2 秒内生效（日志里会出现：收到命令：恢复媒体路由）");
            HLog.d("App 发命令：恢复媒体路由");
        } catch (Throwable th) {
            say("发命令失败：" + th);
        }
    }

    private void backupConf() {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                say("没有可写的目录");
                return;
            }
            File file = new File(Cfg.CONF_PATH);
            if (!file.exists()) {
                say("还没有配置文件，先点一次开关");
                return;
            }
            String name = "backup_" + new SimpleDateFormat("MMdd_HHmm", Locale.US).format(new Date()) + ".conf";
            String text = Cfg.readConfForApp();
            if (text == null || text.length() == 0) {
                say("读不到配置文件内容");
                return;
            }
            Sink.write(name, text);
            say("已备份到 " + dir + "/" + name);
        } catch (Throwable th) {
            say("备份失败：" + th);
        }
    }

    private void restoreConf() {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                say("没有可写的目录");
                return;
            }
            File[] files = new File(dir).listFiles();
            File best = null;
            if (files != null) {
                for (File f : files) {
                    if (f.getName().startsWith("backup_") && f.getName().endsWith(".conf")
                            && (best == null || f.lastModified() > best.lastModified())) {
                        best = f;
                    }
                }
            }
            if (best == null) {
                say("没找到备份文件（先点「备份配置」）");
                return;
            }
            String text = Sink.readFile(best);
            if (text == null || text.trim().length() == 0) {
                say("备份文件是空的");
                return;
            }
            Sink.write(Sink.CONF_NAME, text);
            Cfg.forceReload();
            SetupRunner.mirrorConf();
            say("已从 " + best.getName() + " 恢复，开关已同步");
            syncSwitch();
            updateQuick();
        } catch (Throwable th) {
            say("恢复失败：" + th);
        }
    }

    public boolean needRecordPermission() {
        if (checkSelfPermission("android.permission.RECORD_AUDIO") == 0) {
            return true;
        }
        requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 7);
        say("先允许录音权限，再点一次");
        return false;
    }

    private View paneLog(float f) {
        ScrollView scroll = scroll(f);
        LinearLayout column = column(scroll);
        LinearLayout card = card(column, "最近事件", f);
        card.addView(chipRow(f));
        TextView textView = new TextView(this);
        this.mLog = textView;
        textView.setTextSize(11.0f);
        this.mLog.setTextColor(C_TEXT);
        this.mLog.setLineSpacing(3.0f * f, 1.0f);
        card.addView(this.mLog);
        LinearLayout card2 = card(column, "日志文件", f);
        card2.addView(row("清空界面记录", "只清内存里的事件，文件里的旧日志还在", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                HookState.clearEvents();
                StateFile.persist(true);
                SelfTestActivity.this.say("记录已清空");
                SelfTestActivity.this.refresh();
            }
        }));
        TextView textView2 = new TextView(this);
        textView2.setTextSize(11.0f);
        textView2.setTextColor(C_SUB);
        String dir = Sink.dir();
        StringBuilder sb = new StringBuilder("目录：");
        if (dir == null) {
            dir = "（写不进去，先给文件权限）";
        }
        sb.append(dir);
        sb.append("\naegiscore.log · aegiscore_report.txt · aegiscore.conf");
        textView2.setText(sb.toString());
        textView2.setPadding(0, (int) (f * 6.0f), 0, 0);
        card2.addView(textView2);
        return scroll;
    }

    private View chipRow(float f) {
        HorizontalScrollView horizontalScrollView = new HorizontalScrollView(this);
        horizontalScrollView.setHorizontalScrollBarEnabled(false);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(LinearLayout.HORIZONTAL);
        horizontalScrollView.addView(linearLayout);
        this.mChips.clear();
        this.mChipTokens.clear();
        String[][] strArr = {{"", "全部"}, {"系统", "系统层"}, {Cfg.BUILTIN_APPS[0], Cfg.BUILTIN_NAMES[0]}, {Cfg.BUILTIN_APPS[1], Cfg.BUILTIN_NAMES[1]}, {Cfg.BUILTIN_APPS[3], Cfg.BUILTIN_NAMES[3]}, {Cfg.EXTRA_APPS[0][0], Cfg.EXTRA_APPS[0][1]}, {Cfg.EXTRA_APPS[2][0], Cfg.EXTRA_APPS[2][1]}, {Cfg.SELF, "本机"}};
        for (String[] strArr2 : strArr) {
            TextView textView = new TextView(this);
            textView.setText(strArr2[1]);
            textView.setTextSize(11.0f);
            textView.setGravity(17);
            textView.setPadding((int) (f * 12.0f), (int) (f * 6.0f), (int) (f * 12.0f), (int) (f * 6.0f));
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
            layoutParams.rightMargin = (int) (f * 6.0f);
            layoutParams.bottomMargin = (int) (f * 8.0f);
            linearLayout.addView(textView, layoutParams);
            final String str = strArr2[0];
            textView.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    SelfTestActivity.this.mLogFilter = str;
                    SelfTestActivity.this.styleChips();
                    SelfTestActivity.this.reloadLog();
                }
            });
            this.mChips.add(textView);
            this.mChipTokens.add(strArr2[0]);
        }
        styleChips();
        return horizontalScrollView;
    }

    private void styleChips() {
        for (int i = 0; i < this.mChips.size() && i < this.mChipTokens.size(); i++) {
            boolean equals = this.mChipTokens.get(i).equals(this.mLogFilter);
            this.mChips.get(i).setTextColor(equals ? -15059346 : C_SUB);
            this.mChips.get(i).setBackground(glass(16.0f * getResources().getDisplayMetrics().density, equals ? -7425793 : 0x1FFFFFFF, getResources().getDisplayMetrics().density));
        }
    }

    private String filterLog(String str) {
        if (str == null || this.mLogFilter == null || this.mLogFilter.length() == 0) {
            return str;
        }
        StringBuilder sb = new StringBuilder();
        for (String str2 : str.split("\n")) {
            if (str2.contains(this.mLogFilter)) {
                sb.append(str2);
                sb.append('\n');
            }
        }
        if (sb.length() == 0) {
            sb.append("（这一档还没有记录）");
        }
        return sb.toString();
    }

    private void reloadLog() {
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                try {
                    final String filterLog = SelfTestActivity.this.filterLog(SelfTestActivity.this.buildPanels()[1]);
                    SelfTestActivity.this.runOnUiThread(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            if (SelfTestActivity.this.mLog != null) {
                                SelfTestActivity.this.mLog.setText(filterLog);
                            }
                        }
                    });
                } catch (Throwable unused) {
                }
            }
        }).start();
    }

    /** 赞赏码图：缓存一份，别每次刷新都 decode。 */
    private static Bitmap sQr;

    private Bitmap qrBitmap() {
        if (sQr == null) {
            try {
                InputStream open = getAssets().open("qr_donate.png");
                try {
                    sQr = BitmapFactory.decodeStream(open);
                } finally {
                    open.close();
                }
            } catch (Throwable unused) {
            }
        }
        return sQr;
    }

    /** 说明页最上面那张小卡：不招摇，但点进说明就一眼看到。 */
    private View donateCard(float f) {
        LinearLayout card = card2(f);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(0);
        row.setGravity(16);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(1);
        TextView title = new TextView(this);
        title.setText("请我喝水～");
        title.setTextSize(15.0f);
        title.setTextColor(C_TEXT);
        title.setTypeface(null, 1);
        text.addView(title);
        TextView sub = new TextView(this);
        sub.setText("觉得好用就请我喝口水；不扫也照样能用，点这里看大图。");
        sub.setTextSize(11.5f);
        sub.setTextColor(C_SUB);
        sub.setLineSpacing(f * 4.0f, 1.0f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = (int) (f * 4.0f);
        text.addView(sub, subLp);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1.0f));
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap bm = qrBitmap();
        if (bm != null) {
            thumb.setImageBitmap(bm);
        }
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams((int) (f * 62.0f), (int) (f * 62.0f));
        thumbLp.leftMargin = (int) (f * 12.0f);
        row.addView(thumb, thumbLp);
        card.addView(row);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showDonate(false);
            }
        });
        return card;
    }

    /** 只是这张卡的容器（和 card() 同样的外观，但不带标题行）。 */
    private LinearLayout card2(float f) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding((int) (f * 16.0f), (int) (f * 14.0f), (int) (f * 16.0f), (int) (f * 14.0f));
        linearLayout.setBackground(glass(f * 22.0f, 385875967, f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = (int) (f * 12.0f);
        linearLayout.setLayoutParams(lp);
        return linearLayout;
    }

    /** 赞赏码大图。first=true 时是首次启动的自动弹窗。 */
    private void showDonate(final boolean first) {
        try {
            final float f = getResources().getDisplayMetrics().density;
            final Sheet sheet = sheet(f, "请我喝水～");
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap bm = qrBitmap();
            if (bm != null) {
                iv.setImageBitmap(bm);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (220.0f * f), (int) (220.0f * f));
            lp.gravity = 17;
            lp.topMargin = (int) (10.0f * f);
            sheet.body.addView(iv, lp);
            TextView tv = new TextView(this);
            tv.setText("自己写着玩的，觉得好用就请我喝口水～ 不扫也照样能用。\n以后想看：说明页最上面就是这个码。");
            tv.setTextSize(12.0f);
            tv.setTextColor(C_SUB);
            tv.setGravity(17);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, -2);
            lp2.topMargin = (int) (12.0f * f);
            sheet.body.addView(tv, lp2);
            TextView ok = barBtn(f, "知道了", 2, new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    markDonatePrompt(false);
                    sheet.dlg.dismiss();
                }
            });
            barAdd(sheet.bar, ok, f, true);
            sheet.dlg.show();
        } catch (Throwable unused) {
        }
    }

    /** 赞赏码规则：首次安装弹一次 + 每换一个版本再弹一次。
     *  以前点过「不再显示」会永久不弹，结果作者自己换版也看不到；现在只记「弹过哪个版本」，
     *  旧版本写下的 donate_never 不再读取（留在 prefs 里不影响）。 */
    private boolean donateSeenForVersion() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences(PREF_UI, 0);
            return sp.getInt("donate_vc", 0) >= ownVersionCode();
        } catch (Throwable unused) {
            return false;
        }
    }

    private int ownVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable unused) {
            return 0;
        }
    }

    private void markDonatePrompt(boolean forever) {
        try {
            android.content.SharedPreferences.Editor e = getSharedPreferences(PREF_UI, 0).edit();
            e.putInt("donate_vc", ownVersionCode());
            e.remove("donate_never");   // 老版本写下的永久关闭，顺手清掉
            e.commit();
        } catch (Throwable unused) {
        }
    }

    private View paneAbout(float f) {
        ScrollView scroll = scroll(f);
        LinearLayout column = column(scroll);
        column.addView(donateCard(f));
        LinearLayout card = card(column, "这是做什么的", f);
        TextView textView = new TextView(this);
        textView.setTextSize(12.0f);
        textView.setTextColor(C_TEXT);
        float f2 = 6.0f * f;
        textView.setLineSpacing(f2, 1.0f);
        textView.setText("微信 / QQ 通话时，系统默认把蓝牙切到「通话音频」(HFP/SCO)，音乐视频会瞬间变成又糊又单声道。\n这个模块不让它切：媒体继续走 A2DP 高清，麦克风改用手机自己的——和游戏里开麦一个思路。");
        card.addView(textView);
        LinearLayout card2 = card(column, "怎么用", f);
        TextView textView2 = new TextView(this);
        textView2.setTextSize(12.0f);
        textView2.setTextColor(C_TEXT);
        textView2.setLineSpacing(f2, 1.0f);
        textView2.setText("1. 状态页把「通话时保持高清」打开\n2. LSPosed 作用域只勾「系统框架」一项；本 App 和微信 / QQ / 腾讯会议 / 抖音 / 快手都不用勾\n3. 换版本后用「工具 → 重启系统框架」生效\n4. 第一通还是糊：看状态页「系统层」是不是「已接管」，不是就重启系统框架\n5. 想管抖音、快手这类：工具 → 精细设置 → 监听的应用里打开\n6. 腾讯会议（com.tencent.wemeet）默认已监听；不想管就在「精细设置 → 监听的应用」里关掉\n7. 支持 LE Audio（LC3）的耳机本来就是双向高清，模块不动它，只拦经典蓝牙的 HFP/SCO 窄带");
        card2.addView(textView2);
        LinearLayout card3 = card(column, "权限与诊断", f);
        card3.addView(row("授予「所有文件访问」", "日志和报告要写到 Download/AegisCore", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.openAllFiles();
            }
        }));
        card3.addView(row("导出诊断包", "报告 + 系统音频 + 配置 + 日志打成一个 zip", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.exportBundle();
            }
        }));
        card3.addView(row("打开日志文件夹", "去 Download/AegisCore 看文件", f, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                SelfTestActivity.this.openLogFolder();
            }
        }));
        LinearLayout card4 = card(column, "关于", f);
        TextView textView3 = new TextView(this);
        textView3.setTextSize(12.0f);
        textView3.setTextColor(C_SUB);
        textView3.setLineSpacing(f * 5.0f, 1.0f);
        textView3.setText("AegisCore v" + DiagReport.VERSION + "\nLSPosed 模块 · 适配 Android 9 ~ 17\n" + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）· " + Build.MODEL);
        card4.addView(textView3);
        card4.addView(row("更新说明", "这一版改了什么，点开还能看网盘", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showUpdateNotes(true);
            }
        }));
        return scroll;
    }

    private View navBar(float f) {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setElevation(16.0f * f);
        BackdropView backdropView = new BackdropView(this);
        this.mBackdrop = backdropView;
        frameLayout.addView(backdropView, new FrameLayout.LayoutParams(-1, -1));
        frameLayout.addView(new GlassView(this), new FrameLayout.LayoutParams(-1, -1));
        this.mIndicator = new View(this);
        GradientDrawable gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{1301263103, 864002303, 648646655});
        gradientDrawable.setCornerRadius(30.0f * f);
        this.mIndicator.setBackground(gradientDrawable);
        LinearLayout linearLayout = new LinearLayout(this);
        this.mNav = linearLayout;
        linearLayout.setOrientation(0);
        int i = (int) (8.0f * f);
        this.mNav.setPadding(i, i, i, i);
        String[] strArr = {"状态", "工具", "日志", "说明"};
        String[] strArr2 = {"◍", "✦", "☰", "ⓘ"};
        for (int i2 = 0; i2 < 4; i2++) {
            final int tab = i2;
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(1);
            linearLayout2.setGravity(17);
            int i3 = (int) (7.0f * f);
            linearLayout2.setPadding(0, i3, 0, i3);
            TextView textView = new TextView(this);
            textView.setText(strArr2[i2]);
            textView.setTextSize(19.0f);
            textView.setGravity(17);
            TextView textView2 = new TextView(this);
            textView2.setText(strArr[i2]);
            textView2.setTextSize(10.0f);
            textView2.setGravity(17);
            linearLayout2.addView(textView);
            linearLayout2.addView(textView2);
            linearLayout2.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    SelfTestActivity.this.showTab(tab);
                }
            });
            this.mItems.add(linearLayout2);
            this.mIcons.add(textView);
            this.mLabels.add(textView2);
            this.mNav.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        }
        frameLayout.addView(this.mIndicator, new FrameLayout.LayoutParams((int) (66.0f * f), (int) (52.0f * f)));
        frameLayout.addView(this.mNav, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        int i4 = (int) (10.0f * f);
        linearLayout3.setPadding(i4, 0, i4, (int) (14.0f * f));
        linearLayout3.addView(frameLayout, new LinearLayout.LayoutParams(-1, (int) (f * 74.0f)));
        return linearLayout3;
    }

    public void showTab(int i) {
        if (this.mPanes == null) {
            return;
        }
        int i2 = 0;
        while (true) {
            View[] viewArr = this.mPanes;
            if (i2 >= viewArr.length) {
                break;
            }
            if (i2 == i) {
                viewArr[i2].setVisibility(0);
                this.mPanes[i2].setAlpha(0.0f);
                this.mPanes[i2].setTranslationY(24.0f);
                this.mPanes[i2].animate().alpha(1.0f).translationY(0.0f).setDuration(220L).setInterpolator(new DecelerateInterpolator()).start();
            } else {
                viewArr[i2].setVisibility(8);
            }
            i2++;
        }
        int i3 = 0;
        while (i3 < this.mItems.size()) {
            int i4 = i3 == i ? 1 : 0;
            TextView textView = this.mIcons.get(i3);
            int i5 = C_ACCENT;
            textView.setTextColor(i4 != 0 ? C_ACCENT : C_SUB);
            TextView textView2 = this.mLabels.get(i3);
            if (i4 == 0) {
                i5 = C_SUB;
            }
            textView2.setTextColor(i5);
            this.mLabels.get(i3).setTypeface(null, i4);
            if (i4 != 0) {
                final TextView textView3 = this.mIcons.get(i3);
                textView3.animate().cancel();
                textView3.setScaleX(1.0f);
                textView3.setScaleY(1.0f);
                textView3.animate().scaleX(1.18f).scaleY(1.18f).setDuration(140L).setInterpolator(new DecelerateInterpolator()).withEndAction(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        textView3.animate().scaleX(1.0f).scaleY(1.0f).setDuration(180L).start();
                    }
                }).start();
            } else {
                this.mIcons.get(i3).animate().cancel();
                this.mIcons.get(i3).setScaleX(1.0f);
                this.mIcons.get(i3).setScaleY(1.0f);
            }
            i3++;
        }
        this.currentTab = i;
        moveIndicator(i);
        if (i == 0) {
            refresh();
            healthAsync();
        }
    }

    private void moveIndicator(int i) {
        final View view = this.mIndicator;
        if (view == null || i >= this.mItems.size()) {
            return;
        }
        final LinearLayout linearLayout = this.mItems.get(i);
        this.mNav.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                float width = linearLayout.getWidth();
                if (width <= 0.0f || view.getWidth() <= 0) {
                    return;
                }
                float x = linearLayout.getX() + ((width - view.getWidth()) / 2.0f);
                float y = linearLayout.getY() + ((linearLayout.getHeight() - view.getHeight()) / 2.0f);
                View view2 = view;
                ObjectAnimator ofFloat = ObjectAnimator.ofFloat(view2, "translationX", view2.getTranslationX(), x);
                View view3 = view;
                ObjectAnimator ofFloat2 = ObjectAnimator.ofFloat(view3, "translationY", view3.getTranslationY(), y);
                AnimatorSet animatorSet = new AnimatorSet();
                animatorSet.playTogether(ofFloat, ofFloat2);
                animatorSet.setDuration(320L);
                animatorSet.setInterpolator(new OvershootInterpolator(0.9f));
                animatorSet.start();
            }
        });
    }

    private LinearLayout card(LinearLayout linearLayout, String str, float f) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        int i = (int) (16.0f * f);
        linearLayout2.setPadding(i, i, i, i);
        linearLayout2.setBackground(glass(24.0f * f, 385875967, f));
        linearLayout2.setElevation(0.0f);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = (int) (20.0f * f);
        linearLayout.addView(linearLayout2, layoutParams);
        if (str != null) {
            TextView textView = new TextView(this);
            textView.setText(str);
            textView.setTextSize(12.0f);
            textView.setTextColor(C_SUB);
            textView.setPadding((int) (2.0f * f), 0, 0, (int) (f * 8.0f));
            linearLayout2.addView(textView);
        }
        return linearLayout2;
    }

    private View row(String str, String str2, float f, View.OnClickListener onClickListener) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        int i = (int) (14.0f * f);
        linearLayout.setPadding(i, i, i, i);
        GradientDrawable gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{536870911, 346605567});
        gradientDrawable.setCornerRadius(18.0f * f);
        gradientDrawable.setStroke((int) Math.max(1.0f, f), 788529151);
        linearLayout.setBackground(new RippleDrawable(ColorStateList.valueOf(865055487), gradientDrawable, null));
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(15.0f);
        textView.setTextColor(C_ACCENT);
        textView.setTypeface(null, 1);
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextSize(11.0f);
        textView2.setTextColor(C_SUB);
        textView2.setPadding(0, (int) (3.0f * f), 0, 0);
        linearLayout.addView(textView2);
        linearLayout.setOnClickListener(onClickListener);
        linearLayout.setOnTouchListener(new View.OnTouchListener() {
            @Override // android.view.View.OnTouchListener
            public boolean onTouch(View view, MotionEvent motionEvent) {
                if (motionEvent.getAction() == 0) {
                    view.animate().scaleX(0.972f).scaleY(0.972f).setDuration(90L).start();
                    return false;
                }
                if (motionEvent.getAction() != 1 && motionEvent.getAction() != 3) {
                    return false;
                }
                view.animate().scaleX(1.0f).scaleY(1.0f).setDuration(160L).setInterpolator(new OvershootInterpolator(1.2f)).start();
                return false;
            }
        });
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = (int) (f * 8.0f);
        linearLayout.setLayoutParams(layoutParams);
        return linearLayout;
    }

    private Drawable glass(float f, int i, float f2) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setCornerRadius(f);
        gradientDrawable.setColor(i);
        gradientDrawable.setStroke((int) Math.max(1.0f, f2), 788529151);
        GradientDrawable gradientDrawable2 = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{452984831, 184549375, 16777215});
        gradientDrawable2.setCornerRadius(f);
        return new LayerDrawable(new Drawable[]{gradientDrawable, gradientDrawable2});
    }

    public void updateQuick() {
        if (this.mQuick == null) {
            return;
        }
        boolean readGameMode = Cfg.gameMode;
        LinearLayout linearLayout = (LinearLayout) this.mQuick;
        TextView textView = (TextView) linearLayout.getChildAt(0);
        TextView textView2 = (TextView) linearLayout.getChildAt(1);
        textView.setText(readGameMode ? "关闭高清通话" : "开启通话时保持高清");
        textView2.setText(readGameMode ? "当前：开着 · 关掉就回到系统默认" : "当前：关着 · 打开后通话也保持高清");
    }

    /** 功能项自检：每一项都在手机上真跑一遍，给出 PASS/FAIL */
    public void funcCheck() {
        say("正在跑功能自检…（几秒钟）");
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final StringBuilder out = new StringBuilder();
                int pass = 0;
                int fail = 0;
                // ① 配置读写往返（探针包名写进去再读回来，最后还原）
                String probe = "com.dsh.aegiscore.selftest";
                String prev = Cfg.customCsv();
                boolean ok1 = false;
                String why1 = "";
                try {
                    java.util.HashMap<String, String> m = new java.util.HashMap<>();
                    m.put("apps_on", probe);
                    String saved = Cfg.save(m);
                    boolean onDisk = false;
                    try {
                        java.io.File f = new java.io.File(Cfg.CONF_PATH);
                        byte[] buf = new byte[(int) f.length()];
                        java.io.FileInputStream in = new java.io.FileInputStream(f);
                        in.read(buf);
                        in.close();
                        onDisk = new String(buf, "UTF-8").contains(probe);
                    } catch (Throwable th) {
                        why1 = "读文件失败 " + th.getClass().getSimpleName() + " ";
                    }
                    Cfg.forceReload();
                    boolean inMem = Cfg.customCsv().contains(probe);
                    ok1 = saved != null && onDisk && inMem;
                    if (!ok1) {
                        why1 += "save=" + (saved == null ? "null" : "ok") + " 落盘=" + onDisk + " 读回=" + inMem;
                    }
                    m.put("apps_on", prev);
                    Cfg.save(m);
                    Cfg.forceReload();
                } catch (Throwable th) {
                    why1 = "异常 " + th;
                }
                if (!ok1) {
                    out.append("① ").append(why1).append('\n');
                }
                pass += ok1 ? 1 : 0;
                fail += ok1 ? 0 : 1;
                out.append(ok1 ? "PASS " : "FAIL ").append("① 配置读写往返\n");
                // ② 状态文件写+读
                boolean ok2 = false;
                try {
                    String txt = StateFile.selfText();
                    ok2 = txt.contains("aegiscore_state=1") && txt.contains("injected=");
                    if (!ok2) {
                        out.append("② 读到 ").append(txt.length()).append(" 字：")
                                .append(txt.length() > 80 ? txt.substring(0, 80) : txt).append('\n');
                    }
                } catch (Throwable th) {
                    out.append("状态文件异常: ").append(th).append('\n');
                }
                pass += ok2 ? 1 : 0;
                fail += ok2 ? 0 : 1;
                out.append(ok2 ? "PASS " : "FAIL ").append("② 状态文件写读\n");
                // ③ 日志写+读
                boolean ok3 = false;
                try {
                    String name = "aegiscore_selftest.txt";
                    String w = Sink.write(name, "selftest-" + System.currentTimeMillis());
                    String r = Sink.readTail(name, 64);
                    String dir = Sink.dir();
                    if (dir != null) {
                        new java.io.File(dir, name).delete();
                    }
                    ok3 = w != null && r != null && r.contains("selftest-");
                } catch (Throwable th) {
                    out.append("日志读写异常: ").append(th).append('\n');
                }
                pass += ok3 ? 1 : 0;
                fail += ok3 ? 0 : 1;
                out.append(ok3 ? "PASS " : "FAIL ").append("③ 日志写读\n");
                // ④ 配置镜像（要 root）：没 root 授权就不算失败，标成"跳过"
                boolean skip4 = false;
                boolean ok4 = false;
                if (!SetupRunner.hasRoot()) {
                    skip4 = true;
                } else {
                    ok4 = SetupRunner.mirrorConf();
                }
                if (skip4) {
                    out.append("跳过 ④ 配置镜像到 /data/misc（没拿到 root 授权：去 KernelSU/面具 里给一次）\n");
                } else {
                    pass += ok4 ? 1 : 0;
                    fail += ok4 ? 0 : 1;
                    out.append(ok4 ? "PASS " : "FAIL ").append("④ 配置镜像到 /data/misc（要 root）\n");
                }
                // ⑤ 诊断报告
                boolean ok5 = false;
                try {
                    String rep = DiagReport.build(SelfTestActivity.this);
                    ok5 = rep != null && rep.length() > 500 && rep.contains("AegisCore");
                } catch (Throwable th) {
                    out.append("诊断报告异常: ").append(th).append('\n');
                }
                pass += ok5 ? 1 : 0;
                fail += ok5 ? 0 : 1;
                out.append(ok5 ? "PASS " : "FAIL ").append("⑤ 诊断报告生成\n");
                // ⑥ 蓝牙状态读取
                boolean ok6 = false;
                try {
                    String d = BtState.describe();
                    ok6 = d != null && d.length() > 0;
                } catch (Throwable th) {
                    out.append("蓝牙读取异常: ").append(th).append('\n');
                }
                pass += ok6 ? 1 : 0;
                fail += ok6 ? 0 : 1;
                out.append(ok6 ? "PASS " : "FAIL ").append("⑥ 蓝牙状态读取\n");
                // ⑦ 系统层是否接管：属性/文件/统计/日志尾巴，任意一个成立就算
                boolean ok7 = SetupRunner.systemLayerReady() || sysLogHas("系统钩子") || sysLogHas("看门狗已启动");
                pass += ok7 ? 1 : 0;
                fail += ok7 ? 0 : 1;
                out.append(ok7 ? "PASS " : "FAIL ").append("⑦ 系统层已接管\n");
                // ⑧ 所有文件访问权限：没授权是"要你处理"，不是代码坏了
                boolean ok8 = android.os.Environment.isExternalStorageManager();
                pass += ok8 ? 1 : 0;
                out.append(ok8 ? "PASS " : "缺失 ").append("⑧ 所有文件访问权限（说明页 → 授予所有文件访问）\n");
                // ⑨ 配置热更新开关读数
                boolean ok9 = Cfg.gameMode || Cfg.blockSco || Cfg.blockCommDevice;
                pass += ok9 ? 1 : 0;
                fail += ok9 ? 0 : 1;
                out.append(ok9 ? "PASS " : "FAIL ").append("⑨ 总开关状态读取\n");
                final int p = pass;
                final int fl = fail;
                StringBuilder head = new StringBuilder("功能自检：");
                head.append(p).append(" 项通过");
                if (fl > 0) {
                    head.append("，").append(fl).append(" 项要你看一下");
                } else {
                    head.append("，没有硬性失败");
                }
                final String summary = head.toString();
                final String detail = out.toString();
                for (String line : detail.split("\n")) {
                    if (line.length() > 0) {
                        HLog.d("自检 " + line);
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        say(summary + "（详情见日志页）\n" + detail);
                        refresh();
                    }
                });
            }
        }).start();
    }


    /** 读系统层日志（pullSysLog 拷到手机存储的那份）里有没有某段字。 */
    private boolean sysLogHas(String key) {
        try {
            String t = Sink.readTail("aegiscore_sys.log", 6000);
            if (t == null) {
                return false;
            }
            int i = t.lastIndexOf(key);
            return i >= 0;
        } catch (Throwable unused) {
            return false;
        }
    }


    /** 读一次媒体/通话两条流的当前值与上限，直接显示出来。 */
    public void volumeProbe() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService("audio");
            int m = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
            int mm = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            int c = am.getStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL);
            int cm = am.getStreamMaxVolume(android.media.AudioManager.STREAM_VOICE_CALL);
            String txt = "媒体 " + m + "/" + mm + "　通话 " + c + "/" + cm + "\n蓝牙：" + BtState.describe()
                    + "\n（通话中按音量键，日志里会记\"音量采样\"与\"音量上限\"两行）";
            HLog.d("音量数值：" + txt.replace('\n', ' '));
            say(txt);
        } catch (Throwable th) {
            say("读不到音量：" + th);
        }
    }

    public void say(final String str) {
        if (str == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            // 后台线程（自检线程、联网线程）也会喊话，直接改界面会崩，交回主线程
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    say(str);
                }
            });
            return;
        }
        try {
            Toast.makeText(this, str, 0).show();
        } catch (Throwable unused) {
        }
        TextView textView = this.mTip;
        if (textView != null) {
            textView.setText(str);
        }
        this.mHandler.postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                SelfTestActivity.this.refresh();
            }
        }, 700L);
    }

    public void healthAsync() {
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final String text = SelfTestActivity.this.healthText();
                SelfTestActivity.this.runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (SelfTestActivity.this.mHealth != null) {
                            SelfTestActivity.this.mHealth.setText(text);
                        }
                    }
                });
            }
        }, "aegiscore-health").start();
    }

    public String healthText() {
        StringBuilder sb = new StringBuilder("系统层：");
        sb.append(systemLayer() == null ? "✗ 没接管（工具 → 重启系统框架）" : "✓ 活着");
        sb.append('\n');
        StateFile.pruneStale();
        Iterator<File> it = StateFile.files().iterator();
        int i = 0;
        int i2 = 0;
        while (it.hasNext()) {
            Map<String, String> read = StateFile.read(it.next(), null);
            if (read != null && !read.isEmpty()) {
                // 过期文件（进程早被杀了）不算"心跳停了"，否则界面永远挂着几个死进程
                if (StateFile.ageSeconds(read) > StateFile.STALE_SEC) {
                    continue;
                }
                if (read.get("proc") == null || read.get("proc").length() == 0) {
                    continue;
                }
                i2++;
                if (StateFile.alive(read)) {
                    i++;
                }
            }
        }
        sb.append("注入进程：");
        sb.append(i);
        sb.append(" 个活着");
        if (i2 > i) {
            sb.append("，");
            sb.append(i2 - i);
            sb.append(" 个心跳停了");
        }
        sb.append("\n蓝牙：");
        sb.append(BtState.describe());
        sb.append("\nRoot：");
        sb.append(SetupRunner.hasRoot() ? "✓ 可用" : "✗ 没拿到");
        return sb.toString();
    }

    private static long sSysLogStamp;
    private static String sSysLogText;

    private String systemLog() {
        long now = System.currentTimeMillis();
        if (now - sSysLogStamp < 10000L) {
            return sSysLogText;
        }
        sSysLogStamp = now;
        try {
            String exec = SetupRunner.exec(new String[]{"su", "-c", "tail -n 30 /data/misc/aegiscore/aegiscore_sys.log"}, 5000);
            String trim = exec == null ? null : exec.trim();
            if (trim != null && (trim.length() == 0 || trim.startsWith("su:") || trim.contains("No such file"))) {
                trim = null;
            }
            sSysLogText = trim;
        } catch (Throwable unused) {
            sSysLogText = null;
        }
        return sSysLogText;
    }

    private String sysStats() {
        long now = System.currentTimeMillis();
        if (now - sStatsStamp < 10000L) {
            return sStatsText;
        }
        sStatsStamp = now;
        sStatsText = sysStatsRaw();
        return sStatsText;
    }

    private String sysStatsRaw() {
        try {
            String exec = SetupRunner.exec(new String[]{"su", "-c", "cat /data/misc/aegiscore/aegiscore_stats.txt"}, 4000);
            if (exec == null) {
                return null;
            }
            String trim = exec.trim();
            if (trim.length() <= 0 || trim.startsWith("su:")) {
                return null;
            }
            if (trim.contains("No such file")) {
                return null;
            }
            return trim;
        } catch (Throwable unused) {
            return null;
        }
    }

    private String systemLayer() {
        long now = System.currentTimeMillis();
        if (now - sSysLayerStamp < 15000L) {
            return sSysLayerText;
        }
        sSysLayerStamp = now;
        sSysLayerText = systemLayerRaw();
        return sSysLayerText;
    }

    private String systemLayerRaw() {
        String readTail;
        try {
            String string = Settings.Global.getString(getContentResolver(), "aegiscore_sys_mark");
            if (string != null) {
                if (string.length() > 0) {
                    return string;
                }
            }
        } catch (Throwable unused) {
        }
        try {
            Object invoke = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "sys.aegiscore.sys");
            if (invoke != null && !invoke.toString().trim().isEmpty()) {
                return invoke.toString().trim();
            }
        } catch (Throwable unused2) {
        }
        try {
            String exec = SetupRunner.exec(new String[]{"su", "-c", "tail -n 1 /data/misc/aegiscore/aegiscore_sys.txt"}, 4000);
            if (exec != null && exec.trim().length() > 0 && !exec.startsWith("su:")) {
                return exec.trim();
            }
        } catch (Throwable unused3) {
        }
        try {
            if (Sink.dir() != null && (readTail = Sink.readTail("/aegiscore_system_hook.txt", 4096)) != null) {
                String[] split = readTail.split("\n");
                for (int length = split.length - 1; length >= 0; length--) {
                    if (split[length].trim().length() > 0) {
                        return split[length].trim();
                    }
                }
            }
        } catch (Throwable unused4) {
        }
        return null;
    }

    private String versions() {
        StringBuilder sb = new StringBuilder();
        String[] strArr = {"com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "com.tencent.wemeet", "com.tencent.wemeet.meeting", "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite", "com.smile.gifmaker", "com.kuaishou.nebula"};
        String[] strArr2 = {"微信", "QQ", "TIM", "腾讯会议", "腾讯会议(旧包)", "抖音", "抖音极速", "快手", "快手极速"};
        for (int i = 0; i < strArr.length; i++) {
            try {
                PackageInfo packageInfo = getPackageManager().getPackageInfo(strArr[i], 0);
                sb.append(strArr2[i]);
                sb.append(' ');
                sb.append(packageInfo.versionName);
                sb.append('(');
                sb.append(packageInfo.getLongVersionCode());
                sb.append(") ");
            } catch (Throwable unused) {
                sb.append(strArr2[i]);
                sb.append(" 未安装 ");
            }
        }
        sb.append("Android ");
        sb.append(Build.VERSION.RELEASE);
        sb.append('(');
        sb.append(Build.VERSION.SDK_INT);
        sb.append(')');
        return sb.toString();
    }

    public void refresh() {
        if (!this.mResumed || this.mStatus == null || this.mRefreshing) {
            return;
        }
        this.mRefreshing = true;
        try {
            // 用户直接手改 /sdcard 的配置而没开 App 时，/data/misc 的镜像会一直是旧的，
            // 微信/QQ 读到的就是旧配置 —— 发现 mtime 变了就顺手刷一次镜像
            long mod = new java.io.File(Cfg.CONF_PATH).lastModified();
            if (mod > 0 && mod != this.mConfMod) {
                this.mConfMod = mod;
                new Thread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        try {
                            SetupRunner.mirrorConf();
                            SetupRunner.pullSysLog();
                        } catch (Throwable unused) {
                        }
                    }
                }).start();
            }
        } catch (Throwable unused) {
        }
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                try {
                    final String[] buildPanels = SelfTestActivity.this.buildPanels();
                    SelfTestActivity.this.runOnUiThread(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            if (SelfTestActivity.this.mStatus != null && !buildPanels[0].equals(SelfTestActivity.this.mStatus.getText().toString())) {
                                SelfTestActivity.this.mStatus.setText(buildPanels[0]);
                            }
                            String filterLog = SelfTestActivity.this.filterLog(buildPanels[1]);
                            if (SelfTestActivity.this.mLog == null || filterLog.equals(SelfTestActivity.this.mLog.getText().toString())) {
                                return;
                            }
                            SelfTestActivity.this.mLog.setText(filterLog);
                        }
                    });
                } catch (Throwable unused) {
                } finally {
                    // 一旦卡在这里没复位，界面就再也不刷新了（原来只有正常路径会复位）
                    SelfTestActivity.this.mRefreshing = false;
                }
            }
        }).start();
    }

    public String[] buildPanels() {
        String str;
        StringBuilder sb = new StringBuilder();
        Map<String, String> stateFor = DiagReport.stateFor(getPackageName());
        if (stateFor.isEmpty()) {
            sb.append("本 App 注入：没有记录 ✗\n");
        } else if (StateFile.alive(stateFor)) {
            sb.append("本 App 注入：是 ✓（");
            sb.append(StateFile.ageSeconds(stateFor));
            sb.append(" 秒前心跳）\n");
        } else {
            sb.append("本 App 注入：");
            sb.append("1".equals(stateFor.get("injected")) ? "曾经是" : "否");
            sb.append("（心跳 ");
            sb.append(StateFile.ageSeconds(stateFor));
            sb.append(" 秒前）\n");
        }
        sb.append("版本：");
        sb.append(versions());
        sb.append("\n系统层：");
        String systemLayer = systemLayer();
        if (systemLayer == null) {
            systemLayer = "没有记号（作用域勾了系统框架吗？）";
        }
        sb.append(systemLayer);
        sb.append('\n');
        String sysStats = sysStats();
        if (sysStats != null) {
            sb.append("拦截记录：");
            sb.append(sysStats);
            sb.append('\n');
        }
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        Iterator<File> it = StateFile.files().iterator();
        while (it.hasNext()) {
            Map<String, String> read = StateFile.read(it.next(), null);
            if (read != null && !read.isEmpty() && (str = read.get("proc")) != null && !str.isEmpty()) {
                if (str.contains(":")) {
                    str = str.substring(0, str.indexOf(58));
                }
                int[] iArr = (int[]) linkedHashMap.get(str);
                if (iArr == null) {
                    iArr = new int[6];
                    linkedHashMap.put(str, iArr);
                }
                if (StateFile.alive(read)) {
                    iArr[0] = iArr[0] + 1;
                }
                iArr[1] = iArr[1] + 1;
                iArr[2] = iArr[2] + StateFile.num(read, "sco");
                iArr[3] = iArr[3] + StateFile.num(read, "mic");
                iArr[4] = iArr[4] + StateFile.num(read, "track");
                iArr[5] = iArr[5] + StateFile.num(read, "errs");
            }
        }
        sb.append("\n各进程状态：\n");
        if (linkedHashMap.isEmpty()) {
            sb.append("  （还没有记录）\n");
        }
        for (Object o : linkedHashMap.entrySet()) {
            Map.Entry entry = (Map.Entry) o;
            int[] iArr2 = (int[]) entry.getValue();
            sb.append("  ");
            sb.append((String) entry.getKey());
            sb.append("：");
            sb.append(iArr2[0] > 0 ? "活着" : "心跳停");
            sb.append(' ');
            sb.append(iArr2[0]);
            sb.append('/');
            sb.append(iArr2[1]);
            sb.append(" 个子进程 拦SCO ");
            sb.append(iArr2[2]);
            sb.append(" 麦 ");
            sb.append(iArr2[3]);
            sb.append(" 音轨 ");
            sb.append(iArr2[4]);
            sb.append(" 异常 ");
            sb.append(iArr2[5]);
            sb.append('\n');
        }
        sb.append("  （微信/QQ 不在作用域里、由系统层代管，这里看不到它们的进程是正常的）\n");
        sb.append("\n监听的应用：\n  ");
        // 七个应用全都列出来，开/关一目了然——「关」就是连系统层一起放行，不是只关 App 层
        // （应用个数随 BUILTIN_APPS / EXTRA_APPS 变，别写死）
        StringBuilder sbApps = new StringBuilder();
        for (int i = 0; i < Cfg.BUILTIN_APPS.length; i++) {
            sbApps.append(Cfg.BUILTIN_NAMES[i]);
            sbApps.append(Cfg.appEnabled(Cfg.BUILTIN_APPS[i]) ? " 开" : " 关");
            sbApps.append("　");
        }
        for (int i2 = 0; i2 < Cfg.EXTRA_APPS.length; i2++) {
            sbApps.append(Cfg.EXTRA_APPS[i2][1]);
            sbApps.append(Cfg.appEnabled(Cfg.EXTRA_APPS[i2][0]) ? " 开" : " 关");
            sbApps.append("　");
        }
        for (String c : Cfg.CUSTOM_APPS) {
            sbApps.append(c);
            sbApps.append(Cfg.appEnabled(c) ? " 开" : " 关");
            sbApps.append("　");
        }
        sb.append(sbApps.toString().trim());
        sb.append("\n  （关＝系统层也不碰它，不只是 App 层）");
        if (Cfg.CUSTOM_APPS.length == 0) {
            sb.append("\n  （还想管别的 App：配置里加一行 apps_on=包名,包名，保存后 5 秒生效）");
        }
        sb.append("\n");
        ArrayList arrayList = new ArrayList();
        Iterator<File> it2 = StateFile.files().iterator();
        while (it2.hasNext()) {
            File next = it2.next();
            ArrayList arrayList2 = new ArrayList();
            Object procObj = StateFile.read(next, arrayList2).get("proc");
            String strProc = procObj == null ? null : procObj.toString();
            if (strProc == null || strProc.length() == 0) {
                strProc = next.getName();
            }
            for (int i3 = 0; i3 < arrayList2.size(); i3++) {
                arrayList.add("[" + strProc + "] " + arrayList2.get(i3));
            }
        }
        StringBuilder sb2 = new StringBuilder();
        sb2.append(Cfg.verbose ? "实时日志：开（每次调用都记）" : "实时日志：关（只记 拦截/注入/异常）");
        sb2.append("\n\n");
        String sysLog = systemLog();
        if (sysLog != null) {
            sb2.append("—— 系统层（最近 30 行）——\n");
            sb2.append(sysLog);
            sb2.append("\n\n");
        }
        for (int max = Math.max(0, arrayList.size() - 120); max < arrayList.size(); max++) {
            sb2.append((String) arrayList.get(max));
            sb2.append('\n');
        }
        if (arrayList.isEmpty()) {
            sb2.append("（还没有事件）");
        }
        return new String[]{sb.toString(), sb2.toString()};
    }

    public void oneClick() {
        if (!DiagReport.hasAllFilesAccess(this)) {
            say("先给「所有文件访问」权限");
            openAllFiles();
        } else {
            say("正在后台重启微信/QQ…");
            SetupRunner.prepare(this, new SetupRunner.Callback() {
                @Override // com.dsh.aegiscore.SetupRunner.Callback
                public void done(final List<String> list, final boolean z) {
                    SelfTestActivity.this.runOnUiThread(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            StringBuilder sb = new StringBuilder();
                            Iterator it = list.iterator();
                            while (it.hasNext()) {
                                sb.append((String) it.next());
                                sb.append('\n');
                            }
                            SelfTestActivity.this.say(z ? "搞定：可以打电话试了" : "没完全成功，看看下面的记录");
                            if (SelfTestActivity.this.mTip != null) {
                                SelfTestActivity.this.mTip.setText(sb.toString());
                            }
                            SelfTestActivity.this.refresh();
                        }
                    });
                }
            });
        }
    }

    public void runAllChecks() {
        say("开始全套自检…");
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final StringBuilder sb = new StringBuilder();
                try {
                    sb.append(SelfTestActivity.this.gameProbe());
                    sb.append('\n');
                    Thread.sleep(400L);
                    sb.append(SelfTestActivity.this.scotest());
                    sb.append('\n');
                } catch (Throwable th) {
                    sb.append("自检异常：");
                    sb.append(th);
                    sb.append('\n');
                }
                SelfTestActivity.this.runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        SelfTestActivity.this.say("全套自检跑完");
                        if (SelfTestActivity.this.mTip != null) {
                            SelfTestActivity.this.mTip.setText(sb.toString());
                        }
                        SelfTestActivity.this.refresh();
                    }
                });
            }
        }).start();
    }

    public String gameProbe() {
        if (this.mAm == null) {
            return "拿不到 AudioManager";
        }
        String before = Sink.readTail(Sink.LOG_NAME, 65536);
        int micBefore = countIn(before, "音源 7 -> ");
        int usageBefore = countIn(before, "-> MEDIA");
        StringBuilder sb = new StringBuilder();
        AudioRecord rec = null;
        AudioTrack trk = null;
        try {
            int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) {
                minBuf = 4096;
            }
            // 录音和播放的声道掩码不是一套：CHANNEL_IN_MONO 是"输入掩码"，
            // 拿去建 AudioTrack 会抛 UnsupportedOperationException: Unsupported channel ——
            // 这就是"两个自检都用不了"的直接原因。这里分开建。
            AudioFormat inFmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(16000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();
            AudioFormat outFmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(16000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            try {
                rec = new AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                        .setAudioFormat(inFmt)
                        .setBufferSizeInBytes(minBuf)
                        .build();
            } catch (Throwable thRec) {
                String m = String.valueOf(thRec);
                sb.append(m.contains("Permission") || m.contains("Security")
                        ? "录音权限没给（去 系统设置 → 应用 → AegisCore → 麦克风 打开）"
                        : "建 AudioRecord 失败：" + m);
                sb.append('\n');
            }
            try {
                trk = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                        .setAudioFormat(outFmt)
                        .setBufferSizeInBytes(minBuf)
                        .build();
            } catch (Throwable thTrk) {
                sb.append("建 AudioTrack 失败：");
                sb.append(String.valueOf(thTrk));
                sb.append('\n');
            }
            if (rec != null && trk != null) {
                sb.append("建了 AudioRecord(音源=");
                sb.append(rec.getAudioSource());
                sb.append(") + AudioTrack(usage=");
                sb.append(trk.getAudioAttributes().getUsage());
                sb.append(")");
            }
        } catch (Throwable th) {
            sb.append("建对象失败：");
            sb.append(th);
        } finally {
            if (rec != null) {
                try {
                    rec.release();
                } catch (Throwable unused) {
                }
            }
            if (trk != null) {
                try {
                    trk.release();
                } catch (Throwable unused2) {
                }
            }
        }
        try {
            Thread.sleep(400L);
        } catch (InterruptedException unused3) {
        }
        String after = Sink.readTail(Sink.LOG_NAME, 65536);
        int micAfter = countIn(after, "音源 7 -> ");
        int usageAfter = countIn(after, "-> MEDIA");
        sb.append("\n音源改写：");
        sb.append(micAfter - micBefore);
        sb.append(" 次 / 用途改写：");
        sb.append(usageAfter - usageBefore);
        sb.append(" 次");
        if (micAfter - micBefore <= 0 && usageAfter - usageBefore <= 0) {
            sb.append("（没拦到：本进程没注入？）");
        }
        return sb.toString();
    }

    public String scotest() {
        if (this.mAm == null) {
            return "拿不到 AudioManager";
        }
        String readTail = Sink.readTail(Sink.LOG_NAME, 65536);
        int countIn = countIn(readTail, "拦 startBluetoothSco") + countIn(readTail, "拦 setBluetoothScoOn");
        try {
            this.mAm.setMode(3);
            this.mAm.startBluetoothSco();
            this.mAm.setBluetoothScoOn(true);
        } catch (Throwable unused) {
        }
        try {
            Thread.sleep(600L);
        } catch (InterruptedException unused2) {
        }
        try {
            this.mAm.setBluetoothScoOn(false);
            this.mAm.stopBluetoothSco();
            this.mAm.setMode(0);
        } catch (Throwable unused3) {
        }
        String readTail2 = Sink.readTail(Sink.LOG_NAME, 65536);
        int countIn2 = countIn(readTail2, "拦 startBluetoothSco") + countIn(readTail2, "拦 setBluetoothScoOn");
        StringBuilder sb = new StringBuilder("SCO 拦截：");
        int i = countIn2 - countIn;
        sb.append(i);
        sb.append(" 次");
        if (i <= 0) {
            sb.append(BtState.a2dp() ? "（没拦到：本进程没注入？）" : "（没连耳机时按设计完全放行）");
        }
        return sb.toString();
    }

    private void routeTest() {
        if (this.mAm == null) {
            say("拿不到 AudioManager");
            return;
        }
        StringBuilder sb = new StringBuilder();
        AudioDeviceInfo audioDeviceInfo = null;
        try {
            AudioDeviceInfo[] devices = this.mAm.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (int i = 0; i < devices.length; i++) {
                AudioDeviceInfo audioDeviceInfo2 = devices[i];
                if (audioDeviceInfo2.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                    audioDeviceInfo = audioDeviceInfo2;
                    break;
                }
            }
        } catch (Throwable th) {
            sb.append("抛异常：");
            sb.append(th.getClass().getSimpleName());
        }
        if (audioDeviceInfo == null) {
            say("没找到 A2DP 设备");
            return;
        }
        try {
            sb.append(this.mAm.setCommunicationDevice(audioDeviceInfo) ? "系统认了 A2DP 当通信设备 ✓" : "系统拒了（返回 false）");
            this.mAm.clearCommunicationDevice();
        } catch (Throwable th2) {
            sb.append("setCommunicationDevice 抛异常：");
            sb.append(th2.getMessage());
        }
        if (HookState.attached) {
            sb.append("\n（注意：本 App 也被模块注入，这个结论不一定代表系统本身的态度）");
        }
        say(sb.toString());
    }

    public void exportBundle() {
        say("正在打包诊断…");
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                String str = null;
                try {
                    SetupRunner.captureSystemAudio();
                    SelfTestActivity selfTestActivity = SelfTestActivity.this;
                    str = DiagBundle.make(selfTestActivity, DiagReport.build(selfTestActivity));
                } catch (Throwable unused) {
                    str = null;
                }
                final String strF = str;
                SelfTestActivity.this.runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        String str2;
                        SelfTestActivity selfTestActivity2 = SelfTestActivity.this;
                        if (strF == null) {
                            str2 = "打包失败：先给「所有文件访问」权限";
                        } else {
                            str2 = "诊断包已生成：" + strF;
                        }
                        selfTestActivity2.say(str2);
                    }
                });
            }
        }).start();
    }

    public void openLogFolder() {
        try {
            String str = Sink.dir();
            if (str == null) {
                say("还没有日志目录，先给文件权限");
                return;
            }
            // 目录可能还没建（一条日志都没写过就先点进来），先建好再去打开，不然文件管理器会跳回 Download
            new java.io.File(str).mkdirs();
            Intent intent = new Intent("android.intent.action.VIEW");
            intent.setDataAndType(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/" + Sink.APP_DIR), "vnd.android.document/directory");
            intent.addFlags(1);
            startActivity(intent);
        } catch (Throwable th) {
            say("打不开文件管理器：" + th.getClass().getSimpleName());
        }
    }

    /** 弹窗内容区：内容短就自适应，超过屏幕 58% 就固定高度并可以上下滑。 */
    static class CappedScroll extends ScrollView {
        int maxH;

        CappedScroll(Context context) {
            super(context);
        }

        @Override // android.widget.ScrollView, android.widget.FrameLayout, android.view.View
        protected void onMeasure(int i, int i2) {
            super.onMeasure(i, i2);
            if (this.maxH > 0 && getMeasuredHeight() > this.maxH) {
                super.onMeasure(i, View.MeasureSpec.makeMeasureSpec(this.maxH, View.MeasureSpec.EXACTLY));
            }
        }
    }

    private static final String NOTES_KEY = "notes_seen";
    private static final String PREF_UI = "aegis_ui";
    private boolean mNotesChecked = false;
    /** 本次运行里已经弹过更新说明：点「取消」也不再反复弹。 */
    private boolean mNotesShown = false;
    private boolean mDonateChecked = false;

    static class Sheet {
        LinearLayout bar;
        LinearLayout body;
        Dialog dlg;

        Sheet() {
        }
    }

    /** 弹窗面板：深色近实底 + 顶部一道白光 + 亮描边，跟一级菜单卡片同一套光边。 */
    private Drawable sheetGlass(float f) {
        GradientDrawable base = new GradientDrawable();
        base.setColor(0xCC0A0E15);
        base.setCornerRadius(f);
        base.setStroke((int) Math.max(2.0f, f * 0.055f), 0x4DFFFFFF);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x22FFFFFF, 0x0AFFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(f);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{base, sheen});
        return ld;
    }


    /** 按文字长短定高：内容少就矮一点，按钮照样贴在最下面。 */
    private void barBottomFit(Sheet sheet, float maxRatio, String text, float textSize) {
        try {
            int wpx = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            int textW = wpx - (int) (getResources().getDisplayMetrics().density * 44.0f);
            TextView probe = new TextView(this);
            probe.setTextSize(textSize);
            probe.setText(text);
            probe.setLineSpacing(getResources().getDisplayMetrics().density * 6.0f, 1.0f);
            probe.measure(View.MeasureSpec.makeMeasureSpec(textW, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            float f = getResources().getDisplayMetrics().density;
            int need = probe.getMeasuredHeight() + (int) (f * 46.0f) + (int) (f * 150.0f);
            int max = (int) (getResources().getDisplayMetrics().heightPixels * maxRatio);
            View scroll = (View) sheet.body.getParent();
            ViewGroup.LayoutParams lp = scroll.getLayoutParams();
            lp.height = Math.max(Math.min(need, max), (int) (f * 56.0f));
            scroll.setLayoutParams(lp);
        } catch (Throwable unused) {
        }
    }


    private Sheet sheet(float f, String str) {
        Sheet sheet = new Sheet();
        sheet.dlg = new Dialog(this);
        sheet.dlg.requestWindowFeature(1);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        // 纯半透明玻璃（不截图、不折射）：底透出来，边上有光
        linearLayout.setBackground(sheetGlass(28.0f * f));
        int i = (int) (22.0f * f);
        linearLayout.setPadding(i, i, i, (int) (16.0f * f));
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(18.0f);
        textView.setTextColor(-854529);
        textView.setTypeface(null, 1);
        linearLayout.addView(textView);
        sheet.body = new LinearLayout(this);
        sheet.body.setOrientation(1);
        CappedScroll cappedScroll = new CappedScroll(this);
        cappedScroll.maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        cappedScroll.setVerticalScrollBarEnabled(false);
        cappedScroll.setOverScrollMode(2);
        cappedScroll.addView(sheet.body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = (int) (8.0f * f);
        linearLayout.addView(cappedScroll, layoutParams);
        sheet.bar = new LinearLayout(this);
        sheet.bar.setOrientation(0);
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams2.topMargin = (int) (f * 18.0f);
        linearLayout.addView(sheet.bar, layoutParams2);
        sheet.dlg.setContentView(linearLayout);
        Window window = sheet.dlg.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f), -2);
            window.addFlags(2);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.45f;
            window.setAttributes(attributes);
        }
        return sheet;
    }

    private TextView sheetBtn(float f, String str, boolean z, View.OnClickListener onClickListener) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(15.0f);
        textView.setGravity(17);
        GradientDrawable gradientDrawable = new GradientDrawable();
        if (z) {
            textView.setTextColor(-16051680);
            textView.setTypeface(null, 1);
            gradientDrawable.setColor(-218103809);
        } else {
            textView.setTextColor(-3682074);
            gradientDrawable.setColor(536870911);
            gradientDrawable.setStroke((int) (f * 1.0f), 654311423);
        }
        gradientDrawable.setCornerRadius(22.0f * f);
        textView.setBackground(gradientDrawable);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, (int) (46.0f * f), 1.0f);
        layoutParams.rightMargin = (int) (f * 10.0f);
        textView.setLayoutParams(layoutParams);
        textView.setOnClickListener(onClickListener);
        return textView;
    }

    static class PillSwitch extends View {
        private float anim;
        private final float d;
        private final Paint edge;
        private final Paint knob;
        private Runnable listener;
        private boolean on;
        private final RectF rf;
        private ValueAnimator running;
        private final Paint track;

        private static int mix(int i, int i2, float f) {
            int b = i & 255;
            int g = (i >> 8) & 255;
            int r = (i >> 16) & 255;
            int a = (i >>> 24) & 255;
            int b2 = i2 & 255;
            int g2 = (i2 >> 8) & 255;
            int r2 = (i2 >> 16) & 255;
            int a2 = (i2 >>> 24) & 255;
            int bb = (int) (b + ((b2 - b) * f));
            int gg = (int) (g + ((g2 - g) * f));
            int rr = (int) (r + ((r2 - r) * f));
            int aa = (int) (a + ((a2 - a) * f));
            return (aa << 24) | (rr << 16) | (gg << 8) | bb;
        }

        PillSwitch(Context context) {
            super(context);
            this.track = new Paint(1);
            Paint paint = new Paint(1);
            this.edge = paint;
            Paint paint2 = new Paint(1);
            this.knob = paint2;
            this.rf = new RectF();
            float f = context.getResources().getDisplayMetrics().density;
            this.d = f;
            setLayerType(1, null);
            paint2.setColor(-525825);
            paint2.setStyle(Paint.Style.FILL);
            paint2.setShadowLayer(2.0f * f, 0.0f, f * 1.0f, 1711276032);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(f * 1.0f);
            paint.setColor(872415231);
            setClickable(true);
            setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    PillSwitch.this.setChecked(!PillSwitch.this.on, true);
                }
            });
        }

        void setListener(Runnable runnable) {
            this.listener = runnable;
        }

        boolean isOnState() {
            return this.on;
        }

        void setChecked(boolean z, boolean z2) {
            this.on = z;
            float f = z ? 1.0f : 0.0f;
            ValueAnimator valueAnimator = this.running;
            if (valueAnimator != null) {
                valueAnimator.cancel();
            }
            if (!z2) {
                this.anim = f;
                invalidate();
            } else {
                ValueAnimator ofFloat = ValueAnimator.ofFloat(this.anim, f);
                this.running = ofFloat;
                ofFloat.setDuration(150L);
                this.running.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                    public void onAnimationUpdate(ValueAnimator valueAnimator2) {
                        PillSwitch.this.anim = ((Float) valueAnimator2.getAnimatedValue()).floatValue();
                        PillSwitch.this.invalidate();
                    }
                });
                this.running.start();
            }
            Runnable runnable = this.listener;
            if (runnable != null) {
                runnable.run();
            }
        }

        @Override // android.view.View
        protected void onMeasure(int i, int i2) {
            float f = this.d;
            setMeasuredDimension((int) (46.0f * f), (int) (f * 26.0f));
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float f = height / 2.0f;
            this.rf.set(0.0f, 0.0f, width, height);
            this.track.setColor(mix(-419430401, -13315175, this.anim));
            canvas.drawRoundRect(this.rf, f, f, this.track);
            this.edge.setColor(mix(855638016, 0, this.anim));
            canvas.drawRoundRect(this.rf, f, f, this.edge);
            float f2 = this.d;
            float f3 = f - (f2 * 3.0f);
            float f4 = (f2 * 3.0f) + f3;
            canvas.drawCircle(f4 + ((((width - (f2 * 3.0f)) - f3) - f4) * this.anim), f, f3, this.knob);
        }
    }

    private View settingRow(float f, String str, PillSwitch pillSwitch) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(15.0f);
        textView.setTextColor(-1511685);
        linearLayout.addView(textView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
        layoutParams.leftMargin = (int) (f * 10.0f);
        linearLayout.addView(pillSwitch, layoutParams);
        return linearLayout;
    }

    private TextView sectionLabel(float f, String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(11.5f);
        textView.setTextColor(0xFF7E8AA6);
        textView.setPadding((int) (f * 4.0f), (int) (f * 10.0f), (int) (f * 4.0f), (int) (f * 4.0f));
        return textView;
    }

    private void syncSwitch() {
        Switch r1 = this.mHeroSwitch;
        if (r1 != null) {
            r1.setChecked(Cfg.gameMode);
        }
    }

    private void armNow() {
        try {
            HashMap<String, String> hashMap = new HashMap<>();
            hashMap.put("cmd", "on-" + System.currentTimeMillis());
            String saved = Cfg.save(hashMap);
            if (saved == null) {
                say("没写成配置文件：先去「说明 → 授予所有文件访问」");
                return;
            }
            SetupRunner.mirrorConf();
            say("已启动接管，2 秒内生效（日志：收到命令：立即启动接管）");
            HLog.d("App 发命令：立即启动接管");
        } catch (Throwable th) {
            say("启动失败：" + th);
        }
    }

    private void probeSymbols() {
        say("正在查符号…（要 root，几秒）");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String text = SetupRunner.probeSymbols();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        say(text);
                        refresh();
                    }
                });
            }
        }).start();
    }

    /** 「更多自检」二级菜单：低频自检收这里，工具页只留常用项。 */
    private void showMoreChecks() {
        final float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "更多自检");
        sheet.body.addView(row("立即启动接管", "不用等熔断计时：清熔断、清计数，马上按现在的开关开始拦", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.armNow();
            }
        }));
        sheet.body.addView(row("查音频符号（免重启）", "不装 native 模块也能看：system_server 里哪个库有我们想要的符号", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.probeSymbols();
            }
        }));
        sheet.body.addView(row("试一次 A2DP 通信路由", "看系统认不认把 A2DP 当通信设备（只试不占）", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.routeTest();
            }
        }));
        sheet.body.addView(row("单项：游戏开麦自检", "只造一条通话录音/播放，看改写有没有生效", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                if (SelfTestActivity.this.needRecordPermission()) {
                    SelfTestActivity.this.say("正在后台自检…");
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final String str = SelfTestActivity.this.gameProbe();
                            SelfTestActivity.this.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    SelfTestActivity.this.say(str);
                                    SelfTestActivity.this.refresh();
                                }
                            });
                        }
                    }).start();
                }
            }
        }));
        sheet.body.addView(row("功能自检（全部）", "配置/日志/状态/镜像/诊断包/蓝牙逐项跑，给出通过几项", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.funcCheck();
            }
        }));
        sheet.bar.addView(sheetBtn(f, "检查更新", false, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                checkForUpdate(true);
            }
        }), new LinearLayout.LayoutParams(0, (int) (44.0f * f), 1.0f));
        sheet.bar.addView(sheetBtn(f, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        }), new LinearLayout.LayoutParams(0, (int) (44.0f * f), 1.0f));
        sheet.dlg.show();
    }

    /** 备份 / 恢复配置：收成二级菜单，工具页只留一个入口。 */
    private void showConfTools() {
        final float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "配置备份");
        sheet.body.addView(row("备份配置", "存一份到 Download/AegisCore/backup_时间.conf", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.backupConf();
            }
        }));
        sheet.body.addView(row("恢复配置", "从最近一份备份还原（会覆盖当前设置）", f, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.restoreConf();
            }
        }));
        sheet.bar.addView(sheetBtn(f, "关闭", false, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        }), new LinearLayout.LayoutParams(-1, (int) (44.0f * f)));
        sheet.dlg.show();
    }

    public void showSettings() {
        final String[] strArr = {"game_mode", "block_sco", "block_comm_device", "hide_sco_devices", "force_mic", "voice_to_media", "keep_mode_normal", "only_a2dp", "legacy"};
        String[] strArr2 = {"游戏开麦（总开关）", "拦 SCO 请求", "拦通信设备请求", "设备表藏掉 SCO（仅 App 层）", "录音换手机麦克风（仅 App 层）", "播放用途改媒体（仅 App 层）", "通话时保持普通模式", "只在连着 A2DP 时拦", "1.1.3 兼容模式（不跟拦系统内部 SCO）"};
        String readConfForApp = Cfg.readConfForApp();
        // 下标 0..7 是原来的八个位，8 是新增的「1.1.3 兼容模式」——它不跟着总开关联动
        final boolean[] zArr = new boolean[9];
        for (int i = 0; i < 8; i++) {
            zArr[i] = Cfg.flagOf(readConfForApp, strArr[i], true);
        }
        zArr[8] = Cfg.flagOf(readConfForApp, "legacy", true);
        final boolean[] logOn = {Cfg.flagOf(readConfForApp, "verbose", true)};
        final boolean[] builtinOn = new boolean[Cfg.BUILTIN_APPS.length];
        for (int i2 = 0; i2 < Cfg.BUILTIN_APPS.length; i2++) {
            builtinOn[i2] = !Cfg.isOff(Cfg.BUILTIN_APPS[i2]);
        }
        final boolean[] extraOn = new boolean[Cfg.EXTRA_APPS.length];
        for (int i3 = 0; i3 < Cfg.EXTRA_APPS.length; i3++) {
            extraOn[i3] = Cfg.appEnabled(Cfg.EXTRA_APPS[i3][0]);
        }
        final boolean[] gmTouched = {false};
        float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "精细设置");
        sheet.body.addView(sectionLabel(f, "核心开关"));
        for (int i4 = 0; i4 < 9; i4++) {
            final int idx = i4;
            final PillSwitch pillSwitch = new PillSwitch(this);
            pillSwitch.setChecked(zArr[i4], false);
            pillSwitch.setListener(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    zArr[idx] = pillSwitch.isOnState();
                    if (idx == 0) {
                        gmTouched[0] = true;
                    }
                }
            });
            sheet.body.addView(settingRow(f, strArr2[i4], pillSwitch), new LinearLayout.LayoutParams(-1, (int) (44.0f * f)));
        }
        sheet.body.addView(sectionLabel(f, "日志"));
        final PillSwitch logSwitch = new PillSwitch(this);
        logSwitch.setChecked(logOn[0], false);
        logSwitch.setListener(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                logOn[0] = logSwitch.isOnState();
            }
        });
        sheet.body.addView(settingRow(f, "实时日志（关掉只记关键行）", logSwitch), new LinearLayout.LayoutParams(-1, (int) (44.0f * f)));
        sheet.body.addView(sectionLabel(f, "监听的应用"));
        for (int i5 = 0; i5 < Cfg.BUILTIN_APPS.length; i5++) {
            final int idx2 = i5;
            final PillSwitch pillSwitch2 = new PillSwitch(this);
            pillSwitch2.setChecked(builtinOn[i5], false);
            pillSwitch2.setListener(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    builtinOn[idx2] = pillSwitch2.isOnState();
                }
            });
            sheet.body.addView(settingRow(f, Cfg.BUILTIN_NAMES[i5] + "（" + Cfg.BUILTIN_APPS[i5] + "）", pillSwitch2), new LinearLayout.LayoutParams(-1, (int) (44.0f * f)));
        }
        for (int i6 = 0; i6 < Cfg.EXTRA_APPS.length; i6++) {
            final int idx3 = i6;
            final PillSwitch pillSwitch3 = new PillSwitch(this);
            pillSwitch3.setChecked(extraOn[i6], false);
            pillSwitch3.setListener(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    extraOn[idx3] = pillSwitch3.isOnState();
                }
            });
            sheet.body.addView(settingRow(f, Cfg.EXTRA_APPS[i6][1], pillSwitch3), new LinearLayout.LayoutParams(-1, (int) (44.0f * f)));
        }
        TextView sheetBtn = sheetBtn(f, "取消", false, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        });
        TextView sheetBtn2 = sheetBtn(f, "保存", true, new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                java.util.Map<String, String> hashMap = new java.util.HashMap<>();
                boolean z = zArr[0];
                for (int i7 = 1; i7 < 8; i7++) {
                    if (!zArr[i7]) {
                        z = false;
                    }
                }
                if (gmTouched[0]) {
                    z = zArr[0];
                    for (int i9 = 1; i9 < 8; i9++) {
                        zArr[i9] = z;
                    }
                }
                hashMap.put("game_mode", z ? "1" : "0");
                for (int i8 = 0; i8 < strArr.length; i8++) {
                    if (i8 != 0) {
                        hashMap.put(strArr[i8], zArr[i8] ? "1" : "0");
                    }
                }
                hashMap.put("verbose", logOn[0] ? "1" : "0");
                StringBuilder sb = new StringBuilder();
                for (int i9 = 0; i9 < extraOn.length; i9++) {
                    if (i9 > 0) {
                        sb.append(',');
                    }
                    sb.append(extraOn[i9] ? '1' : '0');
                }
                hashMap.put("apps_extra", sb.toString());
                StringBuilder sb2 = new StringBuilder();
                for (int i10 = 0; i10 < builtinOn.length; i10++) {
                    if (!builtinOn[i10]) {
                        if (sb2.length() > 0) {
                            sb2.append(',');
                        }
                        sb2.append(Cfg.BUILTIN_APPS[i10]);
                    }
                }
                String oldOff = Cfg.appsOff == null ? "" : Cfg.appsOff;
                for (String one : oldOff.split(",")) {
                    String p1 = one.trim();
                    if (p1.length() == 0) {
                        continue;
                    }
                    boolean isBuiltin = false;
                    for (String b : Cfg.BUILTIN_APPS) {
                        if (b.equals(p1)) {
                            isBuiltin = true;
                            break;
                        }
                    }
                    if (isBuiltin || p1.equals(Cfg.base(p1)) == false) {
                        continue;
                    }
                    if (sb2.length() > 0) {
                        sb2.append(',');
                    }
                    sb2.append(p1);
                }
                hashMap.put("apps_off", sb2.toString());
                String saved = Cfg.save(hashMap);
                if (saved == null) {
                    SelfTestActivity.this.say("没写成配置文件：先去「说明 → 授予所有文件访问」，再来一次");
                    return;
                }
                boolean mirrored = SetupRunner.mirrorConf();
                Cfg.forceReload();
                sheet.dlg.dismiss();
                SelfTestActivity.this.syncSwitch();
                SelfTestActivity.this.updateQuick();
                SelfTestActivity.this.say(mirrored
                        ? "设置已保存（4 秒内生效）"
                        : "设置已保存，但镜像没同步（root 没授权？），系统层可能还用旧配置");
            }
        });
        sheet.bar.addView(sheetBtn);
        sheet.bar.addView(sheetBtn2, new LinearLayout.LayoutParams(0, (int) (f * 46.0f), 1.0f));
        sheet.dlg.show();
    }

    public String setGameMode(boolean z) {
        return Toggle.setGame(z);
    }

    public void confirmRestartFramework() {
        final float f = getResources().getDisplayMetrics().density;
        final Sheet sheet = sheet(f, "重启系统框架？");
        TextView body = new TextView(this);
        body.setTextSize(13.0f);
        body.setTextColor(C_SUB);
        body.setLineSpacing(6.0f * f, 1.0f);
        body.setText("只重启系统服务：屏幕会闪一下、所有 App 短暂关闭，几秒后回来，手机不会重启。\n如果 10 秒还没恢复，手动重启手机即可。");
        sheet.body.addView(body);
        barAdd(sheet.bar, barBtn(f, "算了", 1, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
            }
        }), f, false);
        barBottomFit(sheet, 0.34f, "只重启系统服务：屏幕会闪一下、所有 App 短暂关闭，几秒后回来，手机不会重启。\n如果 10 秒还没恢复，手动重启手机即可。", 13.0f);
        barAdd(sheet.bar, barBtn(f, "重启", 2, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sheet.dlg.dismiss();
                SelfTestActivity.this.say("正在重启系统框架…");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String rst = SetupRunner.restartFramework();
                        if (rst == null) {
                            rst = "重启命令没回话（su 没授权？）";
                        }
                        final String restartFramework = rst;
                        HLog.d("重启系统框架: " + restartFramework.replace("\n", " | "));
                        SelfTestActivity.this.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (restartFramework.contains("已重启")) {
                                    SelfTestActivity.this.say("系统框架已重启，等它回来就好");
                                    return;
                                }
                                SelfTestActivity.this.say("没能自动重启\n" + restartFramework);
                            }
                        });
                    }
                }).start();
            }
        }), f, true);
        sheet.dlg.show();
    }

    public void openAllFiles() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Intent intent = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                say("打开权限页，允许「所有文件访问」");
            } else {
                say("这个系统版本不用单独授权");
            }
        } catch (Throwable th) {
            say("打不开设置页：" + th.getClass().getSimpleName());
        }
    }

    private static int countIn(String str, String str2) {
        int i = 0;
        if (str == null || str2 == null || str2.isEmpty()) {
            return 0;
        }
        int i2 = 0;
        while (true) {
            int indexOf = str.indexOf(str2, i);
            if (indexOf < 0) {
                return i2;
            }
            i2++;
            i = indexOf + str2.length();
        }
    }

    @Override // android.app.Activity
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        super.onRequestPermissionsResult(i, strArr, iArr);
        if (i == 7) {
            if (iArr.length > 0 && iArr[0] == 0) {
                say("录音权限给了，可以点自检了");
            } else {
                say("没给录音权限，自检跑不了");
            }
        }
    }

    @Override // android.app.Activity
    protected void onPause() {
        this.mResumed = false;
        try {
            this.mHandler.removeCallbacks(this.mRefreshTick);
        } catch (Throwable unused) {
        }
        super.onPause();
    }

    @Override // android.app.Activity
    protected void onDestroy() {
        try {
            this.mHandler.removeCallbacksAndMessages(null);
        } catch (Throwable unused) {
        }
        super.onDestroy();
    }

    @Override // android.app.Activity
    protected void onResume() {
        super.onResume();
        try {
            Cfg.forceReload();
        } catch (Throwable unused) {
        }
        syncSwitch();
        updateQuick();
        this.mResumed = true;
        this.mHandler.removeCallbacks(this.mRefreshTick);
        this.mHandler.postDelayed(this.mRefreshTick, 1200L);
        try {
            healthAsync();
        } catch (Throwable unused6) {
        }
        AudioManager audioManager = this.mAm;
        if (audioManager != null) {
            BtState.setAudioManager(audioManager);
        }
        moveIndicator(this.currentTab);
        try {
            refresh();
        } catch (Throwable unused2) {
        }
        if (!this.mDonateChecked) {
            this.mDonateChecked = true;
            try {
                if (!donateSeenForVersion()) {
                    this.mHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing() && !isDestroyed()) {
                                showDonate(true);
                            }
                        }
                    }, 700L);
                }
            } catch (Throwable unused3) {
            }
        }
        if (!this.mNotesChecked) {
            this.mNotesChecked = true;
            try {
                checkUpdateNotes();
            } catch (Throwable unused4) {
            }
        }
        // 每次回到界面都静默看一眼线上版本（1 分钟内不重复请求），有新版才弹
        try {
            checkForUpdate(false);
        } catch (Throwable unused5) {
        }
    }

    static class BlobsView extends View {
        private Bitmap baked;
        private long last;
        private final Paint p;
        private float t;

        BlobsView(Context context) {
            super(context);
            this.p = new Paint(3);
            setBackgroundColor(SelfTestActivity.C_BG_MID);
        }

        @Override // android.view.View
        protected void onSizeChanged(int i, int i2, int i3, int i4) {
            super.onSizeChanged(i, i2, i3, i4);
            this.baked = null;
        }

        private void bake(int i, int i2) {
            int max = Math.max(2, i / 3);
            this.baked = Bitmap.createBitmap(max, Math.max(2, i2 / 3), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(this.baked);
            canvas.drawColor(SelfTestActivity.C_BG_MID);
            float f = i;
            float f2 = max / f;
            canvas.scale(f2, f2);
            Paint paint = new Paint(1);
            float f3 = i2;
            paint.setShader(new RadialGradient(f * 0.18f, f3 * 0.12f, f * 0.75f, 2000645119, 921888, Shader.TileMode.CLAMP));
            canvas.drawRect(0.0f, 0.0f, f, f3, paint);
            paint.setShader(new RadialGradient(f * 0.95f, f3 * 0.45f, f * 0.8f, 1728012200, 921888, Shader.TileMode.CLAMP));
            canvas.drawRect(0.0f, 0.0f, f, f3, paint);
            paint.setShader(new RadialGradient(f * 0.35f, f3 * 0.92f, f * 0.9f, 1428349120, 921888, Shader.TileMode.CLAMP));
            canvas.drawRect(0.0f, 0.0f, f, f3, paint);
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            int width = getWidth();
            int height = getHeight();
            if (width == 0 || height == 0) {
                return;
            }
            if (this.baked == null) {
                bake(width, height);
            }
            long uptimeMillis = SystemClock.uptimeMillis();
            long j = this.last;
            if (j == 0 || uptimeMillis - j >= 66) {
                this.last = uptimeMillis;
                float f = ((uptimeMillis % 16000) / 16000.0f) * 6.2831855f;
                this.t = f;
                float f2 = width;
                float sin = ((float) Math.sin(f)) * f2 * 0.05f;
                float f3 = height;
                float cos = ((float) Math.cos(this.t * 0.7f)) * f3 * 0.03f;
                float f4 = f2 * 0.04f;
                float f5 = 0.04f * f3;
                canvas.drawBitmap(this.baked, (Rect) null, new RectF(sin - f4, cos - f5, f2 + sin + f4, f3 + cos + f5), this.p);
                postInvalidateDelayed(66L);
            }
        }
    }

    static class BackdropView extends View {
        private Bitmap bmp;
        private final Paint paint;

        BackdropView(Context context) {
            super(context);
            Paint paint = new Paint(3);
            this.paint = paint;
            paint.setFilterBitmap(true);
        }

        void capture(View view) {
            int width = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0 || view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
                return;
            }
            int max = Math.max(8, width / 8);
            int max2 = Math.max(8, height / 8);
            try {
                Bitmap bitmap = this.bmp;
                if (bitmap == null || bitmap.getWidth() != max || this.bmp.getHeight() != max2) {
                    this.bmp = Bitmap.createBitmap(max, max2, Bitmap.Config.ARGB_8888);
                }
                Canvas canvas = new Canvas(this.bmp);
                float height2 = max2 / view.getHeight();
                canvas.scale(max / view.getWidth(), height2);
                canvas.translate(0.0f, -(view.getHeight() - (height / height2)));
                view.draw(canvas);
                invalidate();
            } catch (Throwable unused) {
            }
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            if (this.bmp == null) {
                return;
            }
            float width = getWidth();
            float height = getHeight();
            float f = height / 2.0f;
            Path path = new Path();
            path.addRoundRect(new RectF(0.0f, 0.0f, width, height), f, f, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(path);
            canvas.drawBitmap(this.bmp, (Rect) null, new RectF(0.0f, 0.0f, width, height), this.paint);
            this.paint.setColor(335544320);
            canvas.drawRect(0.0f, 0.0f, width, height, this.paint);
            canvas.restore();
        }
    }

    static class GlassView extends View {
        private final ValueAnimator anim;
        private final Paint body;
        private final Paint border;
        private final Paint gloss;
        private float phase;
        private final Paint sheen;

        GlassView(Context context) {
            super(context);
            Paint paint = new Paint(1);
            this.body = paint;
            this.sheen = new Paint(1);
            this.gloss = new Paint(1);
            Paint paint2 = new Paint(1);
            this.border = paint2;
            ValueAnimator ofFloat = ValueAnimator.ofFloat(0.0f, 1.0f);
            this.anim = ofFloat;
            paint.setColor(536870911);
            paint2.setStyle(Paint.Style.STROKE);
            paint2.setStrokeWidth(Math.max(2.0f, getResources().getDisplayMetrics().density));
            paint2.setColor(1090519039);
            setLayerType(2, null);
            ofFloat.setDuration(5200L);
            ofFloat.setRepeatCount(-1);
            ofFloat.setInterpolator(new LinearInterpolator());
            ofFloat.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                public void onAnimationUpdate(ValueAnimator valueAnimator) {
                    GlassView.this.phase = ((Float) valueAnimator.getAnimatedValue()).floatValue();
                    GlassView.this.invalidate();
                }
            });
        }

        @Override // android.view.View
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (this.anim.isStarted()) {
                return;
            }
            this.anim.start();
        }

        @Override // android.view.View
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            this.anim.cancel();
        }

        @Override // android.view.View
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float f = height / 2.0f;
            canvas.drawRoundRect(0.0f, 0.0f, width, height, f, f, this.body);
            this.sheen.setShader(new LinearGradient(0.0f, 0.0f, 0.0f, height * 0.6f, new int[]{1090519039, 218103807, 16777215}, new float[]{0.0f, 0.55f, 1.0f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(0.0f, 0.0f, width, height, f, f, this.sheen);
            float f2 = ((-width) * 0.5f) + (2.0f * width * this.phase);
            float f3 = 0.3f * width;
            this.gloss.setShader(new LinearGradient(f2 - f3, 0.0f, f2 + f3, height, new int[]{16777215, 1308622847, 16777215}, (float[]) null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(0.0f, 0.0f, width, height, f, f, this.gloss);
            canvas.drawRoundRect(0.0f, 0.0f, width, height, f, f, this.border);
        }
    }
}
