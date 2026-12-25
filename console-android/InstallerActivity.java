package org.milin.console;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * First-launch installer. Reads a release manifest (embedded asset by default),
 * downloads/verifies the payload, and invokes the device-side installer core
 * under KernelSU root. A non-exported test path can override manifest_url and
 * install_root so the installer can be exercised against an isolated root.
 */
@SuppressWarnings("deprecation")
public final class InstallerActivity extends Activity {
    private String tr(String value){ return ConsoleLanguage.text(this,value); }
    private static final String KSU_PACKAGE = "me.weishu.kernelsu";
    private static final String REQUIRED_MODEL = "M367FC";
    private static final int PICK_PAYLOAD = 4101;
    private static final String ASSET_MANIFEST = "milin-release.json";
    private static final String ASSET_SCRIPT = "milinos-install.sh";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService rootWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView deviceText, rootText, note, manifestText, payloadText, progressText;
    private Button openKsu, recheck, choose, download, cloudShare, install;
    private boolean rootOk;
    private boolean checkingRoot;
    private boolean modelOk;
    private boolean abiOk;
    private boolean busy;
    private Button language;
    private boolean manifestLoading;
    private boolean manifestReady;
    private boolean manifestConfigured;
    private Uri payloadUri;
    private List<String> localVolumes;
    private String payloadName = "";
    private long payloadBytes = -1;
    private File payloadFile;
    private boolean payloadVerified;
    private String releaseVersion = "1.0";
    private String expectedPayloadSha = "";
    private long expectedPayloadBytes;
    private String singlePayloadUrl = "";
    private final List<Part> parts = new ArrayList<>();
    private String manifestUrl;
    private String cloudShareUrl;
    private String manifestBaseUrl;
    private String installRoot = "/";
    private StreamRelease streamRelease;
    private boolean gpuOk;
    private String mirror;
    private boolean offlineOnly() {
        return streamRelease != null && (streamRelease.urls.toString().contains("example.invalid")
            || streamRelease.supportUrl.contains("example.invalid"));
    }

    private static final class Part {
        String url;
        String sha256;
        long bytes;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        modelOk = REQUIRED_MODEL.equals(Build.MODEL);
        abiOk = false;
        for (String abi : Build.SUPPORTED_ABIS) {
            if ("arm64-v8a".equals(abi)) abiOk = true;
        }
        manifestUrl = getIntent().getStringExtra("manifest_url");
        String overrideRoot = getIntent().getStringExtra("install_root");
        if (overrideRoot != null && !overrideRoot.trim().isEmpty()) installRoot = overrideRoot;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        loadManifest();
    }

