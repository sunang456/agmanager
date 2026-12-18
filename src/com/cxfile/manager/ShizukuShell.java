package com.cxfile.manager;

import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * 通过 Shizuku（ADB shell 身份，uid 2000）访问 Android/data、Android/obb 等受限目录。
 * 使用一个常驻远程 sh 会话复用进程，避免每次进入目录都重新拉起进程；目录枚举用批量 stat 一次完成。
 */
public class ShizukuShell {

    private static final Object EXEC_LOCK = new Object();
    private static final Object BUF_LOCK = new Object();
    private static final StringBuilder BUF = new StringBuilder();
    private static final AtomicInteger SEQ = new AtomicInteger(0);

    private static IRemoteProcess proc;
    private static OutputStream procIn;
    private static volatile boolean procDead = true;

    private static IShizukuService service() {
        return IShizukuService.Stub.asInterface(Shizuku.getBinder());
    }

    public static boolean isGranted() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String shq(String s) {
        if (s == null) s = "";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String oneLine(String s, String fallback) {
        if (s == null) return fallback;
        String one = s.replace('\n', ' ').replace('\r', ' ').trim();
        if (one.isEmpty()) return fallback;
        if (one.length() > 120) one = one.substring(0, 120) + "…";
        return one;
    }

    private static void closeSessionLocked() {
        try { if (procIn != null) procIn.close(); } catch (Throwable ignored) {}
        try { if (proc != null) proc.destroy(); } catch (Throwable ignored) {}
        proc = null;
        procIn = null;
        procDead = true;
        synchronized (BUF_LOCK) {
            BUF.setLength(0);
            BUF_LOCK.notifyAll();
        }
    }

    private static boolean ensureSessionLocked() {
        if (proc != null && !procDead) return true;
        closeSessionLocked();
        try {
            final IRemoteProcess rp = service().newProcess(new String[]{"sh"}, null, "/");
            proc = rp;
            procIn = new ParcelFileDescriptor.AutoCloseOutputStream(rp.getOutputStream());
            procDead = false;
            synchronized (BUF_LOCK) {
                BUF.setLength(0);
            }
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try (InputStreamReader isr = new InputStreamReader(
                            new ParcelFileDescriptor.AutoCloseInputStream(rp.getInputStream()),
                            StandardCharsets.UTF_8)) {
                        char[] cbuf = new char[2048];
                        int n;
                        while ((n = isr.read(cbuf)) > 0) {
                            synchronized (BUF_LOCK) {
                                BUF.append(cbuf, 0, n);
                                if (BUF.length() > 1500000) BUF.delete(0, 500000);
                                BUF_LOCK.notifyAll();
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (proc == rp) {
                            procDead = true;
                            synchronized (BUF_LOCK) {
                                BUF_LOCK.notifyAll();
                            }
                        }
                    }
                }
            }, "ag-shizuku-reader");
            reader.setDaemon(true);
            reader.start();
            return true;
        } catch (Throwable t) {
            closeSessionLocked();
            return false;
        }
    }

