package com.cxfile.manager;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;

/** 应用内文本 / 代码 / CSV / Word(docx) 查看器：自动识别 UTF-8/GBK，支持字号调节、复制文字 */
public class TextViewerActivity extends Activity {
    private TextView content;
    private TextView footer;
    private TextView titleView;
    private String loadedText = "";
    private float fontSize = 14.5f;
    private boolean isCode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.applyTheme(this);
        String path = getIntent().getStringExtra("path");
        String title = getIntent().getStringExtra("title");
        final File f = path == null ? null : new File(path);
        if (title == null || title.isEmpty()) title = f == null ? "文档" : f.getName();
        String low = title.toLowerCase(Locale.ROOT);
        isCode = TextUtil.isCodeName(low);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.COLOR_BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.COLOR_BAR_BG);
        ToolbarIconView back = new ToolbarIconView(this);
        back.setIcon(ToolbarIconView.ICON_BACK);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 44)));

        titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(13f);
        titleView.setTextColor(Ui.COLOR_ON_BAR);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnMinus = barText("A-", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fontSize = Math.max(9f, fontSize - 1f);
                if (content != null) content.setTextSize(fontSize);
            }
        });
        bar.addView(btnMinus);
        TextView btnPlus = barText("A+", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fontSize = Math.min(28f, fontSize + 1f);
                if (content != null) content.setTextSize(fontSize);
            }
        });
        bar.addView(btnPlus);
        TextView btnCopy = barText("复制", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("AG管理器", loadedText));
                    Ui.toast(TextViewerActivity.this, "已复制全部文字");
                } catch (Throwable t) {
                    Ui.toast(TextViewerActivity.this, "复制失败");
                }
            }
        });
        bar.addView(btnCopy);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        FrameLayout body = new FrameLayout(this);
        body.setBackgroundColor(Ui.COLOR_BG);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final TextView loading = new TextView(this);
        loading.setText("正在读取文档…");
        loading.setTextSize(12.5f);
        loading.setTextColor(Ui.COLOR_SUB);
        loading.setGravity(Gravity.CENTER);
        body.addView(loading, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        content = new TextView(this);
        content.setTextSize(fontSize);
        content.setTextColor(Ui.COLOR_TEXT);
        content.setBackgroundColor(Ui.COLOR_BG);
        content.setTextIsSelectable(true);
        content.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 16));
        content.setLineSpacing(Ui.dp(this, 2), 1f);
        if (isCode) content.setTypeface(Typeface.MONOSPACE);
        sv.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        footer = new TextView(this);
        footer.setTextSize(10.5f);
        footer.setTextColor(Ui.COLOR_SUB);
        footer.setBackgroundColor(Ui.COLOR_HEADER_BG);
        footer.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        footer.setSingleLine(true);
        footer.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text = null;
                String info = null;
                String err = null;
                try {
                    if (f == null || !f.exists()) throw new Exception("文件不存在");
                    String lowName = f.getName().toLowerCase(Locale.ROOT);
                    if (lowName.endsWith(".docx")) {
                        text = TextUtil.readDocx(f);
                        info = "Word 文档 · " + Ui.fmtSize(f.length()) + " · " + countLines(text) + " 行";
                    } else {
                        byte[] data;
                        boolean truncated = false;
                        FileInputStream in = new FileInputStream(f);
                        try {
                            byte[] all = TextUtil.readAll(in, TextUtil.MAX_TEXT_BYTES + 1);
                            if (all.length > TextUtil.MAX_TEXT_BYTES) {
                                truncated = true;
                                byte[] cut = new byte[TextUtil.MAX_TEXT_BYTES];
                                System.arraycopy(all, 0, cut, 0, cut.length);
                                data = cut;
                            } else {
                                data = all;
                            }
                        } finally {
                            try { in.close(); } catch (Throwable ignored) {}
                        }
                        text = TextUtil.decodeText(data);
                        String enc = guessEncoding(data, text);
                        info = enc + " · " + Ui.fmtSize(f.length()) + " · " + countLines(text) + " 行"
                                + (truncated ? " · 仅显示前 2 MB" : "");
                    }
                    if (text == null) text = "";
                } catch (Throwable t) {
                    err = t.getMessage();
                    if (err == null || err.isEmpty()) err = t.getClass().getSimpleName();
                }
                final String ftext = text;
                final String finfo = info;
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        loading.setVisibility(View.GONE);
                        if (ferr != null) {
                            content.setText("无法读取文档：" + ferr);
                            footer.setText("读取失败");
                            return;
                        }
                        loadedText = ftext;
                        content.setText(ftext.isEmpty() ? "（空文档）" : ftext);
                        footer.setText(finfo);
                        sv.scrollTo(0, 0);
                    }
                });
            }
        }, "text-viewer").start();
    }

    private TextView barText(String label, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTextColor(Ui.COLOR_ON_BAR);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        tv.setOnClickListener(l);
        return tv;
    }

    private static int countLines(String s) {
        if (s == null || s.isEmpty()) return 0;
        int n = 1;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') n++;
        return n;
    }

    private static String guessEncoding(byte[] data, String text) {
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) return "UTF-8 BOM";
        if (data.length >= 2 && ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE)) return "UTF-16 LE";
        if (data.length >= 2 && ((data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF)) return "UTF-16 BE";
        try {
            java.nio.charset.CharsetDecoder dec = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            dec.decode(java.nio.ByteBuffer.wrap(data));
            return "UTF-8";
        } catch (Throwable ignored) {
            return "GBK";
        }
    }
}