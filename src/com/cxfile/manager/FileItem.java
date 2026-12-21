package com.cxfile.manager;

import java.util.Locale;

/** 列表中的一个条目（本地或 SMB 均可） */
public class FileItem {
    public static final int KIND_FOLDER = 0;
    public static final int KIND_ARCHIVE = 1;
    public static final int KIND_IMAGE = 2;
    public static final int KIND_VIDEO = 3;
    public static final int KIND_AUDIO = 4;
    public static final int KIND_APK = 5;
    public static final int KIND_TEXT = 6;
    public static final int KIND_OTHER = 7;

    public String name;
    public boolean isDir;
    public long size;
    public long mtime;
    /** 创建时间（搜索结果统计最早/最晚创建用；取不到时回退 mtime） */
    public long ctime;
    public int kind;
    /** 本地：绝对路径；SMB：smb://host/share/path 形式（已编码） */
    public String path;
    public boolean isSmb;
    /** NetManager.PROTO_*；0 表示本地或 SMB */
    public int netProto;
    public String serverId;
    public String share;
    /** 虚拟节点标记 */
    public boolean isServerNode;
    public boolean isShareNode;
    /** 非空表示当前条目位于压缩包内：本地压缩包绝对路径 + 包内相对路径 */
    public String archiveSource;
    public String archiveEntry;

    public FileItem() {
    }

    public static FileItem local(java.io.File f) {
        FileItem it = new FileItem();
        it.name = f.getName();
        it.path = f.getAbsolutePath();
        it.isDir = f.isDirectory();
        it.size = it.isDir ? 0 : f.length();
        it.mtime = f.lastModified();
        it.kind = it.isDir ? KIND_FOLDER : kindForName(it.name);
        return it;
    }

    /** 是否是网络位置（SMB 或 FTP / FTPS / WebDAV） */
    public boolean isNet() {
        return isSmb || netProto > 0;
    }

    public static int kindForName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (isSplitArchiveName(n)) return KIND_ARCHIVE;
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "zip": case "rar": case "7z": case "tar": case "gz": case "tgz":
            case "bz2": case "xz": case "iso": case "jar":
                return KIND_ARCHIVE;
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp":
            case "heic": case "heif": case "tif": case "tiff":
                return KIND_IMAGE;
            case "mp4": case "mkv": case "avi": case "mov": case "wmv": case "flv":
            case "ts": case "m4v": case "3gp": case "rmvb": case "rm": case "webm": case "mpg": case "mpeg":
                return KIND_VIDEO;
            case "mp3": case "flac": case "wav": case "aac": case "ogg": case "m4a": case "wma": case "ape":
                return KIND_AUDIO;
            case "apk": case "apks": case "xapk":
                return KIND_APK;
            case "txt": case "log": case "md": case "json": case "xml": case "csv": case "ini": case "conf": case "html": case "htm":
                return KIND_TEXT;
            default:
                return KIND_OTHER;
        }
    }

    /** 文档类扩展名：纯文本/代码文本 + PDF + Office/WPS/EPUB 等 */
    public static boolean isDocName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "txt": case "log": case "md": case "json": case "xml": case "csv": case "ini": case "conf":
            case "html": case "htm": case "pdf": case "doc": case "docx": case "xls": case "xlsx":
            case "ppt": case "pptx": case "wps": case "rtf": case "odt": case "ods": case "odp":
            case "epub":
                return true;
            default:
                return false;
        }
    }

    /** 是否为分卷压缩包文件名：.7z.001 / .zip.001 / .rar.001 / .tar.gz.001 / .z01 / .part1.rar / .r00 */
    public static boolean isSplitArchiveName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        String[] bases = {".tar.gz.", ".tar.", ".tgz.", ".7z.", ".zip.", ".rar."};
        for (String b : bases) {
            int i = n.lastIndexOf(b);
            if (i >= 0) {
                String tail = n.substring(i + b.length());
                if (volumeDigits(tail) != null) return true;
            }
        }
        // RAR 分卷 part1.rar / part01.rar（允许中间夹干扰词）
        if (n.endsWith(".rar")) {
            int part = n.lastIndexOf(".part");
            if (part >= 0) {
                String tail = n.substring(part + 5, n.length() - 4);
                if (volumeDigits(tail) != null) return true;
            }
        }
        int dot = n.lastIndexOf('.');
        if (dot >= 0) {
            String seg = n.substring(dot + 1);
            if (seg.length() >= 3 && seg.charAt(0) == 'z' && allDigits(seg.substring(1))) return true;
            if (seg.length() == 3 && seg.charAt(0) == 'r' && allDigits(seg.substring(1))) return true;
        }
        // RAR 分卷 part1.rar / part01.rar
        if (n.endsWith(".rar")) {
            int part = n.lastIndexOf(".part");
            if (part >= 0) {
                String tail = n.substring(part + 5, n.length() - 4);
                if (!tail.isEmpty() && allDigits(tail)) return true;
            }
        }
        return false;
    }

    /** 分卷尾号：纯数字，或开头是数字且只夹带中文等非 ASCII 干扰字符（如 0删掉01 / 001删掉） */
    private static String volumeDigits(String tail) {
        if (tail == null || tail.isEmpty()) return null;
        if (allDigits(tail)) return tail;
        if (tail.charAt(0) < '0' || tail.charAt(0) > '9') return null;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
            else if (c > 127) continue;
            else return null;
        }
        return digits.length() == 0 ? null : digits.toString();
    }

    private static boolean allDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        }
        return true;
    }

    public static boolean isArchiveName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z")
                || n.endsWith(".tar") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                || n.endsWith(".gz") || n.endsWith(".bz2") || n.endsWith(".xz")
                || isSplitArchiveName(n);
    }

    public static boolean isSupportedArchive(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar")
                || n.endsWith(".tar.gz") || n.endsWith(".tgz") || n.endsWith(".gz")
                || isSplitArchiveName(n);
    }

    public String emoji() {
        if (isDir || isServerNode || isShareNode) return "📁";
        switch (kind) {
            case KIND_ARCHIVE: return "📦";
            case KIND_IMAGE: return "🖼️";
            case KIND_VIDEO: return "🎬";
            case KIND_AUDIO: return "🎵";
            case KIND_APK: return "📱";
            case KIND_TEXT: return "📄";
            default: return "📄";
        }
    }

    /** 用于选择集合的唯一键 */
    public String key() {
        if (isServerNode) return "srv:" + (netProto > 0 ? ("net" + netProto + ":") : "smb:") + serverId;
        if (isShareNode) return "share:" + share;
        if (netProto > 0) return "net" + netProto + ":" + serverId + ":" + share + ":" + path;
        return (isSmb ? "smb:" + serverId + ":" + share + ":" : "") + path;
    }

    public boolean hasThumbnail() {
        if (isDir || isServerNode || isShareNode) return false;
        return kind == KIND_IMAGE || kind == KIND_VIDEO;
    }
}