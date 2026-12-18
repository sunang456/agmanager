package com.cxfile.manager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipFile;
import java.util.Enumeration;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

/**
 * 纯 Java 解压/压缩工具：
 *  - 解压：zip（自动兼容 GBK 文件名）、tar、tar.gz / tgz、gz、rar(RAR4/RAR5, junrar 8.1.2)
 *  - 压缩：zip
 */
public class ZipUtil {

    public interface Progress {
        void onProgress(String message, long done, long total);
    }

    /** 同步执行，返回 null 表示成功，否则为错误信息 */
    public static String extract(File archive, File destDir, Progress p) {
        String name = archive.getName().toLowerCase(Locale.ROOT);
        try {
            if (!destDir.exists() && !destDir.mkdirs()) {
                return "无法创建目标目录: " + destDir.getAbsolutePath();
            }
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                return unzip(archive, destDir, p);
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(archive))) {
                    return untar(in, destDir, p, archive.length(), null);
                }
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
                    return untar(in, destDir, p, archive.length(), null);
                }
            } else if (name.endsWith(".gz")) {
                return gunzip(archive, destDir, p);
            } else if (name.endsWith(".rar")) {
                return unrar(archive, destDir, p);
            } else if (name.endsWith(".7z")) {
                return un7z(archive, destDir, p, null);
            } else {
                return "暂不支持该格式解压（支持 zip / 7z / rar / tar / tar.gz / tgz / gz）";
            }
        } catch (Exception e) {
            String m = e.getMessage();
            return "解压失败: " + (m == null ? e.getClass().getSimpleName() : m);
        }
    }

    private static File safeChild(File base, String entryName) throws IOException {
        String n = entryName.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        if (n.isEmpty()) return null;
        File out = new File(base, n);
        String basePath = base.getCanonicalPath();
        String outPath = out.getCanonicalPath();
        if (!outPath.equals(basePath) && !outPath.startsWith(basePath + File.separator)) {
            return null; // zip-slip 防护
        }
        return out;
    }

    static class CountingInputStream extends BufferedInputStream {
        long count;

        CountingInputStream(InputStream in) {
            super(in, 64 * 1024);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int r = super.read(b, off, len);
            if (r > 0) count += r;
            return r;
        }

        @Override
        public int read() throws IOException {
            int r = super.read();
            if (r >= 0) count++;
            return r;
        }
    }

    private static String unzip(File archive, File destDir, Progress p) throws IOException {
        long total = Math.max(1, archive.length());
        Charset fallback = Charset.forName("GBK");
        CountingInputStream cis = new CountingInputStream(new FileInputStream(archive));
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(cis, fallback)) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            long lastReport = 0;
            while ((e = zis.getNextEntry()) != null) {
                String entryName = e.getName();
                File out = safeChild(destDir, entryName);
                if (out == null) {
                    zis.closeEntry();
                    continue;
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        int r;
                        while ((r = zis.read(buf)) > 0) {
                            os.write(buf, 0, r);
                        }
                    }
                    count++;
                }
                zis.closeEntry();
                if (p != null && System.currentTimeMillis() - lastReport > 80) {
                    lastReport = System.currentTimeMillis();
                    p.onProgress("正在解压 " + count + " 个文件…", cis.count, total);
                }
            }
            if (p != null) p.onProgress("解压完成", total, total);
        }
        return null;
    }

    private static String gunzip(File archive, File destDir, Progress p) throws IOException {
        String n = archive.getName();
        String outName = n.substring(0, n.length() - 3); // 去掉 .gz（大小写不敏感场景少见）
        if (n.toLowerCase(Locale.ROOT).endsWith(".gz")) outName = n.substring(0, n.length() - 3);
        if (outName.isEmpty()) outName = "out";
        File out = safeChild(destDir, outName);
        if (out == null) out = new File(destDir, "gunzip_out");
        long total = Math.max(1, archive.length());
        CountingInputStream cis = new CountingInputStream(new FileInputStream(archive));
        try (InputStream in = new GZIPInputStream(cis);
             OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
            byte[] buf = new byte[64 * 1024];
            int r;
            long last = 0;
            while ((r = in.read(buf)) > 0) {
                os.write(buf, 0, r);
                if (p != null && System.currentTimeMillis() - last > 80) {
                    last = System.currentTimeMillis();
                    p.onProgress("正在解压…", cis.count, total);
                }
            }
        }
        if (p != null) p.onProgress("解压完成", total, total);
        return null;
    }

    private static String unrar(File archive, File destDir, Progress p) {
        try {
            if (p != null) p.onProgress("正在解压 RAR…", -1, -1);
            com.github.junrar.Junrar.extract(archive, destDir);
            if (p != null) p.onProgress("解压完成", 1, 1);
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            return "RAR 解压失败: " + (m == null ? t.getClass().getSimpleName() : m) + "（如为加密压缩包暂不支持）";
        }
    }

    // ---------------- TAR ----------------

    private static String untar(InputStream in, File destDir, Progress p, long totalHint, Set<String> filter) throws IOException {
        byte[] header = new byte[512];
        byte[] buf = new byte[64 * 1024];
        String longName = null;
        long done = 0;
        int count = 0;
        long lastReport = 0;
        while (true) {
            if (!readFully(in, header, 512)) break;
            if (isEmptyBlock(header)) break;
            String name = decodeName(header, 0, 100);
            long size = getOctal(header, 124, 12);
            char type = (char) (header[156] & 0xff);
            String prefix = decodeName(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            if (longName != null) {
                name = longName;
                longName = null;
            }
            long padded = ((size + 511) / 512) * 512;
            if (type == 'L') { // GNU 长文件名
                byte[] ln = new byte[(int) size];
                readFully(in, ln, (int) size);
                longName = new String(ln, StandardCharsets.UTF_8).trim();
                skipFully(in, padded - size);
                done += 512 + padded;
                continue;
            }
            if (type == 'x' || type == 'g' || type == 'K') { // pax 等扩展头
                if (type == 'x') {
                    byte[] pd = new byte[(int) size];
                    readFully(in, pd, (int) size);
                    String pp = parsePaxPath(pd);
                    if (pp != null && !pp.isEmpty()) longName = pp;
                    skipFully(in, padded - size);
                } else {
                    skipFully(in, padded);
                }
                done += 512 + padded;
                continue;
            }
            if (type == '0' || type == 0 || type == '7') { // 普通文件
                File out = (filter != null && !wanted(name, filter)) ? null : safeChild(destDir, name);
                if (out != null) {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        long left = size;
                        while (left > 0) {
                            int want = (int) Math.min(buf.length, left);
                            int r = in.read(buf, 0, want);
                            if (r < 0) break;
                            os.write(buf, 0, r);
                            left -= r;
                            if (p != null && System.currentTimeMillis() - lastReport > 80) {
                                lastReport = System.currentTimeMillis();
                                p.onProgress("正在解压 " + count + " 个文件…", done, totalHint);
                            }
                        }
                    }
                    count++;
                } else {
                    skipFully(in, size);
                }
            } else if (type == '5') {
                if (filter == null || wanted(name, filter)) {
                    File out = safeChild(destDir, name);
                    if (out != null) out.mkdirs();
                }
                skipFully(in, size);
            } else {
                skipFully(in, size); // 链接等忽略
            }
            long padLeft = padded - size;
            if (padLeft > 0) skipFully(in, padLeft);
            done += 512 + padded;
            if (p != null && System.currentTimeMillis() - lastReport > 80) {
                lastReport = System.currentTimeMillis();
                p.onProgress("正在解压 " + count + " 个文件…", done, totalHint);
            }
        }
        if (p != null) p.onProgress("解压完成", totalHint, totalHint);
        return null;
    }

    private static boolean readFully(InputStream in, byte[] b, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int r = in.read(b, off, len - off);
            if (r < 0) return off > 0 && off == len;
            off += r;
        }
        return true;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        byte[] skip = new byte[64 * 1024];
        while (n > 0) {
            int r = in.read(skip, 0, (int) Math.min(skip.length, n));
            if (r < 0) break;
            n -= r;
        }
    }

    private static boolean isEmptyBlock(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }



    /** 解析 pax 扩展头（type 'x'）里的 path= 记录 */
    private static String parsePaxPath(byte[] data) {
        try {
            int pos = 0;
            while (pos < data.length) {
                int sp = pos;
                while (sp < data.length && data[sp] != ' ') sp++;
                if (sp >= data.length) break;
                int recLen;
                try {
                    recLen = Integer.parseInt(new String(data, pos, sp - pos, StandardCharsets.US_ASCII).trim());
                } catch (Exception e) {
                    break;
                }
                if (recLen <= 0 || pos + recLen > data.length) break;
                int bodyStart = sp + 1;
                int bodyEnd = pos + recLen;
                while (bodyEnd > bodyStart && (data[bodyEnd - 1] == '\n' || data[bodyEnd - 1] == 0)) bodyEnd--;
                String rec = new String(data, bodyStart, bodyEnd - bodyStart, StandardCharsets.UTF_8);
                if (rec.startsWith("path=")) return rec.substring(5);
                pos += recLen;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String decodeName(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        byte[] raw = java.util.Arrays.copyOfRange(b, off, end);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString().trim();
        } catch (Exception e) {
            try {
                return new String(raw, Charset.forName("GBK")).trim();
            } catch (Throwable t) {
                return new String(raw, StandardCharsets.UTF_8).trim();
            }
        }
    }

    private static String getString(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static long getOctal(byte[] b, int off, int len) {
        String s = getString(b, off, len);
        try {
            return s.isEmpty() ? 0 : Long.parseLong(s, 8);
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- 压缩 zip ----------------

    public static String zip(List<File> sources, File outZip, Progress p) {
        File tmp = new File(outZip.getAbsolutePath() + ".tmp");
        long total = 0;
        for (File f : sources) total += walkSize(f);
        if (total <= 0) total = 1;
        long[] written = {0};
        try {
            if (outZip.getParentFile() != null && !outZip.getParentFile().exists()) outZip.getParentFile().mkdirs();
            try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)), StandardCharsets.UTF_8)) {
                byte[] buf = new byte[64 * 1024];
                for (File f : sources) {
                    addToZip(zos, f, f.getName(), buf, p, written, total);
                }
            }
            if (outZip.exists()) outZip.delete();
            if (!tmp.renameTo(outZip)) {
                tmp.delete();
                return "无法写入目标文件";
            }
            if (p != null) p.onProgress("压缩完成", total, total);
            return null;
        } catch (Exception e) {
            tmp.delete();
            String m = e.getMessage();
            return "压缩失败: " + (m == null ? e.getClass().getSimpleName() : m);
        }
    }

    private static void addToZip(ZipOutputStream zos, File f, String entryName, byte[] buf, Progress p, long[] written, long total) throws IOException {
        if (f.isDirectory()) {
            if (!entryName.endsWith("/")) entryName = entryName + "/";
            zos.putNextEntry(new ZipEntry(entryName));
            zos.closeEntry();
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    addToZip(zos, c, entryName + c.getName(), buf, p, written, total);
                }
            }
        } else {
            zos.putNextEntry(new ZipEntry(entryName));
            long last = 0;
            try (InputStream in = new FileInputStream(f)) {
                int r;
                while ((r = in.read(buf)) > 0) {
                    zos.write(buf, 0, r);
                    written[0] += r;
                    if (p != null && System.currentTimeMillis() - last > 80) {
                        last = System.currentTimeMillis();
                        p.onProgress("正在压缩 " + entryName, written[0], total);
                    }
                }
            }
            zos.closeEntry();
            if (p != null) p.onProgress("正在压缩 " + entryName, written[0], total);
        }
    }

    public static long walkSize(File f) {
        if (f.isFile()) return f.length();
        long s = 0;
        File[] cs = f.listFiles();
        if (cs != null) for (File c : cs) s += walkSize(c);
        return s;
    }

    public static List<File> walkFiles(File root) {
        List<File> out = new ArrayList<>();
        if (root.isFile()) {
            out.add(root);
        } else {
            File[] cs = root.listFiles();
            if (cs != null) for (File c : cs) out.addAll(walkFiles(c));
        }
        return out;
    }

    // ==================== 压缩包预览（列出条目 / 按勾选解压） ====================

    /** 压缩包内一个条目（目录名以 / 结尾） */
    public static class EntryInfo {
        public String name;
        public boolean isDir;
        public long size;
    }

    /** 规范化条目名：统一 /、去掉开头的 / 与 ./ 段、去掉重复斜杠 */
    public static String normEntryName(String name) {
        if (name == null) return "";
        String n = name.replace('\\', '/');
        String[] parts = n.split("/");
        StringBuilder sb = new StringBuilder();
        for (String seg : parts) {
            if (seg.isEmpty() || ".".equals(seg)) continue;
            if ("..".equals(seg)) { // 去掉上一级
                int idx = sb.lastIndexOf("/");
                if (idx >= 0) sb.setLength(idx);
                else sb.setLength(0);
                continue;
            }
            if (sb.length() > 0) sb.append('/');
            sb.append(seg);
        }
        if (n.endsWith("/") && sb.length() > 0) sb.append('/');
        return sb.toString();
    }

    private static boolean wanted(String entryName, Set<String> selected) {
        String p = stripSlash(normEntryName(entryName));
        if (p.isEmpty()) return false;
        for (String sel : selected) {
            if (p.equals(sel) || p.startsWith(sel + "/")) return true;
        }
        return false;
    }

    private static String stripSlash(String n) {
        while (n.endsWith("/")) n = n.substring(0, n.length() - 1);
        return n;
    }

    private static String gzEntryName(File archive) {
        String n = archive.getName();
        if (n.toLowerCase(Locale.ROOT).endsWith(".gz")) n = n.substring(0, n.length() - 3);
        if (n.isEmpty()) n = "out";
        return n;
    }

    /** 列出压缩包内所有条目；返回 null 成功，否则错误信息 */
    public static String listEntries(File archive, List<EntryInfo> out) {
        out.clear();
        String name = archive.getName().toLowerCase(Locale.ROOT);
        try {
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                listZip(archive, out);
                return null;
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(archive))) {
                    listTar(in, out);
                }
                return null;
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
                    listTar(in, out);
                }
                return null;
            } else if (name.endsWith(".gz")) {
                EntryInfo e = new EntryInfo();
                e.name = gzEntryName(archive);
                e.isDir = false;
                e.size = -1;
                out.add(e);
                return null;
            } else if (name.endsWith(".rar")) {
                try (com.github.junrar.Archive arc = new com.github.junrar.Archive(archive)) {
                    for (com.github.junrar.rarfile.FileHeader fh : arc.getFileHeaders()) {
                        String fn = fh.getFileName();
                        if (fn == null) fn = "";
                        fn = normEntryName(fn);
                        if (fn.isEmpty()) continue;
                        EntryInfo e = new EntryInfo();
                        boolean dir = fh.isDirectory() || fn.endsWith("/");
                        if (dir) {
                            if (!fn.endsWith("/")) fn = fn + "/";
                            e.isDir = true;
                            e.size = 0;
                        } else {
                            e.isDir = false;
                            try {
                                e.size = fh.getFullUnpackSize();
                            } catch (Throwable t) {
                                e.size = -1;
                            }
                        }
                        e.name = fn;
                        out.add(e);
                    }
                }
                return null;
            } else if (name.endsWith(".7z")) {
                list7z(archive, out);
                return null;
            }
            return "暂不支持预览该格式（支持 zip / 7z / jar / tar / tar.gz / tgz / gz / rar）";
        } catch (Throwable t) {
            String m = t.getMessage();
            return "读取压缩包失败: " + (m == null ? t.getClass().getSimpleName() : m);
        }
    }

    private static void listZip(File archive, List<EntryInfo> out) throws IOException {
        ZipFile zf = null;
        try {
            try {
                zf = new ZipFile(archive, StandardCharsets.UTF_8);
                if (hasBadName(zf)) {
                    zf.close();
                    zf = new ZipFile(archive, Charset.forName("GBK"));
                }
            } catch (IllegalArgumentException badUtf8) {
                if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
                zf = new ZipFile(archive, Charset.forName("GBK"));
            }
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String n = normEntryName(ze.getName());
                if (n.isEmpty()) continue;
                EntryInfo e = new EntryInfo();
                boolean dir = ze.isDirectory() || n.endsWith("/");
                if (dir) {
                    if (!n.endsWith("/")) n = n + "/";
                    e.isDir = true;
                    e.size = 0;
                } else {
                    e.isDir = false;
                    e.size = ze.getSize();
                }
                e.name = n;
                out.add(e);
            }
        } finally {
            if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean hasBadName(ZipFile zf) {
        Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            String n = en.nextElement().getName();
            if (n != null && n.indexOf('\uFFFD') >= 0) return true;
        }
        return false;
    }

    private static void listTar(InputStream in, List<EntryInfo> out) throws IOException {
        byte[] header = new byte[512];
        String longName = null;
        while (true) {
            if (!readFully(in, header, 512)) break;
            if (isEmptyBlock(header)) break;
            String name = decodeName(header, 0, 100);
            long size = getOctal(header, 124, 12);
            char type = (char) (header[156] & 0xff);
            String prefix = decodeName(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            if (longName != null) {
                name = longName;
                longName = null;
            }
            long padded = ((size + 511) / 512) * 512;
            if (type == 'L') { // GNU 长文件名
                byte[] ln = new byte[(int) size];
                readFully(in, ln, (int) size);
                longName = new String(ln, StandardCharsets.UTF_8).trim();
                skipFully(in, padded - size);
                continue;
            }
            if (type == 'x' || type == 'g' || type == 'K') {
                if (type == 'x') {
                    byte[] pd = new byte[(int) size];
                    readFully(in, pd, (int) size);
                    String pp = parsePaxPath(pd);
                    if (pp != null && !pp.isEmpty()) longName = pp;
                    skipFully(in, padded - size);
                } else {
                    skipFully(in, padded);
                }
                continue;
            }
            if (type == '0' || type == 0 || type == '7' || type == '5') {
                String n = normEntryName(name);
                if (!n.isEmpty()) {
                    EntryInfo e = new EntryInfo();
                    boolean dir = type == '5' || n.endsWith("/");
                    if (dir) {
                        if (!n.endsWith("/")) n = n + "/";
                        e.isDir = true;
                        e.size = 0;
                    } else {
                        e.isDir = false;
                        e.size = size;
                    }
                    e.name = n;
                    out.add(e);
                }
                skipFully(in, padded);
            } else {
                skipFully(in, padded);
            }
        }
    }

    /** 只解压选中的条目（选中的目录会连同其下所有内容一起解压）；selected 为不带结尾 / 的规范化路径 */
    public static String extractSelected(File archive, File destDir, Set<String> selected, Progress p) {
        String name = archive.getName().toLowerCase(Locale.ROOT);
        try {
            if (selected == null || selected.isEmpty()) return "没有勾选要解压的内容";
            if (!destDir.exists() && !destDir.mkdirs()) {
                return "无法创建目标目录: " + destDir.getAbsolutePath();
            }
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                return unzipSelected(archive, destDir, selected, p);
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(archive))) {
                    return untar(in, destDir, p, archive.length(), selected);
                }
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
                    return untar(in, destDir, p, archive.length(), selected);
                }
            } else if (name.endsWith(".gz")) {
                if (!wanted(gzEntryName(archive), selected)) return "勾选项不在压缩包内";
                return gunzip(archive, destDir, p);
            } else if (name.endsWith(".rar")) {
                return unrarSelected(archive, destDir, selected, p);
            } else if (name.endsWith(".7z")) {
                return un7z(archive, destDir, p, selected);
            }
            return "暂不支持该格式解压（支持 zip / 7z / rar / tar / tar.gz / tgz / gz）";
        } catch (Throwable t) {
            String m = t.getMessage();
            return "解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
        }
    }

    private static String unzipSelected(File archive, File destDir, Set<String> selected, Progress p) throws IOException {
        long total = Math.max(1, archive.length());
        Charset fallback = Charset.forName("GBK");
        CountingInputStream cis = new CountingInputStream(new FileInputStream(archive));
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(cis, fallback)) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            long lastReport = 0;
            while ((e = zis.getNextEntry()) != null) {
                String entryName = e.getName();
                if (!wanted(entryName, selected)) {
                    zis.closeEntry();
                    continue;
                }
                File out = safeChild(destDir, normEntryName(entryName));
                if (out == null) {
                    zis.closeEntry();
                    continue;
                }
                if (e.isDirectory() || normEntryName(entryName).endsWith("/")) {
                    out.mkdirs();
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        int r;
                        while ((r = zis.read(buf)) > 0) os.write(buf, 0, r);
                    }
                    count++;
                }
                zis.closeEntry();
                if (p != null && System.currentTimeMillis() - lastReport > 80) {
                    lastReport = System.currentTimeMillis();
                    p.onProgress("正在解压 " + count + " 个文件…", cis.count, total);
                }
            }
            if (p != null) p.onProgress("解压完成", total, total);
        }
        return null;
    }

    private static String unrarSelected(File archive, File destDir, Set<String> selected, Progress p) {
        try {
            if (p != null) p.onProgress("正在解压 RAR…", -1, -1);
            try (com.github.junrar.Archive arc = new com.github.junrar.Archive(archive)) {
                byte[] buf = new byte[64 * 1024];
                int count = 0;
                for (com.github.junrar.rarfile.FileHeader fh : arc.getFileHeaders()) {
                    String fn = fh.getFileName();
                    if (fn == null) fn = "";
                    if (!wanted(fn, selected)) continue;
                    File out = safeChild(destDir, normEntryName(fn));
                    if (out == null) continue;
                    if (fh.isDirectory() || normEntryName(fn).endsWith("/")) {
                        out.mkdirs();
                    } else {
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                            arc.extractFile(fh, os);
                        }
                        count++;
                    }
                }
                if (p != null) p.onProgress("解压完成", 1, 1);
            }
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            return "RAR 解压失败: " + (m == null ? t.getClass().getSimpleName() : m) + "（如为加密压缩包暂不支持）";
        }
    }

    // ==================== 7z（Apache Commons Compress / 7-Zip 兼容引擎） ====================

    private static String friendly7zError(Throwable t) {
        String m = t == null ? null : t.getMessage();
        String low = m == null ? "" : m.toLowerCase(Locale.ROOT);
        if (low.contains("password") || low.contains("encrypt") || low.contains("crypt")) {
            return "该 7z 压缩包已加密（需要密码），暂不支持带密码的 7z，请先用电脑解压或去除密码";
        }
        if (low.contains("lzma") || low.contains("codec") || low.contains("unsupport")) {
            return "7z 使用了暂不支持的压缩算法: " + (m == null ? t.getClass().getSimpleName() : m);
        }
        return "7z 解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
    }

    private static void list7z(File archive, List<EntryInfo> out) throws IOException {
        try (SevenZFile sz = new SevenZFile(archive)) {
            for (SevenZArchiveEntry e : sz.getEntries()) {
                String n = normEntryName(e.getName());
                if (n.isEmpty()) continue;
                EntryInfo ei = new EntryInfo();
                boolean dir = e.isDirectory() || n.endsWith("/");
                if (dir) {
                    if (!n.endsWith("/")) n = n + "/";
                    ei.isDir = true;
                    ei.size = 0;
                } else {
                    ei.isDir = false;
                    ei.size = e.getSize() >= 0 ? e.getSize() : -1;
                }
                ei.name = n;
                out.add(ei);
            }
        }
    }

    private static String un7z(File archive, File destDir, Progress p, Set<String> filter) {
        try {
            if (p != null) p.onProgress("正在解压 7z…", -1, -1);
            long total = Math.max(1, archive.length());
            long[] written = {0};
            int count = 0;
            long lastReport = 0;
            try (SevenZFile sz = new SevenZFile(archive)) {
                SevenZArchiveEntry e;
                byte[] buf = new byte[64 * 1024];
                long lastPost = 0;
                while ((e = sz.getNextEntry()) != null) {
                    String raw = e.getName();
                    String norm = normEntryName(raw);
                    if (norm.isEmpty()) continue;
                    if (filter != null && !wanted(raw, filter)) continue;
                    File out = safeChild(destDir, norm);
                    if (out == null) continue;
                    if (e.isDirectory() || norm.endsWith("/")) {
                        out.mkdirs();
                    } else {
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                            int r;
                            while ((r = sz.read(buf)) > 0) {
                                os.write(buf, 0, r);
                                written[0] += r;
                                if (p != null && System.currentTimeMillis() - lastPost > 100) {
                                    lastPost = System.currentTimeMillis();
                                    p.onProgress("正在解压 " + count + " 个文件…", Math.min(total, written[0]), total);
                                }
                            }
                        }
                        count++;
                    }
                }
            }
            if (p != null) p.onProgress("解压完成", total, total);
            return null;
        } catch (Throwable t) {
            return friendly7zError(t);
        }
    }

    // ==================== 读取压缩包内单个文件（应用内预览图片/文档用） ====================

    public static byte[] readEntryBytes(File archive, String entryPath, int maxBytes) throws IOException {
        String target = stripSlash(normEntryName(entryPath));
        String name = archive.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip") || name.endsWith(".jar")) {
            ZipFile zf = null;
            try {
                try {
                    zf = new ZipFile(archive, StandardCharsets.UTF_8);
                    if (hasBadName(zf)) {
                        zf.close();
                        zf = new ZipFile(archive, Charset.forName("GBK"));
                    }
                } catch (IllegalArgumentException badUtf8) {
                    if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
                    zf = new ZipFile(archive, Charset.forName("GBK"));
                }
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    if (stripSlash(normEntryName(ze.getName())).equals(target)) {
                        return readLimited(zf.getInputStream(ze), maxBytes);
                    }
                }
            } finally {
                if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
            }
            throw new IOException("压缩包内找不到该文件");
        }
        if (name.endsWith(".7z")) {
            try (SevenZFile sz = new SevenZFile(archive)) {
                SevenZArchiveEntry e;
                while ((e = sz.getNextEntry()) != null) {
                    if (e.isDirectory()) continue;
                    if (stripSlash(normEntryName(e.getName())).equals(target)) {
                        byte[] buf = new byte[64 * 1024];
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        int r;
                        while ((r = sz.read(buf)) > 0) {
                            if (bos.size() + r > maxBytes) throw new IOException("文件过大，暂不支持应用内预览");
                            bos.write(buf, 0, r);
                        }
                        return bos.toByteArray();
                    }
                }
            }
            throw new IOException("压缩包内找不到该文件");
        }
        if (name.endsWith(".rar")) {
            try (com.github.junrar.Archive arc = new com.github.junrar.Archive(archive)) {
                for (com.github.junrar.rarfile.FileHeader fh : arc.getFileHeaders()) {
                    String fn = fh.getFileName();
                    if (fn == null || fh.isDirectory()) continue;
                    if (stripSlash(normEntryName(fn)).equals(target)) {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        arc.extractFile(fh, bos);
                        if (bos.size() > maxBytes) throw new IOException("文件过大，暂不支持应用内预览");
                        return bos.toByteArray();
                    }
                }
            } catch (IOException ioe) {
                throw ioe;
            } catch (Throwable t) {
                throw new IOException("RAR 读取失败: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
            }
            throw new IOException("压缩包内找不到该文件");
        }
        if (name.endsWith(".gz")) {
            String gzName = stripSlash(normEntryName(gzEntryName(archive)));
            if (!gzName.equals(target)) throw new IOException("压缩包内找不到该文件");
            try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
                return readLimited(in, maxBytes);
            }
        }
        if (name.endsWith(".tar") || name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
            InputStream raw = new BufferedInputStream(new FileInputStream(archive));
            InputStream in = (name.endsWith(".tar.gz") || name.endsWith(".tgz")) ? new GZIPInputStream(raw) : raw;
            try {
                return readTarEntryBytes(in, target, maxBytes);
            } finally {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
        throw new IOException("暂不支持读取该格式内部文件");
    }

    private static byte[] readTarEntryBytes(InputStream in, String target, int maxBytes) throws IOException {
        byte[] header = new byte[512];
        String longName = null;
        while (true) {
            if (!readFully(in, header, 512)) break;
            if (isEmptyBlock(header)) break;
            String name = decodeName(header, 0, 100);
            long size = getOctal(header, 124, 12);
            char type = (char) (header[156] & 0xff);
            String prefix = decodeName(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            if (longName != null) { name = longName; longName = null; }
            long padded = ((size + 511) / 512) * 512;
            if (type == 'L') {
                byte[] ln = new byte[(int) size];
                readFully(in, ln, (int) size);
                longName = new String(ln, StandardCharsets.UTF_8).trim();
                skipFully(in, padded - size);
                continue;
            }
            if (type == 'x' || type == 'g' || type == 'K') {
                if (type == 'x') {
                    byte[] pd = new byte[(int) size];
                    readFully(in, pd, (int) size);
                    String pp = parsePaxPath(pd);
                    if (pp != null && !pp.isEmpty()) longName = pp;
                    skipFully(in, padded - size);
                } else {
                    skipFully(in, padded);
                }
                continue;
            }
            if ((type == '0' || type == 0 || type == '7') && stripSlash(normEntryName(name)).equals(target)) {
                if (size > maxBytes) throw new IOException("文件过大，暂不支持应用内预览");
                byte[] data = new byte[(int) size];
                if (!readFully(in, data, (int) size)) throw new IOException("读取压缩包内容失败");
                return data;
            }
            skipFully(in, padded);
        }
        throw new IOException("压缩包内找不到该文件");
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws IOException {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                if (bos.size() + r > maxBytes) throw new IOException("文件过大，暂不支持应用内预览");
                bos.write(buf, 0, r);
            }
            return bos.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }
}
