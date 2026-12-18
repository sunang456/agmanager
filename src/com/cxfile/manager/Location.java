package com.cxfile.manager;

/** 窗格当前所在位置 */
public class Location {
    public static final int LOCAL = 0;
    public static final int SMB_ROOT = 1;
    public static final int SMB_SERVER = 2;
    public static final int SMB_SHARE = 3;

    public int type = LOCAL;
    /** LOCAL 时为绝对路径；SMB_SHARE 时以 "/" 开头结尾 */
    public String path = "/";
    public String serverId;
    public String share;
    /** 非 SMB 网络协议：NetManager.PROTO_FTP / PROTO_FTPS / PROTO_WEBDAV / PROTO_WEBDAVS；SMB 为 0 */
    public int netProto = 0;

    public static Location local(String p) {
        Location l = new Location();
        l.type = LOCAL;
        l.path = p;
        return l;
    }

    public static Location smbRoot() {
        Location l = new Location();
        l.type = SMB_ROOT;
        return l;
    }

    public static Location smbServer(String serverId) {
        Location l = new Location();
        l.type = SMB_SERVER;
        l.serverId = serverId;
        return l;
    }

    public static Location smbShare(String serverId, String share, String path) {
        Location l = new Location();
        l.type = SMB_SHARE;
        l.serverId = serverId;
        l.share = share;
        l.path = norm(path);
        return l;
    }

    /** 进入 FTP / FTPS / WebDAV 服务器上的目录（path 为相对该服务器配置起始目录的路径） */
    public static Location netShare(int netProto, String serverId, String share, String path) {
        Location l = new Location();
        l.type = SMB_SHARE;
        l.netProto = netProto;
        l.serverId = serverId;
        l.share = share == null ? "" : share;
        l.path = norm(path);
        return l;
    }

    public static String norm(String p) {
        if (p == null) return "/";
        p = p.replace('\\', '/');
        if (!p.startsWith("/")) p = "/" + p;
        if (!p.endsWith("/")) p = p + "/";
        while (p.contains("//")) p = p.replace("//", "/");
        return p;
    }

    public String title() {
        switch (type) {
            case SMB_ROOT: return "网络位置 · SMB / FTP / FTPS / WebDAV";
            case SMB_SERVER: {
                SmbManager.Server s = SmbManager.find(serverId);
                return "smb://" + (s != null ? s.host : "?");
            }
            case SMB_SHARE: {
                if (netProto > 0) {
                    NetManager.Server s = NetManager.find(serverId);
                    String scheme = NetManager.scheme(netProto);
                    String hostPort = s != null ? NetManager.hostPort(s) : "?";
                    String root = Location.norm(s == null || s.path == null ? "/" : s.path);
                    String p = Location.norm(path);
                    String joined = root + p.substring(1);
                    return scheme + "://" + hostPort + joined;
                }
                SmbManager.Server s = SmbManager.find(serverId);
                return "smb://" + (s != null ? s.host : "?") + "/" + share + path;
            }
            default:
                return path;
        }
    }
}