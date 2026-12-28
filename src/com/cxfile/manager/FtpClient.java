package com.cxfile.manager;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** 轻量 FTP / FTPS（显式 AUTH TLS）客户端：目录浏览、下载、上传、删除、重命名 */
public class FtpClient implements Closeable {
    static class ReplyException extends IOException {
        final int code;

        ReplyException(int code, String msg) {
            super(msg == null || msg.isEmpty() ? ("FTP 错误 " + code) : msg);
            this.code = code;
        }
    }

    private static class Response {
        int code;
        String msg;
    }

    private interface Sink {
        void read(InputStream in) throws IOException;
    }

    private interface Source {
        void write(OutputStream out) throws IOException;
    }

    private final NetManager.Server s;
    private final boolean tls;
    private Socket ctrl;
    private BufferedReader cr;
    private BufferedWriter cw;
    private SSLSocketFactory sslFactory;
    private boolean mlsdSupported = true;

    public FtpClient(NetManager.Server server) throws IOException {
        this.s = server;
        this.tls = (server.proto == NetManager.PROTO_FTPS);
        if (tls) sslFactory = trustAllFactory();
        int port = server.port > 0 ? server.port : NetManager.defaultPort(server.proto);
        Socket plain = new Socket();
        plain.connect(new InetSocketAddress(server.host, port), 10000);
        plain.setSoTimeout(20000);
        plain.setKeepAlive(true);
        ctrl = plain;
        initStreams();

        Response r = readResp();
        if (r.code / 100 != 2) throw new ReplyException(r.code, "FTP 服务连接失败：" + r.msg);

        if (tls) {
            send("AUTH TLS");
            r = readResp();
            if (r.code != 234) throw new ReplyException(r.code, "该服务器不支持显式 FTPS (AUTH TLS)：" + r.msg);
            SSLSocket ssl = (SSLSocket) sslFactory.createSocket(ctrl, server.host, port, true);
            ssl.setUseClientMode(true);
            ssl.setSoTimeout(20000);
            ssl.startHandshake();
            ctrl = ssl;
            initStreams();
        }

        String user = server.user == null ? "" : server.user.trim();
        String pass = server.pass == null ? "" : server.pass;
        boolean anon = user.isEmpty();
        send("USER " + (anon ? "anonymous" : user));
        r = readResp();
        if (r.code == 331) {
            send("PASS " + (anon ? "anonymous@" : pass));
            r = readResp();
        } else if (r.code == 332) {
            send("ACCT anonymous");
            r = readResp();
        }
        if (r.code / 100 != 2) throw new ReplyException(r.code, "FTP 登录失败：" + r.msg);

        try {
            send("OPTS UTF8 ON");
            readResp();
        } catch (Throwable ignored) {
        }

        if (tls) {
            send("PBSZ 0");
            r = readResp();
            if (r.code / 100 != 2) throw new ReplyException(r.code, "FTPS 设置 PBSZ 失败：" + r.msg);
            send("PROT P");
            r = readResp();
            if (r.code / 100 != 2) throw new ReplyException(r.code, "FTPS 开启数据加密失败：" + r.msg);
        }

        // 配置的起始目录（服务器上的根目录，默认 /）
        String root = Location.norm(server.path == null ? "/" : server.path);
        if (!"/".equals(root)) {
            send("CWD " + clean(root));
            r = readResp();
            if (r.code / 100 != 2) {
                send("CWD " + root);
                r = readResp();
                if (r.code / 100 != 2) throw new ReplyException(r.code, "无法进入起始目录 " + root + "：" + r.msg);
            }
        }
        try {
            send("TYPE I");
            readResp();
        } catch (Throwable ignored) {
        }
    }

    private void initStreams() throws IOException {
        cr = new BufferedReader(new InputStreamReader(ctrl.getInputStream(), StandardCharsets.UTF_8));
        cw = new BufferedWriter(new OutputStreamWriter(ctrl.getOutputStream(), StandardCharsets.UTF_8));
    }

    private void send(String cmd) throws IOException {
        cw.write(cmd);
        cw.write("\r\n");
        cw.flush();
    }

