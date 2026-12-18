package com.cxfile.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 本地回收站：
 * - 存放于内部存储根目录的 .AG回收站/data/<id>/<原文件名>，索引在 index.json；
 * - 仅处理当前应用可直接读写的本地文件/文件夹（SMB、FTP、WebDAV 与受限目录仍是永久删除）；
 * - 支持保留天数（1~3650 天）、到期自动清理、恢复、永久删除与清空。
 */
public class TrashBin {
    public static final String DIR_NAME = ".AG回收站";
    public static final int DEFAULT_KEEP_DAYS = 30;
    public static final int MIN_KEEP_DAYS = 1;
    public static final int MAX_KEEP_DAYS = 3650;
    private static final String PREFS = "ag_trash";
    private static final String KEY_DAYS = "keep_days";
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    public static class Item {
        public String id;
        public String name;
        public String originalPath;
        public long deletedAt;
        public long size;
        public boolean isDir;
    }

    public static File rootDir() {
        File base = Environment.getExternalStorageDirectory();
        if (base == null) base = new File("/storage/emulated/0");
        return new File(base, DIR_NAME);
    }

    public static File dataDir() {
        return new File(rootDir(), "data");
    }

    public static File indexFile() {
        return new File(rootDir(), "index.json");
    }

    public static File dataFileOf(Item it) {
        return new File(new File(dataDir(), it.id), it.name);
    }

    public static int getKeepDays(Context c) {
        int d = DEFAULT_KEEP_DAYS;
        try {
            SharedPreferences sp = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            d = sp.getInt(KEY_DAYS, DEFAULT_KEEP_DAYS);
        } catch (Throwable ignored) {
        }
        if (d < MIN_KEEP_DAYS) d = MIN_KEEP_DAYS;
        if (d > MAX_KEEP_DAYS) d = MAX_KEEP_DAYS;
        return d;
    }

