package com.cxfile.manager;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 主题色（随系统浅色/深色自动切换 + 可在设置里换配色）与通用小控件 */
public class Ui {
    /** 可选主配色（第一个为默认） */
    public static final String[] THEME_NAMES = {
            "森林绿", "天空蓝", "香芋紫", "蜜桃粉", "活力橙", "青碧", "落日红", "石墨灰"
    };
    public static final int[] THEME_COLORS = {
            0xFF16A34A, 0xFF3B82F6, 0xFF7C3AED, 0xFFEC4899,
            0xFFF97316, 0xFF0D9488, 0xFFEF4444, 0xFF475569
    };
    public static final String PREF = "cx";
    public static final String KEY_THEME = "theme_color";
    public static final String KEY_SHOW_SIZE = "show_file_size";
    public static final String KEY_SHOW_HIDDEN = "show_hidden_files";
    public static final String KEY_DEFAULT_VIEW = "default_view_mode";
    public static final String KEY_SHOW_THUMBS = "show_thumbnails";

    /** 是否在列表中显示文件大小（单列表 / 双列表 / 九宫格统一生效），默认开启 */
    public static boolean showFileSize = true;
    /** 是否显示以 . 开头的系统隐藏文件/文件夹，默认关闭 */
    public static boolean showHiddenFiles = false;
    /** 是否显示图片 / 视频缩略图（视频取原封面），默认开启；关闭后只显示 emoji 默认图标 */
    public static boolean showThumbnails = true;

