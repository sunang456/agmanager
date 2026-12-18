package com.cxfile.manager;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;

/** 应用内 HTML / HTM / SVG 查看器（WebView 渲染，支持脚本与样式，带加载进度与外部打开） */
public class WebViewActivity extends Activity {
    private WebView web;
    private ProgressBar progress;
    private File file;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.applyTheme(this);
        String path = getIntent().getStringExtra("path");
        String title = getIntent().getStringExtra("title");
        file = path == null ? null : new File(path);
        if (title == null || title.isEmpty()) title = file == null ? "网页" : file.getName();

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
                if (web != null && web.canGoBack()) web.goBack();
                else finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 44)));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextSize(13f);
        tvTitle.setTextColor(Ui.COLOR_ON_BAR);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnOther = new TextView(this);
        btnOther.setText("其他应用");
        btnOther.setTextSize(12f);
        btnOther.setTextColor(Ui.COLOR_ON_BAR);
        btnOther.setGravity(Gravity.CENTER);
        btnOther.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 12), 0);
        btnOther.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternally();
            }
        });
        bar.addView(btnOther);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setDefaultTextEncodingName("utf-8");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progress == null) return;
                if (newProgress >= 100) {
                    progress.setVisibility(View.GONE);
                } else {
                    progress.setVisibility(View.VISIBLE);
                    progress.setProgress(newProgress);
                }
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        loadContent();
    }

    private void loadContent() {
        if (file == null || !file.exists()) {
            showError("文件不存在");
            return;
        }
        try {
            String low = file.getName().toLowerCase(Locale.ROOT);
            boolean svg = low.endsWith(".svg");
            FileInputStream in = new FileInputStream(file);
            byte[] data;
            try {
                data = TextUtil.readAll(in, 8 * 1024 * 1024);
            } finally {
                try { in.close(); } catch (Throwable ignored) {}
            }
            if (svg) {
                String b64 = Base64.encodeToString(data, Base64.NO_WRAP);
                String html = "<!doctype html><html><head><meta charset=\"utf-8\">"
                        + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                        + "<style>html,body{margin:0;padding:0;background:#ffffff;}"
                        + "body{display:flex;align-items:flex-start;justify-content:center;min-height:100vh;}"
                        + "img{max-width:100%;height:auto;display:block;}</style></head>"
                        + "<body><img src=\"data:image/svg+xml;base64," + b64 + "\"></body></html>";
                web.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
            } else {
                String html = TextUtil.decodeText(data);
                String base = "file://" + (file.getParent() == null ? "/" : file.getParent()) + "/";
                web.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null);
            }
        } catch (Throwable t) {
            showError("无法读取文件：" + t.getMessage());
        }
    }

    private void showError(String msg) {
        progress.setVisibility(View.GONE);
        String html = "<!doctype html><html><body style=\"font-family:sans-serif;padding:24px;color:#333;\">"
                + "<h3>无法打开</h3><p>" + escapeHtml(msg) + "</p></body></html>";
        web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void openExternally() {
        if (file == null || !file.exists()) return;
        try {
            Uri uri = MiniProvider.uriFor(file);
            String low = file.getName().toLowerCase(Locale.ROOT);
            String mime = low.endsWith(".svg") ? "image/svg+xml" : "text/html";
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(view, "用其他应用打开「" + file.getName() + "」"));
        } catch (ActivityNotFoundException e) {
            Ui.toast(this, "没有可打开此文件的应用");
        } catch (Throwable t) {
            Ui.toast(this, "打开失败: " + t.getMessage());
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) {
            try { web.onPause(); } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            try { web.onResume(); } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.stopLoading();
                web.destroy();
                web = null;
            }
        } catch (Throwable ignored) {}
        super.onDestroy();
    }
}