    private Response readResp() throws IOException {
        String line = cr.readLine();
        if (line == null) throw new EOFException("FTP 服务器断开连接");
        if (line.length() < 3) return readResp();
        Response r = new Response();
        try {
            r.code = Integer.parseInt(line.substring(0, 3));
        } catch (Exception e) {
            throw new IOException("FTP 响应异常：" + line);
        }
        StringBuilder sb = new StringBuilder(line.length() > 4 ? line.substring(4) : line.trim());
        if (line.length() > 3 && line.charAt(3) == '-') {
            String end = line.substring(0, 3) + " ";
            for (int i = 0; i < 200; i++) {
                String l = cr.readLine();
                if (l == null) break;
                if (l.startsWith(end)) {
                    sb.append(" | ").append(l.length() > 4 ? l.substring(4) : l.trim());
                    break;
                }
                if (sb.length() < 400) sb.append(" | ").append(l);
            }
        } else if (line.length() > 4) {
            sb = new StringBuilder(line.substring(4));
        }
        r.msg = sb.toString().trim();
        return r;
    }

    private Socket openDataRaw() throws IOException {
        int port = -1;
        send("EPSV");
        Response r = readResp();
        if (r.code == 229) {
            Matcher m = Pattern.compile("\\(\\|\\|\\|(\\d+)\\|\\)").matcher(r.msg);
            if (m.find()) port = Integer.parseInt(m.group(1));
        }
        if (port <= 0) {
            send("PASV");
            r = readResp();
            if (r.code == 227) {
                Matcher m = Pattern.compile("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").matcher(r.msg);
                if (m.find()) {
                    port = Integer.parseInt(m.group(5)) * 256 + Integer.parseInt(m.group(6));
                }
            } else {
                throw new ReplyException(r.code, "服务器不支持被动模式：" + r.msg);
            }
        }
        if (port <= 0) throw new IOException("无法解析 FTP 被动模式端口");
        Socket d = new Socket();
        d.connect(new InetSocketAddress(s.host, port), 10000);
        d.setSoTimeout(30000);
        return d;
    }

    private void withData(String cmd, Sink sink) throws IOException {
        Socket raw = openDataRaw();
        Response r;
        try {
            send(cmd);
            r = readResp();
        } catch (IOException e) {
            try { raw.close(); } catch (Throwable ignored) {}
            throw e;
        }
        if (r.code != 125 && r.code != 150) {
            try { raw.close(); } catch (Throwable ignored) {}
            throw new ReplyException(r.code, r.msg);
        }
        Socket data = raw;
        try {
            if (tls) {
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket(raw, s.host, s.port > 0 ? s.port : NetManager.defaultPort(s.proto), true);
                ssl.setUseClientMode(true);
                ssl.startHandshake();
                data = ssl;
            }
            sink.read(data.getInputStream());
        } finally {
            try { data.close(); } catch (Throwable ignored) {}
        }
        Response fin = readResp();
        if (fin.code / 100 != 2 && fin.code != 426) {
            throw new ReplyException(fin.code, fin.msg);
        }
    }

