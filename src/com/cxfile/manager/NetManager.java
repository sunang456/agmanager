package com.cxfile.manager;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** FTP / FTPS / WebDAV 网络服务器配置与统一操作入口 */
public class NetManager {
    public static final int PROTO_FTP = 1;
    public static final int PROTO_FTPS = 2;
    public static final int PROTO_WEBDAV = 3;
    public static final int PROTO_WEBDAVS = 4;

    public static class Server {
        public String id;
        public String name;
        public int proto = PROTO_FTP;
        public String host = "";
        public int port = 0; // 0 = 使用协议默认端口
        public String user = "";
        public String pass = "";
        public String path = "/"; // 起始目录（服务器上的根路径）

        public String label() {
            return (name != null && !name.isEmpty()) ? name : host;
        }

        public int effectivePort() {
            return port > 0 ? port : NetManager.defaultPort(proto);
        }
    }

    private static List<Server> servers;

    public static int defaultPort(int proto) {
        switch (proto) {
            case PROTO_FTP:
            case PROTO_FTPS:
                return 21;
            case PROTO_WEBDAV:
                return 80;
            case PROTO_WEBDAVS:
                return 443;
            default:
                return 21;
        }
    }

    public static String scheme(int proto) {
        switch (proto) {
            case PROTO_FTP: return "ftp";
            case PROTO_FTPS: return "ftps";
            case PROTO_WEBDAV: return "http";
            case PROTO_WEBDAVS: return "https";
            default: return "ftp";
        }
    }

    public static String protoName(int proto) {
        switch (proto) {
            case PROTO_FTP: return "FTP";
            case PROTO_FTPS: return "FTPS";
            case PROTO_WEBDAV: return "WebDAV";
            case PROTO_WEBDAVS: return "WebDAV HTTPS";
            default: return "FTP";
        }
    }

    public static String protoLongName(int proto) {
        switch (proto) {
            case PROTO_FTP: return "FTP";
            case PROTO_FTPS: return "FTPS (TLS)";
            case PROTO_WEBDAV: return "WebDAV (HTTP)";
            case PROTO_WEBDAVS: return "WebDAV (HTTPS)";
            default: return "FTP";
        }
    }

    public static boolean isFtp(int proto) {
        return proto == PROTO_FTP || proto == PROTO_FTPS;
    }

    public static String hostPort(Server s) {
        int p = s.effectivePort();
        if (p == defaultPort(s.proto)) return s.host;
        return s.host + ":" + p;
    }

    public static String displayUrl(Server s) {
        String base = scheme(s.proto) + "://" + hostPort(s);
        if (s.proto == PROTO_WEBDAV || s.proto == PROTO_WEBDAVS) {
            String r = Location.norm(s.path == null ? "/" : s.path);
            if (!"/".equals(r)) base += r.substring(0, r.length() - 1);
        }
        return base;
    }

