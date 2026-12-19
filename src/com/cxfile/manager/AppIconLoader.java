package com.cxfile.manager;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * 应用 Data 目录图标加载器：
 * 当本地目录条目位于 Android/data/<包名>、Android/obb/<包名>、/data/data/<包名> 时，
 * 按包名向 PackageManager 提取已安装应用的图标，异步加载并缓存；未安装的应用回退为普通文件夹图标。
 */
public class AppIconLoader {
    public interface Callback {
        void onIcon(String pkg, Bitmap bmp);
    }

    private static boolean inited = false;
    private static PackageManager pm;
    private static LruCache<String, Bitmap> mem;
    private static Executor pool;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final HashMap<String, List<Callback>> PENDING = new HashMap<>();
    private static final Set<String> MISSING = new HashSet<>();
    private static final int ICON_PX = 192;

    public static synchronized void init(Context c) {
        if (inited) return;
        inited = true;
        pm = c.getApplicationContext().getPackageManager();
        int kb = (int) Math.min(24 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 12);
        mem = new LruCache<String, Bitmap>(Math.max(2048, kb)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        final LinkedBlockingDeque<Runnable> queue = new LinkedBlockingDeque<>();
        for (int i = 0; i < 2; i++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        Runnable r;
                        try {
                            r = queue.takeFirst();
                        } catch (InterruptedException e) {
                            return;
                        }
                        try {
                            r.run();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "app-icon-worker-" + i);
            t.setDaemon(true);
            t.start();
        }
        pool = new Executor() {
            @Override
            public void execute(Runnable command) {
                queue.offerFirst(command);
            }
        };
    }

    /** 若条目是应用数据包目录则返回包名，否则返回 null */
    public static String packageOf(FileItem it) {
        if (it == null || !it.isDir || it.isSmb || it.netProto > 0 || it.path == null) return null;
        String rest = null;
        String p = it.path;
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        if (p.startsWith("/storage/emulated/0/Android/data/")) {
            rest = p.substring("/storage/emulated/0/Android/data/".length());
        } else if (p.startsWith("/storage/emulated/0/Android/obb/")) {
            rest = p.substring("/storage/emulated/0/Android/obb/".length());
        } else if (p.startsWith("/sdcard/Android/data/")) {
            rest = p.substring("/sdcard/Android/data/".length());
        } else if (p.startsWith("/sdcard/Android/obb/")) {
            rest = p.substring("/sdcard/Android/obb/".length());
        } else if (p.startsWith("/data/data/")) {
            rest = p.substring("/data/data/".length());
        } else if (p.startsWith("/data/user/0/")) {
            rest = p.substring("/data/user/0/".length());
        }
        if (rest == null) return null;
        // 只有 Android/data/<包名> 这一层「应用目录本身」才显示应用图标；
        // 应用目录里面的子目录 / 文件（files、cache、xxx.apk、xxx.jpg 等）继续按各自文件类型显示图标，避免混淆
        if (rest.indexOf('/') >= 0) return null;
        String pkg = rest;
        if (pkg.isEmpty() || pkg.indexOf('.') < 0) return null;
        return pkg;
    }

    public static Bitmap cached(String pkg) {
        if (!inited || mem == null || pkg == null) return null;
        return mem.get(pkg);
    }

    public static boolean isMissing(String pkg) {
        if (pkg == null) return true;
        synchronized (LOCK) {
            return MISSING.contains(pkg);
        }
    }

    public static void request(final String pkg, final Callback cb) {
        if (!inited || mem == null || pkg == null || cb == null) return;
        Bitmap b = mem.get(pkg);
        if (b != null) {
            cb.onIcon(pkg, b);
            return;
        }
        synchronized (LOCK) {
            if (MISSING.contains(pkg)) return;
        }
        boolean enqueue = false;
        synchronized (LOCK) {
            List<Callback> list = PENDING.get(pkg);
            if (list == null) {
                list = new ArrayList<>();
                PENDING.put(pkg, list);
                enqueue = true;
            }
            list.add(cb);
        }
        if (!enqueue) return;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = produce(pkg);
                } catch (Throwable t) {
                    bmp = null;
                }
                final Bitmap result = bmp;
                if (bmp != null) mem.put(pkg, bmp);
                final List<Callback> list;
                synchronized (LOCK) {
                    list = PENDING.remove(pkg);
                    if (bmp == null) MISSING.add(pkg);
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (list != null) {
                            for (Callback c : list) c.onIcon(pkg, result);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap produce(String pkg) {
        try {
            Drawable d = pm.getApplicationIcon(pkg);
            if (d == null) return null;
            Bitmap bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, ICON_PX, ICON_PX);
            d.draw(c);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }
}