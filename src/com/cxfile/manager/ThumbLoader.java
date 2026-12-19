package com.cxfile.manager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 缩略图加载器：
 *  - 内存 LruCache + 磁盘缓存（cacheDir/thumbs）
 *  - 4 线程并发，LIFO 队列（最近请求的可见项优先）
 *  - SMB 视频不下载整个文件：经 127.0.0.1 的 Range 代理交给 MediaMetadataRetriever 按需读取
 *  - 同一 key 的并发请求合并
 */
public class ThumbLoader {
    public interface Callback {
        void onThumb(String key, Bitmap bmp);
    }

    private static final int MAX_PX = 256;
    private static LruCache<String, Bitmap> mem;
    private static java.util.concurrent.Executor pool;
    private static File cacheDir;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final HashMap<String, List<Callback>> PENDING = new HashMap<>();
    private static boolean inited = false;
    private static LinkedBlockingDeque<Runnable> queue;
    private static final int MAX_QUEUE = 320;
    private static final int MAX_FAILED = 2048;
    private static final java.util.LinkedHashSet<String> FAILED = new java.util.LinkedHashSet<>();
    private static final class ThumbTask implements Runnable {
        final String key;
        final Runnable work;
        ThumbTask(String key, Runnable work) { this.key = key; this.work = work; }
        @Override public void run() { work.run(); }
    }

