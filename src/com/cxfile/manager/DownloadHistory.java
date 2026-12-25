package com.cxfile.manager;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 下载历史：同时作为下载服务进程内的实时进度看板。
 * 记录文件名、最终路径、大小、已下载字节、实时/平均速率、状态、开始/结束时间与错误。
 * 进度只更新内存并节流落盘；开始、完成、失败、取消等终态立即持久化。
 */
public class DownloadHistory {

    public static final int RUNNING = 0;
    public static final int COMPLETED = 1;
    public static final int FAILED = 2;
    public static final int CANCELED = 3;

    private static final String PREF = "ag_download_history";
    private static final String KEY = "records_v1";
    private static final int MAX_RECORDS = 200;
    private static final long FLUSH_INTERVAL_MS = 2000L;

    public static class Rec {
        public long id;
        public String name = "";
        public String path = "";
        public long total;
        public long done;
        public int status = RUNNING;
        public String error = "";
        public long start;
        public long end;
        public float speed;      // 最近的平滑瞬时速率（字节/秒）
        public float avgSpeed;   // 完成时的平均速率（字节/秒）
        public String source = "";

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name == null ? "" : name);
            o.put("path", path == null ? "" : path);
            o.put("total", total);
            o.put("done", done);
            o.put("status", status);
            o.put("error", error == null ? "" : error);
            o.put("start", start);
            o.put("end", end);
            o.put("speed", (double) speed);
            o.put("avg", (double) avgSpeed);
            o.put("source", source == null ? "" : source);
            return o;
        }

        static Rec fromJson(JSONObject o) {
            Rec r = new Rec();
            r.id = o.optLong("id", 0);
            r.name = o.optString("name", "");
            r.path = o.optString("path", "");
            r.total = o.optLong("total", 0);
            r.done = o.optLong("done", 0);
            r.status = o.optInt("status", FAILED);
            r.error = o.optString("error", "");
            r.start = o.optLong("start", 0);
            r.end = o.optLong("end", 0);
            r.speed = (float) o.optDouble("speed", 0);
            r.avgSpeed = (float) o.optDouble("avg", 0);
            r.source = o.optString("source", "");
            return r;
        }
    }

    private static final List<Rec> ITEMS = new ArrayList<>();
    private static final AtomicLong ID_GEN = new AtomicLong(System.currentTimeMillis());
    private static SharedPreferences sp;
    private static boolean loaded = false;
    private static long lastFlush = 0L;

    private DownloadHistory() {
    }

    public static void init(Context c) {
        ensure(c);
    }

    private static synchronized void ensure(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            sp = c.getApplicationContext().getSharedPreferences(PREF, 0);
            String raw = sp.getString(KEY, "");
            if (raw != null && !raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Rec r = Rec.fromJson(o);
                    if (r.name.isEmpty()) r.name = "download_file";
                    // 进程退出时仍在下载的任务不可能继续，恢复为中断状态，避免永久“下载中”
                    if (r.status == RUNNING) {
                        r.status = FAILED;
                        r.error = "下载未完成（应用曾退出或服务被回收）";
                        r.end = r.end > 0 ? r.end : System.currentTimeMillis();
                        r.speed = 0;
                    }
                    ITEMS.add(r);
                    if (r.id > ID_GEN.get()) ID_GEN.set(r.id);
                }
            }
        } catch (Throwable ignored) {
        }
        flushNow();
    }

    /** 开始一条下载记录，返回记录 id */
    public static synchronized long begin(Context c, String name, String expectedPath, long total, String source) {
        ensure(c);
        Rec r = new Rec();
        r.id = ID_GEN.incrementAndGet();
        r.name = DownloadUtil.safeName(name);
        r.path = expectedPath == null ? "" : expectedPath;
        r.total = Math.max(0, total);
        r.done = 0;
        r.status = RUNNING;
        r.start = System.currentTimeMillis();
        r.source = source == null ? "" : source;
        ITEMS.add(0, r);
        trimLocked();
        flushNow();
        return r.id;
    }

    /** 节流更新进度与瞬时速率（仅内存，落盘最多每 2 秒一次） */
    public static synchronized void progress(long id, long done, long total, float speed) {
        Rec r = findLocked(id);
        if (r == null || r.status != RUNNING) return;
        r.done = Math.max(r.done, done);
        if (total > 0) r.total = total;
        if (speed > 0 && !Float.isNaN(speed) && !Float.isInfinite(speed)) r.speed = speed;
        long now = System.currentTimeMillis();
        if (now - lastFlush >= FLUSH_INTERVAL_MS) flushNow();
    }

    public static synchronized void complete(long id, String path, long size, float avgSpeed) {
        Rec r = findLocked(id);
        if (r == null) return;
        r.status = COMPLETED;
        if (path != null && !path.isEmpty()) r.path = path;
        if (size > 0) {
            r.total = size;
            r.done = size;
        } else {
            r.done = r.total;
        }
        r.end = System.currentTimeMillis();
        r.speed = 0;
        if (avgSpeed > 0 && !Float.isNaN(avgSpeed) && !Float.isInfinite(avgSpeed)) r.avgSpeed = avgSpeed;
        else if (r.start > 0) {
            long ms = r.end - r.start;
            if (ms > 0 && r.done > 0) r.avgSpeed = r.done * 1000f / ms;
        }
        flushNow();
    }

    public static synchronized void fail(long id, String error) {
        finishAbnormal(id, FAILED, error);
    }

    public static synchronized void cancel(long id) {
        finishAbnormal(id, CANCELED, "已取消");
    }

    private static void finishAbnormal(long id, int status, String error) {
        Rec r = findLocked(id);
        if (r == null) return;
        if (r.status == COMPLETED) return; // 已完成的不被取消/失败覆盖
        r.status = status;
        r.error = error == null ? "" : error;
        r.end = System.currentTimeMillis();
        r.speed = 0;
        if (r.start > 0 && r.end > r.start && r.done > 0) {
            r.avgSpeed = r.done * 1000f / (r.end - r.start);
        }
        flushNow();
    }

    /** 前台一次性下载（点击 APK、媒体页下载等）直接写入终态记录 */
    public static synchronized long recordFinished(Context c, String name, String path, long size,
                                                    int status, String error, long startMs, float avgSpeed) {
        ensure(c);
        Rec r = new Rec();
        r.id = ID_GEN.incrementAndGet();
        r.name = DownloadUtil.safeName(name);
        r.path = path == null ? "" : path;
        r.total = Math.max(0, size);
        r.done = status == COMPLETED ? Math.max(0, size) : 0;
        r.status = status;
        r.error = error == null ? "" : error;
        r.start = startMs > 0 ? startMs : System.currentTimeMillis();
        r.end = System.currentTimeMillis();
        r.avgSpeed = avgSpeed;
        if (status == COMPLETED && avgSpeed <= 0 && r.end > r.start && size > 0) {
            r.avgSpeed = size * 1000f / (r.end - r.start);
        }
        ITEMS.add(0, r);
        trimLocked();
        flushNow();
        return r.id;
    }

    public static synchronized List<Rec> all(Context c) {
        ensure(c);
        return new ArrayList<>(ITEMS);
    }

    public static synchronized void remove(Context c, long id) {
        ensure(c);
        Rec r = findLocked(id);
        if (r != null && r.status == RUNNING) return; // 进行中的任务不允许仅删记录
        for (int i = ITEMS.size() - 1; i >= 0; i--) {
            if (ITEMS.get(i).id == id) {
                ITEMS.remove(i);
                break;
            }
        }
        flushNow();
    }

    /** 清空已结束的历史；进行中的任务保留 */
    public static synchronized int clearFinished(Context c) {
        ensure(c);
        int removed = 0;
        for (int i = ITEMS.size() - 1; i >= 0; i--) {
            if (ITEMS.get(i).status != RUNNING) {
                ITEMS.remove(i);
                removed++;
            }
        }
        flushNow();
        return removed;
    }

    private static Rec findLocked(long id) {
        for (Rec r : ITEMS) if (r.id == id) return r;
        return null;
    }

    private static void trimLocked() {
        while (ITEMS.size() > MAX_RECORDS) ITEMS.remove(ITEMS.size() - 1);
    }

    private static void flushNow() {
        lastFlush = System.currentTimeMillis();
        if (sp == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (Rec r : ITEMS) arr.put(r.toJson());
            sp.edit().putString(KEY, arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 速率格式化：B/s、KB/s、MB/s、GB/s */
    public static String fmtSpeed(float bps) {
        if (bps <= 0 || Float.isNaN(bps) || Float.isInfinite(bps)) return "";
        if (bps < 1024f) return ((int) bps) + " B/s";
        double kb = bps / 1024.0;
        if (kb < 1024.0) return String.format(Locale.ROOT, "%.1f KB/s", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.ROOT, "%.1f MB/s", mb);
        return String.format(Locale.ROOT, "%.2f GB/s", mb / 1024.0);
    }

    /** 已完成记录对应的本地文件是否已被用户删除 */
    public static boolean isLocalDeleted(Rec r) {
        if (r == null || r.status != COMPLETED) return false;
        if (r.path == null || r.path.isEmpty()) return false;
        File f = new File(r.path);
        return !f.exists() || !f.isFile();
    }
}
