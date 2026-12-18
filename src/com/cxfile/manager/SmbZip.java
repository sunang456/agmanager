package com.cxfile.manager;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.SeekableByteChannel;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;

import jcifs.smb.SmbRandomAccessFile;

/**
 * 局域网 SMB 上的 zip 远程随机读取：不下载整个压缩包，
 * 直接用 SmbRandomAccessFile 当 SeekableByteChannel，交给 commons-compress ZipFile 读中央目录、按需读条目。
 */
public class SmbZip {

    /** 取消检查 */
    public interface Cancel {
        boolean cancelled();
    }

    /** 解压写出目标（本机目录 / 远端 SMB 目录） */
    public interface Writer {
        void mkdir(String relDir) throws Exception;

        OutputStream open(String relFile) throws Exception;
    }

    private static class SmbChannel implements SeekableByteChannel {
        private final SmbRandomAccessFile raf;
        private final long size;
        private long pos = 0;
        private boolean open = true;
        private final byte[] cache = new byte[64 * 1024];
        private long cacheStart = -1;
        private int cacheLen = 0;

        SmbChannel(SmbRandomAccessFile raf) throws IOException {
            this.raf = raf;
            this.size = raf.length();
        }

        private int fill(long at) throws IOException {
            if (at >= cacheStart && at < cacheStart + cacheLen) {
                return (int) (at - cacheStart);
            }
            int want = (int) Math.min(cache.length, size - at);
            if (want <= 0) return -1;
            raf.seek(at);
            int got = 0;
            while (got < want) {
                int r = raf.read(cache, got, want - got);
                if (r <= 0) break;
                got += r;
            }
            cacheStart = at;
            cacheLen = got;
            return got > 0 ? 0 : -1;
        }

        @Override
        public int read(ByteBuffer dst) throws IOException {
            if (!open) throw new ClosedChannelException();
            if (pos >= size) return -1;
            int off = fill(pos);
            if (off < 0) return -1;
            int n = Math.min(dst.remaining(), cacheLen - off);
            dst.put(cache, off, n);
            pos += n;
            return n;
        }

        @Override
        public int write(ByteBuffer src) throws IOException {
            throw new NonWritableChannelException();
        }

        @Override
        public long position() throws IOException {
            return pos;
        }

        @Override
        public SeekableByteChannel position(long newPosition) throws IOException {
            if (newPosition < 0) throw new IllegalArgumentException();
            pos = newPosition;
            return this;
        }

        @Override
        public long size() throws IOException {
            return size;
        }

