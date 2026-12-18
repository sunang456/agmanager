package com.cxfile.manager;

import android.util.Base64;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** 轻量 WebDAV 客户端（HTTP / HTTPS）：PROPFIND 浏览、GET 下载、PUT 上传、DELETE、MKCOL、MOVE。
 *  使用自带 Socket 传输，避开 Android HttpURLConnection 不允许 PROPFIND/MKCOL/MOVE 的限制。 */
public class WebDavClient {
    private static final String PROPFIND_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>";

    private final NetManager.Server s;
    private final boolean https;
    private SSLSocketFactory sslFactory;

    private static class Resp {
        int code;
        String location;
        long contentLength = -1;
        InputStream in;
        Socket sock;

        void close() {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (sock != null) sock.close(); } catch (Throwable ignored) {}
        }
    }

    /** 解析 chunked 响应体 */
    private static class ChunkedIn extends InputStream {
        private final InputStream in;
        private long remaining = 0;
        private boolean eof = false;

        ChunkedIn(InputStream in) {
            this.in = in;
        }

        private boolean nextChunk() throws IOException {
            if (eof) return false;
            String line = readLine(in);
            if (line == null) {
                eof = true;
                return false;
            }
            int semi = line.indexOf(';');
            if (semi >= 0) line = line.substring(0, semi);
            line = line.trim();
            if (line.isEmpty()) {
                line = readLine(in);
                if (line == null) {
                    eof = true;
                    return false;
                }
            }
            long sz;
            try {
                sz = Long.parseLong(line, 16);
            } catch (Exception e) {
                throw new IOException("分块编码无效：" + line);
            }
            if (sz <= 0) {
                String l;
                while ((l = readLine(in)) != null && !l.isEmpty()) {
                }
                eof = true;
                return false;
            }
            remaining = sz;
            return true;
        }

        private void consumeCrlf() throws IOException {
            int a = in.read();
            if (a == '\r') in.read();
        }

        @Override
        public int read() throws IOException {
            if (eof) return -1;
            if (remaining == 0 && !nextChunk()) return -1;
            int b = in.read();
            if (b < 0) {
                eof = true;
                return -1;
            }
            remaining--;
            if (remaining == 0) consumeCrlf();
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (eof) return -1;
            if (len == 0) return 0;
            if (remaining == 0 && !nextChunk()) return -1;
            int n = in.read(b, off, (int) Math.min(len, remaining));
            if (n < 0) {
                eof = true;
                return -1;
            }
            remaining -= n;
            if (remaining == 0) consumeCrlf();
            return n;
        }

        @Override
        public void close() {
            // 底层连接由 Resp 统一关闭
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int b;
        boolean any = false;
        while ((b = in.read()) >= 0) {
            any = true;
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
            if (bos.size() > 64 * 1024) throw new IOException("HTTP 响应头过长");
        }
        if (!any && bos.size() == 0) return null;
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public WebDavClient(NetManager.Server server) throws IOException {
        this.s = server;
        this.https = (server.proto == NetManager.PROTO_WEBDAVS);
        if (https) sslFactory = FtpClient.trustAllFactory();
    }

    private int port() {
        return s.port > 0 ? s.port : (https ? 443 : 80);
    }

    private String origin() {
        String scheme = https ? "https" : "http";
        int p = port();
        boolean def = (https && p == 443) || (!https && p == 80);
        return scheme + "://" + s.host + (def ? "" : ":" + p);
    }

    private String basePath() {
        String p = s.path == null ? "/" : s.path.trim();
        if (!p.startsWith("/")) p = "/" + p;
        p = Location.norm(p);
        return p; // always starts and ends with "/"
    }

    private String baseUrl() {
        return origin() + basePath();
    }

    private static String encodeSeg(String seg) {
        try {
            return URLEncoder.encode(seg, "UTF-8").replace("+", "%20");
        } catch (Throwable t) {
            return seg;
        }
    }

    /** relPath 为服务器根目录内的相对路径（以 / 开头，目录以 / 结尾） */
    private String urlFor(String relPath, boolean dir) {
        StringBuilder sb = new StringBuilder(baseUrl());
        String r = relPath == null ? "" : relPath.replace('\\', '/');
        while (r.startsWith("/")) r = r.substring(1);
        String[] parts = r.split("/");
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            sb.append(encodeSeg(p)).append('/');
        }
        if (!dir && sb.length() > baseUrl().length() && sb.charAt(sb.length() - 1) == '/') {
            sb.deleteCharAt(sb.length() - 1);
        }
        return sb.toString();
    }

    /** 发送一次 HTTP/1.1 请求并读取状态行与响应头；响应体留在 Resp.in（chunked 已自动解码） */
    private Resp sendRaw(String urlStr, String method, byte[] body, String depth, String destination,
                         String contentType, String overwrite, File uploadFile, ZipUtil.Progress prog) throws IOException {
        return sendRaw(urlStr, method, body, depth, destination, contentType, overwrite, uploadFile, prog, null);
    }

    private Resp sendRaw(String urlStr, String method, byte[] body, String depth, String destination,
                         String contentType, String overwrite, File uploadFile, ZipUtil.Progress prog,
                         String rangeHeader) throws IOException {
        URL u = new URL(urlStr);
        boolean tls = "https".equalsIgnoreCase(u.getProtocol());
        String host = u.getHost();
        int p = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String path = u.getFile();
        if (path == null || path.isEmpty()) path = "/";
        boolean def = (tls && p == 443) || (!tls && p == 80);
        String hostHeader = host + (def ? "" : ":" + p);

        Socket sock = new Socket();
        try {
            sock.connect(new InetSocketAddress(host, p), 10000);
            sock.setSoTimeout(25000);
            sock.setKeepAlive(true);
            if (tls) {
                SSLSocket ssl = (SSLSocket) sslFactory.createSocket(sock, host, p, true);
                ssl.setUseClientMode(true);
                ssl.setSoTimeout(25000);
                ssl.startHandshake();
                sock = ssl;
            }
            OutputStream out = sock.getOutputStream();
            StringBuilder h = new StringBuilder();
            h.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            h.append("Host: ").append(hostHeader).append("\r\n");
            h.append("User-Agent: AGManager/1.6\r\n");
            h.append("Accept: */*\r\n");
            h.append("Accept-Encoding: identity\r\n");
            h.append("Connection: close\r\n");
            if (s.user != null && !s.user.trim().isEmpty()) {
                String token = s.user.trim() + ":" + (s.pass == null ? "" : s.pass);
                h.append("Authorization: Basic ")
                        .append(Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))
                        .append("\r\n");
            }
            if (depth != null) h.append("Depth: ").append(depth).append("\r\n");
            if (destination != null) h.append("Destination: ").append(destination).append("\r\n");
            if (overwrite != null) h.append("Overwrite: ").append(overwrite).append("\r\n");
            if (contentType != null) h.append("Content-Type: ").append(contentType).append("\r\n");
            if (rangeHeader != null && !rangeHeader.isEmpty()) h.append("Range: ").append(rangeHeader).append("\r\n");
            long len = -1;
            if (body != null) len = body.length;
            else if (uploadFile != null) len = uploadFile.length();
            if (len >= 0) h.append("Content-Length: ").append(len).append("\r\n");
            h.append("\r\n");
            out.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (body != null) {
                out.write(body);
            } else if (uploadFile != null) {
                long done = 0, last = 0;
                long total = uploadFile.length();
                try (InputStream in = new FileInputStream(uploadFile)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (prog != null && System.currentTimeMillis() - last > 100) {
                            last = System.currentTimeMillis();
                            prog.onProgress("上传中  " + Ui.fmtSize(done) + " / " + Ui.fmtSize(total), done, total);
                        }
                    }
                }
            }
            out.flush();

            BufferedInputStream bin = new BufferedInputStream(sock.getInputStream(), 64 * 1024);
            for (int attempts = 0; attempts < 3; attempts++) {
                String status = readLine(bin);
                if (status == null) throw new IOException("WebDAV 服务器断开连接");
                String[] sp = status.split(" ");
                if (sp.length < 2) throw new IOException("HTTP 响应异常：" + status);
                int code;
                try {
                    code = Integer.parseInt(sp[1].trim());
                } catch (Exception e) {
                    throw new IOException("HTTP 响应异常：" + status);
                }
                Map<String, String> headers = new HashMap<>();
                String line;
                while ((line = readLine(bin)) != null && !line.isEmpty()) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
                    }
                }
                if (code >= 100 && code < 200 && code != 101) {
                    continue; // 忽略 100 Continue
                }
                Resp r = new Resp();
                r.code = code;
                r.location = headers.get("location");
                String te = headers.get("transfer-encoding");
                String cl = headers.get("content-length");
                if (cl != null) {
                    try {
                        r.contentLength = Long.parseLong(cl.trim());
                    } catch (Throwable ignored) {
                    }
                }
                InputStream bodyIn = bin;
                if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
                    bodyIn = new ChunkedIn(bin);
                    r.contentLength = -1;
                }
                r.in = bodyIn;
                r.sock = sock;
                return r;
            }
            throw new IOException("HTTP 响应异常");
        } catch (IOException e) {
            try { sock.close(); } catch (Throwable ignored) {}
            throw e;
        } catch (RuntimeException e) {
            try { sock.close(); } catch (Throwable ignored) {}
            throw new IOException("请求失败：" + e.getMessage());
        }
    }

    private Resp request(String method, String url, byte[] body, String depth, String destination, String contentType, String overwrite, String rangeHeader) throws IOException {
        String cur = url;
        for (int i = 0; i < 4; i++) {
            Resp r = sendRaw(cur, method, body, depth, destination, contentType, overwrite, null, null, rangeHeader);
            int code = r.code;
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = r.location;
                r.close();
                if (loc == null || loc.isEmpty()) throw new IOException("HTTP " + code + " 重定向缺少 Location");
                cur = new URL(new URL(cur), loc).toString();
                if (code == 303 && !"GET".equals(method)) {
                    method = "GET";
                    body = null;
                }
                continue;
            }
            return r;
        }
        throw new IOException("重定向次数过多");
    }

    private Resp request(String method, String url, byte[] body, String depth, String destination, String contentType) throws IOException {
        return request(method, url, body, depth, destination, contentType, null, null);
    }

    private Resp request(String method, String url, byte[] body, String depth, String destination, String contentType, String overwrite) throws IOException {
        return request(method, url, body, depth, destination, contentType, overwrite, null);
    }

    /** 在线播放/预览用：从 offset 开始打开远程文件流（带 Range，服务器不支持 Range 时本地跳过） */
    public InputStream openStream(String relFile, long offset) throws IOException {
        return openStream(relFile, offset, -1);
    }

    /** 从 offset 到 endInclusive（含）打开远程文件流；endInclusive < offset 表示只指定起点、读到文件末尾 */
    public InputStream openStream(String relFile, long offset, long endInclusive) throws IOException {
        String url = urlFor(relFile, false);
        final Resp r;
        String rangeHeader = null;
        if (endInclusive >= offset) {
            rangeHeader = "bytes=" + offset + "-" + endInclusive;
        } else if (offset > 0) {
            rangeHeader = "bytes=" + offset + "-";
        }
        try {
            r = request("GET", url, null, null, null, null, null, rangeHeader);
        } catch (IOException e) {
            throw new IOException("无法连接 WebDAV 服务器：" + e.getMessage());
        }
        if (r.code != 200 && r.code != 206) {
            String err = errorFrom(r, r.code);
            r.close();
            throw new IOException(err);
        }
        long skip = (offset > 0 && r.code == 200) ? offset : 0;
        while (skip > 0) {
            InputStream in = r.in;
            long n = in.skip(skip);
            if (n <= 0) {
                if (in.read() < 0) break;
                n = 1;
            }
            skip -= n;
        }
        return new FilterInputStream(r.in) {
            @Override
            public void close() throws IOException {
                try {
                    super.close();
                } finally {
                    r.close();
                }
            }
        };
    }

    private String readText(Resp r, int max) {
        if (r == null || r.in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = r.in.read(buf)) > 0) {
                int keep = Math.min(n, max - bos.size());
                if (keep > 0) bos.write(buf, 0, keep);
                if (bos.size() >= max) break;
            }
        } catch (Throwable ignored) {
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private String errorFrom(Resp r, int code) {
        String snippet = "";
        try {
            snippet = readText(r, 400).replace('\r', ' ').replace('\n', ' ').trim();
        } catch (Throwable ignored) {
        }
        String head;
        if (code == 401 || code == 403) head = "WebDAV 认证失败或没有权限（HTTP " + code + "）";
        else if (code == 404) head = "WebDAV 路径不存在（HTTP 404）";
        else if (code == 405) head = "服务器不支持该 WebDAV 操作（HTTP 405）";
        else if (code == 409) head = "WebDAV 目标父目录不存在（HTTP 409）";
        else if (code == 507) head = "WebDAV 服务器空间不足（HTTP 507）";
        else head = "WebDAV 请求失败（HTTP " + code + "）";
        if (snippet.length() > 120) snippet = snippet.substring(0, 120) + "…";
        return snippet.isEmpty() ? head : head + "：" + snippet;
    }

    private static String localName(XmlPullParser p) {
        String n = p.getName();
        if (n == null) return "";
        int i = n.indexOf(':');
        return i >= 0 ? n.substring(i + 1) : n;
    }

    private static String decodePath(String path) {
        try {
            return URLDecoder.decode(path.replace("+", "%2B"), "UTF-8");
        } catch (Throwable t) {
            return path;
        }
    }

    private static String stripSlash(String p) {
        if (p == null) return "";
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p;
    }

    private static long parseLong(String v) {
        try {
            return Long.parseLong(v.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private static long parseHttpDate(String v) {
        if (v == null) return 0;
        String t = v.trim();
        String[] patterns = {"EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss"};
        for (String pat : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(pat, Locale.US);
                if (pat.endsWith("'Z'")) f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(t);
                if (d != null) return d.getTime();
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    public List<FileItem> list(String relPath) throws IOException {
        String base = Location.norm(relPath == null ? "/" : relPath);
        String dirUrl = urlFor(base, true);
        Resp r;
        try {
            r = request("PROPFIND", dirUrl, PROPFIND_BODY.getBytes(StandardCharsets.UTF_8), "1", null, "application/xml; charset=utf-8");
        } catch (IOException e) {
            throw new IOException("无法连接 WebDAV 服务器：" + e.getMessage());
        }
        int code = r.code;
        if (code != 207 && code != 200) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        String xml = readText(r, 4 * 1024 * 1024);
        r.close();
        List<FileItem> out = new ArrayList<>();
        try {
            parseMultiStatus(xml, dirUrl, base, out);
        } catch (Exception e) {
            throw new IOException("解析 WebDAV 目录失败：" + e.getMessage());
        }
        return out;
    }

    private void parseMultiStatus(String xml, String requestUrl, String relBase, List<FileItem> out) throws Exception {
        XmlPullParser p = Xml.newPullParser();
        try {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        } catch (Throwable ignored) {
        }
        p.setInput(new StringReader(xml));
        String href = null;
        boolean isDir = false, inPropstat = false, inProp = false, inResp = false;
        long size = -1, mtime = 0;
        while (true) {
            int ev = p.getEventType();
            if (ev == XmlPullParser.END_DOCUMENT) break;
            if (ev == XmlPullParser.START_TAG) {
                String name = localName(p);
                if ("response".equals(name)) {
                    inResp = true;
                    href = null;
                    isDir = false;
                    inPropstat = false;
                    inProp = false;
                    size = -1;
                    mtime = 0;
                } else if (inResp) {
                    if ("href".equals(name) && !inProp) {
                        href = p.nextText();
                        continue;
                    } else if ("propstat".equals(name)) {
                        inPropstat = true;
                    } else if ("prop".equals(name) && inPropstat) {
                        inProp = true;
                    } else if (inProp && "collection".equals(name)) {
                        isDir = true;
                    } else if (inProp && "getcontentlength".equals(name)) {
                        String t = p.nextText();
                        size = parseLong(t);
                        continue;
                    } else if (inProp && "getlastmodified".equals(name)) {
                        String t = p.nextText();
                        mtime = parseHttpDate(t);
                        continue;
                    }
                }
            } else if (ev == XmlPullParser.END_TAG) {
                String name = localName(p);
                if ("prop".equals(name)) {
                    inProp = false;
                } else if ("propstat".equals(name)) {
                    inPropstat = false;
                } else if ("response".equals(name) && inResp) {
                    addDavItem(href, requestUrl, relBase, isDir, size, mtime, out);
                    inResp = false;
                }
            }
            p.next();
        }
    }

    private void addDavItem(String href, String requestUrl, String relBase, boolean isDir, long size, long mtime, List<FileItem> out) {
        if (href == null || href.trim().isEmpty()) return;
        String decoded;
        try {
            URL u = new URL(new URL(requestUrl), href.trim());
            decoded = decodePath(u.getPath());
        } catch (Throwable t) {
            decoded = decodePath(href.trim());
        }
        if (decoded == null) return;
        decoded = decoded.replace('\\', '/');
        String baseRootPath = stripSlash(decodePath(basePath()));
        String curFull = baseRootPath + (relBase == null ? "" : relBase);
        String curNorm = stripSlash(curFull);
        String hNorm = stripSlash(decoded);
        if (hNorm.equals(curNorm)) return; // 自身目录
        String baseNorm = stripSlash(decodePath(basePath()));
        String rel;
        if (!baseNorm.isEmpty() && hNorm.startsWith(baseNorm + "/")) {
            rel = hNorm.substring(baseNorm.length() + 1);
        } else if (hNorm.startsWith(baseRootPath + "/")) {
            rel = hNorm.substring(baseRootPath.length() + 1);
        } else {
            // 有些服务器返回相对/简化 href，直接取最后一段
            int slash = hNorm.lastIndexOf('/');
            rel = slash >= 0 ? hNorm.substring(slash + 1) : hNorm;
        }
        if (rel.isEmpty()) return;
        int slash = rel.lastIndexOf('/');
        String name = slash >= 0 ? rel.substring(slash + 1) : rel;
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return;
        FileItem it = new FileItem();
        it.name = name;
        it.isDir = isDir;
        it.isSmb = false;
        it.netProto = s.proto;
        it.serverId = s.id;
        it.share = "";
        it.path = Location.norm(relBase) + rel + (isDir ? "/" : "");
        it.size = isDir ? 0 : Math.max(0, size);
        it.mtime = mtime;
        it.kind = isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
        out.add(it);
    }

    public void download(String relFile, File dest, ZipUtil.Progress prog) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        String url = urlFor(relFile, false);
        Resp r;
        try {
            r = request("GET", url, null, null, null, null);
        } catch (IOException e) {
            throw new IOException("无法连接 WebDAV 服务器：" + e.getMessage());
        }
        int code = r.code;
        if (code != 200) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        long total = r.contentLength;
        long done = 0, last = 0;
        try (InputStream in = r.in; OutputStream os = new FileOutputStream(dest)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                done += n;
                if (prog != null && System.currentTimeMillis() - last > 100) {
                    last = System.currentTimeMillis();
                    prog.onProgress("下载中  " + Ui.fmtSize(done) + (total > 0 ? " / " + Ui.fmtSize(total) : ""), done, total);
                }
            }
            os.flush();
        } catch (IOException e) {
            try { dest.delete(); } catch (Throwable ignored) {}
            throw e;
        } finally {
            r.close();
        }
    }

    public void upload(File local, String relFile, ZipUtil.Progress prog) throws IOException {
        String url = urlFor(relFile, false);
        Resp r;
        try {
            r = sendRaw(url, "PUT", null, null, null, "application/octet-stream", null, local, prog);
        } catch (IOException e) {
            throw new IOException("无法连接 WebDAV 服务器：" + e.getMessage());
        }
        int code = r.code;
        if (code != 200 && code != 201 && code != 204) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        r.close();
    }

    public void delete(String relPath, boolean isDir) throws IOException {
        String url = urlFor(relPath, isDir);
        Resp r = request("DELETE", url, null, null, null, null);
        int code = r.code;
        if (code != 200 && code != 202 && code != 204 && code != 404) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        r.close();
    }

    public void mkdir(String relDir) throws IOException {
        String url = urlFor(relDir, true);
        Resp r = request("MKCOL", url, null, null, null, null);
        int code = r.code;
        if (code != 200 && code != 201 && code != 204 && code != 405) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        r.close();
    }

    public void rename(String oldRel, String newRel, boolean isDir) throws IOException {
        String src = urlFor(oldRel, isDir);
        String dst = urlFor(newRel, isDir);
        Resp r = request("MOVE", src, null, null, dst, null, "F");
        int code = r.code;
        if (code == 412) {
            r.close();
            throw new IOException("已存在同名项目");
        }
        if (code != 200 && code != 201 && code != 204) {
            String err = errorFrom(r, code);
            r.close();
            throw new IOException(err);
        }
        r.close();
    }
}