    /** 执行一条 shell 命令并合并收集 stdout/stderr（复用常驻会话） */
    public static RootShell.Result exec(String script, long timeoutMs) {
        if (!isGranted()) return new RootShell.Result(-3, "Shizuku 未授权");
        if (script == null || script.trim().isEmpty()) return new RootShell.Result(-4, "命令为空");
        synchronized (EXEC_LOCK) {
            if (!ensureSessionLocked()) return new RootShell.Result(-2, "Shizuku 服务不可用");
            final String marker = "__AG_SHZ_END_" + SEQ.incrementAndGet() + "__";
            String wrapped = "{ " + script + "\n} 2>&1\nprintf '" + marker + ":%s\\n' \"$?\"\n";
            try {
                procIn.write(wrapped.getBytes(StandardCharsets.UTF_8));
                procIn.flush();
            } catch (Throwable t) {
                closeSessionLocked();
                return new RootShell.Result(-2, "Shizuku 会话已断开");
            }
            final String tag = marker + ":";
            long deadline = System.currentTimeMillis() + timeoutMs;
            synchronized (BUF_LOCK) {
                while (true) {
                    String s = BUF.toString();
                    int idx = s.indexOf(tag);
                    if (idx >= 0) {
                        int codeStart = idx + tag.length();
                        int nl = s.indexOf('\n', codeStart);
                        if (nl >= 0) {
                            String out = s.substring(0, idx);
                            if (out.endsWith("\r\n")) out = out.substring(0, out.length() - 2);
                            else if (out.endsWith("\n")) out = out.substring(0, out.length() - 1);
                            String codeStr = s.substring(codeStart, nl).trim();
                            int code;
                            try { code = Integer.parseInt(codeStr); } catch (Throwable t) { code = 1; }
                            int cut = nl + 1;
                            if (cut < s.length() && s.charAt(cut) == '\r') cut++;
                            BUF.delete(0, cut);
                            return new RootShell.Result(code, out);
                        }
                    }
                    if (procDead) {
                        String out = BUF.length() > 4096 ? BUF.substring(BUF.length() - 4096) : BUF.toString();
                        BUF.setLength(0);
                        closeSessionLocked();
                        return new RootShell.Result(-2, out.trim().isEmpty() ? "Shizuku 会话已断开" : out);
                    }
                    long remain = deadline - System.currentTimeMillis();
                    if (remain <= 0) {
                        closeSessionLocked();
                        return new RootShell.Result(-1, "命令执行超时");
                    }
                    try {
                        BUF_LOCK.wait(Math.min(remain, 200));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        closeSessionLocked();
                        return new RootShell.Result(-2, "命令被中断");
                    }
                }
            }
        }
    }

    public static boolean exists(String path) {
        if (path == null || path.isEmpty()) return false;
        RootShell.Result r = exec("if [ -e " + shq(path) + " ]; then echo __YES__; else echo __NO__; fi", 8000);
        return r.output.contains("__YES__");
    }

