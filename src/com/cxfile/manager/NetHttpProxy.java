package com.cxfile.manager;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地 127.0.0.1 迷你 HTTP 代理（支持 Range），给 FTP / FTPS / WebDAV 的图片、音频、视频在线预览用。
 * 内置查看器通过 http://127.0.0.1:port/f/<token> 按需读取远程文件，不需要先整包下载到应用缓存。
 */
public class NetHttpProxy {

    private static class Entry {
        String serverId;
        String relPath;
        long size;
    }

    private static ServerSocket serverSocket;
    private static int port = -1;
    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(8);

    public static synchronized String urlFor(String serverId, String relPath, long size) {
        if (serverSocket == null) start();
        if (serverSocket == null) return null;
        String token = md5(serverId + "|" + relPath);
        if (!ENTRIES.containsKey(token)) {
            Entry e = new Entry();
            e.serverId = serverId;
            e.relPath = relPath;
            e.size = size;
            ENTRIES.put(token, e);
        } else if (size > 0) {
            ENTRIES.get(token).size = size;
        }
        return "http://127.0.0.1:" + port + "/f/" + token;
    }

    private static void start() {
        try {
            serverSocket = new ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"));
            port = serverSocket.getLocalPort();
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            final Socket s = serverSocket.accept();
                            POOL.execute(new Runnable() {
                                @Override
                                public void run() {
                                    handle(s);
                                }
                            });
                        } catch (Throwable e) {
                            if (serverSocket == null || serverSocket.isClosed()) break;
                        }
                    }
                }
            }, "net-http-accept");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) {
            serverSocket = null;
        }
    }

    private static void handle(Socket sock) {
        try {
            sock.setSoTimeout(30000);
            sock.setTcpNoDelay(true);
            BufferedReader br = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.ISO_8859_1));
            String requestLine = br.readLine();
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1];
            String token = path.substring(path.lastIndexOf('/') + 1);
            int q = token.indexOf('?');
            if (q >= 0) token = token.substring(0, q);

            long rangeStart = -1, rangeEnd = -1;
            boolean hasRange = false;
            String h;
            while ((h = br.readLine()) != null && !h.isEmpty()) {
                String lower = h.toLowerCase(Locale.ROOT);
                if (lower.startsWith("range:")) {
                    String v = h.substring(6).trim();
                    if (v.startsWith("bytes=")) {
                        v = v.substring(6);
                        int comma = v.indexOf(',');
                        if (comma >= 0) v = v.substring(0, comma);
                        int dash = v.indexOf('-');
                        if (dash >= 0) {
                            try {
                                String a = v.substring(0, dash).trim();
                                String b = v.substring(dash + 1).trim();
                                if (!a.isEmpty()) {
                                    rangeStart = Long.parseLong(a);
                                    hasRange = true;
                                }
                                if (!b.isEmpty()) rangeEnd = Long.parseLong(b);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
            }

            OutputStream os = sock.getOutputStream();
            Entry e = ENTRIES.get(token);
            NetManager.Server srv = e == null ? null : NetManager.find(e.serverId);
            if (e == null || srv == null) {
                os.write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                os.flush();
                return;
            }
            long total = e.size;
            if (total <= 0) {
                // 大小未知：退化为普通 200 响应，直接把远程流透传给播放器/查看器
                if (!method.equalsIgnoreCase("HEAD")) {
                    try (InputStream in = NetManager.openStream(srv, e.relPath, 0)) {
                        String mime = mimeOf(e.relPath);
                        String hdr = "HTTP/1.1 200 OK\r\nContent-Type: " + mime
                                + "\r\nAccept-Ranges: none\r\nConnection: close\r\n\r\n";
                        os.write(hdr.getBytes(StandardCharsets.ISO_8859_1));
                        os.flush();
                        byte[] buf = new byte[64 * 1024];
                        int r;
                        while ((r = in.read(buf)) > 0) {
                            os.write(buf, 0, r);
                        }
                        os.flush();
                    } catch (Throwable ignored) {
                    }
                } else {
                    os.write(("HTTP/1.1 200 OK\r\nContent-Type: " + mimeOf(e.relPath) + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                    os.flush();
                }
                return;
            }
            long start, end;
            if (hasRange && rangeStart >= 0) {
                start = rangeStart;
                end = (rangeEnd < 0 || rangeEnd >= total) ? total - 1 : rangeEnd;
                if (start >= total) start = total - 1;
            } else if (hasRange && rangeStart < 0 && rangeEnd > 0) {
                long n = Math.min(rangeEnd, total);
                start = total - n;
                end = total - 1;
            } else {
                start = 0;
                end = total - 1;
                hasRange = false;
            }
            long len = end - start + 1;
            String mime = mimeOf(e.relPath);
            StringBuilder hdr = new StringBuilder();
            hdr.append(hasRange ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
            hdr.append("Content-Type: ").append(mime).append("\r\n");
            hdr.append("Accept-Ranges: bytes\r\n");
            if (hasRange) {
                hdr.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n");
            }
            hdr.append("Content-Length: ").append(len).append("\r\n");
            hdr.append("Connection: close\r\n\r\n");
            os.write(hdr.toString().getBytes(StandardCharsets.ISO_8859_1));
            os.flush();
            if (method.equalsIgnoreCase("HEAD")) return;

            try (InputStream in = NetManager.openStream(srv, e.relPath, start)) {
                byte[] buf = new byte[64 * 1024];
                long left = len;
                while (left > 0) {
                    int want = (int) Math.min(buf.length, left);
                    int r = in.read(buf, 0, want);
                    if (r <= 0) break;
                    os.write(buf, 0, r);
                    left -= r;
                }
                os.flush();
            } catch (Throwable ignored) {
                // 客户端提前断开或网络波动
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                sock.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mov")) return "video/quicktime";
        if (n.endsWith(".3gp")) return "video/3gpp";
        if (n.endsWith(".ts")) return "video/mp2t";
        if (n.endsWith(".avi")) return "video/x-msvideo";
        if (n.endsWith(".flv")) return "video/x-flv";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".bmp")) return "image/bmp";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".flac")) return "audio/flac";
        if (n.endsWith(".ogg") || n.endsWith(".oga")) return "audio/ogg";
        if (n.endsWith(".m4a") || n.endsWith(".aac")) return "audio/mp4";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}