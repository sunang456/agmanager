package com.cxfile.manager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 网络操作错误详情格式化：把底层异常转成“结论 + 排查建议 + 可复制技术详情”。
 * 不包含任何密码字段。
 */
public final class NetErrorText {

    private NetErrorText() {
    }

    public static String forDelete(FileItem it, String endpoint, String account,
                                   String protocol, Throwable e, String appVersion) {
        return build("删除", it, endpoint, account, protocol, e, appVersion);
    }

    public static String build(String action, FileItem it, String endpoint, String account,
                               String protocol, Throwable e, String appVersion) {
        String blob = collectBlob(e);
        Kind kind = classify(blob);

        StringBuilder sb = new StringBuilder();
        sb.append(action).append("失败：").append(kind.title).append('\n');

        sb.append("\n—— 目标信息 ——");
        sb.append("\n协议：").append(empty(protocol) ? "未知" : protocol);
        sb.append("\n地址：").append(empty(endpoint) ? "未知" : endpoint);
        if (it != null) {
            if (!empty(it.share)) sb.append("\n共享：").append(it.share);
            if (!empty(it.path) && !"/".equals(it.path)) sb.append("\n路径：").append(it.path);
            if (!empty(it.name)) sb.append("\n名称：").append(it.name);
        }
        if (!empty(account)) sb.append("\n账号：").append(account);

        List<String> tips = tips(kind, endpoint, protocol, blob);
        if (!tips.isEmpty()) {
            sb.append("\n\n—— 排查建议 ——");
            for (int i = 0; i < tips.size(); i++) {
                sb.append("\n").append(i + 1).append(". ").append(tips.get(i));
            }
        }

        sb.append("\n\n—— 技术详情（可复制） ——");
        appendCauseChain(sb, e);
        sb.append("\n时间：").append(now());
        if (!empty(appVersion)) sb.append("\n版本：AG管理器 ").append(appVersion);
        return sb.toString();
    }

    private enum Kind {
        AUTH("账号、密码或访问权限被拒绝"),
        TIMEOUT("连接超时（端口可能不通或被防火墙拦截）"),
        REFUSED("目标端口拒绝连接（服务未启动或端口映射有误）"),
        UNREACHABLE("网络不可达（主机离线、路由或防火墙问题）"),
        HOST_OR_NEGOTIATION("主机名解析、端口或 SMB 协议协商失败"),
        NOT_FOUND("共享名、路径或文件不存在"),
        TLS("加密连接（TLS/证书）协商失败"),
        OTHER("连接或远端删除失败");

        final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    private static Kind classify(String blob) {
        if (blob == null) return Kind.OTHER;
        String b = blob.toLowerCase(Locale.ROOT);
        if (b.contains("logon failure") || b.contains("status_logon_failure")
                || b.contains("auth") || b.contains("401") || b.contains("530")
                || b.contains("access denied") || b.contains("permission denied")
                || b.contains("status_access_denied") || b.contains("登录失败")
                || b.contains("密码") || b.contains("认证") || b.contains("权限")) {
            return Kind.AUTH;
        }
        if (b.contains("connection refused") || b.contains("refused")
                || b.contains("econnrefused")) {
            return Kind.REFUSED;
        }
        if (b.contains("timed out") || b.contains("timeout") || b.contains("etimedout")
                || b.contains("超时")) {
            return Kind.TIMEOUT;
        }
        if (b.contains("no route to host") || b.contains("network is unreachable")
                || b.contains("unreachable") || b.contains("enetunreach")
                || b.contains("host is down")) {
            return Kind.UNREACHABLE;
        }
        if (b.contains("bad_network_name") || b.contains("bad network name")
                || b.contains("cannot find the shared") || b.contains("no such file")
                || b.contains("object_name_not_found") || b.contains("404")
                || b.contains("does not exist") || b.contains("找不到") || b.contains("不存在")) {
            return Kind.NOT_FOUND;
        }
        if (b.contains("ssl") || b.contains("tls") || b.contains("certificate")
                || b.contains("handshake") || b.contains("证书")) {
            return Kind.TLS;
        }
        if (b.contains("unknownhost") || b.contains("unknown host")
                || b.contains("name or service not known") || b.contains("netbios")
                || b.contains("<00>") || b.contains("0x000000")
                || b.contains("smbprotocol") || b.contains("dialect")
                || b.contains("negotiate")) {
            return Kind.HOST_OR_NEGOTIATION;
        }
        return Kind.OTHER;
    }

