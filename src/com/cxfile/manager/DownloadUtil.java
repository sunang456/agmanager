package com.cxfile.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** 公共下载目录工具：把网络文件保存到系统「下载」里可见的 Download/AG管理器 目录，并负责安装/打开。 */
public class DownloadUtil {

    public static File downloadDir(android.content.Context c) {
        File base = null;
        try {
            base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        } catch (Throwable ignored) {
        }
        if (base == null) {
            try {
                base = new File(Environment.getExternalStorageDirectory(), "Download");
            } catch (Throwable ignored) {
                base = new File("/storage/emulated/0/Download");
            }
        }
        File dir = new File(base, "AG管理器");
        try {
            if (!dir.exists()) dir.mkdirs();
        } catch (Throwable ignored) {
        }
        if (!dir.canWrite()) {
            try {
                File ext = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (ext != null) {
                    dir = new File(ext, "AG管理器");
                    if (!dir.exists()) dir.mkdirs();
                }
            } catch (Throwable ignored) {
            }
        }
        return dir;
    }

    /** 通知系统媒体库扫描，确保系统「文件管理 → 下载」立即可见 */
    public static void scanFile(android.content.Context c, File f) {
        if (c == null || f == null || !f.exists()) return;
        try {
            MediaScannerConnection.scanFile(c.getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) {
        }
    }

    public static String safeName(String name) {
        if (name == null || name.isEmpty()) return "download_file";
        String n = name.replace('/', '_').replace('\\', '_').replace('\0', '_').replace(':', '_');
        if (n.equals(".") || n.equals("..")) n = "download_file";
        return n;
    }

    public static File uniqueFile(File dir, String displayName) {
        String name = safeName(displayName);
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 10000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    public static InputStream openSource(android.content.Context c, String src) throws IOException {
        if (src == null) throw new IOException("下载地址为空");
        if (src.startsWith("http://") || src.startsWith("https://")) {
            final HttpURLConnection conn = openHttpConnection(src, 0);
            return new FilterInputStream(conn.getInputStream()) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        conn.disconnect();
                    }
                }
            };
        }
        if (src.startsWith("content://")) {
            InputStream in = c.getContentResolver().openInputStream(Uri.parse(src));
            if (in == null) throw new IOException("无法读取文件");
            return in;
        }
        if (src.startsWith("file://")) {
            String p = Uri.parse(src).getPath();
            return new FileInputStream(new File(p));
        }
        return new FileInputStream(new File(src));
    }

    /** 手动跟随 301/302/303/307/308 重定向并设置浏览器化请求头；GitHub Release 资产会跨域跳转到 release-assets 域名 */
    private static HttpURLConnection openHttpConnection(String src, int depth) throws IOException {
        if (depth > 8) throw new IOException("下载地址重定向次数过多");
        URL u = new URL(src);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(25000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AGManager/" + "1.9.25");
        conn.setRequestProperty("Accept", "application/octet-stream, */*");
        conn.setRequestProperty("Accept-Encoding", "identity");
        conn.setRequestProperty("Connection", "close");
        int code = conn.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String loc = conn.getHeaderField("Location");
            if (loc == null) loc = conn.getHeaderField("location");
            conn.disconnect();
            if (loc == null || loc.trim().isEmpty()) throw new IOException("下载服务器返回 " + code + " 但没有给出跳转地址");
            URL next = new URL(u, loc.trim());
            String proto = next.getProtocol() == null ? "" : next.getProtocol().toLowerCase(Locale.ROOT);
            if (!proto.equals("http") && !proto.equals("https")) throw new IOException("不支持的下载跳转协议：" + proto);
            return openHttpConnection(next.toString(), depth + 1);
        }
        if (code >= 400) {
            conn.disconnect();
            throw new IOException("服务器返回 HTTP " + code);
        }
        return conn;
    }

    /** 把网络异常转换为更容易看懂的中文说明 */
    public static String friendlyNetError(Throwable t) {
        if (t == null) return "未知错误";
        String m = t.getMessage();
        if (t instanceof java.net.UnknownHostException) return "无法解析下载服务器地址（请检查网络或 DNS）";
        if (t instanceof java.net.SocketTimeoutException) return "连接下载服务器超时，请检查网络后重试";
        if (t instanceof javax.net.ssl.SSLException) return "安全连接失败：" + (m == null ? "TLS 握手异常" : m);
        if (t instanceof java.net.ConnectException) return "无法连接下载服务器：" + (m == null ? "连接被拒绝" : m);
        if (t instanceof java.net.NoRouteToHostException) return "网络不可达，请检查网络连接";
        if (t instanceof java.io.FileNotFoundException) return "下载地址不存在或文件已被移除";
        if (m != null && !m.isEmpty()) return m;
        return t.getClass().getSimpleName();
    }

    public static String guessNameFromUrl(String src, String fallback) {
        if (fallback != null && !fallback.trim().isEmpty()) return fallback;
        try {
            String path = src;
            if (path.startsWith("http://") || path.startsWith("https://")) {
                path = new URL(path).getPath();
            }
            int slash = path.lastIndexOf('/');
            String n = slash >= 0 ? path.substring(slash + 1) : path;
            if (n != null && !n.isEmpty()) return n;
        } catch (Throwable ignored) {
        }
        return "download_file";
    }

    /** 在播放器/图片查看器等页面下载当前文件，弹出可取消进度框，完成后显示保存路径和「打开」按钮 */
    public static void downloadWithDialog(final Activity act, final String src, final String displayName) {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 22), Ui.dp(act, 18), Ui.dp(act, 22), Ui.dp(act, 14));
        final TextView msg = new TextView(act);
        msg.setText("准备下载 " + safeName(displayName) + " …");
        msg.setTextSize(12);
        msg.setTextColor(Ui.COLOR_TEXT);
        box.addView(msg);
        final ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 6));
        blp.topMargin = Ui.dp(act, 12);
        box.addView(bar, blp);

        final AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle("正在下载")
                .setView(box)
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cancelled.set(true);
                        msg.setText("正在取消…");
                    }
                })
                .setCancelable(false)
                .create();
        try {
            dlg.show();
        } catch (Throwable ignored) {
        }

        final android.os.Handler ui = new android.os.Handler(act.getMainLooper());
        final long[] lastPost = {0};
        new Thread(new Runnable() {
            @Override
            public void run() {
                File out = null;
                String err = null;
                final long startMs = System.currentTimeMillis();
                try {
                    final String shownName = safeName(displayName);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!act.isFinishing()) {
                                bar.setIndeterminate(true);
                                msg.setText("准备下载 " + shownName + "…\n正在连接下载服务器…");
                            }
                        }
                    });
                    File dir = downloadDir(act);
                    out = uniqueFile(dir, displayName);
                    File tmp = new File(dir, out.getName() + ".part");
                    InputStream raw = openSource(act, src);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!act.isFinishing()) {
                                msg.setText("已连接下载服务器，正在接收 " + shownName + "…");
                            }
                        }
                    });
                    try (InputStream in = raw; OutputStream os = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        long done = 0;
                        final long[] spTime = {0};
                        final long[] spDone = {0};
                        final float[] ema = {0f};
                        while ((n = in.read(buf)) > 0) {
                            if (cancelled.get()) throw new IOException("已取消");
                            os.write(buf, 0, n);
                            done += n;
                            long now = System.currentTimeMillis();
                            if (spTime[0] > 0 && now > spTime[0] && done >= spDone[0]) {
                                double inst = (done - spDone[0]) * 1000.0 / (now - spTime[0]);
                                if (inst >= 0 && inst < 200L * 1024 * 1024) {
                                    ema[0] = ema[0] <= 0f ? (float) inst
                                            : (float) (ema[0] * 0.7 + inst * 0.3);
                                }
                            }
                            spTime[0] = now;
                            spDone[0] = done;
                            if (lastPost[0] == 0 || now - lastPost[0] > 150) {
                                lastPost[0] = now;
                                final long fd = done;
                                final String fs = DownloadHistory.fmtSpeed(ema[0]);
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!act.isFinishing()) {
                                            bar.setIndeterminate(false);
                                            msg.setText("正在下载 " + shownName + "\n已下载 "
                                                    + Ui.fmtSize(fd)
                                                    + (fs.isEmpty() ? "" : ("    " + fs)));
                                        }
                                    }
                                });
                            }
                        }
                        os.flush();
                    } catch (Throwable t) {
                        try { tmp.delete(); } catch (Throwable ignored) {}
                        throw t;
                    }
                    if (cancelled.get()) {
                        tmp.delete();
                        throw new IOException("已取消");
                    }
                    if (out.exists()) out.delete();
                    if (!tmp.renameTo(out)) {
                        try (InputStream in = new FileInputStream(tmp); OutputStream os = new FileOutputStream(out)) {
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                        }
                        tmp.delete();
                    }
                    scanFile(act, out);
                } catch (Throwable t) {
                    String m = t.getMessage();
                    if (cancelled.get() || "已取消".equals(m)) err = "已取消";
                    else err = friendlyNetError(t);
                    out = null;
                }
                long elapsedMs = System.currentTimeMillis() - startMs;
                if (out != null) {
                    long len = out.length();
                    DownloadHistory.recordFinished(act, displayName, out.getAbsolutePath(), len,
                            DownloadHistory.COMPLETED, null, startMs,
                            elapsedMs > 0 ? len * 1000f / elapsedMs : 0f);
                } else if (err != null) {
                    boolean canceled = "已取消".equals(err);
                    DownloadHistory.recordFinished(act, displayName, "", 0,
                            canceled ? DownloadHistory.CANCELED : DownloadHistory.FAILED,
                            canceled ? null : err, startMs, 0f);
                }
                final File fout = out;
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (act.isFinishing()) return;
                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                        if (fout != null) {
                            showDoneDialog(act, fout);
                        } else if ("已取消".equals(ferr)) {
                            Toast.makeText(act, "已取消下载", Toast.LENGTH_SHORT).show();
                        } else {
                            new AlertDialog.Builder(act)
                                    .setTitle("下载失败")
                                    .setMessage(ferr == null ? "未知错误" : ferr)
                                    .setPositiveButton("好", null)
                                    .show();
                        }
                    }
                });
            }
        }, "agmedia-download").start();
    }

    private static void showDoneDialog(final Activity act, final File f) {
        new AlertDialog.Builder(act)
                .setTitle("下载完成")
                .setMessage("已保存到：\n" + f.getAbsolutePath() + "\n\n在系统「文件管理 → 下载 → AG管理器」里也能看到。")
                .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        openSavedFile(act, f);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    public static void openSavedFile(Activity act, File f) {
        if (f == null || !f.exists()) {
            Toast.makeText(act, "文件不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        if (f.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
            installApk(act, f);
            return;
        }
        try {
            Uri uri = MiniProvider.uriFor(f);
            String mime = act.getContentResolver().getType(uri);
            if (mime == null || mime.isEmpty()) mime = "*/*";
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            view.setClipData(ClipData.newRawUri("file", uri));
            act.startActivity(Intent.createChooser(view, "打开「" + f.getName() + "」"));
        } catch (Throwable t) {
            new AlertDialog.Builder(act)
                    .setTitle("无法打开")
                    .setMessage("文件已保存到：\n" + f.getAbsolutePath() + "\n\n" + (t.getMessage() == null ? "" : t.getMessage()))
                    .setPositiveButton("好", null)
                    .show();
        }
    }

    /** 调用系统安装器安装 APK；未授予「安装未知应用」时先引导去设置 */
    public static void installApk(final Activity act, final File apk) {
        if (apk == null || !apk.exists()) {
            Toast.makeText(act, "安装包不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(act)
                        .setTitle("需要允许安装应用")
                        .setMessage("下载完成，文件位于：\n" + apk.getAbsolutePath() + "\n\n请先在系统设置中允许「AG管理器」安装未知应用，返回后再点一次安装。")
                        .setPositiveButton("去设置", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                try {
                                    Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + act.getPackageName()));
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    act.startActivity(i);
                                } catch (Throwable t) {
                                    Toast.makeText(act, "请手动到系统设置中允许安装未知应用", Toast.LENGTH_LONG).show();
                                }
                            }
                        })
                        .setNegativeButton("关闭", null)
                        .show();
                return;
            }
            Uri uri = MiniProvider.uriFor(apk);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, "application/vnd.android.package-archive");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            view.setClipData(ClipData.newRawUri("apk", uri));
            act.startActivity(view);
        } catch (Throwable t) {
            new AlertDialog.Builder(act)
                    .setTitle("无法启动安装程序")
                    .setMessage("安装包已保存到：\n" + apk.getAbsolutePath() + "\n\n请到系统「文件管理 → 下载 → AG管理器」中点击安装。\n" + (t.getMessage() == null ? "" : t.getMessage()))
                    .setPositiveButton("好", null)
                    .show();
        }
    }
}