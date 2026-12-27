package com.cxfile.manager;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;

/** SMB 局域网管理：服务器配置、连接上下文、目录列举 */
public class SmbManager {
    public static class Server {
        public String id;
        public String name;
        public String host;
        public String share; // 可为空，为空时先列共享
        public String user;
        public String pass;
        public String domain;

        public String label() {
            return (name != null && !name.isEmpty()) ? name : host;
        }
    }

    private static List<Server> servers;
    private static final Map<String, CIFSContext> CTX = new HashMap<>();
    /** 每个服务器一把锁：同一服务器的目录列举串行执行，避免快速刷新时并发 SMB 请求堆积 */
    private static final Map<String, java.util.concurrent.locks.ReentrantLock> LOCKS = new HashMap<>();

    private static java.util.concurrent.locks.ReentrantLock lockFor(String id) {
        synchronized (SmbManager.class) {
            String k = id == null ? "" : id;
            java.util.concurrent.locks.ReentrantLock l = LOCKS.get(k);
            if (l == null) {
                l = new java.util.concurrent.locks.ReentrantLock();
                LOCKS.put(k, l);
            }
            return l;
        }
    }

    /** 丢弃并关闭某个服务器的连接上下文（连接卡死 / 加载超时后调用，下次访问自动新建连接） */
    public static synchronized void resetContext(String id) {
        if (id == null) return;
        CIFSContext old = CTX.remove(id);
        if (old != null) {
            try {
                old.close();
            } catch (Throwable ignored) {
            }
        }
        // 换一把新锁：旧请求线程可能仍卡在旧连接里持有旧锁，不能让它挡住重置后的新请求
        LOCKS.put(id, new java.util.concurrent.locks.ReentrantLock());
    }