    private static List<String> tips(Kind kind, String endpoint, String protocol, String blob) {
        List<String> list = new ArrayList<>();
        switch (kind) {
            case AUTH:
                list.add("检查用户名、密码和域名是否正确；账号是否有该共享/目录的读写或删除权限。");
                list.add("若使用微软账户或邮箱登录 Windows，用户名可能需要填完整邮箱，或改用本地账户名。");
                break;
            case TIMEOUT:
                list.add("确认设备已开机、与手机网络可达，且 SMB/FTP/WebDAV 服务正在运行。");
                list.add("检查端口映射、防火墙和云服务器安全组是否放行对应端口（截图中的非标准端口需单独放行）。");
                break;
            case REFUSED:
                list.add("目标端口拒绝连接：确认服务监听端口与填写端口一致，端口映射没有指错内网主机或端口。");
                break;
            case UNREACHABLE:
                list.add("主机不可达：检查手机与服务器的网络/路由，局域网地址需在同一网段，公网地址需确认线路正常。");
                break;
            case NOT_FOUND:
                list.add("检查共享名、起始目录和文件路径是否正确；共享可能已被取消或文件已被移动、删除。");
                break;
            case TLS:
                list.add("加密握手或证书校验失败：确认服务端 TLS/FTPS/WebDAVS 配置与证书有效，必要时改用对应的非加密协议或更换端口。");
                break;
            case HOST_OR_NEGOTIATION:
                list.add("名称解析或 SMB 协商失败：优先直接填写 IP 地址而不是 NetBIOS 主机名，并确认端口正确。");
                list.add("确认服务端 SMB 协议版本与加密设置兼容（可尝试开启 SMB2，或检查是否禁用了旧版协议）。");
                break;
            default:
                list.add("确认服务器在线、端口正确且当前网络可以访问该服务；可用电脑上的同类客户端验证同一地址。");
                break;
        }
        if (isPublicHost(endpoint) && protocol != null && protocol.toUpperCase(Locale.ROOT).contains("SMB")) {
            list.add("SMB 直接暴露到公网风险较高，建议改用 VPN、FTPS 或 WebDAV 等加密通道，避免长期开放 SMB 端口。");
        }
        list.add("如果仍无法解决，可点“复制详情”把完整错误发给开发者；复制内容不含密码。");
        return list;
    }

    private static boolean isPublicHost(String endpoint) {
        if (empty(endpoint)) return false;
        String h = endpoint.trim();
        int colon = h.indexOf(':');
        if (colon > 0 && h.matches("^[0-9.]+:.*")) h = h.substring(0, colon);
        if (!h.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) return false;
        if (h.startsWith("10.") || h.startsWith("192.168.") || h.startsWith("127.")) return false;
        if (h.startsWith("172.")) {
            try {
                int second = Integer.parseInt(h.split("\\.")[1]);
                if (second >= 16 && second <= 31) return false;
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    private static String collectBlob(Throwable e) {
        StringBuilder sb = new StringBuilder();
        Throwable c = e;
        int depth = 0;
        while (c != null && depth < 6) {
            sb.append(c.getClass().getName()).append(' ');
            if (c.getMessage() != null) sb.append(c.getMessage()).append(' ');
            if (c.getCause() == c) break;
            c = c.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static void appendCauseChain(StringBuilder sb, Throwable e) {
        Throwable c = e;
        int depth = 0;
        while (c != null && depth < 6) {
            if (depth > 0) sb.append('\n').append("  由: ");
            sb.append(c.getClass().getName());
            String m = c.getMessage();
            if (!empty(m)) sb.append(": ").append(m);
            if (c.getCause() == c) break;
            c = c.getCause();
            depth++;
        }
    }

    private static String now() {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean empty(String s) {
        return s == null || s.trim().isEmpty();
    }
}