    public static synchronized void init(Context c) {
        if (inited) return;
        inited = true;
        cacheDir = new File(c.getCacheDir(), "thumbs");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        int kb = (int) Math.min(32 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 8);
        mem = new LruCache<String, Bitmap>(Math.max(4096, kb)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        // 4 个常驻工作线程 + 有界 LIFO 队列：最新的请求（通常是当前可见的列表项）最先执行
        final LinkedBlockingDeque<Runnable> q = new LinkedBlockingDeque<>();
        queue = q;
        for (int i = 0; i < 4; i++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        Runnable r;
                        try {
                            r = q.takeFirst();
                        } catch (InterruptedException e) {
                            return;
                        }
                        try {
                            r.run();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "thumb-worker-" + i);
            t.setDaemon(true);
            t.start();
        }
        pool = new java.util.concurrent.Executor() {
            @Override
            public void execute(Runnable command) {
                if (q != null) q.offerFirst(command);
            }
        };
        Thread clean = new Thread(new Runnable() {
            @Override
            public void run() {
                cleanupDisk();
            }
        }, "thumb-clean");
        clean.setDaemon(true);
        clean.start();
    }

    /** 有界入队：队列满时丢弃最旧的缩略图任务并释放它的回调，防止滚动几千张图片时队列无限膨胀卡死/OOM */
    private static void enqueueTask(String key, Runnable work) {
        if (queue == null || pool == null) return;
        synchronized (LOCK) {
            while (queue.size() >= MAX_QUEUE) {
                Runnable old = queue.pollLast();
                if (old instanceof ThumbTask) {
                    PENDING.remove(((ThumbTask) old).key);
                }
            }
        }
        pool.execute(new ThumbTask(key, work));
    }

    public static String keyOf(FileItem it) {
        if (it.archiveSource != null && it.archiveEntry != null) {
            return archiveKey(it.archiveSource, it.archiveEntry, it.kind);
        }
        if (it.netProto > 0) return "net" + it.netProto + ":" + it.serverId + ":" + it.path + "|" + it.size + "|" + it.mtime;
        return (it.isSmb ? "smb:" + it.serverId + ":" + it.share : "loc:") + it.path + "|" + it.size + "|" + it.mtime;
    }

    public static String archiveKey(String archivePath, String entryPath, int kind) {
        return "arc:" + archivePath + "#" + entryPath + "|" + kind;
    }

    public static Bitmap cachedArchive(String key) {
        return mem == null ? null : mem.get(key);
    }

    public static void requestArchive(final String archivePath, final String entryPath, final int kind, final Callback cb) {
        if (!inited || mem == null) return;
        final String key = archiveKey(archivePath, entryPath, kind);
        Bitmap b = mem.get(key);
        if (b != null) {
            cb.onThumb(key, b);
            return;
        }
        boolean enqueue = false;
        synchronized (LOCK) {
            if (FAILED.contains(key)) return;
            List<Callback> list = PENDING.get(key);
            if (list == null) {
                list = new ArrayList<>();
                PENDING.put(key, list);
                enqueue = true;
            }
            list.add(cb);
        }
        if (!enqueue) return;
        enqueueTask(key, new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = produceArchive(archivePath, entryPath, kind, key);
                } catch (Throwable t) {
                    android.util.Log.w("ThumbLoader", "produce archive failed: " + key, t);
                }
                final Bitmap result = bmp;
                if (bmp != null) {
                    mem.put(key, bmp);
                } else {
                    markFailed(key);
                }
                final List<Callback> list;
                synchronized (LOCK) {
                    list = PENDING.remove(key);
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (list != null) {
                            for (Callback c : list) c.onThumb(key, result);
                        }
                    }
                });
            }
        });
    }

    public static Bitmap cached(FileItem it) {
        return mem == null ? null : mem.get(keyOf(it));
    }

    public static void request(final FileItem item, final Callback cb) {
        if (!inited || mem == null) return;
        final String key = keyOf(item);
        Bitmap b = mem.get(key);
        if (b != null) {
            cb.onThumb(key, b);
            return;
        }
        boolean enqueue = false;
        synchronized (LOCK) {
            if (FAILED.contains(key)) return;
            List<Callback> list = PENDING.get(key);
            if (list == null) {
                list = new ArrayList<>();
                PENDING.put(key, list);
                enqueue = true;
            }
            list.add(cb);
        }
        if (!enqueue) return;
        enqueueTask(key, new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = produce(item, key);
                } catch (Throwable t) {
                    android.util.Log.w("ThumbLoader", "produce failed: " + key, t);
                }
                final Bitmap result = bmp;
                if (bmp != null) {
                    mem.put(key, bmp);
                } else {
                    markFailed(key);
                }
                final List<Callback> list;
                synchronized (LOCK) {
                    list = PENDING.remove(key);
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (list != null) {
                            for (Callback c : list) c.onThumb(key, result);
                        }
                    }
                });
            }
        });
    }

    private static void markFailed(String key) {
        synchronized (LOCK) {
            if (FAILED.size() >= MAX_FAILED) FAILED.clear();
            FAILED.add(key);
        }
    }

    private static Bitmap produce(FileItem it, String key) throws Exception {
        if (it.archiveSource != null && it.archiveEntry != null) {
            return produceArchive(it.archiveSource, it.archiveEntry, it.kind, key);
        }
        if (it.netProto > 0) return null; // FTP / FTPS / WebDAV 暂不做缩略图，避免把远程路径当本地文件读
        File disk = new File(cacheDir, md5(key) + ".jpg");
        if (disk.exists() && disk.length() > 0) {
            Bitmap cachedBmp = decodeFileSampled(disk.getAbsolutePath());
            if (cachedBmp != null) return scaleDown(cachedBmp, MAX_PX);
        }
        Bitmap bmp;
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            if (s == null) return null;
            String url = SmbHttpProxy.urlFor(s.id, it.share, it.path, it.size);
            if (url == null) return null;
            if (it.kind == FileItem.KIND_VIDEO) {
                bmp = videoThumb(url);
                if (bmp == null && it.size > 0 && it.size <= 80L * 1024 * 1024) {
                    // 兜底：Range 代理取帧失败时（极少数格式），把整个文件落到缓存再本地取帧
                    File tmp = new File(cacheDir, "tmp_" + md5(key) + videoExt(it.name));
                    try {
                        if (downloadTo(url, tmp)) bmp = videoThumb(tmp.getAbsolutePath());
                    } finally {
                        tmp.delete();
                    }
                }
            } else {
                byte[] data = fetch(url, 40 * 1024 * 1024);
                bmp = data == null ? null : decodeBytesSampled(data, MAX_PX);
            }
        } else {
            if (it.kind == FileItem.KIND_VIDEO) {
                bmp = videoThumb(it.path);
            } else {
                bmp = decodeFileSampled(it.path);
            }
        }
        if (bmp == null) return null;
        bmp = scaleDown(bmp, MAX_PX);
        try {
            File tmp = new File(cacheDir, disk.getName() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, fo);
            fo.close();
            if (disk.exists()) disk.delete();
            tmp.renameTo(disk);
        } catch (Throwable ignored) {
        }
        return bmp;
    }

    private static Bitmap produceArchive(String archivePath, String entryPath, int kind, String key) throws Exception {
        if (kind == FileItem.KIND_IMAGE) {
            byte[] data = ZipUtil.readEntryBytes(new File(archivePath), entryPath, 24 * 1024 * 1024);
            Bitmap bmp = data == null ? null : decodeBytesSampled(data, MAX_PX);
            return bmp == null ? null : scaleDown(bmp, MAX_PX);
        }
        if (kind == FileItem.KIND_VIDEO) {
            byte[] data = ZipUtil.readEntryBytes(new File(archivePath), entryPath, 48 * 1024 * 1024);
            if (data == null || data.length == 0) return null;
            File tmp = new File(cacheDir, "tmp_arc_" + md5(key) + videoExt(entryPath));
            try {
                FileOutputStream fo = new FileOutputStream(tmp);
                fo.write(data);
                fo.close();
                Bitmap bmp = videoThumb(tmp.getAbsolutePath());
                return bmp == null ? null : scaleDown(bmp, MAX_PX);
            } finally {
                tmp.delete();
            }
        }
        return null;
    }

    private static Bitmap videoThumb(String pathOrUrl) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(pathOrUrl);
            Bitmap b = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) b = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) b = r.getFrameAtTime();
            return b;
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] fetch(String urlStr, int maxBytes) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(15000);
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[32 * 1024];
                int r, total = 0;
                while ((r = in.read(buf)) > 0) {
                    total += r;
                    if (total > maxBytes) return null;
                    bo.write(buf, 0, r);
                }
                return bo.toByteArray();
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String videoExt(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(i) : ".mp4";
    }

    private static boolean downloadTo(String urlStr, File out) {
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fo = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(20000);
            in = conn.getInputStream();
            fo = new FileOutputStream(out);
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) fo.write(buf, 0, r);
            fo.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (fo != null) fo.close();
            } catch (Throwable ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap decodeBytesSampled(byte[] data, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sampleSize(o.outWidth, o.outHeight, maxPx);
        return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
    }

    private static Bitmap decodeFileSampled(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sampleSize(o.outWidth, o.outHeight, MAX_PX);
        return BitmapFactory.decodeFile(path, o2);
    }

    private static int sampleSize(int w, int h, int maxPx) {
        int s = 1;
        while (w / s > maxPx * 2 || h / s > maxPx * 2) s *= 2;
        return Math.max(1, s);
    }

    private static Bitmap scaleDown(Bitmap src, int maxPx) {
        int w = src.getWidth(), h = src.getHeight();
        int m = Math.max(w, h);
        if (m <= maxPx) return src;
        float ratio = (float) maxPx / m;
        Bitmap out = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)), true);
        if (out != src) src.recycle();
        return out;
    }

    private static void cleanupDisk() {
        try {
            File[] fs = cacheDir.listFiles();
            if (fs == null) return;
            long total = 0;
            for (File f : fs) total += f.length();
            if (total <= 80L * 1024 * 1024) return;
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (File f : fs) {
                if (total <= 50L * 1024 * 1024) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        } catch (Throwable ignored) {
        }
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}