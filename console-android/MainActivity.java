package org.milin.console;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.os.Build;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.os.SystemClock;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.lang.ref.WeakReference;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class MainActivity extends Activity {
    private String tr(String value){ return ConsoleLanguage.text(this,value); }
    private static final String BASE = "/data/adb/milin-desktop-1216";
    private static final String CHECK = "p=/system/bin/pgrep; " +
        "ready(){ $p -u 70001 -x kwin_'wayland' >/dev/null && $p -u 70001 -x plasma'shell' >/dev/null; }; " +
        "pending(){ test -s console.pid && kill -0 \"$(cat console.pid)\" 2>/dev/null; }; " +
        "any(){ $p -x kwin_'wayland' >/dev/null || $p -x plasma'shell' >/dev/null; }; ";
    private static final String OPEN = "am start --user 0 -n com.anland.consumer/.MainActivity";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status, details, caption;
    private View lamp;
    private LinearLayout content;
    // Only the main thread changes these. Rotation must not schedule a second Root job.
    private static WeakReference<MainActivity> current = new WeakReference<>(null);
    private static Operation active;
    private enum Operation {
        START("正在启动桌面…","桌面启动完成"),
        RETURN("正在返回桌面…","已返回桌面"),
        STOP("正在关闭桌面…","桌面已关闭"),
        HEALTH("正在检查环境…","环境检查完成"),
        CHECK("正在检查…","检查完成");
        final String progress, done;
        Operation(String progress, String done) { this.progress=progress; this.done=done; }
    }
    private BootScreen bootScreen;
    private boolean bootOverlay;
    static boolean firstBoot;
    private Button language, start, enter, stop, refresh, permission, health;
    private static final int WHITE = 0xfff1f7ff, MUTED = 0xffaec0da, BLUE = 0xff9bdcff;
    private static final int FULL = -1, FIT = -2;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null && state.getBoolean("pickerVisible")){
            restorePicker=true;
            launchAfterChoice=state.getBoolean("launchAfterChoice");
            pendingChoice=state.getInt("pendingChoice",-1);
        }
        boolean wide = getResources().getConfiguration().screenWidthDp >= 890;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff09182e);
        root.addView(new Sky(),FULL,FULL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll,FULL,FULL);
        setContentView(root);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER);
        int pad = wide ? 52 : 22;
        row.setPadding(dp(pad),dp(56),dp(pad),dp(52));
        scroll.addView(row,FULL,FIT);
        int width = Math.max(1,Math.min(438,getResources().getConfiguration().screenWidthDp - pad*2));
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(wide ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        brand.setPadding(0,0,0,dp(wide ? 6 : 28));
        row.addView(brand,wide ? new LinearLayout.LayoutParams(dp(Math.min(560,
            getResources().getConfiguration().screenWidthDp - pad*2 - width)),FIT)
            : new LinearLayout.LayoutParams(FULL,FIT));
        TextView title = text("米粒控制台",18,WHITE);
        title.setCompoundDrawablePadding(dp(12));
        title.setCompoundDrawables(icon("logo",BLUE,32),null,null,null);
        brand.addView(title);
        TextView name = text("MilinOS",wide ? 72 : 46,WHITE);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        name.setLetterSpacing(-0.045f);
        name.setPadding(0,dp(wide ? 22 : 6),0,dp(4));
        brand.addView(name);
        TextView device = text("1.0 测试版    /    "+Build.MODEL+"    /    Android "+Build.VERSION.RELEASE,14,0xffdaebff);
        device.setShadowLayer(dp(6),0,1,0xff071b39);
        brand.addView(device);
        Button support = control("支持朝花社", "", WHITE, 0x80203353, 0x779bd4ff);
        bloom = new SponsorBloom();
        bloom.setBounds(0,0,dp(36),dp(36));
        support.setCompoundDrawables(bloom,null,null,null);
        support.setCompoundDrawablePadding(dp(9));
        support.setPadding(dp(10),dp(8),dp(17),dp(8));
        support.setContentDescription(tr("支持朝花社，查看赞助方式和鸣谢榜"));
        support.setMinimumHeight(dp(48));
        support.setOnClickListener(v -> showSupport());
        LinearLayout.LayoutParams supportLayout = new LinearLayout.LayoutParams(FIT,FIT);
        supportLayout.topMargin = dp(18);
        brand.addView(support, supportLayout);
        language=control(ConsoleLanguage.english(this)?"Languages   ·   中文":"语言设置   ·   English","",BLUE,0,0);
        language.setOnClickListener(v -> { if(active==null) languageSettings(); });
        brand.addView(language,FIT,dp(48));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(28),dp(26),dp(28),dp(22));
        content.setBackground(shape(0xef101f37,28,0x447ca8db));
        row.addView(content,dp(width),FIT);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(top,FULL,FIT);
        lamp = new View(this);
        top.addView(lamp,dp(10),dp(10));
        caption = text("桌面状态",15,MUTED);
        caption.setPadding(dp(10),0,0,0);
        top.addView(caption,new LinearLayout.LayoutParams(0,FIT,1));
        status = text("",27,WHITE);
        status.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0,dp(16),0,dp(6));
        content.addView(status,FULL,FIT);
        details = text("",14,MUTED);
        details.setMinLines(2);
        details.setMaxLines(ConsoleLanguage.english(this)?4:2);
        details.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.setLineSpacing(dp(3),1);
        details.setPadding(0,0,0,dp(18));
        content.addView(details,FULL,FIT);
        start = button("启动桌面", () -> {
            int choice = getSharedPreferences("desktopLanguage", MODE_PRIVATE).getInt("index",-1);
            if(choice<0 || choice>=DESKTOP_OPTIONS.length){ chooseDesktop(true); return; }
            run(Operation.START, "if ready; then " + OPEN + "; exit $?; fi; " +
                "MILIN_UI="+DESKTOP_OPTIONS[choice]+" MILIN_APK_BOOT=1 sh ./console-user.sh || exit $?; " +
                "i=0; while pending && [ $i -lt 70 ]; do sleep 1; i=$((i+1)); done; " +
                "test -f accepted && ready || { echo '桌面未就绪，请查看 KernelSU 控制台日志'; exit 1; }; " + OPEN);
        });
        enter = button("返回桌面", () -> run(Operation.RETURN,
            "ready || { echo '普通用户桌面尚未就绪'; exit 1; }; " + OPEN));
        stop = button("关闭桌面", () -> new AlertDialog.Builder(this)
            .setTitle(tr("关闭普通用户桌面？")).setMessage(tr("这会关闭桌面应用。请先保存文件。"))
            .setNegativeButton(tr("取消"), null).setPositiveButton(tr("关闭"), (d,w) ->
                run(Operation.STOP,
                    "if pending; then echo '启动进行中，请稍候'; exit 1; fi; " +
                    "ready || { echo '普通用户桌面未运行，若启动异常请用 KernelSU 处理'; exit 1; }; " +
                    "test -f /data/local/tmp/anland-no-autostart || { echo '请先暂停自动拉起'; exit 1; }; " +
                    "sh ./apk-stop.sh && ! any && ! $p -x display_'daemon' >/dev/null")).show());
        health = control("环境检查","",BLUE,0,0);
        health.setOnClickListener(v -> run(Operation.HEALTH,
            "bit(){ if \"$@\" >/dev/null; then printf 1; else printf 0; fi; }; " +
            "bit test -r console-user.sh; bit test -r apk-stop.sh; bit test -r user-display.sh; " +
            "bit pending; bit $p -u 70001 -x kwin_'wayland'; " +
            "bit $p -u 70001 -x plasma'shell'; bit $p -x display_'daemon'"));
        top.addView(health,FIT,dp(48));
        refresh = control("刷新状态", "refresh", BLUE, 0x00283b56, 0);
        top.addView(refresh,FIT,dp(48));
        refresh.setOnClickListener(v -> run(Operation.CHECK,"if ready; then echo '普通用户桌面运行中'; " +
            "elif pending; then echo '桌面正在启动'; elif any; then echo '其他桌面或未完成的会话'; " +
            "else echo '桌面已停止'; fi"));
        permission = control("启用连续启动动画","",MUTED,0,0);
        permission.setOnClickListener(v -> startActivity(new Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        content.addView(permission,FULL,dp(48));
    }

    private SponsorBloom bloom;
    private android.animation.ValueAnimator bloomMotion;

    private static final String[] DESKTOP_OPTIONS={"zh_CN","en","zh_TW","ja"};
    private boolean restorePicker, launchAfterChoice;
    private int pendingChoice=-1;
    private AlertDialog desktopPicker;
    private void languageSettings(){
        boolean en=ConsoleLanguage.english(this);
        new AlertDialog.Builder(this).setTitle(en?"Languages":"语言设置")
            .setItems(new String[]{en?"Console · 切换到中文":"控制台 · Switch to English",
                en?"Desktop language":"桌面语言"},(dialog,index)->{
                  if(index==0) ConsoleLanguage.toggle(this); else chooseDesktop(false);
            }).show();
    }
    private void chooseDesktop(boolean launch){
        if(desktopPicker!=null || active!=null || isFinishing() || isDestroyed()) return;
        boolean en=ConsoleLanguage.english(this);
        android.content.SharedPreferences prefs=getSharedPreferences("desktopLanguage",MODE_PRIVATE);
        int previous=prefs.getInt("index",-1);
        java.util.Locale lang=java.util.Locale.getDefault();
        int initial="ja".equals(lang.getLanguage())?3:"zh".equals(lang.getLanguage())?
            ("Hant".equals(lang.getScript())||"TW".equals(lang.getCountry())||"HK".equals(lang.getCountry())||"MO".equals(lang.getCountry())?2:0):1;
        if(pendingChoice<0 || pendingChoice>=DESKTOP_OPTIONS.length)
            pendingChoice=previous>=0 && previous<DESKTOP_OPTIONS.length?previous:initial;
        String partial=en?" (partial)":"（部分支持）";
        launchAfterChoice=launch;
        desktopPicker=new AlertDialog.Builder(this).setTitle(launch?(en?"Choose desktop language":"选择桌面语言"):
              (en?"Desktop language · next startup":"桌面语言 · 下次启动生效"))
            .setSingleChoiceItems(new String[]{"简体中文","English","繁體中文"+partial,"日本語"+partial},
                pendingChoice,(dialog,index)->pendingChoice=index)
            .setNegativeButton(en?"Cancel":"取消",null)
            .setPositiveButton(launch?(en?"Start":"启动"):(en?"Save":"保存"),(dialog,w)->{
                if(dialog!=desktopPicker || isFinishing() || isDestroyed() ||
                        pendingChoice<0 || pendingChoice>=DESKTOP_OPTIONS.length) return;
                prefs.edit().putInt("index",pendingChoice).apply();
                if(launch && active==null) start.performClick();
                else android.widget.Toast.makeText(this,en?
                    "Saved. If the desktop is running, save your work and restart it to apply the language.":
                    "已保存。若桌面正在运行，请先保存工作，关闭桌面后重新启动以应用语言。",
                    android.widget.Toast.LENGTH_LONG).show();
            }).setOnDismissListener(dialog->{
                if(dialog==desktopPicker){ desktopPicker=null; pendingChoice=-1; }
            }).create();
        desktopPicker.show();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putBoolean("pickerVisible",desktopPicker!=null && desktopPicker.isShowing());
        state.putBoolean("launchAfterChoice",launchAfterChoice);
        state.putInt("pendingChoice",pendingChoice);
        super.onSaveInstanceState(state);
    }
    @Override protected void onPause() {
        if (bloomMotion != null) {
            bloomMotion.cancel();
            bloomMotion.removeAllUpdateListeners();
            bloomMotion = null;
            bloom.frame(1f);
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!firstBoot && active == null && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            bloom.frame(0f);
            bloomMotion = android.animation.ValueAnimator.ofFloat(0f,1f);
            bloomMotion.setDuration(1650);
            bloomMotion.setInterpolator(new android.view.animation.LinearInterpolator());
            bloomMotion.addUpdateListener(a -> bloom.frame(a.getAnimatedFraction()));
            bloomMotion.start();
        }
        current = new WeakReference<>(this);
        permission.setVisibility(Settings.canDrawOverlays(this) ? View.GONE : View.VISIBLE);
        setBusy(active!=null);
        if (restorePicker && active == null) {
            restorePicker=false;
            chooseDesktop(launchAfterChoice);
        } else if (firstBoot && active == null) { firstBoot = false; start.performClick(); }
        else if (active==null) loadLast();
        else display("正在处理",active.progress,"请稍候…",BLUE);
    }

    private void showBootScreen() {
        hideBootScreen();
        bootScreen = new BootScreen();
        // Keep the first permission prompt visible until Root has worked at least once.
        if (Settings.canDrawOverlays(this) && getSharedPreferences("console",MODE_PRIVATE)
                .getBoolean("rootConfirmed",false)) {
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
            try {
                getWindowManager().addView(bootScreen, params);
                bootOverlay = true;
                return;
            } catch (SecurityException | WindowManager.BadTokenException ignored) {}
        }
        addContentView(bootScreen, new android.view.ViewGroup.LayoutParams(-1, -1));
    }

    private void hideBootScreen() {
        if (bootScreen == null) return;
        bootScreen.animate().cancel();
        if (bootOverlay) {
            try { getWindowManager().removeViewImmediate(bootScreen); }
            catch (IllegalArgumentException ignored) { /* Already detached by the host. */ }
        }
        else if (bootScreen.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) bootScreen.getParent()).removeView(bootScreen);
        bootScreen = null;
        bootOverlay = false;
    }

    /** Static sky and mountain silhouettes, sized to the window, with no render loop. */
    private final class Sky extends View {
        Sky() { super(MainActivity.this); }
        @Override protected void onDraw(Canvas canvas) {
            int w=getWidth(), h=getHeight();
            if (w<1 || h<1) return;
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0,0,0,h,new int[]{0xff06132b,0xff112e58,0xff3665a4,
                0xff89c5ee,0xff16335b},new float[]{0,.43f,.61f,.74f,1},Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,w,h,p);
            java.util.Random seed=new java.util.Random(281);
            p.setShader(null);
            for(int i=0;i<220;i++) {
                p.setColor(Color.argb(30+seed.nextInt(124),212,232,255));
                canvas.drawCircle(seed.nextFloat()*w,seed.nextFloat()*h*.62f,
                    (.4f+seed.nextFloat())*w/1800,p);
            }
            float x=w*.418f, y=h*.715f, r=Math.min(w,h)*.164f;
            p.setShader(new RadialGradient(x,y,r*2.5f,0x9faaeaff,0x00056bd2,Shader.TileMode.CLAMP));
            canvas.drawCircle(x,y,r*2.5f,p);
            p.setShader(new LinearGradient(0,y-r,0,y,new int[]{0x9de0f7ff,0x6052baf9,0x1093d3ff},null,Shader.TileMode.CLAMP));
            canvas.drawCircle(x,y,r,p);
            p.setShader(null);
            p.setColor(0x90dcf5ff);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            canvas.drawCircle(x,y,r,p);
            p.setStyle(Paint.Style.FILL);
            int[] tones={0xff578ec1,0xff386eab,0xff24528a,0xff183e6e,0xff0c284c,0xff081931};
            for (int i=0;i<tones.length;i++) {
                Path path=new Path();
                path.moveTo(0,h);
                double phase=i*1.76;
                for(int j=0;j<=500;j++) {
                    float u=j/500f;
                    double v=.685+i*.047 + .044*Math.sin(u*7+phase)
                        + .023*Math.sin(u*17+phase*2)+.009*Math.cos(u*42+phase)
                        + .005*Math.sin(u*96+phase) + seed.nextDouble()*.004;
                    path.lineTo(w*u,(float)(h*v));
                }
                path.lineTo(w,h);
                path.close();
                p.setShader(new LinearGradient(0,h*(.62f+.047f*i),0,h,tones[i],0xff061125,Shader.TileMode.CLAMP));
                canvas.drawPath(path,p);
            }
        }
    }

    private final class BootScreen extends View {
        private final long began = SystemClock.uptimeMillis();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mark = new Path();
        private final RectF arc = new RectF();

        BootScreen() {
            super(MainActivity.this);
            setClickable(true);
            setContentDescription(tr("MilinOS 正在准备桌面，轻触收起动画，启动会继续"));
            setOnClickListener(v -> hideBootScreen());
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth()/2f;
            float y = getHeight()*.44f;
            float unit = dp(1);
            float seconds = (SystemClock.uptimeMillis()-began)/1000f;
            canvas.drawColor(0xff101928);
            canvas.save();
            canvas.translate(x,y);
            canvas.scale(unit,unit);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(2);
            paint.setColor(0xff273b54);
            arc.set(-59,-59,59,59);
            canvas.drawOval(arc,paint);
            paint.setColor(0xff76cdff);
            canvas.drawArc(arc,seconds*156%360-90,72,false,paint);
            paint.setStrokeWidth(7);
            mark.reset();
            mark.moveTo(-29,24);
            mark.lineTo(-29,-24);
            mark.lineTo(0,3);
            mark.lineTo(29,-24);
            mark.lineTo(29,24);
            paint.setShader(new LinearGradient(-29,-24,29,25,0xffb7e9ff,0xff6b9dff,Shader.TileMode.CLAMP));
            canvas.drawPath(mark,paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            paint.setColor(0xfff1f7ff);
            paint.setTextSize(34);
            canvas.drawText("MilinOS",0,108,paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setColor(0xffb0c5df);
            paint.setTextSize(14);
            canvas.drawText(tr("正在准备桌面"),0,139,paint);
            paint.setTextSize(12);
            paint.setColor(0xff90a6c5);
            canvas.drawText(tr("轻触可收起动画"),0,171,paint);
            canvas.restore();
            postInvalidateOnAnimation();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(tr(value));
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private GradientDrawable shape(int color, int radius, int line) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(color);
        if (line!=0) d.setStroke(Math.max(1,dp(1)),line);
        return d;
    }

    private android.graphics.drawable.Drawable icon(String kind, int color, int size) {
        int px = dp(size);
        Bitmap bitmap = Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bitmap);
        c.scale(px/24f,px/24f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.9f);
        Path path = new Path();
        switch (kind) {
            case "logo":
                p.setStrokeWidth(3);
                path.moveTo(3,20); path.lineTo(3,4); path.lineTo(12,13);
                path.lineTo(21,4); path.lineTo(21,20); break;
            case "start":
                p.setStyle(Paint.Style.FILL);
                path.moveTo(6,3); path.lineTo(21,12); path.lineTo(6,21); path.close(); break;
            case "desktop":
                c.drawRoundRect(2,4,22,17,2,2,p);
                c.drawLine(12,17,12,21,p); c.drawLine(8,21,16,21,p); break;
            case "off":
                c.drawArc(3,3,21,21,-51,282,false,p); c.drawLine(12,2,12,11,p); break;
            case "refresh":
                c.drawArc(4,4,20,20,15,314,false,p);
                path.moveTo(19,2); path.lineTo(19,8); path.lineTo(13,8); break;
            default: break;
        }
        c.drawPath(path,p);
        android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
        d.setBounds(0,0,px,px);
        return d;
    }

    private Button control(String label,String kind,int fg,int bg,int edge) {
        Button b = new Button(this);
        b.setText(tr(label));
        b.setTextSize(kind.equals("refresh") || kind.isEmpty() ? 14 : 17);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(dp(12),0,dp(12),0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33b8ddff),
            shape(bg,16,edge),shape(Color.WHITE,16,0)));
        if (!kind.isEmpty()) {
            b.setCompoundDrawablePadding(dp(8));
            b.setCompoundDrawables(icon(kind,fg,kind.equals("refresh")?18:22),null,null,null);
        }
        return b;
    }

    private Button button(String label, Runnable action) {
        boolean primary = label.equals("启动桌面");
        boolean danger = label.equals("关闭桌面");
        Button b = control(label,primary?"start":danger?"off":"desktop",
            primary?0xff0a2643:danger?0xffffb3b3:WHITE,
            primary?0xff94d7ff:danger?0:0xff233854,primary||danger?0:0x665f85ad);
        // Balance the icon with an equal transparent spacer on the right.
        android.graphics.drawable.ColorDrawable spacer = new android.graphics.drawable.ColorDrawable(0);
        spacer.setBounds(0,0,dp(22),dp(22));
        b.setCompoundDrawables(b.getCompoundDrawables()[0],null,spacer,null);
        b.setPadding(dp(21),0,dp(21),0);
        b.setOnClickListener(view -> { if (active==null) action.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(FULL,dp(58));
        lp.topMargin = dp(12);
        content.addView(b,lp);
        return b;
    }

    private void display(String tag, String value, String note, int color) {
        caption.setText(tr(tag));
        lamp.setBackground(shape(color,6,0));
        status.setText(tr(value));
        details.setText(tr(note));
        details.setOnClickListener(null);
        details.setClickable(false);
    }

    // Five interlocking petals. The final frame doubles as the reduced-motion icon.
    private static final class SponsorBloom extends android.graphics.drawable.Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path petal = new Path();
        private final int[] colors = {0xffff7165,0xffffca52,0xffa1acc9,0xff63adff,0xfff6faff};
        private float progress = 1f;
        SponsorBloom() {
            petal.moveTo(-1.9f,-3f);
            petal.cubicTo(-5f,-5f,-8.5f,-6f,-8.5f,-10.8f);
            petal.cubicTo(-8.5f,-15.6f,-4.5f,-18.1f,0,-15.6f);
            petal.cubicTo(5,-18.3f,9,-14.7f,8.1f,-10.2f);
            petal.cubicTo(7.6f,-7.3f,4,-6.7f,1.5f,-6f);
            petal.lineTo(1.5f,-10f);
            petal.cubicTo(5,-10.7f,4.8f,-14f,0,-11.8f);
            petal.cubicTo(-5,-14f,-6,-9.7f,-1.9f,-8.1f);
            petal.close();
        }
        void frame(float value) { progress=value; invalidateSelf(); }
        @Override public void draw(Canvas c) {
            Rect b=getBounds();
            c.save();
            c.translate(b.exactCenterX(),b.exactCenterY());
            c.scale(b.width()/40f,b.height()/40f);
            c.rotate(-24f*(1-progress)*(1-progress));
            for(int i=0;i<5;i++) {
                float t=Math.max(0f,Math.min(1f,(progress-i*.075f)/.48f));
                float size=.24f+.76f*(1-(1-t)*(1-t)*(1-t));
                c.save();
                c.rotate(i*72f);
                c.scale(size,size);
                ink.setColor(colors[i]);
                ink.setAlpha(opacity);
                c.drawPath(petal,ink);
                c.restore();
            }
            float pulse=Math.max(0f,1-Math.abs(progress-.8f)*5);
            ink.setColor(0xffffde8c);
            ink.setAlpha(opacity);
            c.drawCircle(0,0,1.65f+pulse,ink);
            c.restore();
        }
        @Override public void setAlpha(int alpha) { opacity=alpha; invalidateSelf(); }
        private int opacity=255;
        @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }
        @SuppressWarnings("deprecation") // Required by Drawable on API 26.
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final String SUPPORT_PAGE = "https://ifdian.net/a/Jahua?tab=home";

    private boolean supportEnglish() {
        return getSharedPreferences("console",MODE_PRIVATE)
            .getBoolean("english",!"zh".equals(Locale.getDefault().getLanguage()));
    }

    private void openSupport(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            TextView link = text(url,14,BLUE);
            link.setTextIsSelectable(true);
            link.setPadding(dp(22),dp(12),dp(22),dp(12));
            new AlertDialog.Builder(this).setTitle(supportEnglish() ?
                "No browser available. Hold to copy" : "无法打开浏览器，长按复制链接")
                .setView(link).setPositiveButton(android.R.string.ok,null).show();
        }
    }

    private void addPlan(LinearLayout panel,String key,String label,String amount,
                         int bg,int accent,String plan) {
        final String url="https://ifdian.net/order/create?plan_id="+plan+
            "&product_type=0&remark=&affiliate_code=";
        boolean en=supportEnglish();
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12),dp(10),dp(16),dp(10));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
            shape(bg,18,0x35ffffff),shape(Color.WHITE,18,0)));
        ImageView image=new ImageView(this);
        image.setImageResource(getResources().getIdentifier("jahua_"+key,"drawable",getPackageName()));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image,dp(58),dp(58));
        TextView name=text(label,19,WHITE);
        name.setPadding(dp(12),0,dp(4),0);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(name,new LinearLayout.LayoutParams(0,FIT,1));
        String rate="¥"+amount+(en?" / mo":" / 月");
        TextView price=text(rate+"   ↗",16,accent);
        row.addView(price,FIT,FIT);
        row.setFocusable(true);
        row.setContentDescription(label+" "+rate+(en?", open Afdian checkout":"，前往爱发电确认付款"));
        row.setOnClickListener(v->openSupport(url));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(FULL,FIT);
        lp.topMargin=dp(10);
        panel.addView(row,lp);
    }

    private void showSupport() {
        if (isFinishing() || isDestroyed()) return;
        boolean en=supportEnglish();
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setTitle(en?"Support Jahua":"支持朝花社");
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20),dp(22),dp(20),dp(12));
        panel.setBackground(shape(0xff101f37,26,0x505f85ad));
        scroll.addView(panel,FULL,FIT);
        panel.addView(text(en?"Jahua   /   MilinOS":"朝花社   /   MilinOS",14,BLUE),FULL,FIT);
        TextView title=text(en?"Thanks for supporting MilinOS":"谢谢你支持米粒",24,WHITE);
        title.setPadding(0,dp(8),0,dp(6));
        panel.addView(title,FULL,FIT);
        TextView intro=text(en?
            "I’m a third-year student at Tongji University. I build MilinOS in my spare time. What would you like to do with your tablet? I’d love to hear your ideas, about MilinOS or anything else.":
            "我是同济大学的大三学生，平时用课余时间做米粒。你想用平板做点什么？无论是关于米粒的建议，还是别的奇思妙想，都欢迎来找我聊聊。",15,WHITE);
        intro.setLineSpacing(dp(3),1);
        panel.addView(intro,FULL,FIT);
        TextView perks=text(en?
            "I prioritize messages and replies by sponsorship tier. Send me your Afdian sponsorship record privately to claim your fan group title and badge.":
            "我会按赞助档位优先查看和回复私信。赞助后，凭爱发电赞助记录私信我，就可以领取对应的粉丝群称号和粉丝勋章。",15,WHITE);
        perks.setLineSpacing(dp(3),1);
        perks.setPadding(0,dp(9),0,dp(10));
        panel.addView(perks,FULL,FIT);
        Button profile=control(en?"My Xiaohongshu profile  ↗":"去小红书主页私信我  ↗","",
            0xffffcfda,0xff41253a,0x66ff9bb0);
        profile.setOnClickListener(v->openSupport(
            "https://www.xiaohongshu.com/user/profile/6724155b000000001d02e858"));
        panel.addView(profile,FULL,dp(48));
        TextView note=text(en?"Support is optional. Confirm the amount and duration on Afdian before paying.":
            "赞助完全自愿。请在爱发电确认金额和月数后再付款。",14,MUTED);
        note.setPadding(0,dp(10),0,0);
        note.setLineSpacing(dp(3),1);
        panel.addView(note,FULL,FIT);
        addPlan(panel,"seed",en?"Seed":"花种","10",0xff123f40,0xff99eed1,"03f7e99cfc9311f183a1525400c8052f");
        addPlan(panel,"bud",en?"Bud":"初绽","25",0xff203967,0xffb5d5ff,"02f7dad4fc9311f1a9ca52540083324c");
        addPlan(panel,"bloom",en?"Bloom":"盛放","66",0xff592737,0xffffce96,"01797938fc9311f1a92f52540083324c");
        Button home=control(en?"Plans and supporters on Afdian  ↗":"爱发电主页与发电榜  ↗","",BLUE,0,0);
        home.setOnClickListener(v->openSupport(SUPPORT_PAGE));
        panel.addView(home,FULL,dp(52));
        Button close=control(en?"Back to console":"返回控制台","",WHITE,0xff233854,0);
        close.setOnClickListener(v->dialog.dismiss());
        panel.addView(close,FULL,dp(48));
        dialog.setContentView(scroll);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        dialog.getWindow().setLayout(Math.min(dp(440),getResources().getDisplayMetrics().widthPixels-dp(24)),FIT);
    }

    private void showHealth(String flags) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(0xff101f37,26,0x505f85ad));
        panel.setPadding(dp(28),dp(24),dp(28),dp(20));
        panel.addView(text("环境检查    /    "+Build.MODEL,14,BLUE));
        TextView title = text(healthSummary(flags),24,WHITE);
        title.setPadding(0,dp(8),0,dp(8));
        panel.addView(title);
        String[] names = {"启动脚本","关闭脚本","显示脚本","窗口管理器 KWin","桌面 Plasma","显示服务"};
        for (int i=0;i<names.length;i++) {
            boolean ok=flags.charAt(i<3 ? i : i+1)=='1';
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0,dp(9),0,dp(9));
            row.addView(text(names[i],15,WHITE),new LinearLayout.LayoutParams(0,FIT,1));
            row.addView(text(i<3 ? (ok?"可读取":"不可读") : (ok?"运行中":"未运行"),14,
                ok ? 0xff62e9bc : i<3 ? 0xffffa5a5 : MUTED));
            panel.addView(row,FULL,FIT);
        }
        String hint = flags.startsWith("111") ? flags.charAt(3)=='1' ? "启动中，稍后请再检查。"
            : flags.endsWith("000") ? "点「启动桌面」进入米粒系统。"
            : flags.endsWith("111") ? "可以点「返回桌面」继续工作。"
            : "请先保存工作，再到 KernelSU 检查服务。"
            : "请在 KernelSU 核对桌面组件是否安装完整。";
        TextView tip = text(hint,14,MUTED);
        tip.setPadding(0,dp(12),0,dp(18));
        panel.addView(tip);
        Button done=control("完成","",0xff10243f,BLUE,0);
        panel.addView(done,FULL,dp(48));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel,FULL,FIT);
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(scroll);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().setLayout(Math.min(dp(410),getResources().getDisplayMetrics().widthPixels-dp(32)),FIT);
        done.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void loadLast() {
        android.content.SharedPreferences saved = getSharedPreferences("console",MODE_PRIVATE);
        if (!saved.contains("title")) {
            display("桌面状态","尚未检查","点「刷新状态」查看桌面。\n首次使用需在 KernelSU 允许 Root 授权。",MUTED);
            return;
        }
        String message = saved.getString("title","");
        String timing = saved.getString("detail","");
        String diagnostic = advice(saved.getString("failure",""));
        if (diagnostic.isEmpty()) {
            display("上次操作",message,timing+"\n刷新后查看当前状态。",MUTED);
        } else {
            displayResult("上次操作",message,timing,diagnostic,0xffffa5a5);
        }
    }

    // Persist a category only. A shell error may include private paths or application data.
    private static String failureCode(String response) {
        if (response.contains("请先暂停自动拉起")) return "autostart";
        if (response.contains("启动进行中")) return "pending";
        if (response.contains("桌面未就绪")) return "startup";
        if (response.contains("桌面尚未就绪")) return "notReady";
        if (response.contains("普通用户桌面未运行")) return "stopped";
        return "check";
    }

    private static String advice(String code) {
        switch (code) {
            case "autostart": return "请先在 KernelSU 控制台暂停自动拉起，再关闭桌面。";
            case "pending": return "桌面还在启动，请稍后刷新状态，再尝试关闭。";
            case "startup": return "桌面未就绪。请刷新状态，仍未启动时查看 KernelSU 控制台日志。";
            case "notReady": return "请先刷新状态。桌面已停止时，请点「启动桌面」。";
            case "stopped": return "普通用户桌面未运行。若启动异常，请查看 KernelSU 控制台。";
            case "root": return "请检查 KernelSU 是否已允许米粒控制台使用 Root。";
            case "check": return "请检查 KernelSU 授权并刷新桌面状态。";
            default: return "";
        }
    }

    private void displayResult(String tag, String message, String timing, String diagnostic, int signal) {
        display(tag,message,diagnostic.isEmpty() ? timing : timing+"\n点击查看失败原因",signal);
        if (!diagnostic.isEmpty()) details.setOnClickListener(v ->
            new AlertDialog.Builder(this).setTitle(tr(message)).setMessage(tr(diagnostic))
                .setPositiveButton(tr("知道了"),null).show());
    }

    // First boot and upgrades share this path. Read directly from the signed APK.
    private String sessionUpdate() throws IOException {
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getAssets().open("session-update.sh"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) body.append(line).append('\n');
        }
        return "if ! ready && ! pending && ! any; then\n" +
            "sh -s <<'MILIN_SESSION_UPDATE'\n" + body +
            "MILIN_SESSION_UPDATE\n" +
            "if [ $? -ne 0 ]; then echo 'MilinOS session update failed'; exit 1; fi\nfi\n";
    }

    private void setBusy(boolean value) {
        for (Button button : new Button[]{start, enter, stop, refresh, permission, health, language}) {
            button.setEnabled(!value);
            button.setAlpha(value ? .48f : 1f);
        }
    }

    private void run(Operation operation, String command) {
        if (active!=null) return;
        active = operation;
        boolean showCheckTime = operation==Operation.CHECK;
        setBusy(true);
        display("正在处理",operation.progress,"请稍候…",BLUE);
        if (operation==Operation.START) showBootScreen();
        worker.execute(() -> {
            String result, note = "", failure = "", healthFlags = "";
            boolean success = false;
            long began = SystemClock.elapsedRealtime();
            try {
                Process child = new ProcessBuilder("su", "-c",
                    "cd " + BASE + " || exit 1; " + CHECK +
                    (operation == Operation.START ? sessionUpdate() : "") + command)
                    .redirectErrorStream(true).start();
                StringBuilder output = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        child.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        output.append(line).append('\n');
                        if (output.length() > 4000) output.delete(0, output.length()-4000);
                    }
                }
                int exit = child.waitFor();
                success = exit == 0;
                String response = output.toString().trim();
                if (!success) {
                    result = "操作失败（" + exit + "）";
                    failure = failureCode(response);
                    note = response.isEmpty() || ConsoleLanguage.english(MainActivity.this) ? advice(failure) : response;
                } else if (operation==Operation.HEALTH) {
                    result=healthSummary(response);
                    if (response.matches("[01]{7}")) healthFlags=response;
                } else if (showCheckTime) {
                    result = "普通用户桌面运行中".equals(response) ? "桌面运行中"
                        : "桌面正在启动".equals(response) ? response
                        : "桌面已停止".equals(response) ? response : "其他桌面或未完成的会话";
                } else {
                    result = operation.done;
                }
            } catch (IOException | InterruptedException error) {
                result = "无法调用 Root";
                failure = "root";
                note = advice(failure);
            }
            String elapsed = formatElapsed(SystemClock.elapsedRealtime() - began);
            String stamp = new SimpleDateFormat("MM-dd HH:mm:ss",Locale.getDefault()).format(new Date());
            String timing = stamp+"    ·    耗时 "+elapsed;
            // Persist only our fixed labels and timing, never Root output.
            getSharedPreferences("console",MODE_PRIVATE).edit()
                .putBoolean("rootConfirmed",success)
                .putString("failure",failure)
                .putString("title",result).putString("detail",timing).apply();
            String message = result, diagnostic = note, report = healthFlags;
            int signal = !success ? 0xffffa5a5 : result.contains("停止") || result.contains("关闭")
                ? MUTED : result.contains("启动中") || result.contains("正在") || result.contains("其他") ? 0xffffcb84 : 0xff62e9bc;
            main.post(() -> {
                active=null;
                MainActivity target=current.get();
                if (target!=null && !target.isDestroyed()) {
                    target.setBusy(false);
                    if (operation==Operation.HEALTH && diagnostic.isEmpty()) {
                        int light = report.equals("1110111") ? 0xff62e9bc :
                            report.equals("1110000") ? MUTED : 0xffffcb84;
                        target.display("环境检查",message,timing,light);
                        if (!report.isEmpty()) target.showHealth(report);
                    } else {
                        target.displayResult(showCheckTime ? "桌面状态" : "操作结果",message,timing,diagnostic,signal);
                    }
                }
                if (bootScreen != null) bootScreen.animate().alpha(0).setDuration(220)
                    .withEndAction(this::hideBootScreen).start();
            });
        });
    }

    private static String healthSummary(String flags) {
        if (flags == null || !flags.matches("[01]{7}")) return "检查结果不完整";
        if (flags.charAt(0) == '0' || flags.charAt(1) == '0' || flags.charAt(2) == '0') return "缺少桌面脚本";
        if (flags.charAt(3) == '1') return "正在启动，请稍候";
        if (flags.charAt(4) == '1' && flags.charAt(5) == '1' && flags.charAt(6) == '1') return "桌面服务正常";
        if (flags.charAt(4) == '0' && flags.charAt(5) == '0' && flags.charAt(6) == '0') return "桌面已停止，可启动";
        if (flags.charAt(4) == '0' || flags.charAt(5) == '0') return "桌面会话不完整";
        return "显示服务未运行";
    }

    private static String formatElapsed(long millis) {
        if (millis < 0) millis = 0;
        if (millis < 1000) return millis + " ms";
        long seconds = millis / 1000;
        long remainder = millis % 1000;
        String fraction = Long.toString(remainder);
        while (fraction.length() < 3) fraction = "0" + fraction;
        return seconds + "." + fraction + " s";
    }

    @Override protected void onDestroy() {
        if(desktopPicker!=null){
            desktopPicker.setOnDismissListener(null);
            desktopPicker.dismiss();
            desktopPicker=null;
        }
        if (current.get()==this) current.clear();
        hideBootScreen();
        worker.shutdown();
        super.onDestroy();
    }
}


