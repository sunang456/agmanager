package com.cxfile.manager;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「属性」面板的深度信息解析：视频/音频编码格式、分辨率、码率、时长、音频采样与声道；
 * 图片分辨率与编码；PDF 页数；文本编码与行数；APK 包名与版本。
 * 全部在后台线程跑，主线程只负责把结果追加到面板里（不阻塞打开属性）。
 */
public class MediaProbe {

    public interface Callback {
        void onResult(List<String[]> rows);
    }

    private MediaProbe() {
    }

    /** 后台解析，结果回主线程 */
    public static void probeAsync(final Context ctx, final FileItem it, final Callback cb) {
        if (it == null || cb == null) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                List<String[]> rows;
                try {
                    rows = describe(ctx, it);
                } catch (Throwable e) {
                    rows = new ArrayList<String[]>();
                }
                final List<String[]> out = rows;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            cb.onResult(out);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        }, "media-probe");
        t.setDaemon(true);
        t.start();
    }

    public static List<String[]> describe(Context ctx, FileItem it) {
        List<String[]> rows = new ArrayList<String[]>();
        if (it == null || it.isDir || it.isServerNode || it.isShareNode) return rows;
        String low = it.name == null ? "" : it.name.toLowerCase(Locale.ROOT);
        try {
            if (it.kind == FileItem.KIND_VIDEO) rows.addAll(probeMedia(ctx, it, true));
            else if (it.kind == FileItem.KIND_AUDIO) rows.addAll(probeMedia(ctx, it, false));
            else if (it.kind == FileItem.KIND_IMAGE) rows.addAll(probeImage(ctx, it));
            else if (it.kind == FileItem.KIND_APK) rows.addAll(probeApk(ctx, it));
            else if (low.endsWith(".pdf")) rows.addAll(probePdf(ctx, it));
            else if (it.kind == FileItem.KIND_TEXT) rows.addAll(probeText(ctx, it));
        } catch (Throwable ignored) {
        }
        return rows;
    }

    /** 本地绝对路径；SMB / FTP / WebDAV 走应用内的本地 HTTP 代理（支持 Range，能被 MediaExtractor 直接读） */
    private static String sourceOf(FileItem it) {
        if (it == null) return null;
        if (it.isSmb) {
            if (it.serverId == null || it.share == null || it.path == null) return null;
            try {
                return SmbHttpProxy.urlFor(it.serverId, it.share, it.path, it.size);
            } catch (Throwable e) {
                return null;
            }
        }
        if (it.netProto > 0) {
            if (it.serverId == null || it.path == null) return null;
            try {
                return NetHttpProxy.urlFor(it.serverId, it.path, it.size);
            } catch (Throwable e) {
                return null;
            }
        }
        return it.path;
    }

    private static boolean isHttp(String s) {
        return s != null && (s.startsWith("http://") || s.startsWith("https://"));
    }

    // ============ 视频 / 音频 ============

    private static List<String[]> probeMedia(Context ctx, FileItem it, boolean video) {
        List<String[]> rows = new ArrayList<String[]>();
        String src = sourceOf(it);
        MediaExtractor ex = null;
        try {
            ex = new MediaExtractor();
            if (isHttp(src)) ex.setDataSource(src, new java.util.HashMap<String, String>());
            else ex.setDataSource(src);

            int vTrack = -1, aTrack = -1;
            long durUs = 0;
            int count = ex.getTrackCount();
            for (int i = 0; i < count; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && vTrack < 0) vTrack = i;
                else if (mime.startsWith("audio/") && aTrack < 0) aTrack = i;
                long d = longOf(f, MediaFormat.KEY_DURATION, 0);
                if (d > durUs) durUs = d;
            }
            rows.add(new String[]{"封装格式", containerLabel(it.name)});

            if (vTrack >= 0) {
                MediaFormat f = ex.getTrackFormat(vTrack);
                String mime = f.getString(MediaFormat.KEY_MIME);
                int w = intOf(f, MediaFormat.KEY_WIDTH, 0);
                int h = intOf(f, MediaFormat.KEY_HEIGHT, 0);
                int rot = intOf(f, "rotation-degrees", 0);
                if (rot == 90 || rot == 270 || rot == -90) {
                    int tmp = w;
                    w = h;
                    h = tmp;
                }
                rows.add(new String[]{"视频编码", codecLabel(mime) + profileSuffix(mime, intOf(f, MediaFormat.KEY_PROFILE, -1))});
                if (w > 0 && h > 0) {
                    rows.add(new String[]{"分辨率", w + " × " + h + "（" + aspectLabel(w, h) + "，"
                            + fmtMp(w * h) + " 万像素）"});
                }
                float fps = floatOf(f, MediaFormat.KEY_FRAME_RATE, 0);
                if (fps > 0.5f) rows.add(new String[]{"帧率", trim(fps) + " fps"});
                int vbr = intOf(f, MediaFormat.KEY_BIT_RATE, 0);
                if (vbr > 0) rows.add(new String[]{"视频码率", bitrate(vbr)});
                if (rot != 0) rows.add(new String[]{"旋转标记", rot + "°"});
            }

            if (aTrack >= 0) {
                MediaFormat f = ex.getTrackFormat(aTrack);
                String mime = f.getString(MediaFormat.KEY_MIME);
                StringBuilder sb = new StringBuilder(codecLabel(mime));
                int sr = intOf(f, MediaFormat.KEY_SAMPLE_RATE, 0);
                int ch = intOf(f, MediaFormat.KEY_CHANNEL_COUNT, 0);
                if (sr > 0) sb.append(" · ").append(sr).append(" Hz");
                if (ch > 0) sb.append(" · ").append(channelLabel(ch));
                rows.add(new String[]{"音频编码", sb.toString()});
                int abr = intOf(f, MediaFormat.KEY_BIT_RATE, 0);
                if (abr > 0) rows.add(new String[]{"音频码率", bitrate(abr)});
            }

            if (durUs > 0) {
                rows.add(new String[]{"时长", fmtDuration(durUs / 1000)});
                int total = durUs > 0 ? (int) Math.min(Integer.MAX_VALUE, it.size > 0 ? it.size * 8L * 1000000L / durUs : 0) : 0;
                if (total > 0) rows.add(new String[]{"总码率", bitrate(total)});
            }
        } catch (Throwable e) {
            // 部分容器（老式 wmv / rmvb 等）系统解析器不支持，退回到 MediaMetadataRetriever 拿宽高时长
            List<String[]> fb = fallbackMedia(src, it, video);
            if (fb.isEmpty()) {
                rows.add(new String[]{"媒体解析", "系统解码器无法识别该封装（" + containerLabel(it.name) + "），可能需要在播放器里用 VLC 内核播放"});
            } else {
                rows.add(new String[]{"封装格式", containerLabel(it.name)});
                rows.addAll(fb);
            }
        } finally {
            if (ex != null) {
                try {
                    ex.release();
                } catch (Throwable ignored) {
                }
            }
        }
        return rows;
    }

    private static List<String[]> fallbackMedia(String src, FileItem it, boolean video) {
        List<String[]> rows = new ArrayList<String[]>();
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            if (isHttp(src)) mmr.setDataSource(src, new java.util.HashMap<String, String>());
            else mmr.setDataSource(src);
            String w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String br = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
            String mt = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            if (video && w != null && h != null) {
                rows.add(new String[]{"分辨率", w + " × " + h});
            }
            if (dur != null) rows.add(new String[]{"时长", fmtDuration(toLong(dur))});
            if (br != null && toLong(br) > 0) rows.add(new String[]{"总码率", bitrate((int) toLong(br))});
            if (mt != null) rows.add(new String[]{"音视频编码", codecLabel(mt)});
        } catch (Throwable ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        return rows;
    }

    // ============ 图片 ============

    private static List<String[]> probeImage(Context ctx, FileItem it) {
        List<String[]> rows = new ArrayList<String[]>();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        String src = sourceOf(it);
        try {
            if (isHttp(src)) {
                InputStream in = new URL(src).openStream();
                try {
                    BitmapFactory.decodeStream(in, null, o);
                } finally {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                BitmapFactory.decodeFile(src, o);
            }
            String mime = o.outMimeType == null ? "" : o.outMimeType;
            if (!mime.isEmpty()) rows.add(new String[]{"图像编码", codecLabel(mime)});
            if (o.outWidth > 0 && o.outHeight > 0) {
                rows.add(new String[]{"分辨率", o.outWidth + " × " + o.outHeight + "（" + aspectLabel(o.outWidth, o.outHeight) + "，"
                        + fmtMp(o.outWidth * o.outHeight) + " 万像素）"});
            }
            int depth = estimateDepth(mime);
            if (depth > 0) rows.add(new String[]{"色彩深度", depth + " 位/像素（" + (depth >= 32 ? "含透明通道" : "RGB 真彩") + "）"});
            if (it.size > 0 && o.outWidth > 0) {
                rows.add(new String[]{"体积/像素", String.format(Locale.ROOT, "%.2f 字节/像素", it.size * 1.0 / (o.outWidth * o.outHeight))});
            }
        } catch (Throwable ignored) {
        }
        return rows;
    }

    /** 只对能确定的格式报位深，其它不瞎猜 */
    private static int estimateDepth(String mime) {
        if (mime == null) return 0;
        switch (mime) {
            case "image/jpeg":
                return 24;
            case "image/png":
                return 32;
            case "image/webp":
                return 32;
            case "image/gif":
                return 8;
            case "image/bmp":
                return 24;
            default:
                return 0;
        }
    }

    // ============ APK ============

    private static List<String[]> probeApk(Context ctx, FileItem it) {
        List<String[]> rows = new ArrayList<String[]>();
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(it.path, 0);
            if (pi == null) return rows;
            rows.add(new String[]{"包名", pi.packageName});
            long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            rows.add(new String[]{"版本", (pi.versionName == null ? "—" : pi.versionName) + "（versionCode " + vc + "）"});
            if (pi.applicationInfo != null) {
                if (pi.applicationInfo.minSdkVersion > 0) {
                    rows.add(new String[]{"最低系统", "Android " + pi.applicationInfo.minSdkVersion});
                }
                if (pi.applicationInfo.targetSdkVersion > 0) {
                    rows.add(new String[]{"目标系统", "Android " + pi.applicationInfo.targetSdkVersion});
                }
            }
        } catch (Throwable ignored) {
        }
        return rows;
    }

    // ============ PDF ============

    private static List<String[]> probePdf(Context ctx, FileItem it) {
        List<String[]> rows = new ArrayList<String[]>();
        if (it.isNet() || it.archiveSource != null) return rows;
        ParcelFileDescriptor pfd = null;
        PdfRenderer r = null;
        try {
            pfd = ParcelFileDescriptor.open(new File(it.path), ParcelFileDescriptor.MODE_READ_ONLY);
            r = new PdfRenderer(pfd);
            rows.add(new String[]{"页数", r.getPageCount() + " 页"});
            if (r.getPageCount() > 0) {
                PdfRenderer.Page p = r.openPage(0);
                try {
                    rows.add(new String[]{"页面尺寸", p.getWidth() + " × " + p.getHeight() + " pt（首页）"});
                } finally {
                    p.close();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (Throwable ignored) {
                }
            }
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return rows;
    }

    // ============ 文本 ============

    private static List<String[]> probeText(Context ctx, FileItem it) {
        List<String[]> rows = new ArrayList<String[]>();
        if (it.isNet() || it.archiveSource != null) return rows;
        File f = new File(it.path);
        if (!f.isFile()) return rows;
        long cap = 2L * 1024 * 1024;
        boolean truncated = f.length() > cap;
        byte[] buf = new byte[(int) Math.min(f.length(), cap)];
        int n = 0;
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r <= 0) break;
                n += r;
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (n <= 0) return rows;
        String enc = detectEncoding(buf, n);
        rows.add(new String[]{"文本编码", enc});
        try {
            String s = new String(buf, 0, n, Charset.forName(enc.startsWith("UTF-8") ? "UTF-8" : (enc.startsWith("UTF-16") ? "UTF-16" : "GBK")));
            int lines = 1;
            for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') lines++;
            rows.add(new String[]{"行数", lines + " 行" + (truncated ? "（仅统计前 2 MB）" : "")});
            rows.add(new String[]{"字符数", s.length() + " 字符" + (truncated ? "（仅统计前 2 MB）" : "")});
        } catch (Throwable ignored) {
        }
        return rows;
    }

    private static String detectEncoding(byte[] b, int n) {
        if (n >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) return "UTF-8（含 BOM）";
        if (n >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) return "UTF-16 LE";
        if (n >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) return "UTF-16 BE";
        boolean ascii = true;
        try {
            Charset.forName("UTF-8").newDecoder().decode(java.nio.ByteBuffer.wrap(b, 0, n));
            return "UTF-8";
        } catch (Throwable ignored) {
            ascii = false;
        }
        if (ascii) return "UTF-8";
        return "GBK / ANSI";
    }

    // ============ 通用小工具 ============

    private static int intOf(MediaFormat f, String key, int def) {
        try {
            if (f != null && f.containsKey(key)) return f.getInteger(key);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static long longOf(MediaFormat f, String key, long def) {
        try {
            if (f != null && f.containsKey(key)) return f.getLong(key);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static float floatOf(MediaFormat f, String key, float def) {
        try {
            if (f != null && f.containsKey(key)) return f.getFloat(key);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static long toLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable e) {
            return 0;
        }
    }

    static String containerLabel(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "mp4": return "MP4";
            case "m4v": return "M4V";
            case "mkv": return "Matroska（MKV）";
            case "webm": return "WebM";
            case "avi": return "AVI";
            case "mov": return "QuickTime（MOV）";
            case "flv": return "FLV";
            case "ts": return "MPEG-TS";
            case "mpg": case "mpeg": return "MPEG-PS/ES";
            case "3gp": return "3GPP";
            case "rmvb": return "RealMedia（RMVB）";
            case "rm": return "RealMedia（RM）";
            case "wmv": return "Windows Media（WMV）";
            case "mp3": return "MP3";
            case "flac": return "FLAC";
            case "wav": return "WAV（PCM）";
            case "aac": return "AAC（ADTS）";
            case "ogg": return "Ogg";
            case "m4a": return "MP4 音频（M4A）";
            case "wma": return "Windows Media Audio（WMA）";
            case "ape": return "Monkey's Audio（APE）";
            default: return ext.isEmpty() ? "未知" : ext.toUpperCase(Locale.ROOT);
        }
    }

    static String codecLabel(String mime) {
        if (mime == null) return "未知";
        switch (mime) {
            case "video/avc": return "H.264 / AVC";
            case "video/hevc": return "H.265 / HEVC";
            case "video/x-vnd.on2.vp8": return "VP8";
            case "video/x-vnd.on2.vp9": return "VP9";
            case "video/av01": return "AV1";
            case "video/mp4v-es": return "MPEG-4 Visual";
            case "video/3gpp": return "H.263";
            case "video/mpeg2": return "MPEG-2";
            case "video/x-ms-wmv": return "WMV";
            case "video/x-msvideo": return "AVI";
            case "audio/mp4a-latm": return "AAC";
            case "audio/mpeg": return "MP3";
            case "audio/mpeg-L1": return "MP1";
            case "audio/mpeg-L2": return "MP2";
            case "audio/opus": return "Opus";
            case "audio/vorbis": return "Vorbis";
            case "audio/flac": return "FLAC";
            case "audio/x-flac": return "FLAC";
            case "audio/ac3": return "AC-3";
            case "audio/eac3": return "E-AC-3";
            case "audio/raw": return "PCM";
            case "audio/amr-wb": return "AMR-WB";
            case "audio/3gpp": return "AMR-NB";
            case "audio/alac": return "ALAC";
            case "audio/wma": return "WMA";
            case "image/jpeg": return "JPEG";
            case "image/png": return "PNG";
            case "image/webp": return "WebP";
            case "image/gif": return "GIF";
            case "image/bmp": return "BMP";
            case "image/heic": case "image/heif": return "HEIF / HEIC";
            case "video/mp2t": return "MPEG-TS";
            default: return mime;
        }
    }

    /** H.264 / H.265 档次（Main / High 等），拿不到就不显示 */
    private static String profileSuffix(String mime, int profile) {
        if (profile < 0 || mime == null) return "";
        String p = null;
        if ("video/avc".equals(mime)) {
            switch (profile) {
                case 1: p = "Baseline"; break;
                case 2: p = "Main"; break;
                case 4: p = "Extended"; break;
                case 8: p = "High"; break;
                case 16: p = "High 10"; break;
                case 32: p = "High 4:2:2"; break;
                case 64: p = "High 4:4:4"; break;
                default: break;
            }
        } else if ("video/hevc".equals(mime)) {
            switch (profile) {
                case 1: p = "Main"; break;
                case 2: p = "Main 10"; break;
                case 4: p = "Main Still"; break;
                default: break;
            }
        }
        return p == null ? "" : "（" + p + " Profile）";
    }

    private static String channelLabel(int ch) {
        switch (ch) {
            case 1: return "单声道";
            case 2: return "立体声 2.0";
            case 6: return "5.1 声道";
            case 8: return "7.1 声道";
            default: return ch + " 声道";
        }
    }

    private static String bitrate(int bps) {
        if (bps <= 0) return "—";
        if (bps >= 1000000) return String.format(Locale.ROOT, "%.2f Mbps", bps / 1000000.0);
        return String.format(Locale.ROOT, "%d kbps", Math.round(bps / 1000.0));
    }

    private static String fmtMp(int px) {
        return String.format(Locale.ROOT, "%.1f", px / 10000.0);
    }

    static String aspectLabel(int w, int h) {
        if (w <= 0 || h <= 0) return "";
        int a = w, b = h;
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        int gw = w / a, gh = h / a;
        if (gw > 40 || gh > 40) {
            double r = w * 1.0 / h;
            if (Math.abs(r - 16.0 / 9) < 0.03) return "16:9";
            if (Math.abs(r - 4.0 / 3) < 0.03) return "4:3";
            if (Math.abs(r - 21.0 / 9) < 0.05) return "21:9";
            return String.format(Locale.ROOT, "%.2f:1", r);
        }
        return gw + ":" + gh;
    }

    static String fmtDuration(long ms) {
        if (ms <= 0) return "—";
        long total = ms / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) return String.format(Locale.ROOT, "%d 时 %02d 分 %02d 秒", h, m, s);
        return String.format(Locale.ROOT, "%d 分 %02d 秒", m, s);
    }

    private static String trim(float v) {
        if (Math.abs(v - Math.round(v)) < 0.01f) return String.valueOf(Math.round(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }
}