    public static void setKeepDays(Context c, int days) {
        if (days < MIN_KEEP_DAYS) days = MIN_KEEP_DAYS;
        if (days > MAX_KEEP_DAYS) days = MAX_KEEP_DAYS;
        try {
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_DAYS, days).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 判断 f 是否位于 dir 内或就是 dir 本身 */
    public static boolean isSameOrChild(File dir, File f) {
        try {
            String dp = dir.getCanonicalPath();
            String fp = f.getCanonicalPath();
            return fp.equals(dp) || fp.startsWith(dp + File.separator);
        } catch (Throwable t) {
            String dp = dir.getAbsolutePath();
            String fp = f.getAbsolutePath();
            return fp.equals(dp) || fp.startsWith(dp + File.separator);
        }
    }

    public static synchronized List<Item> load(Context c) {
        List<Item> all = readIndex();
        List<Item> alive = new ArrayList<>();
        boolean dropped = false;
        for (Item it : all) {
            if (it != null && it.id != null && it.name != null && dataFileOf(it).exists()) {
                alive.add(it);
            } else {
                dropped = true;
            }
        }
        if (dropped) writeIndex(alive);
        return alive;
    }

    private static List<Item> readIndex() {
        List<Item> out = new ArrayList<>();
        File f = indexFile();
        if (!f.isFile()) return out;
        try {
            String s = readText(f);
            if (s == null || s.trim().isEmpty()) return out;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.id = o.optString("id", "");
                it.name = o.optString("name", "");
                it.originalPath = o.optString("originalPath", "");
                it.deletedAt = o.optLong("deletedAt", 0);
                it.size = o.optLong("size", 0);
                it.isDir = o.optBoolean("isDir", false);
                if (!it.id.isEmpty() && !it.name.isEmpty()) out.add(it);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String writeIndex(List<Item> items) {
        try {
            File root = rootDir();
            if (!root.exists() && !root.mkdirs()) return "无法创建回收站目录";
            JSONArray arr = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("name", it.name);
                o.put("originalPath", it.originalPath);
                o.put("deletedAt", it.deletedAt);
                o.put("size", it.size);
                o.put("isDir", it.isDir);
                arr.put(o);
            }
            File tmp = new File(root, "index.json.tmp");
            writeText(tmp, arr.toString());
            File dst = indexFile();
            try {
                Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (Throwable t) {
                if (dst.exists()) dst.delete();
                if (!tmp.renameTo(dst)) {
                    writeText(dst, arr.toString());
                    tmp.delete();
                }
            }
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            return "写入回收站索引失败: " + (m == null ? t.getClass().getSimpleName() : m);
        }
    }

    /** 将本地文件/文件夹移入回收站；成功返回 null */
    public static synchronized String moveToTrash(Context c, File src) {
        if (src == null || !src.exists()) return "文件不存在";
        File root = rootDir();
        if (isSameOrChild(root, src) || isSameOrChild(src, root)) return "不能把回收站本身移入回收站";
        String id = System.currentTimeMillis() + "_" + Integer.toHexString((int) (Math.random() * 0x7fffffff));
        File itemDir = new File(dataDir(), id);
        if (!itemDir.exists() && !itemDir.mkdirs()) return "无法创建回收站目录";
        File dst = new File(itemDir, src.getName());
        long size = sizeOf(src);
        boolean isDir = src.isDirectory();
        boolean moved = src.renameTo(dst);
        if (!moved) {
            String ce = copyTree(src, dst);
            if (ce != null) {
                deleteTree(dst);
                deleteTree(itemDir);
                return "移入回收站失败: " + ce;
            }
            String de = deleteTree(src);
            if (de != null) {
                deleteTree(dst);
                deleteTree(itemDir);
                return "移入回收站失败: " + de;
            }
        }
        Item item = new Item();
        item.id = id;
        item.name = src.getName();
        item.originalPath = src.getAbsolutePath();
        item.deletedAt = System.currentTimeMillis();
        item.size = size;
        item.isDir = isDir;
        List<Item> list = readIndex();
        list.add(item);
        String se = writeIndex(list);
        if (se != null) {
            // 回滚移动
            if (!dst.renameTo(src)) {
                copyTree(dst, src);
                deleteTree(dst);
            }
            deleteTree(itemDir);
            return se;
        }
        return null;
    }

    /** 恢复到原路径；成功返回 null */
    public static synchronized String restore(Context c, Item item) {
        if (item == null) return "回收站项目无效";
        File src = dataFileOf(item);
        if (!src.exists()) return "回收站中的文件已不存在";
        File dst = new File(item.originalPath);
        if (dst.exists()) return "原位置已存在同名项目，无法恢复";
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) return "无法创建原目录";
        boolean moved = src.renameTo(dst);
        if (!moved) {
            String ce = copyTree(src, dst);
            if (ce != null) {
                deleteTree(dst);
                return "恢复失败: " + ce;
            }
            String de = deleteTree(src);
            if (de != null) {
                deleteTree(dst);
                return "恢复失败: " + de;
            }
        }
        deleteTree(new File(dataDir(), item.id));
        List<Item> list = readIndex();
        List<Item> next = new ArrayList<>();
        for (Item it : list) {
            if (it == null || it.id == null) continue;
            if (!it.id.equals(item.id)) next.add(it);
        }
        String se = writeIndex(next);
        return se == null ? null : "恢复完成，但更新回收站索引失败: " + se;
    }

    /** 永久删除单个回收站项目；成功返回 null */
    public static synchronized String deleteForever(Context c, Item item) {
        if (item == null) return "回收站项目无效";
        String err = null;
        File df = dataFileOf(item);
        if (df.exists()) {
            err = deleteTree(df);
        }
        deleteTree(new File(dataDir(), item.id));
        List<Item> list = readIndex();
        List<Item> next = new ArrayList<>();
        for (Item it : list) {
            if (it == null || it.id == null) continue;
            if (!it.id.equals(item.id)) next.add(it);
        }
        String se = writeIndex(next);
        if (err != null) return "永久删除失败: " + err;
        return se;
    }

    /** 永久清空回收站；成功返回 null */
    public static synchronized String emptyAll(Context c) {
        String firstErr = null;
        List<Item> list = readIndex();
        for (Item it : list) {
            if (it == null) continue;
            File df = dataFileOf(it);
            if (df.exists()) {
                String e = deleteTree(df);
                if (e != null && firstErr == null) firstErr = e;
            }
            deleteTree(new File(dataDir(), it.id));
        }
        File dd = dataDir();
        if (dd.exists()) {
            File[] cs = dd.listFiles();
            if (cs != null) {
                for (File d : cs) {
                    String e = deleteTree(d);
                    if (e != null && firstErr == null) firstErr = e;
                }
            }
        }
        String se = writeIndex(new ArrayList<Item>());
        if (firstErr != null) return "清空失败: " + firstErr;
        return se;
    }

    /** 清理超过保留天数的项目，返回清理数量 */
    public static synchronized int purgeExpired(Context c) {
        int days = getKeepDays(c);
        long cutoff = System.currentTimeMillis() - days * DAY_MS;
        List<Item> list = readIndex();
        List<Item> keep = new ArrayList<>();
        int removed = 0;
        for (Item it : list) {
            if (it == null) continue;
            if (it.deletedAt > 0 && it.deletedAt < cutoff) {
                File df = dataFileOf(it);
                if (df.exists()) deleteTree(df);
                deleteTree(new File(dataDir(), it.id));
                removed++;
            } else {
                keep.add(it);
            }
        }
        if (removed > 0) writeIndex(keep);
        return removed;
    }

    public static long DAY_MS() {
        return DAY_MS;
    }

    public static String formatDaysLeft(Item it, int days) {
        long left = it.deletedAt + days * DAY_MS - System.currentTimeMillis();
        long leftDays = (left + DAY_MS - 1) / DAY_MS;
        if (leftDays <= 0) return "已到期，等待清理";
        return "剩余 " + leftDays + " 天";
    }

    private static long sizeOf(File f) {
        if (f == null) return 0;
        try {
            if (!f.isDirectory()) return Math.max(0, f.length());
            File[] cs = f.listFiles();
            if (cs == null) return 0;
            long sum = 0;
            for (File c : cs) sum += sizeOf(c);
            return sum;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String copyTree(File src, File dst) {
        if (src == null || dst == null) return "路径无效";
        try {
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return "无法创建目录: " + dst.getName();
                File[] cs = src.listFiles();
                if (cs == null) return "无法读取目录: " + src.getName();
                for (File c : cs) {
                    String e = copyTree(c, new File(dst, c.getName()));
                    if (e != null) return e;
                }
                return null;
            }
            File p = dst.getParentFile();
            if (p != null && !p.exists() && !p.mkdirs()) return "无法创建目录";
            InputStream in = null;
            OutputStream out = null;
            try {
                in = new FileInputStream(src);
                out = new FileOutputStream(dst);
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                out.flush();
                return null;
            } finally {
                try { if (in != null) in.close(); } catch (Throwable ignored) {}
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            String m = t.getMessage();
            return m == null ? t.getClass().getSimpleName() : m;
        }
    }

    private static String deleteTree(File f) {
        if (f == null || !f.exists()) return null;
        try {
            if (f.isDirectory()) {
                File[] cs = f.listFiles();
                if (cs != null) {
                    for (File c : cs) {
                        String e = deleteTree(c);
                        if (e != null) return e;
                    }
                }
            }
            if (!f.delete()) return "无法删除: " + f.getAbsolutePath();
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            return m == null ? t.getClass().getSimpleName() : m;
        }
    }

    private static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static void writeText(File f, String s) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } finally {
            try { out.close(); } catch (Throwable ignored) {}
        }
    }
}
