package com.cxfile.manager;

import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内置独立临时 Root 会话：
 * - 不依赖 Shizuku，直接向设备上的 su（Magisk / KernelSU / APatch 等）申请授权；
 * - 授权成功后保持一个持久 su 进程，命令按标记协议同步执行；
 * - 仅在内存中保留会话，释放或退出应用即销毁（临时授权）；
 * - 提供受限目录列举、受控文件复制到缓存、删除、重命名等文件管理器所需的高权限操作。
 *
 * 本类只依赖 java.* 与 FileItem，方便在电脑上用伪 su 对环境做协议级测试。
 */
public class RootShell {
    public static final int STATE_IDLE = 0;
    public static final int STATE_REQUESTING = 1;
    public static final int STATE_GRANTED = 2;
    public static final int STATE_DENIED = 3;

    public static class Result {
        public final int exitCode;
        public final String output;

        public Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }

        public boolean ok() {
            return exitCode == 0;
        }
    }

    private static final Object BUF_LOCK = new Object();
    private static final Object WRITE_LOCK = new Object();
    private static final AtomicInteger SEQ = new AtomicInteger(0);
    private static final StringBuilder BUF = new StringBuilder();

    private static Process proc;
    private static OutputStream stdin;
    private static Thread reader;
    private static volatile boolean procDead = false;
    private static volatile int state = STATE_IDLE;
    private static volatile String detail = "";

    public static int getState() {
        return state;
    }

    public static boolean isGranted() {
        return state == STATE_GRANTED && proc != null && !procDead;
    }

    public static boolean isRequesting() {
        return state == STATE_REQUESTING;
    }

    public static String getDetail() {
        return detail;
    }

    /**
     * 申请临时 Root：启动持久 su 会话并执行 id 验证 uid=0。
     * 会阻塞等待 Root 管理器弹窗确认，必须在后台线程调用。
     */
    public static synchronized boolean request() {
        if (isGranted()) return true;
        if (state == STATE_REQUESTING) return false;
        state = STATE_REQUESTING;
        detail = "";
        boolean ok = false;
        String msg = "";
        try {
            Process p = new ProcessBuilder("su").redirectErrorStream(true).start();
            startSession(p);
            Result r = execRaw("id", 12000);
            if (r.exitCode == -1) {
                msg = "申请超时：请确认已在 Root 管理器弹窗中点「允许」";
            } else if (r.output.contains("uid=0")) {
                ok = true;
                msg = "已获取临时 Root（uid=0）";
            } else if (r.exitCode == -2) {
                msg = "Root 管理器拒绝授权，或 su 会话已退出";
            } else if (r.output.trim().isEmpty()) {
                msg = "未获取到授权（退出码 " + r.exitCode + "）";
            } else {
                String one = r.output.replace('\n', ' ').replace('\r', ' ').trim();
                if (one.length() > 140) one = one.substring(0, 140) + "…";
                msg = "未通过：" + one;
            }
        } catch (Throwable t) {
            msg = "未找到 su（设备可能未 Root，或 Root 管理器未授权）";
        }
        if (ok) {
            state = STATE_GRANTED;
            detail = msg;
            return true;
        }
        killSession();
        state = STATE_DENIED;
        detail = msg;
        return false;
    }

    /** 释放临时 Root：关闭 su 会话并清空状态 */
    public static synchronized void release() {
        killSession();
        state = STATE_IDLE;
        detail = "";
    }

    private static void startSession(Process p) {
        synchronized (BUF_LOCK) {
            BUF.setLength(0);
        }
        proc = p;
        stdin = p.getOutputStream();
        procDead = false;
        final Process fp = p;
        reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    InputStreamReader isr = new InputStreamReader(fp.getInputStream(), "UTF-8");
                    char[] cbuf = new char[1024];
                    int n;
                    while ((n = isr.read(cbuf)) > 0) {
                        synchronized (BUF_LOCK) {
                            BUF.append(cbuf, 0, n);
                            // 防止终端里执行超大输出命令（如 cat 大文件 / yes）把内存撑爆：只保留最近窗口与结束标记
                            if (BUF.length() > 1500000) BUF.delete(0, 500000);
                            BUF_LOCK.notifyAll();
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    synchronized (BUF_LOCK) {
                        procDead = true;
                        BUF_LOCK.notifyAll();
                    }
                }
            }
        }, "ag-root-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private static void killSession() {
        try {
            if (stdin != null) stdin.close();
        } catch (Throwable ignored) {
        }
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable ignored) {
        }
        proc = null;
        stdin = null;
        procDead = true;
        synchronized (BUF_LOCK) {
            BUF.setLength(0);
            BUF_LOCK.notifyAll();
        }
    }

    /** 在当前临时 Root 会话中执行命令 */
    public static Result exec(String cmd, long timeoutMs) {
        if (!isGranted()) return new Result(-3, "尚未获取临时 Root");
        if (cmd == null || cmd.trim().isEmpty()) return new Result(-4, "命令为空");
        return execRaw(cmd, timeoutMs);
    }

    private static Result execRaw(String cmd, long timeoutMs) {
        final Process p = proc;
        final OutputStream os = stdin;
        if (p == null || os == null) return new Result(-2, "Root 会话不可用");
        final String marker = "__AG_ROOT_END_" + SEQ.incrementAndGet() + "__";
        String wrapped = "{ " + cmd + "\n} 2>&1\nprintf '" + marker + ":%s\\n' \"$?\"\n";
        try {
            synchronized (WRITE_LOCK) {
                os.write(wrapped.getBytes("UTF-8"));
                os.flush();
            }
        } catch (Throwable t) {
            procDead = true;
            synchronized (BUF_LOCK) {
                BUF_LOCK.notifyAll();
            }
            return new Result(-2, "Root 会话已断开");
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
                        try {
                            code = Integer.parseInt(codeStr);
                        } catch (Throwable t) {
                            code = 1;
                        }
                        int cut = nl + 1;
                        if (cut < s.length() && s.charAt(cut) == '\r') cut++;
                        BUF.delete(0, cut);
                        return new Result(code, out);
                    }
                }
                if (procDead) {
                    String out = BUF.toString();
                    BUF.setLength(0);
                    return new Result(-2, out.trim().isEmpty() ? "Root 会话已断开" : out);
                }
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) return new Result(-1, "命令执行超时");
                try {
                    BUF_LOCK.wait(Math.min(remain, 200));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return new Result(-2, "命令被中断");
                }
            }
        }
    }

    private static String shq(String s) {
        if (s == null) s = "";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /**
     * 把 shell 原始报错（如 "sh: <stdin>[41]: cd: /config: Permission denied"）转换成用户能看懂的中文提示。
     * who: "root" 或 "shizuku"
     */
    public static String friendlyFsError(String raw, String who) {
        String s = raw == null ? "" : raw;
        String low = s.toLowerCase(java.util.Locale.ROOT);
        boolean shizuku = "shizuku".equals(who);
        if (low.contains("permission denied") || low.contains("operation not permitted")
                || low.contains("eacces") || low.contains("eperm")) {
            if (shizuku) {
                return "没有权限进入该目录：Shizuku 只有 ADB shell 权限，无法访问 /config 这类系统目录；请在「访问权限」中授权 Root 后再试";
            }
            return "没有权限进入该目录：当前 Root 会话被系统 SELinux 策略限制，无法读取该目录";
        }
        if (low.contains("no such file or directory")) return "目录不存在或已被删除";
        if (low.contains("not a directory")) return "这不是一个文件夹";
        if (low.contains("stale file handle") || low.contains("i/o error")) return "读取该目录失败：文件系统返回 I/O 错误";
        String one = s.replace('\n', ' ').replace('\r', ' ').trim();
        one = one.replaceAll("sh\\s*:\\s*<stdin>\\[\\d+\\]\\s*:\\s*", "");
        one = one.replaceAll("sh\\s*:\\s*", "");
        if (one.isEmpty()) one = "没有读取权限";
        if (one.length() > 120) one = one.substring(0, 120) + "…";
        return one;
    }

    /** 用 Root 权限列出受限目录（stat 输出：类型、大小、修改时间、文件名） */
    public static List<FileItem> listDir(String path) throws java.io.IOException {
        if (!isGranted()) throw new java.io.IOException("尚未获取临时 Root");
        String p = (path == null || path.isEmpty()) ? "/" : path;
        if (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        String tab = "\t";
        String cmd = "cd " + shq(p) + " 2>&1 && for f in * .[!.]* ..?*; do "
                + "if [ -e \"$f\" ] || [ -L \"$f\" ]; then "
                + "if [ -d \"$f\" ]; then t=d; else t=f; fi; "
                + "stat -c \"$t" + tab + "%s" + tab + "%Y" + tab + "%n\" \"$f\" 2>/dev/null; "
                + "fi; done";
        Result r = exec(cmd, 15000);
        if (!r.ok() && r.output.trim().isEmpty()) {
            throw new java.io.IOException("Root 列目录失败（退出码 " + r.exitCode + "）");
        }
        if (r.exitCode == -1) throw new java.io.IOException("Root 列目录超时");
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
            String t = parts[0].trim();
            if (!"d".equals(t) && !"f".equals(t)) continue;
            String name = parts[3];
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)) continue;
            any = true;
            FileItem it = new FileItem();
            it.name = name;
            it.path = "/".equals(p) ? ("/" + name) : (p + "/" + name);
            it.isDir = "d".equals(t);
            long size = 0;
            long mt = 0;
            try {
                size = Long.parseLong(parts[1].trim());
            } catch (Throwable ignored) {
            }
            try {
                mt = Long.parseLong(parts[2].trim()) * 1000L;
            } catch (Throwable ignored) {
            }
            it.size = it.isDir ? 0 : Math.max(0, size);
            it.mtime = Math.max(0, mt);
            it.kind = it.isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
            out.add(it);
        }
        if (!any && !r.ok()) {
            throw new java.io.IOException(friendlyFsError(r.output, "root"));
        }
        return out;
    }

    /** 用 Root 把一个受保护文件复制到应用可读路径（用于内置查看器/播放器打开） */
    public static boolean copyFileTo(String src, File dst) {
        if (!isGranted() || src == null || dst == null) return false;
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (dst.exists()) dst.delete();
        } catch (Throwable ignored) {
        }
        String cmd = "cat " + shq(src) + " > " + shq(dst.getAbsolutePath());
        Result r = exec(cmd, 120000);
        return r.ok() && dst.exists();
    }

    /** 用 Root 删除文件或目录；成功返回 null，失败返回原因 */
    public static String deletePath(String path) {
        if (!isGranted()) return "尚未获取临时 Root";
        if (path == null || path.isEmpty() || "/".equals(path)) return "拒绝删除根目录";
        Result r = exec("rm -rf " + shq(path), 30000);
        if (r.ok()) return null;
        return "删除失败: " + oneLine(r.output, "退出码 " + r.exitCode);
    }

    /** 用 Root 重命名/移动；成功返回 null，失败返回原因 */
    public static String renamePath(String src, String dst) {
        if (!isGranted()) return "尚未获取临时 Root";
        if (src == null || dst == null) return "路径无效";
        Result ex = exec("if [ -e " + shq(dst) + " ]; then echo __EXISTS__; else echo __FREE__; fi", 8000);
        if (ex.output.contains("__EXISTS__")) return "已存在同名项目";
        Result r = exec("mv " + shq(src) + " " + shq(dst), 20000);
        if (r.ok()) return null;
        return "重命名失败: " + oneLine(r.output, "退出码 " + r.exitCode);
    }

    private static String oneLine(String s, String fallback) {
        if (s == null) return fallback;
        String one = s.replace('\n', ' ').replace('\r', ' ').trim();
        if (one.isEmpty()) return fallback;
        if (one.length() > 120) one = one.substring(0, 120) + "…";
        return one;
    }
}