    public static synchronized void load(Context c) {
        if (servers != null) return;
        servers = new ArrayList<>();
        try {
            SharedPreferences sp = c.getApplicationContext().getSharedPreferences("net", Context.MODE_PRIVATE);
            String json = sp.getString("servers", "[]");
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Server s = new Server();
                s.id = o.optString("id");
                s.name = o.optString("name");
                s.proto = o.optInt("proto", PROTO_FTP);
                s.host = o.optString("host");
                s.port = o.optInt("port", 0);
                s.user = o.optString("user");
                s.pass = o.optString("pass");
                s.path = o.optString("path", "/");
                if (s.path == null || s.path.isEmpty()) s.path = "/";
                servers.add(s);
            }
        } catch (Throwable ignored) {
        }
    }

    public static synchronized void save(Context c) {
        JSONArray arr = new JSONArray();
        try {
            if (servers != null) {
                for (Server s : servers) {
                    JSONObject o = new JSONObject();
                    o.put("id", s.id);
                    o.put("name", s.name);
                    o.put("proto", s.proto);
                    o.put("host", s.host);
                    o.put("port", s.port);
                    o.put("user", s.user);
                    o.put("pass", s.pass);
                    o.put("path", s.path);
                    arr.put(o);
                }
            }
        } catch (Throwable ignored) {
        }
        c.getApplicationContext().getSharedPreferences("net", Context.MODE_PRIVATE).edit().putString("servers", arr.toString()).apply();
    }

    public static synchronized List<Server> servers() {
        if (servers == null) servers = new ArrayList<>();
        return servers;
    }

    public static synchronized Server find(String id) {
        if (servers == null || id == null) return null;
        for (Server s : servers) if (id.equals(s.id)) return s;
        return null;
    }

    public static synchronized void put(Context c, Server s) {
        if (servers == null) servers = new ArrayList<>();
        if (s.id == null || s.id.isEmpty()) {
            s.id = "n" + System.currentTimeMillis();
            while (find(s.id) != null) s.id += "x";
            servers.add(s);
        } else {
            Server old = find(s.id);
            if (old == null) servers.add(s);
            else servers.set(servers.indexOf(old), s);
        }
        save(c);
    }

    public static synchronized void remove(Context c, String id) {
        Server s = find(id);
        if (s != null) {
            servers.remove(s);
            save(c);
        }
    }

    // ==================== 统一网络操作 ====================

    public static List<FileItem> list(Server s, String relPath) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                return c.list(relPath);
            }
        }
        return new WebDavClient(s).list(relPath);
    }

    public static void download(Server s, String relPath, File dest, ZipUtil.Progress prog) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                c.download(relPath, dest, prog);
            }
        } else {
            new WebDavClient(s).download(relPath, dest, prog);
        }
    }

    /** 从 offset 开始打开远程文件流，用于在线预览/边下边播 */
    public static InputStream openStream(Server s, String relPath, long offset) throws Exception {
        return openStream(s, relPath, offset, -1);
    }

    /** 从 offset 到 endInclusive（含）打开远程文件流 */
    public static InputStream openStream(Server s, String relPath, long offset, long endInclusive) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            FtpClient c = new FtpClient(s);
            try {
                return c.openStream(relPath, offset);
            } catch (Exception e) {
                try { c.close(); } catch (Throwable ignored) {}
                throw e;
            }
        }
        return new WebDavClient(s).openStream(relPath, offset, endInclusive);
    }

    public static void uploadFile(Server s, File local, String relPath, ZipUtil.Progress prog) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                c.upload(local, relPath, prog);
            }
        } else {
            new WebDavClient(s).upload(local, relPath, prog);
        }
    }

    /** 把本地文件/文件夹上传到目标目录（destParent 以 / 开头结尾） */
    public static void uploadTree(Server s, File local, String destParent, ZipUtil.Progress prog) throws Exception {
        String parent = Location.norm(destParent);
        String target = parent + local.getName() + (local.isDirectory() ? "/" : "");
        uploadEntry(s, local, target, prog);
    }

    private static void uploadEntry(Server s, File local, String remotePath, ZipUtil.Progress prog) throws Exception {
        if (local.isDirectory()) {
            try {
                mkdir(s, remotePath);
            } catch (Exception ignored) {
                // 目录已存在时部分服务器会报错，继续尝试上传子项
            }
            File[] cs = local.listFiles();
            if (cs != null) {
                String base = Location.norm(remotePath);
                for (File c : cs) uploadEntry(s, c, base + c.getName() + (c.isDirectory() ? "/" : ""), prog);
            }
        } else {
            uploadFile(s, local, remotePath, prog);
        }
    }

    public static void mkdir(Server s, String relDir) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                c.mkdir(relDir);
            }
        } else {
            new WebDavClient(s).mkdir(relDir);
        }
    }

    public static void delete(Server s, String relPath, boolean isDir) throws Exception {
        deleteInternal(s, relPath, isDir, 0);
    }

    private static void deleteInternal(Server s, String relPath, boolean isDir, int depth) throws Exception {
        if (depth > 30) throw new java.io.IOException("目录层级过深");
        if (isDir) {
            List<FileItem> children = list(s, relPath);
            for (FileItem c : children) deleteInternal(s, c.path, c.isDir, depth + 1);
        }
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                c.delete(relPath, isDir);
            }
        } else {
            new WebDavClient(s).delete(relPath, isDir);
        }
    }

    public static void rename(Server s, String oldRel, String newRel, boolean isDir) throws Exception {
        if (s == null) throw new java.io.IOException("找不到服务器配置");
        if (isFtp(s.proto)) {
            try (FtpClient c = new FtpClient(s)) {
                c.rename(oldRel, newRel);
            }
        } else {
            new WebDavClient(s).rename(oldRel, newRel, isDir);
        }
    }
}