    private String textData(String cmd) throws IOException {
        final ByteArrayOutputStream bos = new ByteArrayOutputStream();
        withData(cmd, new Sink() {
            @Override
            public void read(InputStream in) throws IOException {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (bos.size() + n > 4 * 1024 * 1024) break;
                    bos.write(buf, 0, n);
                }
            }
        });
        byte[] bytes = bos.toByteArray();
        String txt = new String(bytes, StandardCharsets.UTF_8);
        if (txt.indexOf('\uFFFD') >= 0) {
            try {
                String gbk = new String(bytes, Charset.forName("GB18030"));
                if (gbk.indexOf('\uFFFD') < 0) txt = gbk;
            } catch (Throwable ignored) {
            }
        }
        return txt;
    }

    public List<FileItem> list(String relPath) throws IOException {
        String base = Location.norm(relPath == null ? "/" : relPath);
        String dir = clean(relPath);
        if (!dir.isEmpty()) {
            send("CWD " + dir);
            Response r = readResp();
            if (r.code / 100 != 2) throw new ReplyException(r.code, "进入目录失败：" + r.msg);
        }

        List<String> lines = null;
        if (mlsdSupported) {
            try {
                lines = splitLines(textData("MLSD"));
            } catch (ReplyException re) {
                if (re.code >= 500 || re.code == 202) {
                    mlsdSupported = false;
                } else {
                    throw re;
                }
            }
        }
        List<FileItem> out;
        if (lines != null) {
            out = parseMlsd(base, lines);
            if (!out.isEmpty()) return out;
        }
        // 退回传统 LIST 解析（Unix / DOS 两种常见格式）
        try {
            send("TYPE A");
            readResp();
        } catch (Throwable ignored) {
        }
        String text;
        try {
            text = textData("LIST -a");
        } catch (ReplyException re) {
            text = textData("LIST");
        }
        return parseList(base, splitLines(text));
    }

    private static List<String> splitLines(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String l : s.split("\r?\n")) {
            if (l != null && !l.trim().isEmpty()) out.add(l);
        }
        return out;
    }

    private List<FileItem> parseMlsd(String base, List<String> lines) {
        List<FileItem> out = new ArrayList<>();
        for (String line : lines) {
            int sp = line.indexOf(' ');
            if (sp <= 0) continue;
            String facts = line.substring(0, sp).toLowerCase(Locale.ROOT);
            String name = line.substring(sp + 1);
            name = name.replace("\r", "");
            if (name.isEmpty() || name.equals(".") || name.equals("..")) continue;
            String type = fact(facts, "type");
            if ("cdir".equals(type) || "pdir".equals(type)) continue;
            boolean isDir = "dir".equals(type) || "mlst".equals(type) && facts.contains("type=dir");
            if (!isDir && type != null && !"file".equals(type)) continue;
            FileItem it = new FileItem();
            it.name = name;
            it.isDir = isDir;
            it.isSmb = false;
            it.netProto = s.proto;
            it.serverId = s.id;
            it.share = "";
            it.path = base + name + (isDir ? "/" : "");
            it.size = parseLong(fact(facts, "size"));
            it.mtime = parseMlsdTime(fact(facts, "modify"));
            it.kind = isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
            out.add(it);
        }
        return out;
    }

    private static String fact(String facts, String key) {
        for (String p : facts.split(";")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).trim().equalsIgnoreCase(key)) return p.substring(i + 1).trim();
        }
        return null;
    }

    private static long parseMlsdTime(String v) {
        if (v == null) return 0;
        String d = v;
        if (d.length() > 14) d = d.substring(0, 14);
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date dt = f.parse(d);
            return dt == null ? 0 : dt.getTime();
        } catch (Throwable t) {
            return 0;
        }
    }

    private List<FileItem> parseList(String base, List<String> lines) {
        List<FileItem> out = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.replace("\r", "");
            if (line.trim().isEmpty() || line.startsWith("total ") || line.startsWith("Total ")) continue;
            FileItem it = parseUnixLine(base, line);
            if (it == null) it = parseDosLine(base, line);
            if (it != null) out.add(it);
        }
        return out;
    }

    private FileItem parseUnixLine(String base, String line) {
        char c0 = line.charAt(0);
        if (c0 != '-' && c0 != 'd' && c0 != 'l') return null;
        // 权限 链接数 属主 属组 大小 月 日 时间/年 名称（名称可含空格）
        List<int[]> toks = new ArrayList<>();
        int i = 0, n = line.length();
        while (i < n && toks.size() < 8) {
            while (i < n && Character.isWhitespace(line.charAt(i))) i++;
            if (i >= n) break;
            int st = i;
            while (i < n && !Character.isWhitespace(line.charAt(i))) i++;
            toks.add(new int[]{st, i});
        }
        if (toks.size() < 8) return null;
        String name = line.substring(i).trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return null;
        int arrow = name.indexOf(" -> ");
        if (c0 == 'l' && arrow > 0) name = name.substring(0, arrow);
        if (name.isEmpty()) return null;
        String perms = line.substring(toks.get(0)[0], toks.get(0)[1]);
        boolean isDir = perms.startsWith("d");
        long size = parseLong(line.substring(toks.get(4)[0], toks.get(4)[1]));
        String mon = line.substring(toks.get(5)[0], toks.get(5)[1]);
        String day = line.substring(toks.get(6)[0], toks.get(6)[1]);
        String yy = line.substring(toks.get(7)[0], toks.get(7)[1]);
        long mtime = 0;
        try {
            boolean hasTime = yy.contains(":");
            SimpleDateFormat f = new SimpleDateFormat(hasTime ? "MMM dd HH:mm" : "MMM dd yyyy", Locale.US);
            Date dt = f.parse(mon + " " + day + " " + yy, new ParsePosition(0));
            if (dt != null) {
                if (hasTime) {
                    // LIST 只给月日时分，没年份：比当前时间晚就按去年算
                    java.util.Calendar cal = java.util.Calendar.getInstance();
                    cal.setTime(dt);
                    cal.set(java.util.Calendar.YEAR, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR));
                    if (cal.getTimeInMillis() > System.currentTimeMillis() + 24L * 3600 * 1000) cal.add(java.util.Calendar.YEAR, -1);
                    dt = cal.getTime();
                }
                mtime = dt.getTime();
            }
        } catch (Throwable ignored) {
        }
        return makeItem(base, name, isDir, size, mtime);
    }

    private FileItem parseDosLine(String base, String line) {
        // 12-18-26  07:55AM       <DIR>          name
        Pattern p = Pattern.compile("^\\s*(\\d{2}-\\d{2}-\\d{2,4})\\s+(\\d{2}:\\d{2}\\s*[APap][Mm])\\s+(<DIR>|\\d+)\\s+(.+)$");
        Matcher m = p.matcher(line);
        if (!m.find()) return null;
        String name = m.group(4).trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return null;
        boolean isDir = "<DIR>".equalsIgnoreCase(m.group(3));
        long size = isDir ? 0 : parseLong(m.group(3));
        long mtime = 0;
        try {
            String d = m.group(1).trim();
            String fmt = d.length() <= 8 ? "MM-dd-yy hh:mmaa" : "MM-dd-yyyy hh:mmaa";
            SimpleDateFormat f = new SimpleDateFormat(fmt, Locale.US);
            Date dt = f.parse(d + " " + m.group(2).replace(" ", "").toLowerCase(Locale.ROOT));
            if (dt != null) mtime = dt.getTime();
        } catch (Throwable ignored) {
        }
        return makeItem(base, name, isDir, size, mtime);
    }

    private FileItem makeItem(String base, String name, boolean isDir, long size, long mtime) {
        FileItem it = new FileItem();
        it.name = name;
        it.isDir = isDir;
        it.isSmb = false;
        it.netProto = s.proto;
        it.serverId = s.id;
        it.share = "";
        it.path = base + name + (isDir ? "/" : "");
        it.size = isDir ? 0 : Math.max(0, size);
        it.mtime = mtime;
        it.kind = isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
        return it;
    }

    private static long parseLong(String v) {
        try {
            return Long.parseLong(v.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String clean(String p) {
        if (p == null) return "";
        String r = p.replace('\\', '/');
        while (r.startsWith("/")) r = r.substring(1);
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        if (r.contains("\r") || r.contains("\n")) r = r.replace("\r", "").replace("\n", "");
        return r;
    }

    public void download(String relFile, File dest, ZipUtil.Progress prog) throws IOException {
        final File outFile = dest;
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try {
            send("TYPE I");
            readResp();
        } catch (Throwable ignored) {
        }
        final long totalHint = 0;
        withData("RETR " + clean(relFile), new Sink() {
            @Override
            public void read(InputStream in) throws IOException {
                try (FileOutputStream os = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    long done = 0, last = 0;
                    while ((n = in.read(buf)) > 0) {
                        os.write(buf, 0, n);
                        done += n;
                        if (prog != null && System.currentTimeMillis() - last > 100) {
                            last = System.currentTimeMillis();
                            prog.onProgress("下载中  " + Ui.fmtSize(done), done, totalHint);
                        }
                    }
                    os.flush();
                }
            }
        });
    }

    /** 在线播放/预览用：从 offset 开始打开远程数据流；关闭流时自动关闭 FTP 控制连接 */
    public InputStream openStream(String relFile, long offset) throws IOException {
        try {
            send("TYPE I");
            readResp();
        } catch (Throwable ignored) {
        }
        Socket raw = openDataRaw();
        boolean restOk = false;
        try {
            if (offset > 0) {
                send("REST " + offset);
                Response rr = readResp();
                restOk = (rr.code / 100 == 3);
            }
            send("RETR " + clean(relFile));
            Response r = readResp();
            if (r.code != 125 && r.code != 150) {
                try { raw.close(); } catch (Throwable ignored) {}
                throw new ReplyException(r.code, r.msg);
            }
        } catch (IOException e) {
            try { raw.close(); } catch (Throwable ignored) {}
            throw e;
        }
        Socket data = raw;
        try {
            if (tls) {
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket(raw, s.host, s.port > 0 ? s.port : NetManager.defaultPort(s.proto), true);
                ssl.setUseClientMode(true);
                ssl.startHandshake();
                data = ssl;
            }
            InputStream in = data.getInputStream();
            long skip = restOk ? 0 : offset;
            while (skip > 0) {
                long n = in.skip(skip);
                if (n <= 0) {
                    if (in.read() < 0) break;
                    n = 1;
                }
                skip -= n;
            }
            final Socket finalData = data;
            return new FilterInputStream(in) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        try { finalData.close(); } catch (Throwable ignored) {}
                        FtpClient.this.close();
                    }
                }
            };
        } catch (IOException e) {
            try { data.close(); } catch (Throwable ignored) {}
            close();
            throw e;
        }
    }

    private void withDataUpload(String cmd, final File src, final ZipUtil.Progress prog) throws IOException {
        Socket raw = openDataRaw();
        Response r;
        try {
            send(cmd);
            r = readResp();
        } catch (IOException e) {
            try { raw.close(); } catch (Throwable ignored) {}
            throw e;
        }
        if (r.code != 125 && r.code != 150) {
            try { raw.close(); } catch (Throwable ignored) {}
            throw new ReplyException(r.code, r.msg);
        }
        Socket data = raw;
        try {
            if (tls) {
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket(raw, s.host, s.port > 0 ? s.port : NetManager.defaultPort(s.proto), true);
                ssl.setUseClientMode(true);
                ssl.startHandshake();
                data = ssl;
            }
            OutputStream os = data.getOutputStream();
            try (InputStream in = new java.io.FileInputStream(src)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                long done = 0, last = 0;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    done += n;
                    if (prog != null && System.currentTimeMillis() - last > 100) {
                        last = System.currentTimeMillis();
                        prog.onProgress("上传中  " + Ui.fmtSize(done) + " / " + Ui.fmtSize(src.length()), done, src.length());
                    }
                }
            }
            os.flush();
            try { os.close(); } catch (Throwable ignored) {}
        } finally {
            try { data.close(); } catch (Throwable ignored) {}
        }
        Response fin = readResp();
        if (fin.code / 100 != 2 && fin.code != 426) {
            throw new ReplyException(fin.code, fin.msg);
        }
    }

    public void upload(File local, String relFile, ZipUtil.Progress prog) throws IOException {
        try {
            send("TYPE I");
            readResp();
        } catch (Throwable ignored) {
        }
        withDataUpload("STOR " + clean(relFile), local, prog);
    }

    public void delete(String relPath, boolean isDir) throws IOException {
        send((isDir ? "RMD " : "DELE ") + clean(relPath));
        Response r = readResp();
        if (r.code / 100 != 2) throw new ReplyException(r.code, "删除失败：" + r.msg);
    }

    public void mkdir(String relDir) throws IOException {
        send("MKD " + clean(relDir));
        Response r = readResp();
        if (r.code / 100 != 2 && r.code != 550) throw new ReplyException(r.code, "创建文件夹失败：" + r.msg);
    }

    public void rename(String oldRel, String newRel) throws IOException {
        send("RNFR " + clean(oldRel));
        Response r = readResp();
        if (r.code != 350 && r.code / 100 != 3) throw new ReplyException(r.code, "重命名失败：" + r.msg);
        send("RNTO " + clean(newRel));
        r = readResp();
        if (r.code / 100 != 2) throw new ReplyException(r.code, "重命名失败：" + r.msg);
    }

    @Override
    public void close() {
        try {
            if (cw != null) {
                send("QUIT");
            }
        } catch (Throwable ignored) {
        }
        try { if (cr != null) cr.close(); } catch (Throwable ignored) {}
        try { if (cw != null) cw.close(); } catch (Throwable ignored) {}
        try { if (ctrl != null) ctrl.close(); } catch (Throwable ignored) {}
    }

    static SSLSocketFactory trustAllFactory() throws IOException {
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }}, new SecureRandom());
            return sc.getSocketFactory();
        } catch (Exception e) {
            throw new IOException("初始化 TLS 失败：" + e.getMessage());
        }
    }
}