        @Override
        public SeekableByteChannel truncate(long s) throws IOException {
            throw new NonWritableChannelException();
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() throws IOException {
            open = false;
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static ZipFile openZip(SmbManager.Server s, String share, String rel, SmbChannel[] chOut) throws Exception {
        if (s == null) throw new IOException("找不到该网络位置");
        SmbRandomAccessFile raf = new SmbRandomAccessFile(SmbManager.file(s, share, rel), "r");
        SmbChannel ch = new SmbChannel(raf);
        if (chOut != null) chOut[0] = ch;
        try {
            return new ZipFile(ch);
        } catch (Throwable t) {
            ch.close();
            throw t;
        }
    }

    private static String keyOf(String entryName) {
        String n = entryName.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        while (n.startsWith("./")) n = n.substring(2);
        if (n.endsWith("/")) n = n.substring(0, n.length() - 1);
        return n;
    }

    private static boolean encrypted(ZipArchiveEntry e) {
        try {
            return e.getGeneralPurposeBit() != null && e.getGeneralPurposeBit().usesEncryption();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 列出远端 zip 内全部条目（只读中央目录，很快） */
    public static List<ZipUtil.EntryInfo> list(SmbManager.Server s, String share, String rel) throws Exception {
        List<ZipUtil.EntryInfo> out = new ArrayList<>();
        ZipFile zf = openZip(s, share, rel, null);
        try {
            Enumeration<ZipArchiveEntry> en = zf.getEntries();
            while (en.hasMoreElements()) {
                ZipArchiveEntry e = en.nextElement();
                ZipUtil.EntryInfo ei = new ZipUtil.EntryInfo();
                ei.name = e.getName();
                ei.isDir = e.isDirectory();
                ei.size = ei.isDir ? 0 : Math.max(0, e.getSize());
                out.add(ei);
            }
        } finally {
            try {
                zf.close();
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static ZipArchiveEntry find(ZipFile zf, String key) {
        String k = keyOf(key);
        Enumeration<ZipArchiveEntry> en = zf.getEntries();
        while (en.hasMoreElements()) {
            ZipArchiveEntry e = en.nextElement();
            if (k.equals(keyOf(e.getName()))) return e;
        }
        return null;
    }

    /** 按需读取远端 zip 里某个条目的内容（预览图片/文本用） */
    public static byte[] readEntry(SmbManager.Server s, String share, String rel, String entryKey, int maxBytes) throws Exception {
        ZipFile zf = openZip(s, share, rel, null);
        try {
            ZipArchiveEntry e = find(zf, entryKey);
            if (e == null) throw new IOException("包内找不到该文件");
            if (encrypted(e)) throw new IOException("该条目已加密，不能在线预览");
            try (InputStream in = zf.getInputStream(e)) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[32 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) {
                    if (bo.size() + r > maxBytes) throw new IOException("文件太大，无法预览");
                    bo.write(buf, 0, r);
                }
                return bo.toByteArray();
            }
        } finally {
            try {
                zf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String safeRel(String name) {
        String n = name.replace('\\', '/');
        StringBuilder sb = new StringBuilder();
        for (String seg : n.split("/")) {
            if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(seg);
        }
        return sb.toString();
    }

    private static boolean selectedMatch(Set<String> selected, String key) {
        if (selected == null) return true;
        if (selected.contains(key)) return true;
        for (String s : selected) {
            String k = keyOf(s);
            if (key.startsWith(k + "/")) return true;
        }
        return false;
    }

    private static long totalSize(ZipFile zf, Set<String> selected) {
        long sum = 0;
        Enumeration<ZipArchiveEntry> en = zf.getEntries();
        while (en.hasMoreElements()) {
            ZipArchiveEntry e = en.nextElement();
            if (e.isDirectory()) continue;
            if (selectedMatch(selected, keyOf(e.getName()))) sum += Math.max(0, e.getSize());
        }
        return sum;
    }

    /**
     * 从远端 zip 按需读取并流式解压到 Writer（不落盘整个压缩包）。
     * 返回 null 表示成功，否则为错误信息。
     */
    public static String extract(SmbManager.Server s, String share, String rel, Set<String> selected,
                                 Writer w, ZipUtil.Progress p, Cancel cancel) {
        ZipFile zf = null;
        try {
            zf = openZip(s, share, rel, null);
            long total = totalSize(zf, selected);
            long done = 0;
            int count = 0;
            Enumeration<ZipArchiveEntry> en = zf.getEntries();
            while (en.hasMoreElements()) {
                if (cancel != null && cancel.cancelled()) return "已取消";
                ZipArchiveEntry e = en.nextElement();
                String key = keyOf(e.getName());
                if (key.isEmpty()) continue;
                if (!selectedMatch(selected, key)) continue;
                if (!e.isDirectory()) {
                    String parent = key.contains("/") ? key.substring(0, key.lastIndexOf('/')) : null;
                    if (parent != null && !parent.isEmpty()) {
                        String sp = safeRel(parent);
                        if (!sp.isEmpty()) w.mkdir(sp);
                    }
                    String safe = safeRel(key);
                    if (safe.isEmpty()) continue;
                    if (encrypted(e)) return "压缩包有加密条目，暂不支持在线解压；请先下载后输入密码解压";
                    OutputStream os = w.open(safe);
                    try (InputStream in = zf.getInputStream(e)) {
                        byte[] buf = new byte[64 * 1024];
                        int r;
                        long last = 0;
                        while ((r = in.read(buf)) > 0) {
                            if (cancel != null && cancel.cancelled()) return "已取消";
                            os.write(buf, 0, r);
                            done += r;
                            if (p != null && System.currentTimeMillis() - last > 120) {
                                last = System.currentTimeMillis();
                                p.onProgress("解压 " + baseName(safe) + "  " + Ui.fmtSize(done) + " / " + Ui.fmtSize(total), done, total);
                            }
                        }
                    } finally {
                        try {
                            os.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    count++;
                } else {
                    String sr = safeRel(key);
                    if (!sr.isEmpty()) w.mkdir(sr);
                }
            }
            if (p != null) p.onProgress("解压完成，共 " + count + " 个文件", 1, 1);
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            return "解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String baseName(String p) {
        int i = p.lastIndexOf('/');
        return i < 0 ? p : p.substring(i + 1);
    }

    /** 写回本机目录 */
    public static Writer localWriter(final java.io.File root) {
        return new Writer() {
            @Override
            public void mkdir(String relDir) {
                java.io.File d = new java.io.File(root, relDir);
                if (!d.exists()) d.mkdirs();
            }

            @Override
            public OutputStream open(String relFile) throws Exception {
                java.io.File f = new java.io.File(root, relFile);
                java.io.File par = f.getParentFile();
                if (par != null && !par.exists()) par.mkdirs();
                return new java.io.FileOutputStream(f);
            }
        };
    }

    /** 直接写回远端 SMB 共享目录（在远端服务器上落地文件，无需先整包下载） */
    public static Writer smbWriter(final SmbManager.Server s, final String share, final String destRelDir) {
        final String base = destRelDir == null ? "" : (destRelDir.endsWith("/") ? destRelDir : destRelDir + "/");
        return new Writer() {
            @Override
            public void mkdir(String relDir) throws Exception {
                String d = base + safeRel(relDir);
                if (!d.endsWith("/")) d += "/";
                SmbManager.dir(s, share, d).mkdirs();
            }

            @Override
            public OutputStream open(String relFile) throws Exception {
                return SmbManager.file(s, share, base + relFile).getOutputStream();
            }
        };
    }
}