    public static void loadPrefs(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, 0);
            showFileSize = sp.getBoolean(KEY_SHOW_SIZE, true);
            showHiddenFiles = sp.getBoolean(KEY_SHOW_HIDDEN, false);
            showThumbnails = sp.getBoolean(KEY_SHOW_THUMBS, true);
        } catch (Throwable t) {
            showFileSize = true;
            showHiddenFiles = false;
            showThumbnails = true;
        }
    }

    public static void setShowFileSize(Context c, boolean v) {
        showFileSize = v;
        try {
            c.getSharedPreferences(PREF, 0).edit().putBoolean(KEY_SHOW_SIZE, v).apply();
        } catch (Throwable ignored) {
        }
    }

    public static void setShowHiddenFiles(Context c, boolean v) {
        showHiddenFiles = v;
        try {
            c.getSharedPreferences(PREF, 0).edit().putBoolean(KEY_SHOW_HIDDEN, v).apply();
        } catch (Throwable ignored) {
        }
    }

    public static void setShowThumbnails(Context c, boolean v) {
        showThumbnails = v;
        try {
            c.getSharedPreferences(PREF, 0).edit().putBoolean(KEY_SHOW_THUMBS, v).apply();
        } catch (Throwable ignored) {
        }
    }

    public static int loadDefaultViewMode(Context c, int fallback) {
        try {
            int m = c.getSharedPreferences(PREF, 0).getInt(KEY_DEFAULT_VIEW, fallback);
            if (m < 0 || m > 2) m = fallback;
            return m;
        } catch (Throwable t) {
            return fallback;
        }
    }

    public static void saveDefaultViewMode(Context c, int mode) {
        try {
            c.getSharedPreferences(PREF, 0).edit().putInt(KEY_DEFAULT_VIEW, mode).apply();
        } catch (Throwable ignored) {
        }
    }

    // 主题色（Ui.applyTheme 根据系统深色模式 + 所选配色赋值）
    public static int themeIndex = 0;
    public static int COLOR_PRIMARY = 0xFF16A34A;
    public static int COLOR_PRIMARY_DARK = 0xFF0B6B30;
    public static int COLOR_BAR_BG = 0xFF16A34A;       // 顶部工具条
    public static int COLOR_BG = 0xFFFFFFFF;            // 主背景
    public static int COLOR_TEXT = 0xFF1F2328;          // 主文字
    public static int COLOR_SUB = 0xFF6B7280;           // 次要文字
    public static int COLOR_DIVIDER = 0xFFE5E7EB;       // 分割线
    public static int COLOR_SELECT = 0xFFD5F2DF;        // 选中行背景
    public static int COLOR_ROW_ALT = 0xFFF7F9FB;       // 斑马纹行
    public static int COLOR_HEADER_BG = 0xFFF1F5F9;     // 窗格路径条
    public static int COLOR_HEADER_TEXT = 0xFF475569;
    public static int COLOR_HEADER_ACTIVE_BG = 0xFFD0EFDD;
    public static int COLOR_HEADER_ACTIVE_TEXT = 0xFF0B6B30;
    public static int COLOR_PANE_ACTIVE_BG = 0xFFF1FAF4;
    public static int COLOR_BOTTOM_BG = 0xFFF7F9FB;
    public static int COLOR_BOTTOM_TEXT = 0xFF334155;
    public static int COLOR_SERVER_ROW_BG = 0xFFF0FAF4;
    public static int COLOR_CHECK_BORDER = 0xFF94A3B8;
    public static int COLOR_ON_BAR = 0xFFFFFFFF;
    public static int COLOR_CARD_BG = 0xFFEAF8F0;      // 九宫格顶部文件夹信息卡
    public static int COLOR_CARD_BORDER = 0xFFB6E6CB;
    public static int COLOR_CARD_SOFT = 0xFFF6F8FA;     // 九宫格普通卡片底
    public static int COLOR_PANEL_BG = 0xFFFFFFFF;       // 直角弹窗面板底色
    public static int COLOR_PANEL_STROKE = 0xFFD5DBE1;   // 直角弹窗描边

    public static boolean dark = false;

    public static boolean isDark(Context c) {
        try {
            int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int loadThemeIndex(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, 0);
            int i = sp.getInt(KEY_THEME, 0);
            if (i < 0 || i >= THEME_COLORS.length) i = 0;
            return i;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 每个 Activity 在 setContentView 之前调用：按系统当前浅色/深色模式 + 已选配色设置调色板 */
    public static void applyTheme(Context c) {
        synchronized (Ui.class) {
            themeIndex = loadThemeIndex(c);
            applyPalette(isDark(c), THEME_COLORS[themeIndex]);
        }
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    public static int lighten(int c, float t) {
        return mix(c, 0xFFFFFFFF, t);
    }

    public static int darken(int c, float t) {
        return mix(c, 0xFF000000, t);
    }

    private static void applyPalette(boolean isDark, int p) {
        dark = isDark;
        if (!isDark) {
            COLOR_PRIMARY = p;
            COLOR_PRIMARY_DARK = darken(p, 0.32f);
            COLOR_BAR_BG = p;
            COLOR_BG = 0xFFFFFFFF;
            COLOR_TEXT = 0xFF1F2328;
            COLOR_SUB = 0xFF6B7280;
            COLOR_DIVIDER = 0xFFE5E7EB;
            COLOR_SELECT = lighten(p, 0.80f);
            COLOR_ROW_ALT = 0xFFF7F9FB;
            COLOR_HEADER_BG = 0xFFF1F5F9;
            COLOR_HEADER_TEXT = 0xFF475569;
            COLOR_HEADER_ACTIVE_BG = lighten(p, 0.70f);
            COLOR_HEADER_ACTIVE_TEXT = darken(p, 0.30f);
            COLOR_PANE_ACTIVE_BG = lighten(p, 0.93f);
            COLOR_BOTTOM_BG = 0xFFF7F9FB;
            COLOR_BOTTOM_TEXT = 0xFF334155;
            COLOR_SERVER_ROW_BG = lighten(p, 0.91f);
            COLOR_CHECK_BORDER = 0xFF94A3B8;
            COLOR_ON_BAR = 0xFFFFFFFF;
            COLOR_CARD_BG = lighten(p, 0.89f);
            COLOR_CARD_BORDER = lighten(p, 0.58f);
            COLOR_CARD_SOFT = 0xFFF6F8FA;
            COLOR_PANEL_BG = 0xFFFFFFFF;
            COLOR_PANEL_STROKE = 0xFFD5DBE1;
        } else {
            final int panel = 0xFF0E1116;
            COLOR_PRIMARY = lighten(p, 0.30f);
            COLOR_PRIMARY_DARK = lighten(p, 0.58f);
            COLOR_BAR_BG = mix(p, panel, 0.60f);
            COLOR_BG = 0xFF121212;
            COLOR_TEXT = 0xFFE8EAED;
            COLOR_SUB = 0xFF9AA0A6;
            COLOR_DIVIDER = 0xFF2A2D31;
            COLOR_SELECT = mix(p, COLOR_BG, 0.72f);
            COLOR_ROW_ALT = 0xFF181A1D;
            COLOR_HEADER_BG = 0xFF1E2126;
            COLOR_HEADER_TEXT = 0xFFC4C9D0;
            COLOR_HEADER_ACTIVE_BG = mix(p, COLOR_BG, 0.66f);
            COLOR_HEADER_ACTIVE_TEXT = lighten(p, 0.72f);
            COLOR_PANE_ACTIVE_BG = 0xFF17191D;
            COLOR_BOTTOM_BG = 0xFF181A1D;
            COLOR_BOTTOM_TEXT = 0xFFDADCE0;
            COLOR_SERVER_ROW_BG = 0xFF1B1E22;
            COLOR_CHECK_BORDER = 0xFF8A8F98;
            COLOR_ON_BAR = 0xFFFFFFFF;
            COLOR_CARD_BG = mix(p, COLOR_BG, 0.80f);
            COLOR_CARD_BORDER = mix(p, COLOR_BG, 0.52f);
            COLOR_CARD_SOFT = 0xFF1A1C20;
            COLOR_PANEL_BG = 0xFF15181C;
            COLOR_PANEL_STROKE = 0x4DFFFFFF;
        }
    }

    /** 方形勾选框背景：勾选=主题色底，未勾选=透明+描边 */
    public static GradientDrawable checkBoxBg(Context c, boolean checked) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(0);
        if (checked) {
            d.setColor(COLOR_PRIMARY);
            d.setStroke(Math.max(1, dp(c, 0.6f)), COLOR_PRIMARY);
        } else {
            d.setColor(Color.TRANSPARENT);
            d.setStroke(Math.max(1, dp(c, 1.2f)), COLOR_CHECK_BORDER);
        }
        int s = dp(c, 18);
        d.setSize(s, s);
        return d;
    }

    /** 矩形背景（统一直角有棱有角，不再使用圆角） */
    /** emoji 图标统一样式（饱和度与对比度由 EmojiTextView 绘制时处理，不再加灰色底块） */
    public static void styleEmoji(TextView v, boolean tile) {
        if (v == null) return;
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        v.setPadding(0, 0, 0, 0);
        v.setBackground(null);
        v.setShadowLayer(0f, 0f, 0f, 0);
    }

    public static GradientDrawable roundBg(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(0);
        d.setColor(fill);
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, 1f)), stroke);
        return d;
    }

    /** 方形配色色块（上浅下深的渐变，直角） */
    public static GradientDrawable swatch(int color) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{lighten(color, 0.22f), color});
        d.setShape(GradientDrawable.RECTANGLE);
        return d;
    }

    /** 九宫格卡片背景（圆角；选中时加主题色描边） */
    public static GradientDrawable gridCardBg(Context c, boolean selected) {
        if (selected) {
            GradientDrawable d = roundBg(COLOR_SELECT, COLOR_PRIMARY, 12, c);
            d.setStroke(Math.max(1, dp(c, 1.4f)), COLOR_PRIMARY);
            return d;
        }
        return roundBg(COLOR_CARD_SOFT, 0, 12, c);
    }


    /** 直角弹窗的方形「关闭」按钮（暗/浅色自适应，与播放器弹窗、面板风格统一） */
    public static TextView squareButton(Context c, String label, View.OnClickListener l) {
        TextView v = new TextView(c);
        v.setText(label);
        v.setTextSize(13f);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        if (dark) {
            v.setTextColor(0xFF9FE8B8);
            v.setBackground(roundBg(0x1FFFFFFF, 0x667DF0A4, 0, c));
        } else {
            v.setTextColor(darken(COLOR_PRIMARY, 0.25f));
            v.setBackground(roundBg(0xFFF3F5F7, COLOR_PANEL_STROKE, 0, c));
        }
        v.setOnClickListener(l);
        return v;
    }

    /**
     * 直角对话框（替代系统圆角 AlertDialog）：遮罩 + 直角面板 + 1dp 描边 + 方形标题栏（标题 + 关闭）。
     * 返回覆盖层，由调用方 addContentView(overlay, MATCH_PARENT×MATCH_PARENT) 显示；
     * 面板高度超过屏幕 72% 时内容区可滚动。
     */
    public static FrameLayout angularDialog(final Activity act, String title, View body, float widthRatio, final Runnable onDismiss) {
        return angularDialog(act, title, body, widthRatio, onDismiss, true);
    }

    /** dismissOnOutside=false 时点击遮罩不会关闭，只能点按钮或按返回键关闭 */
    public static FrameLayout angularDialog(final Activity act, String title, View body, float widthRatio, final Runnable onDismiss, final boolean dismissOnOutside) {
        final FrameLayout overlay = new FrameLayout(act);
        overlay.setBackgroundColor(dark ? 0x99000000 : 0x66000000);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dismissOnOutside && onDismiss != null) onDismiss.run();
            }
        });

        final LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(roundBg(COLOR_PANEL_BG, COLOR_PANEL_STROKE, 0, act));
        panel.setClickable(true);
        panel.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 10));

        LinearLayout headerRow = new LinearLayout(act);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView titleTv = new TextView(act);
        titleTv.setText(title);
        titleTv.setTextSize(15f);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(dark ? 0xFFF1F3F5 : 0xFF1F2328);
        headerRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerRow.addView(squareButton(act, "关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onDismiss != null) onDismiss.run();
            }
        }));
        panel.addView(headerRow);

        View line = new View(act);
        line.setBackgroundColor(dark ? 0x33FFFFFF : 0xFFE9ECEF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(act.getResources().getDisplayMetrics().density * 0.5f)));
        lineLp.topMargin = dp(act, 8);
        lineLp.bottomMargin = dp(act, 6);
        panel.addView(line, lineLp);

        final ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(true);
        sv.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int w = act.getResources().getDisplayMetrics().widthPixels;
        int width = (int) (w * widthRatio);
        if (width > dp(act, 420)) width = dp(act, 420);
        overlay.addView(panel, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // 首次布局并完成高度封顶前保持不可见，避免先闪出一帧贴在屏幕底边、再跳回居中
        overlay.setVisibility(View.INVISIBLE);
        // 内容过高时给滚动区封顶（屏幕 80%），避免面板顶出屏幕、下面的字段看不到
        panel.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                try {
                    int cap = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.80f);
                    int contentH = sv.getHeight();
                    int chrome = panel.getHeight() - sv.getHeight();   // 标题栏 + 分隔线 + 内边距
                    int max = cap - chrome;
                    if (contentH > max && max > 0) {
                        ViewGroup.LayoutParams lp = sv.getLayoutParams();
                        lp.height = max;
                        sv.setLayoutParams(lp);
                        // 等封顶后的第二次布局把面板真正居中，再显示
                        return;
                    }
                } catch (Throwable ignored) {
                }
                if (overlay.getVisibility() != View.VISIBLE) overlay.setVisibility(View.VISIBLE);
            }
        });
        return overlay;
    }

    /** 属性行：小号次要文字当字段名 + 主文字当值（直角、无圆角） */
    public static void addPropertyRow(LinearLayout box, String label, String value, Context c) {
        TextView l = new TextView(c);
        l.setText(label);
        l.setTextSize(10.5f);
        l.setTextColor(COLOR_SUB);
        l.setPadding(dp(c, 1), dp(c, 7), dp(c, 1), dp(c, 1));
        box.addView(l);
        TextView v = new TextView(c);
        v.setText(value == null ? "—" : value);
        v.setTextSize(12.5f);
        v.setTextColor(COLOR_TEXT);
        v.setTextIsSelectable(true);
        v.setLineSpacing(dp(c, 2), 1f);
        v.setPadding(dp(c, 1), 0, dp(c, 1), dp(c, 3));
        box.addView(v);
    }

    /** 属性面板里的小节标题（媒体信息 / 文档信息等） */
    public static void addSectionTitle(LinearLayout box, String title, Context c) {
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(11f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(dark ? lighten(COLOR_PRIMARY, 0.45f) : darken(COLOR_PRIMARY, 0.12f));
        t.setPadding(dp(c, 1), dp(c, 10), dp(c, 1), dp(c, 2));
        box.addView(t);
    }

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }


    public interface MenuPick {
        void onPick(int which);
    }

    /** 从被点击的按钮下方弹出菜单（PopupMenu 自动锚定到 anchor） */
    public static PopupMenu showMenu(Context c, View anchor, java.util.List<String> items, int checkedIndex, final MenuPick cb) {
        PopupMenu pm = new PopupMenu(c, anchor);
        for (int i = 0; i < items.size(); i++) {
            String label = items.get(i);
            if (i == checkedIndex) label = "✓ " + label;
            pm.getMenu().add(0, i, i, label);
        }
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                cb.onPick(item.getItemId());
                return true;
            }
        });
        try {
            pm.show();
        } catch (Throwable ignored) {
        }
        return pm;
    }

    public static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }

    public static String fmtSize(long b) {
        if (b < 0) return "";
        if (b < 1024) return b + " B";
        double kb = b / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb);
        return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
    }

    public static String fmtTime(long t) {
        if (t <= 0) return "";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(t));
    }

    public static String fmtDate(long t) {
        if (t <= 0) return "";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(t));
    }

    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        return t;
    }

    /** 底部栏/工具栏的纯文字按钮 */
    public static TextView barButton(Context c, String label, int color, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(11.5f);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 9), dp(c, 7), dp(c, 9), dp(c, 7));
        t.setClickable(true);
        t.setBackgroundColor(Color.TRANSPARENT);
        t.setOnClickListener(l);
        return t;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpW(int w) {
        return new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams lpWeight(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
    }

    public static LinearLayout.LayoutParams lpMatch(int h) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h);
    }
}