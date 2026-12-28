package com.cxfile.manager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 文本解码 / Word(docx) 纯文本提取等查看器公共工具 */
public class TextUtil {
    public static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;

    public static String decodeText(byte[] data) {
        if (data == null) return "";
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return new String(data, 3, data.length - 3, StandardCharsets.UTF_8);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16LE);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16BE);
        }
        try {
            java.nio.charset.CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return dec.decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException ignored) {
        } catch (Throwable ignored) {
        }
        try {
            return new String(data, Charset.forName("GB18030"));
        } catch (Throwable t) {
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    public static byte[] readAll(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            if (total + n > maxBytes) {
                bos.write(buf, 0, Math.max(0, maxBytes - total));
                break;
            }
            bos.write(buf, 0, n);
            total += n;
        }
        return bos.toByteArray();
    }

    /** 从 .docx 里提取文字段落（保留换行与简单缩进） */
    public static String readDocx(File f) throws Exception {
        ZipFile zf = null;
        InputStream in = null;
        try {
            zf = new ZipFile(f);
            ZipEntry e = zf.getEntry("word/document.xml");
            if (e == null) throw new Exception("不是有效的 Word(docx) 文档");
            in = zf.getInputStream(e);
            byte[] data = readAll(in, 8 * 1024 * 1024);
            String xml = new String(data, StandardCharsets.UTF_8);
            xml = xml.replaceAll("<w:tab[^>]*/>", "\t");
            xml = xml.replaceAll("<w:br[^>]*/>", "\n");
            xml = xml.replaceAll("</w:p>", "\n");
            xml = xml.replaceAll("</w:tc>", "\t");
            xml = xml.replaceAll("</w:tr>", "\n");
            String plain = xml.replaceAll("<[^>]+>", "");
            plain = decodeEntities(plain);
            plain = plain.replaceAll("[\\t ]+\\n", "\n").replaceAll("\\n{3,}", "\n\n");
            return plain.trim();
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (zf != null) zf.close(); } catch (Throwable ignored) {}
        }
    }

    private static String decodeEntities(String s) {
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'");
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i && semi - i <= 10) {
                    String ent = s.substring(i + 1, semi);
                    try {
                        if (ent.startsWith("#x") || ent.startsWith("#X")) {
                            sb.append((char) Integer.parseInt(ent.substring(2), 16));
                            i = semi;
                            continue;
                        } else if (ent.startsWith("#")) {
                            sb.append((char) Integer.parseInt(ent.substring(1)));
                            i = semi;
                            continue;
                        } else if ("amp".equals(ent)) {
                            sb.append('&');
                            i = semi;
                            continue;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    public static boolean isCodeName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".java") || n.endsWith(".py") || n.endsWith(".js") || n.endsWith(".jsx")
                || n.endsWith(".ts") || n.endsWith(".tsx") || n.endsWith(".css") || n.endsWith(".scss")
                || n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".xml") || n.endsWith(".json")
                || n.endsWith(".yaml") || n.endsWith(".yml") || n.endsWith(".toml") || n.endsWith(".ini")
                || n.endsWith(".conf") || n.endsWith(".sh") || n.endsWith(".bat") || n.endsWith(".ps1")
                || n.endsWith(".c") || n.endsWith(".cpp") || n.endsWith(".h") || n.endsWith(".hpp")
                || n.endsWith(".cs") || n.endsWith(".go") || n.endsWith(".rs") || n.endsWith(".php")
                || n.endsWith(".rb") || n.endsWith(".sql") || n.endsWith(".vue") || n.endsWith(".gradle")
                || n.endsWith(".properties") || n.endsWith(".srt") || n.endsWith(".ass") || n.endsWith(".mk");
    }
}