package com.dsh.aegiscore;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 主机界面：状态 / 工具 / 日志 / 说明 四个页，底部是悬浮胶囊导航。
 *
 * 布局刻意做得很朴素（竖向 LinearLayout + 权重），不依赖 FrameLayout 的 gravity，
 * 之前吃过一次亏：底栏被顶到屏幕最上面。
 */
public class SelfTestActivity extends Activity {

    private static final int C_BG_TOP = 0xFF0B0E17;
    private static final int C_BG_MID = 0xFF0E1120;
    private static final int C_BG_BOT = 0xFF120F22;
    private static final int C_TEXT = 0xFFEAEEF9;
    private static final int C_SUB = 0xFF9BA5BE;
    private static final int C_ACCENT = 0xFF8FB2FF;
    private static final int C_ON_ACCENT = 0xFFFFFFFF;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private AudioManager mAm;

    // 页面
    private View[] mPanes;
    private final List<LinearLayout> mItems = new ArrayList<LinearLayout>();
    private final List<TextView> mIcons = new ArrayList<TextView>();
    private final List<TextView> mLabels = new ArrayList<TextView>();
    private View mIndicator;
    private LinearLayout mNav;

    // 文案
    private TextView mStatus;
    private TextView mHealth;
    private TextView mLog;
    private TextView mTip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installCrashCatcher();
        try {
            buildUi();
        } catch (Throwable t) {
            showCrash(t);
        }
    }

    // ------------------------------------------------------------------ 崩溃兜底

    private void installCrashCatcher() {
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread thread, Throwable e) {
                try {
                    Sink.write("aegiscore_crash.txt", crashText(thread, e));
                } catch (Throwable ignored) {
                }
                if (old != null) {
                    old.uncaughtException(thread, e);
                }
            }
        });
    }

    private static String crashText(Thread thread, Throwable e) {
        StringBuilder sb = new StringBuilder();
        sb.append("时间: ").append(new java.util.Date()).append('\n');
        sb.append("线程: ").append(thread == null ? "?" : thread.getName()).append('\n');
        sb.append("版本: ").append(DiagReport.VERSION).append('\n');
        sb.append("----\n");
        for (Throwable t = e; t != null; t = t.getCause()) {
            sb.append(t.toString()).append('\n');
            for (StackTraceElement el : t.getStackTrace()) {
                sb.append("    at ").append(el).append('\n');
            }
        }
        return sb.toString();
    }

    private void showCrash(Throwable t) {
        try {
            Sink.write("aegiscore_crash.txt", crashText(Thread.currentThread(), t));
        } catch (Throwable ignored) {
        }
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText("界面搭不起来：" + t + "\n\n" + crashText(Thread.currentThread(), t)
                + "\n（已写 aegiscore_crash.txt）");
        tv.setTextSize(12);
        tv.setPadding(40, 60, 40, 40);
        sv.addView(tv);
        setContentView(sv);
    }

    // ------------------------------------------------------------------ 界面

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        mAm = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (mAm != null) {
            BtState.setAudioManager(mAm);
        }
        try {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } catch (Throwable ignored) {
        }

        FrameLayout host = new FrameLayout(this);
        host.addView(new BlobsView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        host.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        page.addView(header(d), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout body = new FrameLayout(this);
        page.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mPanes = new View[]{paneStatus(d), paneTools(d), paneLog(d), paneAbout(d)};
        for (View v : mPanes) {
            body.addView(v, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        page.addView(navBar(d), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(host);
        showTab(0);
        refresh();
    }

    private View header(float d) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding((int) (18 * d), (int) (34 * d), (int) (18 * d), (int) (10 * d));

        ImageView icon = new ImageView(this);
        int is = (int) (46 * d);
        icon.setLayoutParams(new LinearLayout.LayoutParams(is, is));
        try {
            icon.setImageDrawable(getPackageManager().getApplicationIcon(getPackageName()));
        } catch (Throwable ignored) {
        }
        h.addView(icon);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding((int) (12 * d), 0, 0, 0);
        TextView t1 = new TextView(this);
        t1.setText("音律结界");
        t1.setTextSize(21);
        t1.setTextColor(C_TEXT);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView t2 = new TextView(this);
        t2.setText("通话保持蓝牙高清 · v" + DiagReport.VERSION);
        t2.setTextSize(12);
        t2.setTextColor(C_SUB);
        texts.addView(t1);
        texts.addView(t2);
        h.addView(texts);
        return h;
    }

    private ScrollView scroll(float d) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setPadding((int) (14 * d), (int) (4 * d), (int) (14 * d), (int) (8 * d));
        sv.setVisibility(View.GONE);
        return sv;
    }

    private LinearLayout column(ScrollView sv) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        sv.addView(c, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return c;
    }

    // ---------------- 状态页 ----------------

    private View paneStatus(float d) {
        ScrollView sv = scroll(d);
        LinearLayout col = column(sv);

        col.addView(heroCard(d), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout health = card(col, "体检", d);
        mHealth = new TextView(this);
        mHealth.setTextSize(13);
        mHealth.setTextColor(C_TEXT);
        mHealth.setLineSpacing(5 * d, 1f);
        mHealth.setText(healthText());
        health.addView(mHealth);
        health.addView(row("重新体检", "系统层、注入、蓝牙、root 都看一遍", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        mHealth.setText(healthText());
                        say("体检完成");
                    }
                }));

        LinearLayout procs = card(col, "进程明细", d);
        mStatus = new TextView(this);
        mStatus.setTextSize(12);
        mStatus.setTextColor(C_TEXT);
        mStatus.setLineSpacing(4 * d, 1f);
        procs.addView(mStatus);

        return sv;
    }

    private View heroCard(float d) {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(glass(24 * d, 0x1FFFFFFF, d));
        int p = (int) (18 * d);
        hero.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (12 * d);
        hero.setLayoutParams(lp);
        hero.setElevation(6 * d);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("通话时保持高清");
        title.setTextSize(19);
        title.setTextColor(C_TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        final TextView state = new TextView(this);
        state.setTextSize(12);
        state.setTextColor(C_ACCENT);
        left.addView(title);
        left.addView(state);
        top.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch sw = new Switch(this);
        sw.setChecked(Cfg.readGameMode());
        LinearLayout swBox = new LinearLayout(this);
        swBox.setGravity(Gravity.CENTER_VERTICAL);
        swBox.addView(sw);
        top.addView(swBox);
        hero.addView(top);

        TextView hint = new TextView(this);
        hint.setTextSize(11);
        hint.setTextColor(C_SUB);
        hint.setPadding(0, (int) (8 * d), 0, 0);
        hint.setText("刷视频、听歌照常走蓝牙高清；通话时用手机麦克风收音");
        hero.addView(hint);

        final TextView stateRef = state;
        state.setText(sw.isChecked() ? "已开启" : "已关闭（系统默认）");
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                stateRef.setText(on ? "已开启" : "已关闭（系统默认）");
                if (on == Cfg.readGameMode()) {
                    return;
                }
                say(setGameMode(on));
            }
        });
        return hero;
    }

    // ---------------- 工具页 ----------------

    private View paneTools(float d) {
        ScrollView sv = scroll(d);
        LinearLayout col = column(sv);

        mTip = new TextView(this);
        mTip.setTextSize(12);
        mTip.setTextColor(C_SUB);
        mTip.setPadding((int) (14 * d), (int) (10 * d), (int) (14 * d), (int) (10 * d));
        mTip.setBackground(glass(18 * d, 0x12FFFFFF, d));
        mTip.setText("点下面的按钮，结果会显示在这里");

        LinearLayout c1 = card(col, "开始", d);
        c1.addView(row("一键准备", "后台重启微信/QQ，不打开界面", d, new View.OnClickListener() {
            public void onClick(View v) {
                oneClick();
            }
        }));
        c1.addView(row("授予「所有文件访问」", "日志和报告要写到 Download/DSH-Go", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        openAllFiles();
                    }
                }));

        LinearLayout c2 = card(col, "自检", d);
        c2.addView(row("一键自检（全套）", "录音改写 + SCO 拦截 + A2DP 路由一次跑完", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        if (!needRecordPermission()) {
                            return;
                        }
                        runAllChecks();
                    }
                }));
        c2.addView(row("单项：游戏开麦自检", "只造一条通话录音/播放，看改写有没有生效", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        if (!needRecordPermission()) {
                            return;
                        }
                        say(gameProbe());
                        refresh();
                    }
                }));

        LinearLayout c3 = card(col, "诊断", d);
        c3.addView(row("一键导出诊断包", "报告 + 系统音频 + 配置 + 日志，打成一个 zip", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        exportBundle();
                    }
                }));
        c3.addView(row("打开日志文件夹", "去 Download/DSH-Go 看文件", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        openLogFolder();
                    }
                }));

        LinearLayout c4 = card(col, "设置与维护", d);
        c4.addView(row("精细设置", "拦 SCO / 换麦克风 / 播放改媒体…逐项开关", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        showSettings();
                    }
                }));
        c4.addView(row("重启系统框架", "改完模块不用重启手机，几秒生效", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        confirmRestartFramework();
                    }
                }));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = (int) (14 * d);
        tlp.bottomMargin = (int) (8 * d);
        col.addView(mTip, tlp);
        return sv;
    }

    private boolean needRecordPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            say("先允许录音权限，再点一次");
            return false;
        }
        return true;
    }

    // ---------------- 日志页 ----------------

    private View paneLog(float d) {
        ScrollView sv = scroll(d);
        LinearLayout col = column(sv);
        LinearLayout c = card(col, "最近事件", d);
        mLog = new TextView(this);
        mLog.setTextSize(11);
        mLog.setTextColor(C_TEXT);
        mLog.setLineSpacing(3 * d, 1f);
        c.addView(mLog);

        LinearLayout c2 = card(col, "日志文件", d);
        c2.addView(row("清空界面记录", "只清内存里的事件，文件里的旧日志还在", d,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        HookState.clearEvents();
                        StateFile.persist(true);
                        say("记录已清空");
                        refresh();
                    }
                }));
        TextView path = new TextView(this);
        path.setTextSize(11);
        path.setTextColor(C_SUB);
        String dir = Sink.dir();
        path.setText("目录：" + (dir == null ? "（写不进去，先给文件权限）" : dir)
                + "\naegiscore.log · aegiscore_report.txt · aegiscore.conf");
        path.setPadding(0, (int) (6 * d), 0, 0);
        c2.addView(path);
        return sv;
    }

    // ---------------- 说明页 ----------------

    private View paneAbout(float d) {
        ScrollView sv = scroll(d);
        LinearLayout col = column(sv);
        LinearLayout c = card(col, "这是什么", d);
        TextView t = new TextView(this);
        t.setTextSize(12);
        t.setTextColor(C_TEXT);
        t.setLineSpacing(6 * d, 1f);
        t.setText("微信 / QQ 通话时，系统默认把蓝牙切到「通话音频」(HFP/SCO)，"
                + "音乐视频会瞬间变成又糊又单声道。\n"
                + "这个模块不让它切：媒体继续走 A2DP 高清，麦克风改用手机自己的——"
                + "和游戏里开麦一个思路。\n\n"
                + "怎么用\n"
                + "1. 状态页把「通话时保持高清」打开\n"
                + "2. LSPosed 作用域里要有：微信、QQ、本 App、系统框架\n"
                + "3. 换版本后用「工具 → 重启系统框架」生效\n\n"
                + "常见问题\n"
                + "· 第一通还是糊：点「一键准备」重启微信/QQ 再来\n"
                + "· 一会儿外放一会儿耳机：SCO 在抢，装最新版\n"
                + "· 日志在 Download/DSH-Go/aegiscore.log，导出诊断包发我就行");
        c.addView(t);
        return sv;
    }

    // ---------------- 底部导航 ----------------

    private View navBar(float d) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setElevation(16 * d);
        wrap.addView(new GlassView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mIndicator = new View(this);
        GradientDrawable ind = new GradientDrawable();
        ind.setColor(0x3D8FB2FF);
        ind.setCornerRadius(30 * d);
        mIndicator.setBackground(ind);

        final float dd = d;
        mNav = new LinearLayout(this);
        mNav.setOrientation(LinearLayout.HORIZONTAL);
        int pad = (int) (10 * d);
        mNav.setPadding(pad, pad, pad, pad);

        String[] names = {"状态", "工具", "日志", "说明"};
        String[] icons = {"◍", "✦", "☰", "ⓘ"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
            TextView ic = new TextView(this);
            ic.setText(icons[i]);
            ic.setTextSize(18);
            ic.setGravity(Gravity.CENTER);
            TextView lb = new TextView(this);
            lb.setText(names[i]);
            lb.setTextSize(10);
            lb.setGravity(Gravity.CENTER);
            item.addView(ic);
            item.addView(lb);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    showTab(idx);
                }
            });
            mItems.add(item);
            mIcons.add(ic);
            mLabels.add(lb);
            mNav.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        wrap.addView(mIndicator, new FrameLayout.LayoutParams(
                (int) (62 * d), (int) (48 * d)));
        wrap.addView(mNav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        int m = (int) (16 * d);
        outer.setPadding(m, 0, m, (int) (18 * d));
        outer.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (68 * d)));
        return outer;
    }

    private void showTab(int idx) {
        if (mPanes == null) {
            return;
        }
        for (int i = 0; i < mPanes.length; i++) {
            mPanes[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < mItems.size(); i++) {
            boolean on = i == idx;
            mIcons.get(i).setTextColor(on ? C_ACCENT : C_SUB);
            mLabels.get(i).setTextColor(on ? C_ACCENT : C_SUB);
            mLabels.get(i).setTypeface(null, on ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
        }
        moveIndicator(idx);
        if (idx == 0) {
            refresh();
        }
    }

    private void moveIndicator(final int idx) {
        final View ind = mIndicator;
        if (ind == null || idx >= mItems.size()) {
            return;
        }
        final View item = mItems.get(idx);
        mNav.post(new Runnable() {
            public void run() {
                float w = item.getWidth();
                if (w <= 0 || ind.getWidth() <= 0) {
                    return;
                }
                float target = item.getX() + (w - ind.getWidth()) / 2f;
                float ty = item.getY() + (item.getHeight() - ind.getHeight()) / 2f;
                android.animation.ObjectAnimator x =
                        android.animation.ObjectAnimator.ofFloat(ind, "translationX",
                                ind.getTranslationX(), target);
                android.animation.ObjectAnimator y =
                        android.animation.ObjectAnimator.ofFloat(ind, "translationY",
                                ind.getTranslationY(), ty);
                android.animation.AnimatorSet set = new android.animation.AnimatorSet();
                set.playTogether(x, y);
                set.setDuration(260);
                set.setInterpolator(new android.view.animation.DecelerateInterpolator());
                set.start();
            }
        });
    }

    // ------------------------------------------------------------------ 卡片 / 按钮

    private LinearLayout card(LinearLayout parent, String title, float d) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * d);
        box.setPadding(p, p, p, p);
        box.setBackground(glass(24 * d, 0x10FFFFFF, d));
        box.setElevation(3 * d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (12 * d);
        parent.addView(box, lp);
        if (title != null) {
            TextView t = new TextView(this);
            t.setText(title);
            t.setTextSize(12);
            t.setTextColor(C_SUB);
            t.setPadding((int) (2 * d), 0, 0, (int) (8 * d));
            box.addView(t);
        }
        return box;
    }

    private View row(String title, String desc, float d, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (14 * d);
        r.setPadding(p, p, p, p);
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{0x1FFFFFFF, 0x14A8C7FF});
        body.setCornerRadius(18 * d);
        body.setStroke((int) Math.max(1, d), 0x2EFFFFFF);
        r.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x338FB2FF), body, null));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(C_ACCENT);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        r.addView(t);
        TextView s = new TextView(this);
        s.setText(desc);
        s.setTextSize(11);
        s.setTextColor(C_SUB);
        s.setPadding(0, (int) (3 * d), 0, 0);
        r.addView(s);

        r.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        r.setLayoutParams(lp);
        return r;
    }

    private android.graphics.drawable.Drawable glass(float radius, int alpha, float d) {
        GradientDrawable body = new GradientDrawable();
        body.setCornerRadius(radius);
        body.setColor(alpha);
        body.setStroke((int) Math.max(1, d), 0x38FFFFFF);
        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x24FFFFFF, 0x0AFFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(radius);
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{body, sheen});
        return layers;
    }

    private void say(String text) {
        if (text == null) {
            return;
        }
        try {
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
        if (mTip != null) {
            mTip.setText(text);
        }
        mHandler.postDelayed(new Runnable() {
            public void run() {
                refresh();
            }
        }, 700);
    }

    // ------------------------------------------------------------------ 体检 / 状态

    private String healthText() {
        StringBuilder sb = new StringBuilder();
        String sys = systemLayer();
        sb.append("系统层：").append(sys == null ? "✗ 没接管" : "✓ 活着").append('\n');
        int alive = 0;
        int total = 0;
        for (File f : StateFile.files()) {
            Map<String, String> m = StateFile.read(f, null);
            if (m == null || m.isEmpty()) {
                continue;
            }
            total++;
            if (StateFile.alive(m)) {
                alive++;
            }
        }
        sb.append("注入进程：").append(alive).append(" 个活着");
        if (total > alive) {
            sb.append("，").append(total - alive).append(" 个心跳停了");
        }
        sb.append('\n');
        sb.append("蓝牙：").append(BtState.describe()).append('\n');
        sb.append("Root：").append(SetupRunner.hasRoot() ? "✓ 可用" : "✗ 没拿到");
        return sb.toString();
    }

    /** 系统层自己写的拦截次数（App 没权限读 /data/misc，借 root 读） */
    private String sysStats() {
        try {
            String t = SetupRunner.exec(new String[]{"su", "-c",
                    "cat /data/misc/aegiscore/aegiscore_stats.txt"}, 4000);
            if (t != null) {
                t = t.trim();
                if (t.length() > 0 && !t.startsWith("su:") && !t.contains("No such file")) {
                    return t;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String systemLayer() {
        try {
            String v = android.provider.Settings.Global.getString(getContentResolver(),
                    "aegiscore_sys_mark");
            if (v != null && v.length() > 0) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class).invoke(null, "sys.hdaudio.sys");
            if (v != null && !v.toString().trim().isEmpty()) {
                return v.toString().trim();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String versions() {
        StringBuilder sb = new StringBuilder();
        String[] pkgs = {"com.tencent.mm", "com.tencent.mobileqq"};
        String[] names = {"微信", "QQ"};
        for (int i = 0; i < pkgs.length; i++) {
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(pkgs[i], 0);
                sb.append(names[i]).append(' ').append(pi.versionName)
                        .append('(').append(pi.getLongVersionCode()).append(") ");
            } catch (Throwable t) {
                sb.append(names[i]).append(" 未安装 ");
            }
        }
        sb.append("Android ").append(Build.VERSION.RELEASE)
                .append('(').append(Build.VERSION.SDK_INT).append(')');
        return sb.toString();
    }

    private volatile boolean mRefreshing;

    private void refresh() {
        if (mStatus == null || mRefreshing) {
            return;
        }
        mRefreshing = true;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final String[] out = buildPanels();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (mStatus != null && !out[0].equals(mStatus.getText().toString())) {
                                mStatus.setText(out[0]);
                            }
                            if (mLog != null && !out[1].equals(mLog.getText().toString())) {
                                mLog.setText(out[1]);
                            }
                        }
                    });
                } catch (Throwable ignored) {
                } finally {
                    mRefreshing = false;
                }
            }
        }).start();
    }

    /** 在后台把两块要显示的文本算好：状态 + 日志 */
    private String[] buildPanels() {
        StringBuilder sb = new StringBuilder();
        StringBuilder sb = new StringBuilder();
        Map<String, String> own = DiagReport.stateFor(getPackageName());
        if (own.isEmpty()) {
            sb.append("本 App 注入：没有记录 ✗\n");
        } else if (StateFile.alive(own)) {
            sb.append("本 App 注入：是 ✓（").append(StateFile.ageSeconds(own)).append(" 秒前心跳）\n");
        } else {
            sb.append("本 App 注入：").append("1".equals(own.get("injected")) ? "曾经是" : "否")
                    .append("（心跳 ").append(StateFile.ageSeconds(own)).append(" 秒前）\n");
        }
        sb.append("版本：").append(versions()).append('\n');
        String sys = systemLayer();
        sb.append("系统层：").append(sys == null ? "没有记号（作用域勾了系统框架吗？）" : sys).append('\n');
        String st = sysStats();
        if (st != null) {
            sb.append("拦截记录：").append(st).append('\n');
        }

        Map<String, int[]> agg = new java.util.LinkedHashMap<String, int[]>();
        for (File f : StateFile.files()) {
            Map<String, String> m = StateFile.read(f, null);
            if (m == null || m.isEmpty()) {
                continue;
            }
            String proc = m.get("proc");
            if (proc == null || proc.isEmpty()) {
                continue;
            }
            String pkg = proc.contains(":") ? proc.substring(0, proc.indexOf(':')) : proc;
            int[] a = agg.get(pkg);
            if (a == null) {
                a = new int[6];
                agg.put(pkg, a);
            }
            if (StateFile.alive(m)) {
                a[0]++;
            }
            a[1]++;
            a[2] += StateFile.num(m, "sco");
            a[3] += StateFile.num(m, "mic");
            a[4] += StateFile.num(m, "track");
            a[5] += StateFile.num(m, "errs");
        }
        sb.append("\n各进程状态：\n");
        if (agg.isEmpty()) {
            sb.append("  （还没有记录）\n");
        }
        for (Map.Entry<String, int[]> e : agg.entrySet()) {
            int[] a = e.getValue();
            sb.append("  ").append(e.getKey()).append("：")
                    .append(a[0] > 0 ? "活着" : "心跳停")
                    .append(' ').append(a[0]).append('/').append(a[1]).append(" 个子进程")
                    .append(" 拦SCO ").append(a[2])
                    .append(" 麦 ").append(a[3])
                    .append(" 音轨 ").append(a[4])
                    .append(" 异常 ").append(a[5])
                    .append('\n');
        }
        List<String> events = new ArrayList<String>();
        for (File f : StateFile.files()) {
            StateFile.read(f, events);
        }
        StringBuilder lg = new StringBuilder();
        int from = Math.max(0, events.size() - 120);
        for (int i = from; i < events.size(); i++) {
            lg.append(events.get(i)).append('\n');
        }
        if (lg.length() == 0) {
            lg.append("（还没有事件）");
        }
        return new String[]{sb.toString(), lg.toString()};
    }

    // ------------------------------------------------------------------ 动作

    private void oneClick() {
        if (!DiagReport.hasAllFilesAccess(this)) {
            say("先给「所有文件访问」权限");
            openAllFiles();
            return;
        }
        say("正在后台重启微信/QQ…");
        SetupRunner.prepare(this, new SetupRunner.Callback() {
            public void done(final List<String> lines, final boolean ok) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        StringBuilder sb = new StringBuilder();
                        for (String l : lines) {
                            sb.append(l).append('\n');
                        }
                        say(ok ? "搞定：进程已重启并重新注入" : "没完全成功，看看日志");
                        if (mTip != null) {
                            mTip.setText(sb.toString());
                        }
                        refresh();
                    }
                });
            }
        });
    }

    private void runAllChecks() {
        say("开始全套自检…");
        final StringBuilder out = new StringBuilder();
        out.append(gameProbe()).append('\n');
        mHandler.postDelayed(new Runnable() {
            public void run() {
                out.append(scotest());
                say("全套自检跑完，结果看这里");
                if (mTip != null) {
                    mTip.setText(out.toString());
                }
                refresh();
            }
        }, 2200);
    }

    /** 造一条「通话录音 + 通话播放」，看模块有没有把音源/用途改写掉 */
    private String gameProbe() {
        StringBuilder sb = new StringBuilder();
        String before = Sink.readTail(Sink.LOG_NAME, 64 * 1024);
        int src = countIn(before, "音源 7 ->");
        int media = countIn(before, "-> MEDIA");
        AudioRecord rec = null;
        AudioTrack trk = null;
        try {
            if (mAm == null) {
                return "拿不到 AudioManager";
            }
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(16000)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(min, 3200) * 2)
                    .build();
            rec.startRecording();
            Thread.sleep(500);
            rec.stop();

            int outMin = AudioTrack.getMinBufferSize(16000, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            trk = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(16000)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(outMin, 3200) * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            trk.play();
            byte[] silent = new byte[3200];
            for (int i = 0; i < 3; i++) {
                trk.write(silent, 0, silent.length);
                Thread.sleep(120);
            }
            trk.stop();
        } catch (Throwable t) {
            sb.append("自检出错：").append(t).append('\n');
        } finally {
            if (rec != null) {
                try {
                    rec.release();
                } catch (Throwable ignored) {
                }
            }
            if (trk != null) {
                try {
                    trk.release();
                } catch (Throwable ignored) {
                }
            }
        }
        String after = Sink.readTail(Sink.LOG_NAME, 64 * 1024);
        int src2 = countIn(after, "音源 7 ->");
        int media2 = countIn(after, "-> MEDIA");
        sb.append("录音音源改写：").append(src2 - src).append(" 次")
                .append(src2 > src ? " ✓" : "（没看到，模块没注入本 App？）").append('\n');
        sb.append("播放用途改媒体：").append(media2 - media).append(" 次")
                .append(media2 > media ? " ✓" : "").append('\n');
        sb.append(BtState.a2dp() ? "当前连着 A2DP，效果最真实" : "当前没连 A2DP，结果仅供参考");
        return sb.toString();
    }

    /** 请求一次 SCO，看模块拦没拦 */
    private String scotest() {
        if (mAm == null) {
            return "拿不到 AudioManager";
        }
        String before = Sink.readTail(Sink.LOG_NAME, 64 * 1024);
        int a = countIn(before, "拦 startBluetoothSco") + countIn(before, "拦 setBluetoothScoOn");
        try {
            mAm.setMode(AudioManager.MODE_IN_COMMUNICATION);
            mAm.startBluetoothSco();
            mAm.setBluetoothScoOn(true);
        } catch (Throwable ignored) {
        }
        try {
            Thread.sleep(600);
        } catch (InterruptedException ignored) {
        }
        try {
            mAm.setBluetoothScoOn(false);
            mAm.stopBluetoothSco();
            mAm.setMode(AudioManager.MODE_NORMAL);
        } catch (Throwable ignored) {
        }
        String after = Sink.readTail(Sink.LOG_NAME, 64 * 1024);
        int b = countIn(after, "拦 startBluetoothSco") + countIn(after, "拦 setBluetoothScoOn");
        StringBuilder sb = new StringBuilder();
        sb.append("SCO 拦截：").append(b - a).append(" 次");
        if (b - a <= 0) {
            sb.append(BtState.a2dp()
                    ? "（没拦到：本进程没注入？）"
                    : "（没连耳机时按设计完全放行）");
        }
        return sb.toString();
    }

    private void routeTest() {
        if (mAm == null) {
            say("拿不到 AudioManager");
            return;
        }
        StringBuilder sb = new StringBuilder();
        try {
            AudioDeviceInfo target = null;
            for (AudioDeviceInfo d : mAm.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                    target = d;
                    break;
                }
            }
            if (target == null) {
                say("没找到 A2DP 设备");
                return;
            }
            boolean ok = mAm.setCommunicationDevice(target);
            sb.append(ok ? "系统认了 A2DP 当通信设备 ✓" : "系统拒了（返回 false）");
            mAm.clearCommunicationDevice();
        } catch (Throwable t) {
            sb.append("抛异常：").append(t.getClass().getSimpleName());
        }
        say(sb.toString());
    }

    private void exportBundle() {
        say("正在打包诊断…");
        new Thread(new Runnable() {
            public void run() {
                String out = null;
                try {
                    SetupRunner.captureSystemAudio();
                    out = DiagBundle.make(SelfTestActivity.this, DiagReport.build(SelfTestActivity.this));
                } catch (Throwable t) {
                    out = null;
                }
                final String res = out;
                runOnUiThread(new Runnable() {
                    public void run() {
                        say(res == null ? "打包失败：先给「所有文件访问」权限"
                                : "诊断包已生成：" + res);
                    }
                });
            }
        }).start();
    }

    private void openLogFolder() {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                say("还没有日志目录，先给文件权限");
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            Uri doc = android.provider.DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Download/DSH-Go");
            i.setDataAndType(doc, "vnd.android.document/directory");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Throwable t) {
            say("打不开文件管理器：" + t.getClass().getSimpleName());
        }
    }

    static class Sheet {
        Dialog dlg;
        LinearLayout body;
        LinearLayout bar;
    }

    /** 统一的玻璃卡片弹窗：圆角、半透明、通透版 */
    private Sheet sheet(float d, String titleText) {
        Sheet sh = new Sheet();
        sh.dlg = new Dialog(this);
        sh.dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xE6161B2C);
        bg.setCornerRadius(28 * d);
        bg.setStroke((int) (1 * d), 0x2EFFFFFF);
        box.setBackground(bg);
        int pad = (int) (22 * d);
        box.setPadding(pad, pad, pad, (int) (16 * d));

        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextSize(18);
        t.setTextColor(0xFFF2F5FF);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(t);

        sh.body = new LinearLayout(this);
        sh.body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = (int) (8 * d);
        box.addView(sh.body, blp);

        sh.bar = new LinearLayout(this);
        sh.bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams balp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        balp.topMargin = (int) (18 * d);
        box.addView(sh.bar, balp);

        sh.dlg.setContentView(box);
        android.view.Window w = sh.dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            w.setAttributes(lp);
        }
        return sh;
    }

    private TextView sheetBtn(float d, String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        if (primary) {
            b.setTextColor(0xFF0B1220);
            b.setTypeface(null, android.graphics.Typeface.BOLD);
            g.setColor(0xF2FFFFFF);
        } else {
            b.setTextColor(0xFFC7D0E6);
            g.setColor(0x1FFFFFFF);
            g.setStroke((int) (1 * d), 0x26FFFFFF);
        }
        g.setCornerRadius(22 * d);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (46 * d), 1f);
        lp.rightMargin = (int) (10 * d);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    /** 纯白半透明的小开关，替掉系统那个青绿色勾选框 */
    static class PillSwitch extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rf = new android.graphics.RectF();
        private final float d;
        private boolean on;
        private float anim;
        private android.animation.ValueAnimator running;
        private Runnable listener;

        PillSwitch(android.content.Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            knob.setColor(0xFFF7F9FF);
            knob.setStyle(Paint.Style.FILL);
            knob.setShadowLayer(2 * d, 0, 1 * d, 0x66000000);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(1 * d);
            edge.setColor(0x33FFFFFF);
            setClickable(true);
            setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    setChecked(!on, true);
                }
            });
        }

        void setListener(Runnable r) {
            listener = r;
        }

        boolean isOnState() {
            return on;
        }

        void setChecked(boolean v, boolean animate) {
            on = v;
            float target = v ? 1f : 0f;
            if (running != null) {
                running.cancel();
            }
            if (!animate) {
                anim = target;
                invalidate();
            } else {
                running = android.animation.ValueAnimator.ofFloat(anim, target);
                running.setDuration(150);
                running.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(android.animation.ValueAnimator a) {
                        anim = (Float) a.getAnimatedValue();
                        invalidate();
                    }
                });
                running.start();
            }
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension((int) (46 * d), (int) (26 * d));
        }

        private static int mix(int a, int b, float t) {
            int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
            int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
            int ca = (int) (aa + (ba - aa) * t);
            int cr = (int) (ar + (br - ar) * t);
            int cg = (int) (ag + (bg - ag) * t);
            int cb = (int) (ab + (bb - ab) * t);
            return (ca << 24) | (cr << 16) | (cg << 8) | cb;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            rf.set(0, 0, w, h);
            track.setColor(mix(0xE6FFFFFF, 0xFF34D399, anim));
            c.drawRoundRect(rf, r, r, track);
            edge.setColor(mix(0x33000000, 0x00000000, anim));
            c.drawRoundRect(rf, r, r, edge);

            float kr = r - 3 * d;
            float x0 = 3 * d + kr;
            float x1 = w - 3 * d - kr;
            c.drawCircle(x0 + (x1 - x0) * anim, h / 2f, kr, knob);
        }
    }

    private View settingRow(float d, String label, final PillSwitch sw) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(0xFFE8EEFB);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r.addView(t, lp);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = (int) (10 * d);
        r.addView(sw, sp);
        return r;
    }

    private void showSettings() {
        final String[] keys = {"game_mode", "block_sco", "block_comm_device",
                "hide_sco_devices", "force_mic", "voice_to_media",
                "keep_mode_normal", "only_a2dp"};
        final String[] names = {"游戏开麦（总开关）", "拦 SCO 请求", "拦通信设备请求",
                "设备表藏掉蓝牙通话设备", "录音换手机麦克风", "播放用途改成媒体",
                "通话时保持普通模式", "只在连着 A2DP 时拦"};
        String conf = Cfg.readConfForApp();
        final boolean[] vals = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) {
            vals[i] = Cfg.flagOf(conf, keys[i], true);
        }
        float d = getResources().getDisplayMetrics().density;
        final Sheet sh = sheet(d, "精细设置");
        for (int i = 0; i < keys.length; i++) {
            final int idx = i;
            final PillSwitch sw = new PillSwitch(this);
            sw.setChecked(vals[i], false);
            sw.setListener(new Runnable() {
                public void run() {
                    vals[idx] = sw.isOnState();
                }
            });
            View r = settingRow(d, names[i], sw);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (44 * d));
            sh.body.addView(r, lp);
        }
        TextView cancel = sheetBtn(d, "取消", false, new View.OnClickListener() {
            public void onClick(View v) {
                sh.dlg.dismiss();
            }
        });
        TextView save = sheetBtn(d, "保存", true, new View.OnClickListener() {
            public void onClick(View v) {
                StringBuilder sb = new StringBuilder();
                sb.append("game_mode=0\n");
                for (int i = 0; i < keys.length; i++) {
                    sb.append(keys[i]).append('=').append(vals[i] ? 1 : 0).append('\n');
                }
                sb.append("src_target=1\nlog_file=1\nverbose=1\n");
                Sink.write(Sink.CONF_NAME, sb.toString());
                SetupRunner.mirrorConf();
                sh.dlg.dismiss();
                say("设置已保存（4 秒内生效）");
            }
        });
        sh.bar.addView(cancel);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, (int) (46 * d), 1f);
        sh.bar.addView(save, nlp);
        sh.dlg.show();
    }


    private String setGameMode(boolean on) {
        return Toggle.setGame(on);
    }


    private void confirmRestartFramework() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xF2161B2C);
        bg.setCornerRadius(26 * d);
        bg.setStroke((int) (1 * d), 0x33FFFFFF);
        box.setBackground(bg);
        int pad = (int) (22 * d);
        box.setPadding(pad, pad, pad, (int) (16 * d));

        TextView t = new TextView(this);
        t.setText("重启系统框架？");
        t.setTextSize(18);
        t.setTextColor(0xFFF2F5FF);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(t);

        TextView m = new TextView(this);
        m.setText("屏幕会黑一下、所有 App 短暂关闭，几秒后回来。\n比重启手机快。");
        m.setTextSize(14);
        m.setTextColor(0xFFA8B2CC);
        m.setLineSpacing(6 * d, 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = (int) (12 * d);
        box.addView(m, mlp);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = (int) (20 * d);
        box.addView(bar, blp);

        TextView cancel = new TextView(this);
        cancel.setText("算了");
        cancel.setTextSize(15);
        cancel.setTextColor(0xFFC7D0E6);
        cancel.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setColor(0x1FFFFFFF);
        cbg.setCornerRadius(22 * d);
        cbg.setStroke((int) (1 * d), 0x26FFFFFF);
        cancel.setBackground(cbg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, (int) (46 * d), 1f);
        clp.rightMargin = (int) (10 * d);
        bar.addView(cancel, clp);

        TextView ok = new TextView(this);
        ok.setText("重启");
        ok.setTextSize(15);
        ok.setTextColor(0xFF0B1220);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable obg = new android.graphics.drawable.GradientDrawable();
        obg.setColor(0xFF8FB2FF);
        obg.setCornerRadius(22 * d);
        ok.setBackground(obg);
        bar.addView(ok, new LinearLayout.LayoutParams(0, (int) (46 * d), 1f));

        ok.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dlg.dismiss();
                say("正在重启系统框架…");
                new Thread(new Runnable() {
                    public void run() {
                        final String r = SetupRunner.restartFramework();
                        HLog.d("重启系统框架: " + r.replace("\n", " | "));
                        runOnUiThread(new Runnable() {
                            public void run() {
                                if (r.contains("已重启")) {
                                    say("系统框架已重启，等它回来就好");
                                } else {
                                    say("没能自动重启\n" + r);
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dlg.dismiss();
            }
        });

        dlg.setContentView(box);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.setAttributes(lp);
        }
        dlg.show();
    }


    private void openAllFiles() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
                say("打开权限页，允许「所有文件访问」");
            } else {
                say("这个系统版本不用单独授权");
            }
        } catch (Throwable t) {
            say("打不开设置页：" + t.getClass().getSimpleName());
        }
    }

    private static int countIn(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) {
            return 0;
        }
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 7) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                say("录音权限给了，可以点自检了");
            } else {
                say("没给录音权限，自检跑不了");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAm != null) {
            BtState.setAudioManager(mAm);
        }
        moveIndicator(currentTab);
        refresh();
    }

    private int currentTab;

    // ------------------------------------------------------------------ 背景与玻璃

    /** 背景三团柔光，让玻璃有东西可透 */
    static class BlobsView extends View {
        private final Paint p = new Paint();
        private float t;
        private final android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));

        BlobsView(android.content.Context c) {
            super(c);
            setBackgroundColor(C_BG_MID);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            anim.setDuration(16000);
            anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            anim.setInterpolator(new android.view.animation.LinearInterpolator());
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    t = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!anim.isStarted()) {
                anim.start();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            anim.cancel();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) {
                return;
            }
            c.drawColor(C_BG_MID);
            float s1 = (float) Math.sin(t);
            float s2 = (float) Math.cos(t * 0.7f);
            blob(c, w * (0.15f + 0.05f * s1), h * (0.10f + 0.03f * s2), w * 0.72f, 0x773F6BFF);
            blob(c, w * (0.90f - 0.06f * s2), h * (0.45f + 0.04f * s1), w * 0.78f, 0x66FF5FA8);
            blob(c, w * (0.35f + 0.05f * s2), h * (0.90f - 0.03f * s1), w * 0.85f, 0x5522E0C0);
        }

        private void blob(Canvas c, float cx, float cy, float r, int color) {
            p.reset();
            p.setShader(new RadialGradient(cx, cy, r, color, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, p);
        }
    }

    /** 胶囊玻璃：半透明底 + 顶部高光 + 会流动的镜面 */
    static class GlassView extends View {
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase;
        private final android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(0f, 1f);

        GlassView(android.content.Context c) {
            super(c);
            body.setColor(0x66FFFFFF);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(2f, getResources().getDisplayMetrics().density));
            border.setColor(0x40FFFFFF);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            anim.setDuration(5200);
            anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            anim.setInterpolator(new android.view.animation.LinearInterpolator());
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    phase = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!anim.isStarted()) {
                anim.start();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            anim.cancel();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            c.drawRoundRect(0, 0, w, h, r, r, body);
            sheen.setShader(new LinearGradient(0, 0, 0, h * 0.6f,
                    new int[]{0x40FFFFFF, 0x0CFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, w, h, r, r, sheen);
            float cx = -w * 0.5f + w * 2f * phase;
            gloss.setShader(new LinearGradient(cx - w * 0.3f, 0, cx + w * 0.3f, h,
                    new int[]{0x00FFFFFF, 0x4DFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, w, h, r, r, gloss);
            c.drawRoundRect(0, 0, w, h, r, r, border);
        }
    }
}