    public static synchronized void load(Context c) {
        if (servers != null) return;
        servers = new ArrayList<>();
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences("smb", Context.MODE_PRIVATE);
        String json = sp.getString("servers", "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Server s = new Server();
                s.id = o.optString("id");
                s.name = o.optString("name");
                s.host = o.optString("host");
                s.share = o.optString("share");
                s.user = o.optString("user");
                s.pass = o.optString("pass");
                s.domain = o.optString("domain");
                servers.add(s);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized void save(Context c) {
        JSONArray arr = new JSONArray();
        try {
            for (Server s : servers) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("host", s.host);
                o.put("share", s.share);
                o.put("user", s.user);
                o.put("pass", s.pass);
                o.put("domain", s.domain);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        c.getApplicationContext().getSharedPreferences("smb", Context.MODE_PRIVATE).edit().putString("servers", arr.toString()).apply();
    }

    public static synchronized List<Server> servers() {
        if (servers == null) servers = new ArrayList<>();
        return servers;
    }

    public static synchronized Server find(String id) {
        if (servers == null) return null;
        for (Server s : servers) if (s.id != null && s.id.equals(id)) return s;
        return null;
    }

    public static synchronized void put(Context c, Server s) {
        if (s.id == null || s.id.isEmpty()) {
            s.id = "s" + System.currentTimeMillis();
            servers().add(s);
        } else {
            Server old = find(s.id);
            if (old == null) servers().add(s);
            else servers().set(servers().indexOf(old), s);
        }
        CTX.remove(s.id);
        save(c);
    }

    public static synchronized void remove(Context c, String id) {
        Server s = find(id);
        if (s != null) {
            servers().remove(s);
            CTX.remove(id);
            save(c);
        }
    }

    public static synchronized CIFSContext ctxFor(Server s) {
        CIFSContext cached = CTX.get(s.id);
        if (cached != null) return cached;
        try {
            Properties p = new Properties();
            p.setProperty("jcifs.smb.client.enableSMB2", "true");
            p.setProperty("jcifs.smb.client.disableSMB1", "false");
            p.setProperty("jcifs.smb.client.connTimeout", "5000");
            p.setProperty("jcifs.smb.client.soTimeout", "20000");
            p.setProperty("jcifs.smb.client.responseTimeout", "25000");
            p.setProperty("jcifs.smb.maxBuffers", "32");
            p.setProperty("jcifs.smb.client.tcpNoDelay", "true");
            BaseContext base = new BaseContext(new PropertyConfiguration(p));
            CIFSContext ctx;
            if (s.user == null || s.user.isEmpty()) {
                ctx = base.withAnonymousCredentials();
            } else {
                String domain = (s.domain == null || s.domain.isEmpty()) ? null : s.domain;
                ctx = base.withCredentials(new NtlmPasswordAuthenticator(domain, s.user, s.pass == null ? "" : s.pass));
            }
            CTX.put(s.id, ctx);
            return ctx;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static String encodeSeg(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    public static String decodeSeg(String s) {
        // jcifs-ng 的 getName() 返回的是未编码的原始名称，直接返回即可
        return s == null ? "" : s;
    }

    /**
     * 把共享内的相对路径（已解码，形如 /a/b/）拼成 smb URL。
     * 注意：jcifs-ng 不会对 URL 里的 %XX 做解码，而是原样当作共享名/文件名发给服务器，
     * 所以这里必须直接拼原始字符（中文共享名/中文文件名），不能 URLEncoder 编码，
     * 否则中文共享会报 “The network name cannot be found.”。
     */
    public static String buildUrl(Server s, String share, String relPath, boolean dir) {
        StringBuilder sb = new StringBuilder("smb://");
        sb.append(s.host);
        sb.append('/');
        sb.append(share == null ? "" : share);
        String rel = Location.norm(relPath == null ? "/" : relPath);
        String[] segs = rel.split("/");
        int appended = 0;
        for (String seg : segs) {
            if (seg.isEmpty()) continue;
            sb.append('/').append(seg);
            appended++;
        }
        if (dir) {
            sb.append('/');
        } else if (appended == 0) {
            sb.append('/');
        }
        return sb.toString();
    }

    public static SmbFile dir(Server s, String share, String relPath) throws Exception {
        String url = buildUrl(s, share, relPath, true);
        return new SmbFile(url, ctxFor(s));
    }

    public static SmbFile file(Server s, String share, String relPath) throws Exception {
        String url = buildUrl(s, share, relPath, false);
        return new SmbFile(url, ctxFor(s));
    }

    public static List<FileItem> listShares(Server s) throws Exception {
        java.util.concurrent.locks.ReentrantLock lock = lockFor(s.id);
        if (!lock.tryLock(12, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new java.io.IOException("SMB 服务器响应超时，请稍后重试");
        }
        SmbFile root = null;
        SmbFile[] arr = null;
        try {
            List<FileItem> out = new ArrayList<>();
            root = new SmbFile("smb://" + s.host + "/", ctxFor(s));
            arr = root.listFiles();
            if (arr != null) {
                for (SmbFile f : arr) {
                    String raw = f.getName();
                    while (raw.endsWith("/")) raw = raw.substring(0, raw.length() - 1);
                    String name = decodeSeg(raw);
                    if (name.isEmpty()) continue;
                    // 过滤系统共享
                    String lower = name.toLowerCase();
                    if (lower.equals("ipc$") || lower.equals("print$") || lower.equals("admin$")) continue;
                    FileItem it = new FileItem();
                    it.name = name;
                    it.isDir = true;
                    it.isSmb = true;
                    it.isShareNode = true;
                    it.serverId = s.id;
                    it.share = name;
                    it.path = "/";
                    it.kind = FileItem.KIND_FOLDER;
                    out.add(it);
                }
            }
            return out;
        } finally {
            if (arr != null) {
                for (SmbFile f : arr) {
                    try { f.close(); } catch (Throwable ignored) {}
                }
            }
            if (root != null) {
                try { root.close(); } catch (Throwable ignored) {}
            }
            lock.unlock();
        }
    }

    public static List<FileItem> list(Server s, String share, String relPath) throws Exception {
        java.util.concurrent.locks.ReentrantLock lock = lockFor(s.id);
        if (!lock.tryLock(12, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new java.io.IOException("SMB 服务器响应超时，请稍后重试");
        }
        SmbFile dir = null;
        SmbFile[] arr = null;
        try {
            List<FileItem> out = new ArrayList<>();
            dir = dir(s, share, relPath);
            arr = dir.listFiles();
            String base = Location.norm(relPath);
            if (arr != null) {
                for (SmbFile f : arr) {
                    String raw = f.getName();
                    boolean isDir;
                    long size = 0, mtime = 0;
                    try {
                        isDir = f.isDirectory();
                        if (!isDir) size = f.length();
                        mtime = f.lastModified();
                    } catch (Exception e) {
                        continue;
                    }
                    String name = decodeSeg(raw);
                    while (name.endsWith("/")) name = name.substring(0, name.length() - 1);
                    if (name.isEmpty() || name.equals(".") || name.equals("..")) continue;
                    FileItem it = new FileItem();
                    it.name = name;
                    it.isDir = isDir;
                    it.isSmb = true;
                    it.serverId = s.id;
                    it.share = share;
                    it.path = base + name + (isDir ? "/" : "");
                    it.size = size;
                    it.mtime = mtime;
                    it.kind = isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(name);
                    out.add(it);
                }
            }
            return out;
        } finally {
            if (arr != null) {
                for (SmbFile f : arr) {
                    try { f.close(); } catch (Throwable ignored) {}
                }
            }
            if (dir != null) {
                try { dir.close(); } catch (Throwable ignored) {}
            }
            lock.unlock();
        }
    }
}