    /** 用 Shizuku shell 身份列出受限目录：一次 stat 批量枚举全部条目 */
    public static List<FileItem> listDir(String path) throws java.io.IOException {
        if (!isGranted()) throw new java.io.IOException("尚未获得 Shizuku 授权");
        String p = (path == null || path.isEmpty()) ? "/" : path;
        if (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        String tab = "\t";
        String cmd = "cd " + shq(p) + " && { stat -c '%F" + tab + "%s" + tab + "%Y" + tab + "%n' -- * .[!.]* ..?* 2>/dev/null || true; }";
        RootShell.Result r = exec(cmd, 15000);
        if (r.exitCode == -1) throw new java.io.IOException("Shizuku 列目录超时");
        List<FileItem> out = new ArrayList<>();
        String[] lines = r.output.split("\n");
        boolean any = false;
        for (String raw : lines) {
            if (raw == null) continue;
            String line = raw;
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            if (line.isEmpty()) continue;
            String[] parts = line.split(tab, 4);
            if (parts.length < 4) continue;
            String ftype = parts[0].trim().toLowerCase(java.util.Locale.ROOT);
            boolean isDir;
            if (ftype.equals("directory") || ftype.equals("dir")) isDir = true;
            else if (ftype.contains("file") || ftype.contains("link") || ftype.contains("char")
                    || ftype.contains("block") || ftype.contains("socket") || ftype.contains("fifo")
                    || ftype.equals("regular") || ftype.equals("unknown")) isDir = false;
            else continue;
            String name = parts[3];
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)) continue;
            any = true;
            FileItem it = new FileItem();
            it.name = name;
            it.path = "/".equals(p) ? ("/" + name) : (p + "/" + name);
            it.isDir = isDir;
            long size = 0;
            long mt = 0;
            try { size = Long.parseLong(parts[1].trim()); } catch (Throwable ignored) {}
            try { mt = Long.parseLong(parts[2].trim()) * 1000L; } catch (Throwable ignored) {}
            it.size = isDir ? 0 : Math.max(0, size);
            it.mtime = Math.max(0, mt);
            it.kind = isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
            out.add(it);
        }
        if (!any && !r.ok()) {
            String one = oneLine(r.output, "没有读取权限");
            throw new java.io.IOException(one);
        }
        return out;
    }

    /** 通过 Shizuku 把受限文件流式复制到应用可读路径（用于内置查看器/播放器） */
    public static boolean copyFileTo(String src, File dst) {
        if (!isGranted() || src == null || dst == null) return false;
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (dst.exists()) dst.delete();
        } catch (Throwable ignored) {}
        final IRemoteProcess rp;
        try {
            rp = service().newProcess(
                    new String[]{"sh", "-c", "cat " + shq(src) + " 2>/dev/null"},
                    null, "/");
        } catch (Throwable t) {
            return false;
        }
        boolean ok = false;
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(rp.getInputStream());
             OutputStream os = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            os.flush();
            int code = 1;
            try {
                boolean done = rp.waitForTimeout(3000, "MILLISECONDS");
                if (done) code = rp.exitValue();
                else try { rp.destroy(); } catch (Throwable ignored) {}
            } catch (Throwable ignored) {}
            ok = code == 0;
        } catch (Throwable t) {
            ok = false;
        }
        if (!ok) {
            try { dst.delete(); } catch (Throwable ignored) {}
        }
        return ok && dst.exists();
    }

    /** 通过 Shizuku 新建文件夹；成功返回 null，失败返回原因 */
    public static String mkdir(String path) {
        if (!isGranted()) return "尚未获得 Shizuku 授权";
        RootShell.Result ex = exec("if [ -e " + shq(path) + " ]; then echo __EXISTS__; fi", 8000);
        if (ex.output.contains("__EXISTS__")) return "已存在同名文件/文件夹";
        RootShell.Result r = exec("mkdir " + shq(path), 15000);
        if (r.ok()) return null;
        return "创建失败: " + oneLine(r.output, "退出码 " + r.exitCode);
    }

    /** 通过 Shizuku 写入新文件（stdin 传输内容）；成功返回 null，失败返回原因 */
    public static String writeFile(String path, byte[] data) {
        if (!isGranted()) return "尚未获得 Shizuku 授权";
        RootShell.Result ex = exec("if [ -e " + shq(path) + " ]; then echo __EXISTS__; fi", 8000);
        if (ex.output.contains("__EXISTS__")) return "已存在同名文件/文件夹";
        final IRemoteProcess rp;
        try {
            rp = service().newProcess(
                    new String[]{"sh", "-c", "cat > " + shq(path)},
                    null, "/");
        } catch (Throwable t) {
            return "创建失败: " + oneLine(t.getMessage(), "Shizuku 服务不可用");
        }
        try (OutputStream os = new ParcelFileDescriptor.AutoCloseOutputStream(rp.getOutputStream())) {
            if (data != null && data.length > 0) os.write(data);
            os.flush();
        } catch (Throwable t) {
            try { rp.destroy(); } catch (Throwable ignored) {}
            return "创建失败: " + oneLine(t.getMessage(), "写入失败");
        }
        try {
            boolean done = rp.waitForTimeout(5000, "MILLISECONDS");
            if (!done) {
                try { rp.destroy(); } catch (Throwable ignored) {}
                return "创建失败: 写入超时";
            }
            int code = rp.exitValue();
            if (code != 0) return "创建失败（退出码 " + code + "）";
            return null;
        } catch (Throwable t) {
            return "创建失败: " + oneLine(t.getMessage(), "写入失败");
        }
    }

    /** 删除文件或目录；成功返回 null，失败返回原因 */
    public static String deletePath(String path) {
        if (!isGranted()) return "尚未获得 Shizuku 授权";
        if (path == null || path.isEmpty() || "/".equals(path)) return "拒绝删除根目录";
        RootShell.Result r = exec("rm -rf " + shq(path), 30000);
        if (r.ok()) return null;
        return "删除失败: " + oneLine(r.output, "退出码 " + r.exitCode);
    }

    /** 重命名/移动；成功返回 null，失败返回原因 */
    public static String renamePath(String src, String dst) {
        if (!isGranted()) return "尚未获得 Shizuku 授权";
        if (src == null || dst == null) return "路径无效";
        RootShell.Result ex = exec("if [ -e " + shq(dst) + " ]; then echo __EXISTS__; else echo __FREE__; fi", 8000);
        if (ex.output.contains("__EXISTS__")) return "已存在同名项目";
        RootShell.Result r = exec("mv " + shq(src) + " " + shq(dst), 20000);
        if (r.ok()) return null;
        return "重命名失败: " + oneLine(r.output, "退出码 " + r.exitCode);
    }
}