package com.cxfile.manager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.zip.ZipFile;
import java.util.Enumeration;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZMethod;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.AesVersion;
import net.lingala.zip4j.model.enums.CompressionLevel;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;

/**
 * 纯 Java 解压/压缩工具：
 *  - 解压：zip（自动兼容 GBK 文件名，支持 ZipCrypto / AES 密码）、tar、tar.gz / tgz、gz、rar(RAR4/RAR5, junrar 8.1.2)、7z
 *  - 压缩：zip（可选 AES-256 密码 / 分卷）、7z（可选 AES-256 密码 / 分卷）、tar、tar.gz（可选分卷）
 */
public class ZipUtil {

    private static volatile File splitTempDir;
    private static final LinkedHashMap<String, File> SPLIT_CACHE = new LinkedHashMap<String, File>(4, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, File> eldest) {
            if (size() > 2) {
                File f = eldest.getValue();
                if (f != null) try { f.delete(); } catch (Throwable ignored) {}
                return true;
            }
            return false;
        }
    };

    private static final Map<String, String> PASSWORD_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** 记住某个压缩包本次会话中已验证的密码（分卷合并后也能复用） */
    public static void rememberPassword(File archive, String password) {
        try {
            if (archive == null || password == null || password.isEmpty()) return;
            PASSWORD_CACHE.put(archive.getAbsolutePath(), password);
        } catch (Throwable ignored) {
        }
    }

    public static String cachedPassword(File archive) {
        try {
            return archive == null ? null : PASSWORD_CACHE.get(archive.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 从密码本删除或修改密码后，立刻清掉本次会话缓存，避免旧密码继续自动解压 */
    public static void forgetPassword(String password) {
        if (password == null || password.isEmpty()) return;
        try {
            java.util.Iterator<Map.Entry<String, String>> it = PASSWORD_CACHE.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, String> e = it.next();
                if (password.equals(e.getValue())) it.remove();
            }
        } catch (Throwable ignored) {
        }
    }

    private static volatile List<String> SAVED_PASSWORDS = new ArrayList<>();

    /** 密码本：设置后解压/预览加密包会自动尝试这些密码，命中后本次会话直接记住 */
    public static void setSavedPasswords(List<String> list) {
        List<String> copy = new ArrayList<>();
        if (list != null) {
            for (String p : list) {
                if (p != null && !p.isEmpty() && !copy.contains(p)) copy.add(p);
            }
        }
        SAVED_PASSWORDS = copy;
    }

    private static List<String> candidatePasswords(File keyArchive, String explicit) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (explicit != null && !explicit.isEmpty()) set.add(explicit);
        String cached = cachedPassword(keyArchive);
        if (cached != null && !cached.isEmpty()) set.add(cached);
        for (String p : SAVED_PASSWORDS) if (p != null && !p.isEmpty()) set.add(p);
        return new ArrayList<>(set);
    }

    public static boolean isPasswordError(String err) {
        if (err == null) return false;
        String low = err.toLowerCase(Locale.ROOT);
        // 只把明确需要密码/密码错误的提示当作密码问题；损坏说明里提到“密码”二字不算
        return err.contains("_PASSWORD_REQUIRED") || err.startsWith("密码错误") || low.contains("password") || low.contains("encrypted") || low.contains("encrypt");
    }

    public static void setTempDir(File dir) {
        splitTempDir = dir;
        if (dir != null && dir.isDirectory()) {
            try {
                File[] fs = dir.listFiles();
                if (fs != null) {
                    long old = System.currentTimeMillis() - 24L * 3600 * 1000;
                    for (File f : fs) {
                        String n = f.getName();
                        if (n.startsWith("split_") && f.lastModified() < old) f.delete();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public interface Progress {
        void onProgress(String message, long done, long total);
    }

    private static final class ResolvedArchive {
        File file;
        String logicalName;
        String splitNote = "";
    }

    private static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        }
        return true;
    }

    private static int compareNumeric(String a, String b) {
        String x = a, y = b;
        while (x.length() > 1 && x.charAt(0) == '0') x = x.substring(1);
        while (y.length() > 1 && y.charAt(0) == '0') y = y.substring(1);
        if (x.length() != y.length()) return x.length() - y.length();
        return x.compareTo(y);
    }

    /** 解析分卷序号：兼容 .001 以及被插入干扰词的 .0删掉01 / .001删掉 / .0干扰02 等写法；普通二级扩展名 .001.txt 不算分卷 */
    private static String parseVolumeDigits(String tail) {
        if (tail == null || tail.isEmpty()) return "";
        if (isDigits(tail)) return tail;
        if (tail.charAt(0) < '0' || tail.charAt(0) > '9') return "";
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
            else if (c > 127) continue; // 允许中文等干扰字符夹在数字之间
            else return ""; // ASCII 字母/点/符号说明不是分卷编号
        }
        return digits.toString();
    }

    private static String digitsSuffix(File f, String baseName) {
        String fn = f.getName();
        if (fn.length() <= baseName.length() + 1) return "";
        return parseVolumeDigits(fn.substring(baseName.length() + 1));
    }

    private static List<File> collectNumberedParts(File parent, final String baseName) {
        File[] sib = parent.listFiles();
        if (sib == null) return new ArrayList<>();
        String prefixLow = (baseName + ".").toLowerCase(Locale.ROOT);
        List<File> parts = new ArrayList<>();
        Map<String, File> byNumber = new LinkedHashMap<>();
        for (File f : sib) {
            if (f == null || !f.isFile()) continue;
            String fn = f.getName();
            if (fn.length() <= prefixLow.length()) continue;
            if (!fn.toLowerCase(Locale.ROOT).startsWith(prefixLow)) continue;
            String tail = fn.substring(prefixLow.length());
            String digits = parseVolumeDigits(tail);
            if (digits.isEmpty()) continue;
            // 同一个序号如果同时存在干净名和带干扰词的副本，优先取干净名，避免重复合并
            String key = digits.replaceFirst("^0+(?!$)", "");
            File prev = byNumber.get(key);
            if (prev == null || (isDigits(prev.getName().substring(prefixLow.length())) && !isDigits(tail))) {
                byNumber.put(key, f);
            }
        }
        parts.addAll(byNumber.values());
        Collections.sort(parts, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return compareNumeric(digitsSuffix(a, baseName), digitsSuffix(b, baseName));
            }
        });
        return parts;
    }

    private static List<File> collectClassicZipParts(File archive) {
        String name = archive.getName();
        String low = name.toLowerCase(Locale.ROOT);
        File parent = archive.getParentFile();
        if (parent == null) return null;
        String base;
        if (low.endsWith(".zip")) {
            base = name.substring(0, name.length() - 4);
        } else {
            int z = low.lastIndexOf(".z");
            if (z < 0) return null;
            String tail = low.substring(z + 2);
            if (tail.length() < 2 || !isDigits(tail)) return null;
            base = name.substring(0, z);
        }
        File[] sib = parent.listFiles();
        if (sib == null) return null;
        String baseLow = base.toLowerCase(Locale.ROOT) + ".";
        List<File> zs = new ArrayList<>();
        File finalZip = null;
        for (File f : sib) {
            if (f == null || !f.isFile()) continue;
            String fn = f.getName();
            String fl = fn.toLowerCase(Locale.ROOT);
            if (!fl.startsWith(baseLow)) continue;
            String rest = fl.substring(baseLow.length());
            if (rest.equals("zip")) {
                finalZip = f;
            } else if (rest.length() >= 3 && rest.charAt(0) == 'z' && isDigits(rest.substring(1))) {
                zs.add(f);
            }
        }
        if (zs.isEmpty()) return null;
        Collections.sort(zs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                String na = a.getName(), nb = b.getName();
                String sa = na.substring(na.toLowerCase(Locale.ROOT).lastIndexOf(".z") + 2);
                String sb = nb.substring(nb.toLowerCase(Locale.ROOT).lastIndexOf(".z") + 2);
                return compareNumeric(sa, sb);
            }
        });
        if (finalZip != null) zs.add(finalZip);
        return zs;
    }

    private static File combineParts(List<File> parts, String suffix, Progress p) throws IOException {
        long total = 0;
        StringBuilder kb = new StringBuilder();
        for (File f : parts) {
            long len = f.length();
            total += len;
            kb.append(f.getAbsolutePath()).append('|').append(len).append('|').append(f.lastModified()).append('#');
        }
        String key = kb.toString();
        synchronized (SPLIT_CACHE) {
            File cached = SPLIT_CACHE.get(key);
            if (cached != null && cached.exists() && cached.length() == total) return cached;
        }
        File dir = splitTempDir;
        if (dir == null || !dir.isDirectory()) dir = parts.get(0).getParentFile();
        if (dir == null || !dir.isDirectory()) throw new IOException("无法创建合并分卷的临时目录");
        File tmp = File.createTempFile("split_", suffix, dir);
        boolean ok = false;
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(tmp))) {
            byte[] buf = new byte[64 * 1024];
            long done = 0, last = 0;
            for (File f : parts) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        os.write(buf, 0, r);
                        done += r;
                        if (p != null && System.currentTimeMillis() - last > 120) {
                            last = System.currentTimeMillis();
                            p.onProgress("正在合并分卷…", done, total);
                        }
                    }
                }
            }
            ok = true;
        } finally {
            if (!ok) try { tmp.delete(); } catch (Throwable ignored) {}
        }
        synchronized (SPLIT_CACHE) {
            SPLIT_CACHE.put(key, tmp);
        }
        return tmp;
    }

    private static String summarizeParts(List<File> parts) {
        StringBuilder sb = new StringBuilder();
        int show = Math.min(parts.size(), 6);
        for (int i = 0; i < show; i++) {
            if (i > 0) sb.append("、");
            sb.append(parts.get(i).getName());
        }
        if (parts.size() > show) sb.append(" …共 " + parts.size() + " 卷");
        return sb.toString();
    }

    private static String describeParts(List<File> parts, String baseName) {
        if (parts.size() <= 1) {
            String fn = parts.isEmpty() ? "" : parts.get(0).getName();
            return "当前只找到 1 个分卷：" + fn + "。如果原压缩包是多卷（.001、.002…），请确认其余分卷也在同一目录且前缀一致。";
        }
        // 检查序号是否连续
        List<Integer> nums = new ArrayList<>();
        for (File f : parts) {
            String d = digitsSuffix(f, baseName);
            try { nums.add(Integer.parseInt(d)); } catch (Throwable ignored) { nums.add(-1); }
        }
        int gaps = 0;
        for (int i = 1; i < nums.size(); i++) {
            int a = nums.get(i - 1), b = nums.get(i);
            if (a >= 0 && b >= 0 && b != a + 1) gaps++;
        }
        String note = "已按序号合并 " + parts.size() + " 个分卷：" + summarizeParts(parts);
        if (gaps > 0) note += "（注意：分卷序号不连续，可能缺少某些卷）";
        return note;
    }

    /** 将分卷压缩包解析为可直接读取的单文件（7z/zip 数字分卷会按序合并到缓存临时文件，rar 分卷自动定位第一卷） */
    private static ResolvedArchive resolveArchive(File archive, Progress p) throws IOException {
        ResolvedArchive r = new ResolvedArchive();
        r.file = archive;
        r.logicalName = archive.getName();
        String name = archive.getName();
        String low = name.toLowerCase(Locale.ROOT);
        File parent = archive.getParentFile();
        // RAR 新式分卷 .part01.rar：从第一分卷开始交给 junrar 自动接续
        if (low.endsWith(".rar")) {
            int pi = low.lastIndexOf(".part");
            if (pi >= 0) {
                String num = name.substring(pi + 5, name.length() - 4);
                if (isDigits(num) && parent != null) {
                    String prefixLow = name.substring(0, pi + 5).toLowerCase(Locale.ROOT);
                    File first = null;
                    int best = Integer.MAX_VALUE;
                    File[] sib = parent.listFiles();
                    if (sib != null) {
                        for (File f : sib) {
                            if (f == null || !f.isFile()) continue;
                            String fl = f.getName().toLowerCase(Locale.ROOT);
                            if (!fl.startsWith(prefixLow) || !fl.endsWith(".rar")) continue;
                            String pn = fl.substring(prefixLow.length(), fl.length() - 4);
                            if (!isDigits(pn)) continue;
                            try {
                                int v = Integer.parseInt(pn);
                                if (v < best) {
                                    best = v;
                                    first = f;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    if (first != null) {
                        r.file = first;
                        r.logicalName = first.getName();
                    }
                }
            }
            return r;
        }
        // RAR 旧式分卷 .r00/.r01 → 找到同名 .rar 第一卷
        if (low.length() >= 4 && low.charAt(low.length() - 4) == '.' && low.charAt(low.length() - 3) == 'r'
                && low.charAt(low.length() - 2) >= '0' && low.charAt(low.length() - 2) <= '9'
                && low.charAt(low.length() - 1) >= '0' && low.charAt(low.length() - 1) <= '9'
                && parent != null) {
            File first = new File(parent, name.substring(0, name.length() - 3) + "rar");
            if (first.exists()) {
                r.file = first;
                r.logicalName = first.getName();
                return r;
            }
        }
        // 7z / zip / rar / tar / tar.gz / tgz 的数字分卷：xxx.7z.001、xxx.zip.001 等，也兼容分卷名里仍带干扰词的情况
        String[] volExts = {".tar.gz", ".tar", ".tgz", ".7z", ".zip", ".rar"};
        String lowerName = name.toLowerCase(Locale.ROOT);
        for (String ve : volExts) {
            int idx = lowerName.lastIndexOf(ve + ".");
            if (idx <= 0 || idx + ve.length() + 1 >= name.length()) continue;
            String tail = name.substring(idx + ve.length() + 1);
            String digits = parseVolumeDigits(tail);
            if (digits.isEmpty()) continue;
            String baseName = name.substring(0, idx + ve.length());
            if (parent != null) {
                List<File> parts = collectNumberedParts(parent, baseName);
                if (!parts.isEmpty()) {
                    r.file = combineParts(parts, ve, p);
                    r.logicalName = baseName;
                    r.splitNote = describeParts(parts, baseName);
                    return r;
                }
            }
        }
        // 经典 ZIP 分卷：.z01 + .z02 + ... + .zip
        List<File> zp = collectClassicZipParts(archive);
        if (zp != null && !zp.isEmpty()) {
            String base;
            if (low.endsWith(".zip")) base = name.substring(0, name.length() - 4);
            else {
                int zi = low.lastIndexOf(".z");
                base = zi >= 0 ? name.substring(0, zi) : name;
            }
            r.file = combineParts(zp, ".zip", p);
            r.logicalName = base + ".zip";
            r.splitNote = "已合并 " + zp.size() + " 个分卷：" + summarizeParts(zp);
            return r;
        }
        return r;
    }

    /** 同步执行，返回 null 表示成功，否则为错误信息 */
    public static String extract(File archive, File destDir, Progress p) {
        return extract(archive, destDir, p, null);
    }

    /** 带密码的解压（zip / 7z / RAR）：password 为空时与无密码版本一致 */
    public static String extract(File archive, File destDir, Progress p, String password) {
        if ((password == null || password.isEmpty())) password = cachedPassword(archive);
        try {
            if (p != null) p.onProgress("正在准备解压…", 0, 1);
            if (!destDir.exists() && !destDir.mkdirs()) {
                return "无法创建目标目录: " + destDir.getAbsolutePath();
            }
            ResolvedArchive ra = resolveArchive(archive, p);
            File src = ra.file;
            String name = ra.logicalName.toLowerCase(Locale.ROOT);
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                String err = unzip(src, destDir, p, password, archive);
                if (err != null && !ra.splitNote.isEmpty()) err = err + "\n" + ra.splitNote;
                return err;
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(src))) {
                    return untar(in, destDir, p, src.length(), null);
                }
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(src)))) {
                    return untar(in, destDir, p, src.length(), null);
                }
            } else if (name.endsWith(".gz")) {
                return gunzip(src, destDir, p);
            } else if (name.endsWith(".rar")) {
                return unrar(src, destDir, p, password);
            } else if (name.endsWith(".7z")) {
                String err = un7z(src, destDir, p, null, password, archive);
                if (err != null && !ra.splitNote.isEmpty()) err = err + "\n" + ra.splitNote;
                return err;
            } else {
                return "暂不支持该格式解压（支持 zip / 7z / rar / tar / tar.gz / tgz / gz 及分卷压缩包）";
            }
        } catch (Exception e) {
            String m = e.getMessage();
            if (m != null && (m.startsWith("密码错误") || m.contains("_PASSWORD_REQUIRED"))) return m;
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

    private static boolean zip4jEncrypted(File archive) {
        if (archive == null || !archive.isFile()) return false;
        try (net.lingala.zip4j.ZipFile zf = new net.lingala.zip4j.ZipFile(archive)) {
            return zf.isValidZipFile() && zf.isEncrypted();
        } catch (Throwable t) {
            return false;
        }
    }

    private static List<FileHeader> zip4jHeaders(File archive) throws IOException {
        try (net.lingala.zip4j.ZipFile zf = new net.lingala.zip4j.ZipFile(archive)) {
            zf.setCharset(StandardCharsets.UTF_8);
            return zf.getFileHeaders();
        } catch (Throwable t) {
            String m = t.getMessage();
            throw new IOException(m == null ? t.getClass().getSimpleName() : m, t);
        }
    }

    private static boolean zip4jPasswordOk(File archive, List<FileHeader> headers, String password) {
        if (password == null || password.isEmpty()) return false;
        try (net.lingala.zip4j.ZipFile zf = new net.lingala.zip4j.ZipFile(archive, password.toCharArray())) {
            zf.setCharset(StandardCharsets.UTF_8);
            FileHeader target = null;
            long best = Long.MAX_VALUE;
            for (FileHeader h : headers) {
                if (h == null || !h.isEncrypted() || h.isDirectory()) continue;
                long sz = h.getUncompressedSize();
                if (sz >= 0 && sz < best) {
                    best = sz;
                    target = h;
                }
            }
            if (target == null) {
                for (FileHeader h : headers) {
                    if (h != null && h.isEncrypted()) {
                        target = h;
                        break;
                    }
                }
            }
            if (target == null) return true;
            try (InputStream in = zf.getInputStream(target)) {
                byte[] probe = new byte[32];
                in.read(probe);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String resolveZipPassword(File archive, List<FileHeader> headers, File keyArchive, String explicit) throws IOException {
        File key = keyArchive != null ? keyArchive : archive;
        List<String> candidates = candidatePasswords(key, explicit);
        for (String pwd : candidates) {
            if (zip4jPasswordOk(archive, headers, pwd)) {
                rememberPassword(key, pwd);
                return pwd;
            }
        }
        if (!candidates.isEmpty()) throw new IOException("密码错误：输入的密码无法解密该 ZIP 压缩包，请重新输入");
        throw new IOException("ZIP_PASSWORD_REQUIRED: 该 ZIP 压缩包已加密，请输入解压密码");
    }

    private static void listZipEncrypted(File archive, List<EntryInfo> out, File keyArchive) throws IOException {
        List<FileHeader> headers = zip4jHeaders(archive);
        resolveZipPassword(archive, headers, keyArchive, null);
        for (FileHeader h : headers) {
            if (h == null) continue;
            String n = normEntryName(h.getFileName());
            if (n.isEmpty()) continue;
            EntryInfo e = new EntryInfo();
            boolean dir = h.isDirectory() || n.endsWith("/");
            if (dir) {
                if (!n.endsWith("/")) n = n + "/";
                e.isDir = true;
                e.size = 0;
            } else {
                e.isDir = false;
                e.size = h.getUncompressedSize();
            }
            e.name = n;
            out.add(e);
        }
    }

    private static String unzipZip4j(File archive, File destDir, Progress p, Set<String> selected, String password, File keyArchive) throws IOException {
        List<FileHeader> headers = zip4jHeaders(archive);
        String pwd = resolveZipPassword(archive, headers, keyArchive, password);
        net.lingala.zip4j.ZipFile zf = new net.lingala.zip4j.ZipFile(archive, pwd.toCharArray());
        try {
            zf.setCharset(StandardCharsets.UTF_8);
            long total = 0;
            for (FileHeader h : headers) {
                if (h == null || h.isDirectory()) continue;
                String raw = h.getFileName();
                if (selected != null && !wanted(raw, selected)) continue;
                if (h.getUncompressedSize() > 0) total += h.getUncompressedSize();
            }
            if (total <= 0) total = Math.max(1, archive.length());
            long[] written = {0};
            int count = 0;
            long lastReport = 0;
            for (FileHeader h : headers) {
                if (h == null) continue;
                String rawName = h.getFileName();
                if (rawName == null || rawName.isEmpty()) continue;
                if (selected != null && !wanted(rawName, selected)) continue;
                String norm = normEntryName(rawName);
                if (norm.isEmpty()) continue;
                File out = safeChild(destDir, norm);
                if (out == null) continue;
                if (h.isDirectory() || norm.endsWith("/")) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (InputStream in = zf.getInputStream(h);
                     OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        os.write(buf, 0, r);
                        written[0] += r;
                        if (p != null && System.currentTimeMillis() - lastReport > 80) {
                            lastReport = System.currentTimeMillis();
                            p.onProgress("正在解压第 " + (count + 1) + " 个文件…", Math.min(total, written[0]), total);
                        }
                    }
                }
                count++;
                if (p != null) {
                    lastReport = System.currentTimeMillis();
                    p.onProgress("正在解压第 " + count + " 个文件…", Math.min(total, written[0]), total);
                }
            }
            if (p != null) p.onProgress("解压完成", 1, 1);
            return null;
        } catch (Throwable t) {
            String low = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (low.contains("wrong password") || low.contains("password") || low.contains("encrypt")) {
                return "密码错误：输入的密码无法解密该 ZIP 压缩包，请重新输入";
            }
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage(), t);
        } finally {
            try { zf.close(); } catch (Throwable ignored) {}
        }
    }

    private static String unzip(File archive, File destDir, Progress p, String password, File keyArchive) throws IOException {
        if (zip4jEncrypted(archive)) return unzipZip4j(archive, destDir, p, null, password, keyArchive);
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

    private static String unrar(File archive, File destDir, Progress p, String password) {
        try {
            if (p != null) p.onProgress("正在解压 RAR…", -1, -1);
            boolean hasPwd = password != null && !password.isEmpty();
            com.github.junrar.Archive arc = hasPwd
                    ? new com.github.junrar.Archive(archive, password)
                    : new com.github.junrar.Archive(archive);
            try {
                int count = 0;
                for (com.github.junrar.rarfile.FileHeader fh : arc.getFileHeaders()) {
                    String fn = fh.getFileName();
                    if (fn == null) fn = "";
                    String norm = normEntryName(fn);
                    if (norm.isEmpty()) continue;
                    File out = safeChild(destDir, norm);
                    if (out == null) continue;
                    if (fh.isDirectory() || norm.endsWith("/")) {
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
            } finally {
                try { arc.close(); } catch (Throwable ignored) {}
            }
            return null;
        } catch (Throwable t) {
            String m = t.getMessage();
            String low = m == null ? "" : m.toLowerCase(Locale.ROOT);
            if (low.contains("password") || low.contains("encrypt") || low.contains("crypt") || low.contains("密码")) {
                return "RAR_PASSWORD_REQUIRED: 该 RAR 压缩包已加密，请输入解压密码";
            }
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

    // ---------------- 压缩 zip / 7z / tar / tar.gz（支持密码与分卷） ----------------

    public static String zip(List<File> sources, File outZip, Progress p) {
        return compress(sources, outZip, "zip", null, 0, p);
    }

    /**
     * 创建压缩包。
     * format: zip / 7z / tar / tar.gz；password 为空表示不加密（ZIP 与 7Z 使用 AES-256 加密）；
     * splitBytes > 0 时按该字节数切成 .001、.002… 分卷。返回 null 表示成功，否则为中文错误信息。
     */
    public static String compress(List<File> sources, File outArchive, String format, String password, long splitBytes, Progress p) {
        if (sources == null || sources.isEmpty()) return "没有要压缩的文件";
        String fmt = format == null ? "zip" : format.toLowerCase(Locale.ROOT);
        if ("tgz".equals(fmt)) fmt = "tar.gz";
        final String fFmt = fmt;
        String pwd = password == null ? "" : password;
        if (!pwd.isEmpty() && ("tar".equals(fmt) || "tar.gz".equals(fmt))) {
            return "TAR / TAR.GZ 不支持密码，请改用 ZIP 或 7Z";
        }
        boolean encrypted = !pwd.isEmpty() && ("zip".equals(fmt) || "7z".equals(fmt));
        long total = 0;
        for (File f : sources) if (f != null) total += walkSize(f);
        if (total <= 0) total = 1;
        File parent = outArchive.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File singleTmp = new File(outArchive.getAbsolutePath() + ".tmp");
        if (singleTmp.exists()) singleTmp.delete();
        long[] written = {0};
        final long fTotal = total;
        try {
            if ("zip".equals(fFmt)) {
                compressZip(sources, singleTmp, encrypted ? pwd : null, p, written, fTotal);
            } else if ("7z".equals(fFmt)) {
                compress7z(sources, singleTmp, encrypted ? pwd : null, p, written, fTotal);
            } else if ("tar".equals(fFmt)) {
                compressTar(sources, singleTmp, false, p, written, fTotal);
            } else if ("tar.gz".equals(fFmt)) {
                compressTar(sources, singleTmp, true, p, written, fTotal);
            } else {
                return "不支持的压缩格式: " + format;
            }
            if (splitBytes > 0) {
                String err = splitArchive(singleTmp, outArchive, splitBytes, p);
                singleTmp.delete();
                if (err != null) return err;
                if (outArchive.exists()) outArchive.delete();
                if (p != null) p.onProgress("分卷压缩完成", 1, 1);
            } else {
                if (outArchive.exists()) outArchive.delete();
                if (!singleTmp.renameTo(outArchive)) {
                    singleTmp.delete();
                    return "无法写入目标文件";
                }
                if (p != null) p.onProgress("压缩完成", fTotal, fTotal);
            }
            return null;
        } catch (Exception e) {
            try { singleTmp.delete(); } catch (Throwable ignored) {}
            String m = e.getMessage();
            return "压缩失败: " + (m == null ? e.getClass().getSimpleName() : m);
        }
    }

    private static class ProgressInputStream extends FilterInputStream {
        private final String entryName;
        private final Progress p;
        private final long[] written;
        private final long total;
        private long lastPost;

        ProgressInputStream(InputStream in, String entryName, Progress p, long[] written, long total) {
            super(in);
            this.entryName = entryName;
            this.p = p;
            this.written = written;
            this.total = Math.max(1, total);
        }

        private void tick(int n) {
            if (n <= 0) return;
            written[0] += n;
            if (p != null && System.currentTimeMillis() - lastPost > 80) {
                lastPost = System.currentTimeMillis();
                p.onProgress("正在压缩 " + entryName, Math.min(total, written[0]), total);
            }
        }

        @Override
        public int read() throws IOException {
            int r = super.read();
            if (r >= 0) tick(1);
            return r;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int r = super.read(b, off, len);
            tick(r);
            return r;
        }
    }

    private static ZipParameters zipEntryParams(String entryName, boolean encrypt) {
        ZipParameters zp = new ZipParameters();
        zp.setCompressionMethod(CompressionMethod.DEFLATE);
        zp.setCompressionLevel(CompressionLevel.NORMAL);
        zp.setFileNameInZip(entryName);
        if (encrypt) {
            zp.setEncryptFiles(true);
            zp.setEncryptionMethod(EncryptionMethod.AES);
            zp.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
            zp.setAesVersion(AesVersion.TWO);
        }
        return zp;
    }

    private static void compressZip(List<File> sources, File out, String password, Progress p, long[] written, long total) throws Exception {
        if (out.exists()) out.delete();
        char[] pwd = password == null || password.isEmpty() ? null : password.toCharArray();
        net.lingala.zip4j.ZipFile zf = pwd == null ? new net.lingala.zip4j.ZipFile(out) : new net.lingala.zip4j.ZipFile(out, pwd);
        try {
            zf.setCharset(StandardCharsets.UTF_8);
            for (File f : sources) {
                if (f != null) addZip4jSource(zf, f, f.getName(), pwd != null, p, written, total);
            }
        } finally {
            try { zf.close(); } catch (Throwable ignored) {}
        }
    }

    private static void addZip4jSource(net.lingala.zip4j.ZipFile zf, File f, String entryName, boolean encrypt, Progress p, long[] written, long total) throws Exception {
        if (f.isDirectory()) {
            String dirName = entryName.endsWith("/") ? entryName : entryName + "/";
            ZipParameters dp = new ZipParameters();
            dp.setCompressionMethod(CompressionMethod.STORE);
            dp.setFileNameInZip(dirName);
            zf.addStream(new ByteArrayInputStream(new byte[0]), dp);
            File[] children = f.listFiles();
            if (children != null) {
                Collections.sort(Arrays.asList(children), new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                for (File c : children) {
                    if (c != null) addZip4jSource(zf, c, dirName + c.getName(), encrypt, p, written, total);
                }
            }
        } else {
            ZipParameters fp = zipEntryParams(entryName, encrypt);
            fp.setLastModifiedFileTime(f.lastModified());
            try (InputStream in = new ProgressInputStream(new BufferedInputStream(new FileInputStream(f)),
                    f.getName(), p, written, total)) {
                zf.addStream(in, fp);
            }
            if (p != null) p.onProgress("正在压缩 " + f.getName(), Math.min(total, written[0]), total);
        }
    }

    private static void compress7z(List<File> sources, File out, String password, Progress p, long[] written, long total) throws Exception {
        if (out.exists()) out.delete();
        char[] pwd = password == null || password.isEmpty() ? null : password.toCharArray();
        try (SevenZOutputFile sz = new SevenZOutputFile(out, pwd)) {
            sz.setContentCompression(SevenZMethod.LZMA2);
            for (File f : sources) {
                if (f != null) add7zSource(sz, f, f.getName(), p, written, total);
            }
        }
    }

    private static void add7zSource(SevenZOutputFile sz, File f, String entryName, Progress p, long[] written, long total) throws IOException {
        if (f.isDirectory()) {
            SevenZArchiveEntry e = sz.createArchiveEntry(f, entryName);
            sz.putArchiveEntry(e);
            sz.closeArchiveEntry();
            File[] children = f.listFiles();
            if (children != null) {
                Collections.sort(Arrays.asList(children), new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                for (File c : children) {
                    if (c != null) add7zSource(sz, c, entryName + "/" + c.getName(), p, written, total);
                }
            }
        } else {
            SevenZArchiveEntry e = sz.createArchiveEntry(f, entryName);
            sz.putArchiveEntry(e);
            try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                byte[] buf = new byte[64 * 1024];
                int r;
                long lastPost = 0;
                while ((r = in.read(buf)) > 0) {
                    sz.write(buf, 0, r);
                    written[0] += r;
                    if (p != null && System.currentTimeMillis() - lastPost > 80) {
                        lastPost = System.currentTimeMillis();
                        p.onProgress("正在压缩 " + entryName, Math.min(total, written[0]), total);
                    }
                }
            }
            sz.closeArchiveEntry();
            if (p != null) p.onProgress("正在压缩 " + entryName, Math.min(total, written[0]), total);
        }
    }

    private static void compressTar(List<File> sources, File out, boolean gzip, Progress p, long[] written, long total) throws Exception {
        if (out.exists()) out.delete();
        OutputStream raw = new BufferedOutputStream(new FileOutputStream(out));
        OutputStream target = gzip ? new GzipCompressorOutputStream(raw) : raw;
        try {
            for (File f : sources) {
                if (f != null) addTarSource(target, f, f.getName(), p, written, total);
            }
            target.write(new byte[1024]); // 两个全零块表示归档结束
            target.flush();
        } finally {
            target.close();
        }
    }

    private static void addTarSource(OutputStream os, File f, String entryName, Progress p, long[] written, long total) throws IOException {
        if (f.isDirectory()) {
            String dirName = entryName.endsWith("/") ? entryName : entryName + "/";
            writeTarEntry(os, dirName, 0, f.lastModified() / 1000L, (byte) '5');
            File[] children = f.listFiles();
            if (children != null) {
                Collections.sort(Arrays.asList(children), new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                for (File c : children) {
                    if (c != null) addTarSource(os, c, dirName + c.getName(), p, written, total);
                }
            }
        } else {
            long size = f.length();
            writeTarEntry(os, entryName, size, f.lastModified() / 1000L, (byte) '0');
            long sent = 0;
            try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                byte[] buf = new byte[64 * 1024];
                int r;
                long lastPost = 0;
                while ((r = in.read(buf)) > 0) {
                    os.write(buf, 0, r);
                    sent += r;
                    written[0] += r;
                    if (p != null && System.currentTimeMillis() - lastPost > 80) {
                        lastPost = System.currentTimeMillis();
                        p.onProgress("正在压缩 " + entryName, Math.min(total, written[0]), total);
                    }
                }
            }
            long pad = (512 - (sent % 512)) % 512;
            if (pad > 0) os.write(new byte[(int) pad]);
            if (p != null) p.onProgress("正在压缩 " + entryName, Math.min(total, written[0]), total);
        }
    }

    private static void writeTarEntry(OutputStream os, String entryName, long size, long mtime, byte type) throws IOException {
        byte[] nameBytes = entryName.getBytes(StandardCharsets.UTF_8);
        byte[] headerName;
        if (nameBytes.length > 100) {
            byte[] longName = (entryName + "\0").getBytes(StandardCharsets.UTF_8);
            writeTarHeaderBlock(os, "././@LongLink".getBytes(StandardCharsets.UTF_8), longName.length, 0L, (byte) 'L');
            os.write(longName);
            long lp = (512 - (longName.length % 512)) % 512;
            if (lp > 0) os.write(new byte[(int) lp]);
            headerName = Arrays.copyOf(nameBytes, 100);
        } else {
            headerName = nameBytes;
        }
        writeTarHeaderBlock(os, headerName, size, mtime, type);
    }

    private static void writeTarHeaderBlock(OutputStream os, byte[] name, long size, long mtime, byte type) throws IOException {
        byte[] h = new byte[512];
        System.arraycopy(name, 0, h, 0, Math.min(name.length, 100));
        putTarOctal(h, 100, 8, type == '5' ? 0755L : 0644L);
        putTarOctal(h, 108, 8, 0L);
        putTarOctal(h, 116, 8, 0L);
        putTarOctal(h, 124, 12, size);
        putTarOctal(h, 136, 12, mtime);
        for (int i = 148; i < 156; i++) h[i] = ' ';
        h[156] = type;
        System.arraycopy("ustar\0".getBytes(StandardCharsets.US_ASCII), 0, h, 257, 6);
        System.arraycopy("00".getBytes(StandardCharsets.US_ASCII), 0, h, 263, 2);
        System.arraycopy("root".getBytes(StandardCharsets.US_ASCII), 0, h, 265, 4);
        System.arraycopy("root".getBytes(StandardCharsets.US_ASCII), 0, h, 297, 4);
        int sum = 0;
        for (int i = 0; i < 512; i++) sum += (h[i] & 0xFF);
        String cs = String.format(Locale.ROOT, "%06o", sum);
        for (int i = 0; i < 6; i++) h[148 + i] = (byte) cs.charAt(i);
        h[154] = 0;
        h[155] = ' ';
        os.write(h);
    }

    private static void putTarOctal(byte[] h, int off, int len, long value) {
        String s = Long.toOctalString(Math.max(0L, value));
        int digits = len - 1;
        if (s.length() > digits) s = s.substring(s.length() - digits);
        for (int i = 0; i < digits; i++) {
            h[off + i] = (byte) (i < digits - s.length() ? '0' : s.charAt(i - (digits - s.length())));
        }
        h[off + len - 1] = 0;
    }

    private static String splitArchive(File single, File outBase, long splitBytes, Progress p) throws IOException {
        long total = single.length();
        if (total <= 0) return "压缩结果为空";
        int count = (int) Math.ceil((double) total / (double) splitBytes);
        File parent = outBase.getParentFile();
        String prefix = outBase.getName() + ".";
        List<File> created = new ArrayList<>();
        try (InputStream in = new BufferedInputStream(new FileInputStream(single))) {
            byte[] buf = new byte[64 * 1024];
            long overall = 0;
            long lastPost = 0;
            for (int i = 1; i <= count; i++) {
                File part = new File(parent, outBase.getName() + String.format(Locale.ROOT, ".%03d", i));
                created.add(part);
                long left = Math.min(splitBytes, total - (long) (i - 1) * splitBytes);
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(part))) {
                    while (left > 0) {
                        int want = (int) Math.min(buf.length, left);
                        int r = in.read(buf, 0, want);
                        if (r < 0) break;
                        os.write(buf, 0, r);
                        left -= r;
                        overall += r;
                        if (p != null && System.currentTimeMillis() - lastPost > 100) {
                            lastPost = System.currentTimeMillis();
                            p.onProgress("正在写入分卷 " + part.getName(), overall, total);
                        }
                    }
                    if (left > 0) throw new IOException("分卷写入不完整");
                }
            }
        } catch (Exception e) {
            for (File f : created) { try { f.delete(); } catch (Throwable ignored) {} }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
        // 清理上次可能留下的更多分卷（如之前切了 4 卷，这次只有 2 卷）
        try {
            File[] olds = parent == null ? null : parent.listFiles();
            if (olds != null) {
                for (File f : olds) {
                    String n = f.getName();
                    if (!n.startsWith(prefix) || n.equals(outBase.getName())) continue;
                    String tail = n.substring(prefix.length());
                    if (allDigitsStr(tail)) {
                        int idx = -1;
                        try { idx = Integer.parseInt(tail); } catch (Throwable ignored) {}
                        if (idx > count) { try { f.delete(); } catch (Throwable ignored) {} }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean allDigitsStr(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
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
        try {
            ResolvedArchive ra = resolveArchive(archive, null);
            File src = ra.file;
            String name = ra.logicalName.toLowerCase(Locale.ROOT);
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                if (zip4jEncrypted(src)) listZipEncrypted(src, out, archive);
                else listZip(src, out);
                return null;
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(src))) {
                    listTar(in, out);
                }
                return null;
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(src)))) {
                    listTar(in, out);
                }
                return null;
            } else if (name.endsWith(".gz")) {
                EntryInfo e = new EntryInfo();
                e.name = gzEntryName(src);
                e.isDir = false;
                e.size = -1;
                out.add(e);
                return null;
            } else if (name.endsWith(".rar")) {
                try (com.github.junrar.Archive arc = new com.github.junrar.Archive(src)) {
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
                list7z(src, out, archive);
                return null;
            }
            return "暂不支持预览该格式（支持 zip / 7z / jar / tar / tar.gz / tgz / gz / rar 及分卷压缩包）";
        } catch (Throwable t) {
            String m = t.getMessage();
            if (m != null && (m.startsWith("密码错误") || m.contains("_PASSWORD_REQUIRED"))) {
                return m;
            }
            String arcLow = archive == null || archive.getName() == null ? "" : archive.getName().toLowerCase(Locale.ROOT);
            if (isPasswordError(m)) {
                if (arcLow.endsWith(".zip") || arcLow.contains(".zip.") || arcLow.endsWith(".jar")) {
                    return "ZIP_PASSWORD_REQUIRED: 该 ZIP 压缩包已加密，请输入解压密码";
                }
                return "7Z_PASSWORD_REQUIRED: 该压缩包已加密，请输入解压密码";
            }
            if (arcLow.endsWith(".7z") || arcLow.contains(".7z.")) {
                return friendly7zError(t);
            }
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
        } catch (Throwable zipErr) {
            if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
            zf = null;
            out.clear();
            // 分卷 ZIP 合并后的流不一定能被 ZipFile 随机访问，退化用流式方式列目录
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)), Charset.forName("GBK"))) {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    String n = normEntryName(ze.getName());
                    if (!n.isEmpty()) {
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
                    zis.closeEntry();
                }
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
        return extractSelected(archive, destDir, selected, p, null);
    }

    public static String extractSelected(File archive, File destDir, Set<String> selected, Progress p, String password) {
        if ((password == null || password.isEmpty())) password = cachedPassword(archive);
        try {
            if (selected == null || selected.isEmpty()) return "没有勾选要解压的内容";
            if (!destDir.exists() && !destDir.mkdirs()) {
                return "无法创建目标目录: " + destDir.getAbsolutePath();
            }
            ResolvedArchive ra = resolveArchive(archive, p);
            File src = ra.file;
            String name = ra.logicalName.toLowerCase(Locale.ROOT);
            if (name.endsWith(".zip") || name.endsWith(".jar")) {
                String err = unzipSelected(src, destDir, selected, p, password, archive);
                if (err != null && !ra.splitNote.isEmpty()) err = err + "\n" + ra.splitNote;
                return err;
            } else if (name.endsWith(".tar")) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(src))) {
                    return untar(in, destDir, p, src.length(), selected);
                }
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(src)))) {
                    return untar(in, destDir, p, src.length(), selected);
                }
            } else if (name.endsWith(".gz")) {
                if (!wanted(gzEntryName(src), selected)) return "勾选项不在压缩包内";
                return gunzip(src, destDir, p);
            } else if (name.endsWith(".rar")) {
                return unrarSelected(src, destDir, selected, p, password);
            } else if (name.endsWith(".7z")) {
                String err = un7z(src, destDir, p, selected, password, archive);
                if (err != null && !ra.splitNote.isEmpty()) err = err + "\n" + ra.splitNote;
                return err;
            }
            return "暂不支持该格式解压（支持 zip / 7z / rar / tar / tar.gz / tgz / gz 及分卷压缩包）";
        } catch (Throwable t) {
            String m = t.getMessage();
            if (m != null && (m.startsWith("密码错误") || m.contains("_PASSWORD_REQUIRED"))) return m;
            return "解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
        }
    }

    private static String unzipSelected(File archive, File destDir, Set<String> selected, Progress p, String password, File keyArchive) throws IOException {
        if (zip4jEncrypted(archive)) return unzipZip4j(archive, destDir, p, selected, password, keyArchive);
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

    private static String unrarSelected(File archive, File destDir, Set<String> selected, Progress p, String password) {
        try {
            if (p != null) p.onProgress("正在解压 RAR…", -1, -1);
            boolean hasPwd = password != null && !password.isEmpty();
            try (com.github.junrar.Archive arc = hasPwd ? new com.github.junrar.Archive(archive, password) : new com.github.junrar.Archive(archive)) {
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
            String low = m == null ? "" : m.toLowerCase(Locale.ROOT);
            if (low.contains("password") || low.contains("encrypt") || low.contains("crypt") || low.contains("密码")) {
                return "RAR_PASSWORD_REQUIRED: 该 RAR 压缩包已加密，请输入解压密码";
            }
            return "RAR 解压失败: " + (m == null ? t.getClass().getSimpleName() : m) + "（如为加密压缩包暂不支持）";
        }
    }

    // ==================== 7z（Apache Commons Compress / 7-Zip 兼容引擎） ====================

    private static String friendly7zError(Throwable t) {
        String m = t == null ? null : t.getMessage();
        String low = m == null ? "" : m.toLowerCase(Locale.ROOT);
        if (m != null && (m.startsWith("密码错误") || m.startsWith("7Z_PASSWORD_REQUIRED"))) return m;
        if (low.contains("cannot read encrypted content") || low.contains("without a password") || low.contains("password required")) {
            return "7Z_PASSWORD_REQUIRED: 该 7z 压缩包已加密（文件名也可能已加密），请输入解压密码";
        }
        if (low.contains("wrong password") || low.contains("bad password") || low.contains("invalid password")) {
            return "密码错误：输入的密码无法解密该 7z 压缩包，请重新输入";
        }
        if (low.contains("password") || low.contains("encrypt") || low.contains("crypt") || low.contains("密码")) {
            return "7Z_PASSWORD_REQUIRED: 该 7z 压缩包已加密，请输入解压密码";
        }
        if (low.contains("lzma") || low.contains("codec") || low.contains("unsupport")) {
            return "7z 使用了暂不支持的压缩算法: " + (m == null ? t.getClass().getSimpleName() : m);
        }
        if (low.contains("corrupt") || low.contains("crc") || low.contains("checksum") || low.contains("unexpected end") || low.contains("truncated") || low.contains("malformed")) {
            return "7z 解压失败（压缩数据损坏、校验不通过或数据不完整）。可能原因：① 密码错误（错误密码会导致解密后的数据校验失败）；② 分卷不齐全或混入了别的分卷；③ 压缩包本身损坏或被改动。原始信息：" + (m == null ? t.getClass().getSimpleName() : m);
        }
        return "7z 解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
    }

    private static void list7z(File archive, List<EntryInfo> out, File keyArchive) throws IOException {
        try (SevenZFile sz = openSevenZ(archive, null, keyArchive)) {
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

    /** 判断 7z 头部/文件数据是否包含 AES 加密编码器（06 F1 07 01） */
    private static boolean sevenZLooksEncrypted(File archive) {
        if (archive == null || !archive.isFile() || archive.length() < 32) return false;
        try (RandomAccessFile raf = new RandomAccessFile(archive, "r")) {
            byte[] head = new byte[32];
            raf.readFully(head);
            if (head[0] != 0x37 || head[1] != 0x7A || head[2] != (byte) 0xBC || head[3] != (byte) 0xAF || head[4] != 0x27 || head[5] != 0x1C) return false;
            long nextOff = 0, nextSize = 0;
            for (int i = 0; i < 8; i++) nextOff |= ((long) (head[12 + i] & 0xFF)) << (8 * i);
            for (int i = 0; i < 8; i++) nextSize |= ((long) (head[20 + i] & 0xFF)) << (8 * i);
            if (nextOff < 0 || nextSize <= 0 || nextSize > 32L * 1024 * 1024) return false;
            long pos = 32L + nextOff;
            if (pos + nextSize > raf.length()) return false;
            raf.seek(pos);
            int len = (int) nextSize;
            byte[] hdr = new byte[len];
            raf.readFully(hdr);
            if (hdr.length > 0 && hdr[0] != 0x17 && hdr[0] != 0x01) {
                // 有些 7z 会带额外头部标志，仍继续扫描；但完全不像头部则不做加密误判
            }
            for (int i = 0; i + 3 < hdr.length; i++) {
                if (hdr[i] == 0x06 && (hdr[i + 1] & 0xFF) == 0xF1 && hdr[i + 2] == 0x07 && hdr[i + 3] == 0x01) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static SevenZFile openSevenZAttempt(File archive, String pwd) throws IOException {
        SevenZFile sz = pwd == null
                ? SevenZFile.builder().setFile(archive).get()
                : SevenZFile.builder().setFile(archive).setPassword(pwd).get();
        try {
            // 强制解析文件头，避免加密头部/错误密码到 getEntries 时才暴露，从而误判为数据损坏
            sz.getEntries();
            return sz;
        } catch (Exception e) {
            try { sz.close(); } catch (Throwable ignored) {}
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException(e.getMessage() == null ? "7z 打开失败" : e.getMessage(), e);
        }
    }

    private static boolean sevenZContentPasswordOk(File archive, String pwd) {
        try (SevenZFile check = openSevenZAttempt(archive, pwd)) {
            SevenZArchiveEntry e;
            while ((e = check.getNextEntry()) != null) {
                if (e.isDirectory() || e.getSize() == 0) continue;
                byte[] probe = new byte[4096];
                int r = check.read(probe);
                if (r < 0) continue;
                return true;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 打开 7z；自动按「指定密码 → 本次缓存 → 密码本」顺序尝试，成功后记住密码 */
    private static SevenZFile openSevenZ(File archive, String explicit, File keyArchive) throws IOException {
        File key = keyArchive != null ? keyArchive : archive;
        List<String> candidates = candidatePasswords(key, explicit);
        IOException last = null;
        boolean explicitFailed = false;
        boolean encrypted = sevenZLooksEncrypted(archive);
        // 先试无密码：未加密包直接返回；内容加密但文件头未加密的包也必须要求密码
        try {
            SevenZFile sz = openSevenZAttempt(archive, null);
            if (!encrypted) return sz;
            try { sz.close(); } catch (Throwable ignored) {}
            last = new IOException("7Z_PASSWORD_REQUIRED: 该 7z 压缩包已加密，请输入解压密码");
        } catch (IOException e) {
            last = e;
        }
        for (String pwd : candidates) {
            try {
                if (encrypted && !sevenZContentPasswordOk(archive, pwd)) {
                    last = new IOException("密码错误：密码无法打开该 7z 压缩包，请重新输入");
                    if (explicit != null && explicit.equals(pwd)) explicitFailed = true;
                    continue;
                }
                SevenZFile sz = openSevenZAttempt(archive, pwd);
                rememberPassword(key, pwd);
                return sz;
            } catch (IOException e) {
                last = e;
                if (explicit != null && explicit.equals(pwd)) explicitFailed = true;
            }
        }
        if ((explicit != null && !explicit.isEmpty() && explicitFailed) || !candidates.isEmpty()) {
            throw new IOException("密码错误：密码无法打开该 7z 压缩包，请重新输入", last);
        }
        String msg = last == null ? "" : String.valueOf(last.getMessage()).toLowerCase(Locale.ROOT);
        if (encrypted || msg.contains("password") || msg.contains("encrypt") || msg.contains("corrupt")) {
            if (encrypted) {
                throw new IOException("7Z_PASSWORD_REQUIRED: 该 7z 压缩包已加密，请输入解压密码", last);
            }
        }
        throw last == null ? new IOException("7Z_PASSWORD_REQUIRED: 该 7z 压缩包已加密，请输入解压密码") : last;
    }

    private static String un7z(File archive, File destDir, Progress p, Set<String> filter, String password, File keyArchive) {
        try {
            if (p != null) p.onProgress("正在解压 7z…", 0, 1);
            long total = Math.max(1, archive.length());
            try (SevenZFile sz = openSevenZ(archive, password, keyArchive)) {
                // 统计未压缩总大小，进度条按解压出的字节数推进更准确
                long sizeSum = 0;
                try {
                    for (SevenZArchiveEntry ae : sz.getEntries()) {
                        if (ae == null || ae.isDirectory()) continue;
                        if (filter != null && !wanted(ae.getName(), filter)) continue;
                        if (ae.getSize() > 0) sizeSum += ae.getSize();
                    }
                } catch (Throwable ignored) {
                }
                if (sizeSum > 0) total = sizeSum;
                long[] written = {0};
                int count = 0;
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
                                if (p != null && System.currentTimeMillis() - lastPost > 80) {
                                    lastPost = System.currentTimeMillis();
                                    p.onProgress("正在解压第 " + (count + 1) + " 个文件…", Math.min(total, written[0]), total);
                                }
                            }
                        }
                        count++;
                        if (p != null) {
                            lastPost = System.currentTimeMillis();
                            p.onProgress("正在解压第 " + count + " 个文件…", Math.min(total, written[0]), total);
                        }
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
        ResolvedArchive ra = resolveArchive(archive, null);
        File src = ra.file;
        String name = ra.logicalName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip") || name.endsWith(".jar")) {
            if (zip4jEncrypted(src)) {
                List<FileHeader> headers = zip4jHeaders(src);
                String pwd = resolveZipPassword(src, headers, archive, null);
                net.lingala.zip4j.ZipFile zj = new net.lingala.zip4j.ZipFile(src, pwd.toCharArray());
                try {
                    zj.setCharset(StandardCharsets.UTF_8);
                    for (FileHeader h : headers) {
                        if (h == null || h.isDirectory()) continue;
                        if (stripSlash(normEntryName(h.getFileName())).equals(target)) {
                            try (InputStream in = zj.getInputStream(h)) {
                                return readLimited(in, maxBytes);
                            }
                        }
                    }
                    throw new IOException("压缩包内找不到该文件");
                } catch (IOException ioe) {
                    String low = ioe.getMessage() == null ? "" : ioe.getMessage().toLowerCase(Locale.ROOT);
                    if (low.contains("wrong password") || low.contains("password") || low.contains("encrypt")) {
                        throw new IOException("密码错误：输入的密码无法解密该 ZIP 压缩包，请重新输入", ioe);
                    }
                    throw ioe;
                } finally {
                    try { zj.close(); } catch (Throwable ignored) {}
                }
            }
            ZipFile zf = null;
            Throwable zipErr = null;
            try {
                try {
                    zf = new ZipFile(src, StandardCharsets.UTF_8);
                    if (hasBadName(zf)) {
                        zf.close();
                        zf = new ZipFile(src, Charset.forName("GBK"));
                    }
                } catch (IllegalArgumentException badUtf8) {
                    if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
                    zf = new ZipFile(src, Charset.forName("GBK"));
                }
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    if (stripSlash(normEntryName(ze.getName())).equals(target)) {
                        return readLimited(zf.getInputStream(ze), maxBytes);
                    }
                }
                throw new IOException("压缩包内找不到该文件");
            } catch (Throwable t) {
                zipErr = t;
            } finally {
                if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
            }
            // 分卷 ZIP 流式兜底读取
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(src)), Charset.forName("GBK"))) {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    if (!ze.isDirectory() && stripSlash(normEntryName(ze.getName())).equals(target)) {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[64 * 1024];
                        int r;
                        while ((r = zis.read(buf)) > 0) {
                            if (bos.size() + r > maxBytes) throw new IOException("文件过大，暂不支持应用内预览");
                            bos.write(buf, 0, r);
                        }
                        return bos.toByteArray();
                    }
                    zis.closeEntry();
                }
            } catch (IOException ioe) {
                if (zipErr == null) throw ioe;
            }
            if (zipErr != null && !(zipErr instanceof IOException && zipErr.getMessage() != null && zipErr.getMessage().contains("找不到"))) {
                throw new IOException("读取 ZIP 失败: " + (zipErr.getMessage() == null ? zipErr.getClass().getSimpleName() : zipErr.getMessage()));
            }
            throw new IOException("压缩包内找不到该文件");
        }
        if (name.endsWith(".7z")) {
            try (SevenZFile sz = openSevenZ(src, null, archive)) {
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
            try (com.github.junrar.Archive arc = new com.github.junrar.Archive(src)) {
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
            String gzName = stripSlash(normEntryName(gzEntryName(src)));
            if (!gzName.equals(target)) throw new IOException("压缩包内找不到该文件");
            try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(src)))) {
                return readLimited(in, maxBytes);
            }
        }
        if (name.endsWith(".tar") || name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
            InputStream raw = new BufferedInputStream(new FileInputStream(src));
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
