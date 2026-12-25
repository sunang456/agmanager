package com.cxfile.manager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jcifs.smb.SmbFile;

/**
 * 后台下载服务：勾选网络文件后进入队列，以前台服务 + 进度通知在后台依次下载。
 * 即使退出应用或切到其他页面，也会继续下载大文件；完成后发送通知并可点击回到应用。
 */
public class DownloadService extends Service {

    public static final String ACTION_ENQUEUE = "com.cxfile.manager.action.BG_DOWNLOAD_ENQUEUE";
    public static final String ACTION_CANCEL = "com.cxfile.manager.action.BG_DOWNLOAD_CANCEL";
    public static final String EXTRA_JOBS = "jobs";

    private static final String CHANNEL_ID = "ag_background_download";
    private static final int NOTIF_ID = 0x4147444c; // 'AGDL'

    private static class Job {
        String name;
        String path;
        long size;
        boolean isSmb;
        int netProto;
        String serverId;
        String share;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name == null ? "download_file" : name);
            o.put("path", path == null ? "" : path);
            o.put("size", size);
            o.put("isSmb", isSmb);
            o.put("netProto", netProto);
            o.put("serverId", serverId == null ? "" : serverId);
            o.put("share", share == null ? "" : share);
            return o;
        }

        static Job fromJson(JSONObject o) {
            Job j = new Job();
            j.name = o.optString("name", "download_file");
            j.path = o.optString("path", "");
            j.size = o.optLong("size", 0);
            j.isSmb = o.optBoolean("isSmb", false);
            j.netProto = o.optInt("netProto", 0);
            j.serverId = o.optString("serverId", "");
            j.share = o.optString("share", "");
            return j;
        }
    }

    private final Object lock = new Object();
    private final List<Job> queue = new ArrayList<Job>();
    private final List<String> savedNames = new ArrayList<String>();
    private final List<String> failedNames = new ArrayList<String>();
    private boolean workerRunning = false;
    private volatile boolean cancelRequested = false;
    private volatile boolean destroyed = false;
    private int batchTotal = 0;
    private int finishedCount = 0;
    private int workerGeneration = 0;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager nm;
    private long lastNotifyTime = 0;

    /** 从主界面或其它 Activity 提交一批下载任务 */
    public static void enqueue(Context ctx, List<FileItem> items) {
        if (ctx == null || items == null || items.isEmpty()) return;
        JSONArray arr = new JSONArray();
        for (FileItem it : items) {
            if (it == null || it.isDir || it.isServerNode || it.isShareNode) continue;
            try {
                Job j = new Job();
                j.name = it.name;
                j.path = it.path;
                j.size = it.size;
                j.isSmb = it.isSmb;
                j.netProto = it.netProto;
                j.serverId = it.serverId;
                j.share = it.share;
                arr.put(j.toJson());
            } catch (Throwable ignored) {
            }
        }
        if (arr.length() == 0) return;
        Intent i = new Intent(ctx.getApplicationContext(), DownloadService.class);
        i.setAction(ACTION_ENQUEUE);
        i.putExtra(EXTRA_JOBS, arr.toString());
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try { NetManager.load(this); } catch (Throwable ignored) {}
        try { SmbManager.load(this); } catch (Throwable ignored) {}
        try { DownloadHistory.init(this); } catch (Throwable ignored) {}
        createChannel();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "后台下载", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("后台下载大文件的进度与完成通知");
            ch.setShowBadge(false);
            try { nm.createNotificationChannel(ch); } catch (Throwable ignored) {}
        }
    }

    private PendingIntent contentIntent() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, 0, open, flags);
    }

    private PendingIntent cancelIntent() {
        Intent cancel = new Intent(this, DownloadService.class);
        cancel.setAction(ACTION_CANCEL);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, 2, cancel, flags);
    }

    private Notification buildNotification(String title, String text, int percent, boolean indeterminate,
                                           boolean ongoing, int smallIcon, boolean withCancel) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setSmallIcon(smallIcon)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(contentIntent())
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(ongoing ? Notification.CATEGORY_PROGRESS : Notification.CATEGORY_STATUS)
                .setPriority(Notification.PRIORITY_LOW);
        if (ongoing) {
            if (indeterminate || percent < 0) b.setProgress(0, 0, true);
            else b.setProgress(1000, Math.max(0, Math.min(1000, percent)), false);
        }
        if (withCancel) {
            try { b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "取消", cancelIntent()); } catch (Throwable ignored) {}
        }
        return b.build();
    }

    private void ensureForeground() {
        try {
            Notification n = buildNotification("AG管理器 · 后台下载", "准备下载…", -1, true, true,
                    android.R.drawable.stat_sys_download, true);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            try { startForeground(NOTIF_ID, buildNotification("AG管理器 · 后台下载", "准备下载…", -1, true, true,
                    android.R.drawable.stat_sys_download, true)); } catch (Throwable ignored) {}
        }
    }

    private void notifySafe(Notification n) {
        try { nm.notify(NOTIF_ID, n); } catch (Throwable ignored) {}
    }

    private void updateProgressNotification(int idx, int totalJobs, String fileName, long done, long total, float speedBps) {
        long now = System.currentTimeMillis();
        if (now - lastNotifyTime < 350 && done > 0 && total > 0 && done < total) return;
        lastNotifyTime = now;
        String speed = DownloadHistory.fmtSpeed(speedBps);
        String speedSuffix = speed.isEmpty() ? "" : " · " + speed;
        if (total > 0) {
            int percent = (int) Math.min(100, done * 100 / total);
            String text = (totalJobs > 1 ? "[" + idx + "/" + totalJobs + "] " : "")
                    + DownloadUtil.safeName(fileName) + " · " + percent + "% · "
                    + Ui.fmtSize(done) + " / " + Ui.fmtSize(total) + speedSuffix;
            String title = totalJobs > 1 ? "后台下载（" + idx + "/" + totalJobs + "）" : "正在后台下载";
            notifySafe(buildNotification(title, text, percent * 10, false, true,
                    android.R.drawable.stat_sys_download, !cancelRequested));
        } else {
            String text = (totalJobs > 1 ? "[" + idx + "/" + totalJobs + "] " : "")
                    + DownloadUtil.safeName(fileName) + " · " + Ui.fmtSize(done) + speedSuffix;
            String title = totalJobs > 1 ? "后台下载（" + idx + "/" + totalJobs + "）" : "正在后台下载";
            notifySafe(buildNotification(title, text, -1, true, true,
                    android.R.drawable.stat_sys_download, !cancelRequested));
        }
    }

    private void finishNotification(boolean cancelled) {
        int ok, fail, totalJobs;
        List<String> fails;
        synchronized (lock) {
            ok = savedNames.size();
            fail = failedNames.size();
            totalJobs = batchTotal;
            fails = new ArrayList<String>(failedNames);
        }
        String title;
        String text;
        if (cancelled) {
            title = "后台下载已取消";
            text = ok > 0 ? "已保存 " + ok + " 个文件到 Download/AG管理器" : "未完成下载";
        } else if (fail == 0) {
            title = "下载完成";
            text = totalJobs <= 1 && ok == 1 && !savedNames.isEmpty()
                    ? savedNames.get(0) + " 已保存到 Download/AG管理器"
                    : "已保存 " + ok + " 个文件到 Download/AG管理器";
        } else {
            title = "下载完成（成功 " + ok + " 个，失败 " + fail + " 个）";
            text = fail == 1 && !fails.isEmpty() ? fails.get(0) : "部分文件下载失败，可到通知栏或应用内重试";
            if (text.length() > 80) text = text.substring(0, 78) + "…";
        }
        Notification done = buildNotification(title, text, -1, false, false,
                android.R.drawable.stat_sys_download_done, false);
        notifySafe(done);
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_DETACH);
            else stopForeground(false);
        } catch (Throwable ignored) {
        }
        stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            cancelRequested = true;
            synchronized (lock) {
                queue.clear();
            }
            try {
                notifySafe(buildNotification("正在取消后台下载…", "正在清理未完成的临时文件", -1, true, true,
                        android.R.drawable.stat_sys_download, false));
            } catch (Throwable ignored) {}
            boolean running;
            synchronized (lock) { running = workerRunning; }
            if (!running) {
                finishNotification(true);
            }
            return START_NOT_STICKY;
        }
        ensureForeground();
        if (ACTION_ENQUEUE.equals(action) && intent != null) {
            String json = intent.getStringExtra(EXTRA_JOBS);
            if (json != null) {
                try {
                    JSONArray arr = new JSONArray(json);
                    synchronized (lock) {
                        for (int i = 0; i < arr.length(); i++) {
                            queue.add(Job.fromJson(arr.getJSONObject(i)));
                            batchTotal++;
                        }
                        if (!workerRunning && !cancelRequested) {
                            workerRunning = true;
                            final int gen = ++workerGeneration;
                            new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    workerLoop(gen);
                                }
                            }, "ag-bg-download").start();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        synchronized (lock) {
            if (!workerRunning && queue.isEmpty()) {
                stopSelf();
            }
        }
        return START_NOT_STICKY;
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AGManager:bgdownload");
                wakeLock.setReferenceCounted(false);
            }
            wakeLock.acquire(6 * 60 * 60 * 1000L);
        } catch (Throwable ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Throwable ignored) {
        }
    }

    private void workerLoop(int gen) {
        acquireWakeLock();
        try {
            while (true) {
                final Job job;
                final int idx;
                final int totalJobs;
                synchronized (lock) {
                    if (cancelRequested || destroyed || queue.isEmpty()) break;
                    job = queue.remove(0);
                    idx = finishedCount + 1;
                    totalJobs = batchTotal;
                }
                updateProgressNotification(idx, totalJobs, job.name, 0, job.size, 0f);
                try {
                    File saved = downloadOne(job, idx, totalJobs);
                    synchronized (lock) {
                        savedNames.add(saved.getName());
                        finishedCount++;
                    }
                } catch (Throwable t) {
                    synchronized (lock) {
                        finishedCount++;
                    }
                    if (cancelRequested) break;
                    String m = t.getMessage();
                    if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
                    synchronized (lock) {
                        failedNames.add(DownloadUtil.safeName(job.name) + "：" + m);
                    }
                }
            }
        } finally {
            releaseWakeLock();
            boolean shouldFinish = false;
            boolean cancelledNow;
            synchronized (lock) {
                cancelledNow = cancelRequested;
                if (gen == workerGeneration) {
                    workerRunning = false;
                    if (queue.isEmpty() || cancelRequested || destroyed) shouldFinish = true;
                }
            }
            if (shouldFinish && !destroyed) {
                finishNotification(cancelledNow);
            }
        }
    }

    private interface ProgressCb {
        void onProgress(long done, long total);
    }

    private static String sourceLabel(Job job) {
        try {
            if (job.isSmb) return "SMB";
            if (job.netProto > 0) return NetManager.protoLongName(job.netProto);
        } catch (Throwable ignored) {
        }
        return "本地";
    }

    private File downloadOne(final Job job, final int idx, final int totalJobs) throws Exception {
        if (job == null) throw new IOException("任务为空");
        if (cancelRequested) throw new IOException("已取消");
        File dir = DownloadUtil.downloadDir(this);
        if (!dir.exists()) dir.mkdirs();
        if (!dir.canWrite()) throw new IOException("无法写入下载目录：" + dir.getAbsolutePath());
        File out = DownloadUtil.uniqueFile(dir, job.name);
        File tmp = new File(dir, out.getName() + ".part");
        long total = job.size;
        final long histId = DownloadHistory.begin(this, job.name, out.getAbsolutePath(), total, sourceLabel(job));
        final long startMs = System.currentTimeMillis();
        final long[] lastDone = {0L};
        final long[] lastTime = {0L};
        final float[] emaSpeed = {0f};
        ProgressCb cb = new ProgressCb() {
            long lastNotify = 0;
            @Override
            public void onProgress(long done, long tot) {
                long now = System.currentTimeMillis();
                long dt = now - lastTime[0];
                if (lastTime[0] > 0 && dt > 0) {
                    long dd = done - lastDone[0];
                    if (dd >= 0) {
                        float inst = dd * 1000f / dt;
                        emaSpeed[0] = emaSpeed[0] <= 0f ? inst : emaSpeed[0] * 0.7f + inst * 0.3f;
                    }
                }
                lastDone[0] = done;
                lastTime[0] = now;
                DownloadHistory.progress(histId, done, tot, emaSpeed[0]);
                if (now - lastNotify > 350) {
                    lastNotify = now;
                    updateProgressNotification(idx, totalJobs, job.name, done, tot, emaSpeed[0]);
                }
            }
        };
        try {
            if (job.isSmb) {
                SmbManager.Server s = SmbManager.find(job.serverId);
                if (s == null) throw new IOException("找不到 SMB 服务器配置");
                SmbFile sf = SmbManager.file(s, job.share, job.path);
                long len = -1;
                try { len = sf.length(); } catch (Throwable ignored) {}
                if (len > 0) total = len;
                try (InputStream in = sf.getInputStream()) {
                    long done = copyStream(in, tmp, total, cb);
                    if (total > 0 && done != total) throw new IOException("下载数据不完整（" + done + " / " + total + " 字节），请重试");
                }
            } else if (job.netProto > 0) {
                NetManager.Server s = NetManager.find(job.serverId);
                if (s == null) throw new IOException("找不到服务器配置，请重新添加");
                boolean webdav = job.netProto == NetManager.PROTO_WEBDAV || job.netProto == NetManager.PROTO_WEBDAVS;
                if (webdav && total > 0) {
                    downloadWebDavChunked(s, job.path, tmp, total, cb);
                } else {
                    try (InputStream in = NetManager.openStream(s, job.path, 0)) {
                        long done = copyStream(in, tmp, total, cb);
                        if (total > 0 && done != total) throw new IOException("下载数据不完整（" + done + " / " + total + " 字节），请重试");
                    }
                }
            } else {
                File src = new File(job.path == null ? "" : job.path);
                if (!src.isFile()) throw new IOException("找不到源文件");
                if (total <= 0) total = src.length();
                try (InputStream in = new FileInputStream(src)) {
                    long done = copyStream(in, tmp, total, cb);
                    if (total > 0 && done != total) throw new IOException("文件复制不完整（" + done + " / " + total + " 字节）");
                }
            }
            if (cancelRequested) throw new IOException("已取消");
            if (out.exists()) out.delete();
            if (!tmp.renameTo(out)) {
                try (InputStream in = new FileInputStream(tmp); OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    os.flush();
                } finally {
                    try { tmp.delete(); } catch (Throwable ignored) {}
                }
            }
            if (total > 0 && out.length() != total) {
                try { out.delete(); } catch (Throwable ignored) {}
                throw new IOException("保存后文件大小不一致，已删除，请重试");
            }
            DownloadUtil.scanFile(this, out);
            long ms = System.currentTimeMillis() - startMs;
            float avg = ms > 0 ? out.length() * 1000f / ms : 0f;
            DownloadHistory.complete(histId, out.getAbsolutePath(), out.length(), avg);
            return out;
        } catch (Throwable t) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            String histMsg = t.getMessage();
            if (cancelRequested || "已取消".equals(histMsg)) {
                DownloadHistory.cancel(histId);
            } else {
                DownloadHistory.fail(histId, DownloadUtil.friendlyNetError(t));
            }
            if (cancelRequested) throw new IOException("已取消");
            if (t instanceof Exception) throw (Exception) t;
            String m = t.getMessage();
            throw new IOException(m == null || m.isEmpty() ? t.getClass().getSimpleName() : m);
        }
    }

    private long copyStream(InputStream in, File tmp, long total, ProgressCb cb) throws IOException {
        long done = 0;
        byte[] buf = new byte[64 * 1024];
        int n;
        try (OutputStream os = new FileOutputStream(tmp)) {
            while ((n = in.read(buf)) > 0) {
                if (cancelRequested) throw new IOException("已取消");
                os.write(buf, 0, n);
                done += n;
                cb.onProgress(done, total);
            }
            os.flush();
        }
        return done;
    }

    /** WebDAV 大文件 1MB 分块 Range 校验下载，每块不足自动重试，避免弱网/长连接丢字节 */
    private void downloadWebDavChunked(NetManager.Server s, String remotePath, File tmp, long total, ProgressCb cb) throws Exception {
        final int CHUNK = 1024 * 1024;
        byte[] chunk = new byte[CHUNK];
        long offset = 0;
        long lastNotify = 0;
        try (OutputStream os = new FileOutputStream(tmp)) {
            while (offset < total) {
                if (cancelRequested) throw new IOException("已取消");
                int need = (int) Math.min(CHUNK, total - offset);
                boolean ok = false;
                Exception lastErr = null;
                for (int attempt = 0; attempt < 6 && !ok; attempt++) {
                    if (cancelRequested) throw new IOException("已取消");
                    try (InputStream in = NetManager.openStream(s, remotePath, offset, offset + need - 1)) {
                        int got = 0;
                        while (got < need) {
                            int r = in.read(chunk, got, need - got);
                            if (r < 0) break;
                            got += r;
                            if (cancelRequested) throw new IOException("已取消");
                            long now = System.currentTimeMillis();
                            if (now - lastNotify > 350) {
                                lastNotify = now;
                                cb.onProgress(offset + got, total);
                            }
                        }
                        if (got == need) {
                            os.write(chunk, 0, need);
                            offset += need;
                            ok = true;
                            cb.onProgress(offset, total);
                        } else {
                            lastErr = new IOException("分块数据不完整（" + got + " / " + need + " 字节）");
                        }
                    } catch (Throwable t) {
                        if (cancelRequested) throw new IOException("已取消");
                        if (t instanceof IOException) lastErr = (IOException) t;
                        else lastErr = new IOException(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    }
                }
                if (!ok) {
                    throw new IOException("下载数据校验失败，已重试 6 次" + (lastErr == null ? "" : "：" + lastErr.getMessage()));
                }
            }
            os.flush();
        }
        if (offset != total) throw new IOException("下载数据不完整（" + offset + " / " + total + " 字节）");
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        cancelRequested = true;
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}