    @Override protected void onResume() {
        super.onResume();
        checkRoot();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff09182e);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(36), dp(28), dp(36));
        scroll.addView(root, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText(tr("米粒系统安装器"));
        title.setTextSize(29);
        title.setTextColor(0xfff1f7ff);
        root.addView(title);
        language=action(ConsoleLanguage.english(this)?"Language   ·   简体中文":"控制台语言   ·   English",()->{
            if(!busy && !checkingRoot && payloadUri==null && localVolumes==null && mirror==null) ConsoleLanguage.toggle(this);
        });
        root.addView(language);

        TextView subtitle = new TextView(this);
        subtitle.setText(tr("MilinOS 1.0 / 首次安装"));
        subtitle.setTextSize(15);
        subtitle.setTextColor(0xffaec0da);
        subtitle.setPadding(0, dp(6), 0, dp(24));
        root.addView(subtitle);

        deviceText = new TextView(this);
        deviceText.setTextSize(15);
        deviceText.setTextColor(0xffdaebff);
        deviceText.setLineSpacing(dp(3), 1f);
        root.addView(deviceText);

        rootText = new TextView(this);
        rootText.setTextSize(15);
        rootText.setPadding(0, dp(10), 0, dp(18));
        root.addView(rootText);

        note = new TextView(this);
        note.setTextSize(14);
        note.setTextColor(0xffffcb84);
        note.setLineSpacing(dp(2), 1f);
        note.setPadding(0, 0, 0, dp(14));
        note.setText(tr("安装器会校验发布清单中的 SHA-256，再以 KernelSU Root 在设备端安装干净容器和普通用户桌面。"
            + "安装期间请保持本应用在前台。"));
        root.addView(note);

        manifestText = new TextView(this);
        manifestText.setTextSize(14);
        manifestText.setTextColor(0xffaec0da);
        manifestText.setPadding(0, 0, 0, dp(10));
        root.addView(manifestText);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        root.addView(actions);

        openKsu = action("打开 KernelSU 授权", () -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(KSU_PACKAGE);
            if (i == null) {
                Toast.makeText(this,tr( "未找到 KernelSU 管理器"), Toast.LENGTH_SHORT).show();
                return;
            }
            startActivity(i);
        });
        actions.addView(openKsu);

        recheck = action("重新检查 Root", this::checkRoot);
        actions.addView(recheck);

        choose = action("选择已下载的安装包", this::choosePayload);
        actions.addView(choose);

        download = action("从 GitHub 下载安装包", () -> {
            if (streamRelease != null) {
                android.widget.EditText url = new android.widget.EditText(this);
                url.setSingleLine(true);
                url.setHint("https://…/M367FC-1.0.milin");
                new android.app.AlertDialog.Builder(this).setTitle(tr("输入配套 .milin 文件直链"))
                    .setView(url).setNegativeButton(tr("取消"), null)
                    .setPositiveButton(tr("使用"), (d, w) -> {
                        try {
                            mirror = StreamRelease.httpsUrl(url.getText().toString().trim());
                            payloadUri = null;
                            localVolumes = null;
                            updateManifestUi();
                            updateButtons();
                        } catch (IOException e) { progressText.setText(tr("请输入有效的 HTTPS 地址")); }
                    }).show();
            } else if (!manifestReady) {
                loadManifest();
            } else {
                downloadPayload();
            }
        });
        actions.addView(download);

        cloudShare = action("打开 123 云盘下载页", () -> {
            if (cloudShareUrl == null) return;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(cloudShareUrl)));
            } catch (android.content.ActivityNotFoundException e) {
                progressText.setText(tr("找不到可打开下载页的浏览器"));
            }
        });
        actions.addView(cloudShare);

        install = action("开始安装", this::runInstall);
        actions.addView(install);

        payloadText = new TextView(this);
        payloadText.setText(tr("尚未选择安装包"));
        payloadText.setTextSize(14);
        payloadText.setTextColor(0xffaec0da);
        payloadText.setPadding(0, dp(16), 0, 0);
        payloadText.setLineSpacing(dp(2), 1f);
        root.addView(payloadText);

        progressText = new TextView(this);
        progressText.setText(tr(""));
        progressText.setTextSize(13);
        progressText.setTextColor(0xff9fb8d6);
        progressText.setPadding(0, dp(10), 0, 0);
        progressText.setLineSpacing(dp(2), 1f);
        root.addView(progressText);

        updateDeviceText();
        updateRootText();
        updateManifestUi();
        updatePayloadUi();
        updateButtons();
    }

    private Button action(String label, Runnable click) {
        Button b = new Button(this);
        b.setText(tr(label));
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(0xfff1f7ff);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), dp(12), dp(18), dp(12));
        b.setBackground(shape(0x00283b56, 14, 0x447ca8db));
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        if (stroke != 0) d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    private void updateDeviceText() {
        String abi = abiOk ? "arm64-v8a" : "ABI 不匹配";
        deviceText.setText(tr("设备：" + Build.MODEL + "\n"
            + "系统：Android " + Build.VERSION.RELEASE + " / SDK " + Build.VERSION.SDK_INT + "\n"
            + "架构：" + abi + (modelOk ? "" : "（需要 " + REQUIRED_MODEL + "）")));
        deviceText.setTextColor(modelOk && abiOk ? 0xffdaebff : 0xffffa5a5);
    }

    private void updateRootText() {
        rootText.setText(tr(rootOk ? "Root：已获得 KernelSU 权限" : "Root：未获得权限，请在 KernelSU 中授权"));
        rootText.setTextColor(rootOk ? 0xff62e9bc : 0xffffa5a5);
        updateButtons();
    }

    private void updateManifestUi() {
        if (manifestLoading) {
            manifestText.setText(tr("发布清单：正在加载…"));
            return;
        }
        if (!manifestReady) {
            manifestText.setText(tr("发布清单：加载失败，可点“从 GitHub 下载安装包”重试"));
            manifestText.setTextColor(0xffffa5a5);
            download.setText(tr("重新加载发布清单"));
            return;
        }
        if (streamRelease != null) {
            manifestText.setText(tr("发布清单：版本 " + releaseVersion + " / 流式安装"));
            manifestText.setTextColor(0xffaec0da);
            download.setText(tr("使用 HTTPS 下载链接"));
            choose.setText(tr("选择 .milin 或本地分卷"));
            install.setText(tr((payloadUri != null || localVolumes != null) || (offlineOnly() && mirror == null) ? "一键安装并启动" : "下载、安装并启动"));
            long free = getFilesDir().getUsableSpace();
            payloadText.setText(tr("可用 " + human(free) + "，需要 " + human(streamRelease.peakBytes)
                + (free < streamRelease.peakBytes ? "，请先腾出空间" : "")
                + (localVolumes != null ? "\n已选中三个本地分卷，将按顺序校验安装" :
                payloadUri != null ? "\n已选择文件，安装时将分块校验" :
                mirror != null ? "\n已设置下载链接，将边下载边解包" : offlineOnly() ? "\n内测版，请选择 M367FC-1.0.milin，建议从 U 盘直接读取" : "\n将边下载边解包")));
            return;
        }
        install.setText(tr("开始安装"));
        String count = parts.isEmpty() ? (singlePayloadUrl.isEmpty() ? "未配置下载地址" : "单文件") : parts.size() + " 个分卷";
        manifestText.setText(tr("发布清单：版本 " + releaseVersion + " / " + count
            + " / SHA-256 " + (expectedPayloadSha.isEmpty() ? "未配置" : "已配置")));
        manifestText.setTextColor(manifestConfigured ? 0xffaec0da : 0xffffcb84);
        download.setText(tr("从 GitHub 下载安装包"));
    }

    private void updatePayloadUi() {
        if (payloadVerified && payloadFile != null) {
            String size = String.format(Locale.US, "%.1f MB", payloadFile.length() / 1048576.0);
            payloadText.setText(tr("安装包已校验：" + (payloadName.isEmpty() ? payloadFile.getName() : payloadName)
                + "（" + size + "，SHA-256 一致）"));
            payloadText.setTextColor(0xff62e9bc);
        } else if (payloadUri != null) {
            payloadText.setText(tr("已选择：" + (payloadName.isEmpty() ? "安装包" : payloadName)
                + "\n正在校验或尚未完成校验。"));
            payloadText.setTextColor(0xffdaebff);
        }
    }

    private void updateButtons() {
        if (choose == null) return;
        choose.setVisibility(android.view.View.VISIBLE);
        download.setVisibility(android.view.View.VISIBLE);
        language.setEnabled(!busy && !checkingRoot && payloadUri==null && localVolumes==null && mirror==null);
        cloudShare.setVisibility(cloudShareUrl == null ? android.view.View.GONE : android.view.View.VISIBLE);
        cloudShare.setEnabled(!busy && !manifestLoading);
        choose.setEnabled(!busy);
        download.setEnabled(!busy && !manifestLoading && (manifestReady ? manifestConfigured : true));
        install.setEnabled(!busy && !checkingRoot && rootOk && gpuOk && modelOk && abiOk && (streamRelease != null && (!offlineOnly() || payloadUri != null || localVolumes != null || mirror != null)
            || (payloadVerified && payloadFile != null && payloadFile.isFile())));
        openKsu.setEnabled(!busy);
        recheck.setEnabled(!busy);
        download.setAlpha(download.isEnabled() ? 1f : 0.48f);
        install.setAlpha(install.isEnabled() ? 1f : 0.48f);
    }

    private void checkRoot() {
        if (checkingRoot) return;
        checkingRoot = true;
        updateButtons();
        rootText.setText(tr("Root：检查中…"));
        rootText.setTextColor(0xffaec0da);
        rootWorker.execute(() -> {
            boolean ok = false, gpu = false;
            try {
                Process child = new ProcessBuilder("su", "-c", "id && test -r /vendor/lib64/hw/vulkan.mali.so && test -r /vendor/lib64/egl/libGLES_mali.so && test -x /apex/com.android.runtime/bin/linker64 && echo GPU_READY; exit 0")
                    .redirectErrorStream(true).start();
                StringBuilder output = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        child.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) output.append(line).append('\n');
                }
                gpu = output.toString().contains("GPU_READY");
                ok = child.waitFor() == 0 && output.toString().contains("uid=0");
            } catch (Exception deniedOrMissing) {
                ok = false;
            }
            boolean result = ok, hasGpu = gpu;
            main.post(() -> {
                checkingRoot = false;
                rootOk = result; gpuOk = hasGpu;
                if (isFinishing() || isDestroyed()) return;
                updateRootText();
                if (rootOk) rootText.setText(tr(gpuOk ? "Root 已授权 · 已找到本机 Mali 驱动" : "Root 已授权，缺少本机 Mali 驱动或加载器"));
                if (rootOk && !gpuOk) rootText.setTextColor(0xffffa5a5);
                if (streamRelease != null) updateManifestUi();
            });
        });
    }

    // ---- release manifest --------------------------------------------------
    private void loadManifest() {
        if (manifestLoading) return;
        manifestLoading = true;
        manifestReady = false;
        manifestConfigured = false;
        if (manifestText != null) {
            updateManifestUi();
            updateButtons();
        }
        final String source = manifestUrl;
        worker.execute(() -> {
            String json;
            String error = "";
            String selectedUrl = source;
            try {
                if (source == null || source.trim().isEmpty()) {
                    selectedUrl = null;
                    try (InputStream in = getAssets().open(ASSET_MANIFEST)) {
                        json = readText(in);
                    }
                } else {
                    json = readUrl(source);
                }
            } catch (Exception e) {
                json = "";
                error = "无法读取发布清单：" + e.getMessage();
                selectedUrl = source;
            }
            final String baseUrl = selectedUrl;
            String shareUrl = null;
            if (json != null && !json.isEmpty()) {
                try {
                    JSONObject root = new JSONObject(json);
                    JSONObject payload = root.optJSONObject("payload");
                    if (baseUrl == null) {
                        try {
                            shareUrl = StreamRelease.httpsUrl(root.optString("cloud_123_share_url", ""));
                        } catch (IOException ignored) {
                            // The optional download page does not affect GitHub installation.
                        }
                    }
                    if (payload == null) payload = new JSONObject();
                    JSONObject stream = root.optJSONObject("stream");
                    streamRelease = baseUrl == null && stream != null ? new StreamRelease(stream) : null;
                    releaseVersion = root.optString("version", "1.0");
                    expectedPayloadSha = cleanSha(payload.optString("sha256", ""));
                    expectedPayloadBytes = payload.optLong("bytes", 0);
                    String name = payload.optString("name", "MilinOS-payload.tar.gz");
                    payloadName = name;
                    singlePayloadUrl = resolveUrl(baseUrl, payload.optString("url", ""));
                    parts.clear();
                    JSONArray array = payload.optJSONArray("parts");
                    if (array != null) {
                        for (int i = 0; i < array.length(); i++) {
                            JSONObject item = array.optJSONObject(i);
                            if (item == null) continue;
                            Part part = new Part();
                            part.url = resolveUrl(baseUrl, item.optString("url", ""));
                            part.sha256 = cleanSha(item.optString("sha256", ""));
                            part.bytes = item.optLong("bytes", 0);
                            if (!part.url.isEmpty()) parts.add(part);
                        }
                    }
                    manifestReady = true;
                    manifestConfigured = streamRelease != null || (!expectedPayloadSha.isEmpty()
                        && (!parts.isEmpty() || !singlePayloadUrl.isEmpty()));
                    if (manifestConfigured) {
                        error = "";
                    } else {
                        error = "发布清单尚未配置载荷 SHA-256 或下载地址";
                    }
                } catch (Exception e) {
                    manifestReady = false;
                    error = "发布清单解析失败：" + e.getMessage();
                }
            }
            final String message = error;
            final String sharePage = shareUrl;
            main.post(() -> {
                cloudShareUrl = sharePage;
                manifestLoading = false;
                if (isFinishing() || isDestroyed()) return;
                updateManifestUi();
                if (!manifestReady || !manifestConfigured) {
                    if (!message.isEmpty()) progressText.setText(tr(message));
                } else {
                    progressText.setText(tr(""));
                }
                updateButtons();
            });
        });
    }

    private void downloadPayload() {
        if (busy || !manifestReady || !manifestConfigured) return;
        busy = true;
        payloadVerified = false;
        updateButtons();
        progressText.setText(tr("开始下载…"));
        worker.execute(() -> {
            try {
                File dir = installerDir();
                File finalFile = new File(dir, safeName(payloadName, "MilinOS-payload.tar.gz"));
                if (finalFile.isFile() && fileMatches(finalFile, expectedPayloadSha)) {
                    payloadFile = finalFile;
                    payloadVerified = true;
                    progressText.post(() -> progressText.setText(tr("安装包已存在且 SHA-256 一致")));
                } else if (!parts.isEmpty()) {
                    List<File> files = new ArrayList<>();
                    for (int i = 0; i < parts.size(); i++) {
                        Part part = parts.get(i);
                        File partFile = new File(dir, finalFile.getName() + ".part" + (i + 1));
                        progress("正在下载分卷 " + (i + 1) + "/" + parts.size() + "…");
                        downloadTo(part.url, partFile, part.bytes, part.sha256, "分卷 " + (i + 1));
                        files.add(partFile);
                    }
                    progress("正在合并并校验完整安装包…");
                    concat(files, finalFile);
                    if (!fileMatches(finalFile, expectedPayloadSha)) {
                        throw new IOException("完整安装包 SHA-256 不匹配");
                    }
                    for (File partFile : files) {
                        if (!partFile.equals(finalFile)) partFile.delete();
                    }
                    payloadFile = finalFile;
                    payloadVerified = true;
                } else {
                    progress("正在下载安装包…");
                    downloadTo(singlePayloadUrl, finalFile, expectedPayloadBytes, expectedPayloadSha, "安装包");
                    payloadFile = finalFile;
                    payloadVerified = true;
                }
                final boolean ok = payloadVerified;
                main.post(() -> {
                    busy = false;
                    updateButtons();
                    updatePayloadUi();
                    if (ok) progressText.setText(tr("安装包 SHA-256 校验通过"));
                    else progressText.setText(tr("安装包校验未完成"));
                });
            } catch (Exception e) {
                final String message = "下载/校验失败：" + e.getMessage();
                main.post(() -> {
                    busy = false;
                    payloadVerified = false;
                    updateButtons();
                    updatePayloadUi();
                    progressText.setText(tr(message));
                });
            }
        });
    }

    private void downloadTo(String address, File destination, long expectedBytes,
                            String expectedSha, String label) throws IOException {
        if (address == null || address.isEmpty()) throw new IOException(label + " 没有下载地址");
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                long existing = destination.isFile() ? destination.length() : 0;
                if (expectedBytes > 0 && existing == expectedBytes && !expectedSha.isEmpty()
                    && fileMatches(destination, expectedSha)) return;
                if (expectedBytes > 0 && existing > 0 && existing < expectedBytes) {
                    progress("正在继续下载 " + label + "（已下载 " + human(existing) + "）…");
                }
                HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(60000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (expectedBytes > 0 && existing > 0 && existing < expectedBytes) {
                    connection.setRequestProperty("Range", "bytes=" + existing + "-");
                }
                int code = connection.getResponseCode();
                boolean append;
                if (code == HttpURLConnection.HTTP_PARTIAL && existing > 0) {
                    append = true;
                } else if (code == HttpURLConnection.HTTP_OK) {
                    existing = 0;
                    append = false;
                } else {
                    throw new IOException("HTTP " + code);
                }
                File parent = destination.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(destination, append)) {
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read > 0) out.write(buffer, 0, read);
                    }
                } finally {
                    connection.disconnect();
                }
                if (expectedBytes > 0 && destination.length() != expectedBytes) {
                    throw new IOException(label + " 大小不符：" + destination.length() + " / " + expectedBytes);
                }
                if (!expectedSha.isEmpty() && !fileMatches(destination, expectedSha)) {
                    destination.delete();
                    throw new IOException(label + " SHA-256 不匹配");
                }
                return;
            } catch (Exception e) {
                last = e;
                progress(label + " 第 " + attempt + " 次失败，准备重试…");
                try {
                    Thread.sleep(1000L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(label + " 下载被中断", e);
                }
            }
        }
        throw new IOException(label + " 下载失败：" + (last == null ? "未知错误" : last.getMessage()), last);
    }

    // ---- local payload -----------------------------------------------------
    private void choosePayload() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        if (streamRelease != null && streamRelease.sizes.size() == 2) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            if (cloudShareUrl != null) {
                progressText.setText(tr("网盘下载后，请在同一目录同时选中三个文件"));
            }
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_PAYLOAD);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_PAYLOAD || result != RESULT_OK || data == null || busy) return;
        android.content.ClipData clip = data.getClipData();
        if (clip != null && clip.getItemCount() > 1) {
            selectLocalVolumes(clip);
            return;
        }
        Uri uri = data.getData();
        if (uri == null && clip != null && clip.getItemCount() == 1) uri = clip.getItemAt(0).getUri();
        if (uri == null) return;
        if (streamRelease != null) {
            if (!"content".equals(uri.getScheme()) || busy) return;
            if (java.util.Arrays.asList("support.tar.gz", "rootfs.tar.gz.001", "rootfs.tar.gz.002")
                    .contains(documentName(uri))) {
                progressText.setText(tr("请同时选择三个分卷文件"));
                return;
            }
            payloadUri = uri;
            localVolumes = null;
            mirror = null;
            updateManifestUi();
            updateButtons();
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { /* Some providers grant read only for this result. */ }
        payloadUri = uri;
        payloadName = "";
        payloadBytes = -1;
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameColumn = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeColumn = c.getColumnIndex(OpenableColumns.SIZE);
                if (nameColumn >= 0 && !c.isNull(nameColumn)) payloadName = c.getString(nameColumn);
                if (sizeColumn >= 0 && !c.isNull(sizeColumn)) payloadBytes = c.getLong(sizeColumn);
            }
        } catch (Exception ignored) { /* Keep the URI even without a display name. */ }
        payloadVerified = false;
        updatePayloadUi();
        updateButtons();
        importLocalPayload(uri);
    }

    private String documentName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (RuntimeException ignored) { /* Unavailable or unsupported provider. */ }
        return null;
    }

    private void selectLocalVolumes(android.content.ClipData clip) {
        List<String> names = java.util.Arrays.asList(
            "support.tar.gz", "rootfs.tar.gz.001", "rootfs.tar.gz.002");
        List<String> selected = new ArrayList<>(java.util.Collections.nCopies(names.size(), null));
        if (streamRelease != null && streamRelease.sizes.size() == 2 && clip.getItemCount() == names.size()) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri == null || !"content".equals(uri.getScheme())) break;
                int index = names.indexOf(documentName(uri));
                if (index < 0 || selected.get(index) != null) break;
                selected.set(index, uri.toString());
            }
            if (!selected.contains(null)) {
                payloadUri = null;
                mirror = null;
                localVolumes = selected;
                updateManifestUi();
                updateButtons();
                return;
            }
        }
        progressText.setText(tr("请同时选择三个分卷文件"));
    }

    private InputStream openLocalVolumes(StreamRelease config, List<String> volumes) throws IOException {
        List<Long> sizes = new ArrayList<>();
        sizes.add(config.supportBytes);
        sizes.addAll(config.sizes);
        return new RootParts(volumes, sizes, config.supportBytes + config.rootBytes, 1,
            (address, index, size) -> {
                InputStream source = getContentResolver().openInputStream(Uri.parse(address));
                if (source == null) throw new IOException("无法打开分卷 " + index);
                return source;
            });
    }

    private void importLocalPayload(Uri uri) {
        if (!manifestReady || expectedPayloadSha.isEmpty()) {
            progressText.setText(tr("发布清单未就绪或未配置 SHA-256，无法校验所选安装包"));
            return;
        }
        busy = true;
        payloadVerified = false;
        updateButtons();
        progressText.setText(tr("正在读取并校验所选安装包…"));
        worker.execute(() -> {
            try {
                File dir = installerDir();
                File destination = new File(dir, "local-payload.tar.gz");
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(destination)) {
                    if (in == null) throw new IOException("无法打开所选文件");
                    byte[] buffer = new byte[65536];
                    int read;
                    long total = 0;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read <= 0) continue;
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        total += read;
                        if (total % (16L * 1024 * 1024) < read) progress("正在复制并校验 " + human(total) + "…");
                    }
                }
                String actual = hex(digest.digest());
                if (!actual.equalsIgnoreCase(expectedPayloadSha)) {
                    destination.delete();
                    throw new IOException("SHA-256 不匹配");
                }
                payloadFile = destination;
                payloadBytes = destination.length();
                payloadVerified = true;
                main.post(() -> {
                    busy = false;
                    updateButtons();
                    updatePayloadUi();
                    progressText.setText(tr("所选安装包 SHA-256 校验通过"));
                });
            } catch (Exception e) {
                final String message = "所选安装包校验失败：" + e.getMessage();
                main.post(() -> {
                    busy = false;
                    payloadVerified = false;
                    updateButtons();
                    progressText.setText(tr(message));
                });
            }
        });
    }

    // ---- root install ------------------------------------------------------
    private void runInstall() {
        if (streamRelease != null) {
            runStreamInstall(streamRelease);
            return;
        }
        if (busy || !payloadVerified || payloadFile == null || !payloadFile.isFile()) return;
        busy = true;
        updateButtons();
        progressText.setText(tr("正在准备设备端安装…"));
        worker.execute(() -> {
            try {
                File script = ensureScript();
                String cmd = "cp " + shq(script.getAbsolutePath()) + " /data/local/tmp/milinos-install.sh && "
                    + "sh /data/local/tmp/milinos-install.sh apply " + shq(installRoot) + " "
                    + shq(payloadFile.getAbsolutePath()) + " " + shq(releaseVersion);
                Process child = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
                StringBuilder log = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        child.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        log.append(line).append('\n');
                        if (log.length() > 12000) log.delete(0, log.length() - 12000);
                        final String shown = line.length() > 180 ? line.substring(0, 180) : line;
                        main.post(() -> progressText.setText(tr(shown)));
                    }
                }
                int exit = child.waitFor();
                final boolean success = exit == 0;
                final String message = success
                    ? "安装完成。请回到控制台启动桌面。"
                    : "安装失败（退出码 " + exit + "）。\n" + tail(log.toString(), 3000);
                main.post(() -> {
                    busy = false;
                    updateButtons();
                    progressText.setText(tr(message));
                });
            } catch (Exception e) {
                final String message = "安装失败：" + e.getMessage();
                main.post(() -> {
                    busy = false;
                    updateButtons();
                    progressText.setText(tr(message));
                });
            }
        });
    }

    private static final class StreamRelease {
        final List<String> urls = new ArrayList<>();
        final List<Long> sizes = new ArrayList<>();
        final String rootSha;
        final long rootBytes;
        final int chunkBytes;
        final List<String> chunks = new ArrayList<>();
        final String supportUrl;
        final String supportSha;
        final long supportBytes;
        final long peakBytes;

        StreamRelease(JSONObject config) throws Exception {
            JSONObject root = config.getJSONObject("rootfs");
            JSONObject support = config.getJSONObject("support");
            rootSha = requireSha(root.getString("sha256"));
            rootBytes = root.getLong("bytes");
            chunkBytes = root.getInt("chunk_bytes");
            supportUrl = httpsUrl(support.getString("url"));
            supportSha = requireSha(support.getString("sha256"));
            supportBytes = support.getLong("bytes");
            peakBytes = config.getLong("peak_bytes");
            if (rootBytes <= 0 || rootBytes > (1L << 40) || chunkBytes < 262144
                    || chunkBytes > 8388608 || supportBytes <= 0 || supportBytes > (1L << 30)
                    || peakBytes <= supportBytes || peakBytes > (1L << 40)) {
                throw new IOException("流式发布清单的大小字段无效");
            }
            if (root.has("parts")) {
                JSONArray array = root.getJSONArray("parts");
                if (array.length() < 1 || array.length() > 1000) throw new IOException("分卷数量无效");
                for (int i = 0; i < array.length(); i++) {
                    JSONObject piece = array.getJSONObject(i);
                    urls.add(httpsUrl(piece.getString("url")));
                    sizes.add(piece.getLong("bytes"));
                }
            } else {
                urls.add(httpsUrl(root.getString("url")));
                sizes.add(rootBytes);
            }
            JSONArray list = root.getJSONArray("chunks");
            if (list.length() != ((rootBytes + chunkBytes - 1) / chunkBytes)) {
                throw new IOException("流式发布清单的分块数量不符");
            }
            for (int i = 0; i < list.length(); i++) chunks.add(requireSha(list.getString(i)));
        }

        private static String requireSha(String value) throws IOException {
            String hash = cleanSha(value);
            if (hash.isEmpty()) throw new IOException("流式发布清单缺少 SHA-256");
            return hash;
        }

        private static String httpsUrl(String value) throws IOException {
            URL url = new URL(value);
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || url.getHost().isEmpty()) {
                throw new IOException("流式安装需要可信的 HTTPS 下载地址");
            }
            return url.toString();
        }
    }

    private void receiveVerifiedRootfs(StreamRelease config, OutputStream target) throws Exception {
        RootParts parts = new RootParts(config.urls, config.sizes, config.rootBytes, config.chunkBytes,
            (address, index, size) -> {
                progress("正在下载系统分卷 " + index + "/" + config.urls.size());
                return RetryHttps.get(address, size);
            });
        writeRoot(config, target, parts);
    }

    private void writeRoot(StreamRelease config, OutputStream target, InputStream input) throws Exception {
        try (InputStream source = input) {
            MessageDigest wholeDigest = MessageDigest.getInstance("SHA-256");
            MessageDigest chunkDigest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[config.chunkBytes];
            long offset = 0;
            {
                for (int i = 0; i < config.chunks.size(); i++) {
                    int wanted = (int) Math.min(config.chunkBytes, config.rootBytes - offset);
                    int have = 0;
                    while (have < wanted) {
                        int read = source.read(buffer, have, wanted - have);
                        if (read < 0) throw new IOException("系统归档下载不完整");
                        have += read;
                    }
                    chunkDigest.update(buffer, 0, wanted);
                    if (!config.chunks.get(i).equals(hex(chunkDigest.digest()))) {
                        throw new IOException("系统归档第 " + (i + 1) + " 块校验失败");
                    }
                    wholeDigest.update(buffer, 0, wanted);
                    offset += wanted;
                    if (offset == config.rootBytes
                            && (source.read() != -1 || !config.rootSha.equals(hex(wholeDigest.digest())))) {
                        throw new IOException("系统归档整包校验失败");
                    }
                    if (stopBeforeCommit) throw new IOException("已退出，停止写入未提交数据");
                    target.write(buffer, 0, wanted);
                    if (i % 8 == 0 || offset == config.rootBytes) {
                        progress("正在校验并解包 " + human(offset) + " / " + human(config.rootBytes));
                    }
                }
            }
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean streaming =
        new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean stopBeforeCommit;
    private void runStreamInstall(StreamRelease config) {
        if (busy || !rootOk || !modelOk || !abiOk) return;
        if (!streaming.compareAndSet(false, true)) {
            progressText.setText(tr("上一个安装任务仍在安全退出，请稍后重试。"));
            return;
        }
        busy = true;
        updateButtons();
        progressText.setText(tr("检查剩余空间…"));
        worker.execute(() -> {
            Process child = null;
            File support = null;
            InputStream local = null;

            boolean launched = false;
            String status;
            try {
                File dir = installerDir();
                if (dir.getUsableSpace() < config.peakBytes) {
                    throw new IOException("安装需要 " + human(config.peakBytes)
                        + "，当前可用 " + human(dir.getUsableSpace()));
                }
                support = File.createTempFile("stream-support-", ".tar.gz", dir);
                if (payloadUri == null && localVolumes == null && mirror == null) {
                    downloadTo(config.supportUrl, support, config.supportBytes, config.supportSha, "安装部件");
                } else {
                    if (mirror != null) {
                        local = RetryHttps.get(mirror, config.supportBytes + config.rootBytes);
                    } else if (localVolumes != null) {
                        local = openLocalVolumes(config, localVolumes);
                    } else local = getContentResolver().openInputStream(payloadUri);
                    if (local == null) throw new IOException("无法读取安装文件");
                    byte[] block = new byte[262144];
                    try (OutputStream dest = new FileOutputStream(support)) {
                        for (long left = config.supportBytes; left > 0;) {
                            int n = local.read(block, 0, (int)Math.min(left, block.length));
                            if (n <= 0) throw new IOException("安装文件不完整");
                            dest.write(block, 0, n);
                            left -= n;
                            if (left / 1048576 != (left + n) / 1048576) progress("读取安装部件 " + human(config.supportBytes - left));
                        }
                    }
                    if (!fileMatches(support, config.supportSha)) throw new IOException("部件校验失败，请选择配套的 .milin 文件");
                }
                File script = ensureScript();
                String command = "sh " + shq(script.getAbsolutePath()) + " apply-stream "
                    + shq(installRoot) + " " + shq(support.getAbsolutePath()) + " "
                    + shq(releaseVersion) + " " + shq(config.rootSha) + " "
                    + config.peakBytes + ("/".equals(installRoot) ? " /data/local" : " /data/local/tmp");
                if (stopBeforeCommit) throw new IOException("已退出，未开始安装");
                child = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
                final Process installer = child;
                StringBuilder lastLine = new StringBuilder();
                Thread logs = new Thread(() -> {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                            installer.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            lastLine.setLength(0);
                            lastLine.append(line);
                            progress(line);
                        }
                    } catch (IOException e) {
                        progress("安装器日志读取失败");
                    }
                }, "milinos-stream-log");
                logs.start();
                Exception transferError = null;
                try (OutputStream out = child.getOutputStream()) {
                    if (local == null) receiveVerifiedRootfs(config, out);
                    else writeRoot(config, out, local);
                } catch (Exception e) {
                    transferError = e;
                }
                int result;
                boolean interrupted = false;
                for (;;) {
                    try { result = child.waitFor(); break; }
                    catch (InterruptedException ignored) { interrupted = true; }
                }
                for (;;) {
                    try { logs.join(); break; }
                    catch (InterruptedException ignored) { interrupted = true; }
                }
                if (interrupted) Thread.currentThread().interrupt();
                if (transferError != null) {
                    throw new IOException(transferError.getMessage() + " " + lastLine, transferError);
                }
                if (result != 0) throw new IOException("设备端安装失败 " + result + " " + lastLine);
                launched = "/".equals(installRoot);
                status = "安装完成";
            } catch (Exception e) {
                status = "流式安装失败：" + e.getMessage();
            } finally {
                if (child != null) child.destroy();
                if (local != null) try { local.close(); } catch (IOException ignored) {}

                if (support != null) support.delete();
                streaming.set(false);
            }
            final boolean openDesktop = launched;
            final String message = status;
            main.post(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) return;
                updateButtons();
                progressText.setText(tr(message));
                if (openDesktop) {
                    MainActivity.firstBoot = true;
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                }
            });
        });
    }
    private File ensureScript() throws IOException {
        File script = new File(installerDir(), "milinos-install.sh");
        try (InputStream in = getAssets().open(ASSET_SCRIPT);
             OutputStream out = new FileOutputStream(script)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) out.write(buffer, 0, read);
            }
        }
        return script;
    }

    private File installerDir() throws IOException {
        File dir = new File(getFilesDir(), "installer");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建安装目录");
        return dir;
    }

    // ---- helpers -----------------------------------------------------------
    private static String readText(InputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) text.append(line).append('\n');
        }
        return text.toString();
    }

    private static String readUrl(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("Accept", "application/json");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            try (InputStream in = connection.getInputStream()) {
                return readText(in);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String resolveUrl(String base, String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.isEmpty()) return "";
        if (base == null || base.isEmpty()) return v;
        try {
            return new URL(new URL(base), v).toString();
        } catch (Exception ignored) {
            return v;
        }
    }

    private static String cleanSha(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.US);
        return v.matches("[0-9a-f]{64}") ? v : "";
    }

    private static String safeName(String value, String fallback) {
        String v = value == null ? "" : value.trim();
        int slash = Math.max(v.lastIndexOf('/'), v.lastIndexOf('\\'));
        if (slash >= 0) v = v.substring(slash + 1);
        if (v.isEmpty() || v.equals(".") || v.equals("..")) return fallback;
        return v.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static boolean fileMatches(File file, String expectedSha) {
        if (expectedSha == null || expectedSha.isEmpty() || !file.isFile()) return false;
        try {
            return sha256(file).equalsIgnoreCase(expectedSha);
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) result.append(String.format(Locale.US, "%02x", b & 0xff));
        return result.toString();
    }

    private static void concat(List<File> parts, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null) parent.mkdirs();
        try (OutputStream out = new FileOutputStream(destination)) {
            byte[] buffer = new byte[65536];
            for (File part : parts) {
                try (InputStream in = new FileInputStream(part)) {
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read > 0) out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    private static String tail(String text, int max) {
        return text.length() <= max ? text : text.substring(text.length() - max);
    }

    private static String shq(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private void progress(String text) {
        main.post(() -> {
            if (!isFinishing() && !isDestroyed() && progressText != null) progressText.setText(tr(text));
        });
    }

    private static String human(long bytes) {
        if (bytes >= 1048576L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        if (bytes >= 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return bytes + " B";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        // Closing stdin before the last verified block fails the shell SHA check.
        // After that point never interrupt waitFor or kill the rollback/commit.
        stopBeforeCommit = true;
        worker.shutdown();
        rootWorker.shutdownNow();
        super.onDestroy();
    }
}
