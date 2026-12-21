package org.milin.console;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Launcher entry. Shows the console when an ordinary-user desktop is already
 * installed; otherwise opens the on-device installer.
 */
public final class EntryActivity extends Activity {
    private String tr(String value){ return ConsoleLanguage.text(this,value); }
    private static final String INSTALLED_CHECK =
        "test -x /data/adb/milin-desktop-1216/console-user.sh && "
        + "test -f /data/local/anland-root/var/lib/milin-trial/desktop.sh";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean routed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xff09182e);
        TextView title = new TextView(this);
        title.setText(tr("米粒控制台"));
        title.setTextColor(0xfff1f7ff);
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView hint = new TextView(this);
        hint.setText(tr("正在检查设备…"));
        hint.setTextColor(0xffaec0da);
        hint.setTextSize(15);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(16), 0, 0);
        root.addView(hint);
        setContentView(root, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override protected void onResume() {
        super.onResume();
        if (routed) return;
        worker.execute(() -> {
            boolean installed = desktopInstalled();
            main.post(() -> {
                if (routed || isFinishing() || isDestroyed()) return;
                routed = true;
                startActivity(new Intent(this, installed ? MainActivity.class : InstallerActivity.class));
                finish();
            });
        });
    }

    private boolean desktopInstalled() {
        try {
            Process child = new ProcessBuilder("su", "-c", INSTALLED_CHECK)
                .redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    child.getInputStream(), StandardCharsets.UTF_8))) {
                while (reader.readLine() != null) { /* drain */ }
            }
            return child.waitFor() == 0;
        } catch (Exception deniedOrMissing) {
            return false;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
