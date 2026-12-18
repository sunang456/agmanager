package com.cxfile.manager;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/** 应用内置 PDF 查看器：逐页渲染、双指缩放/双击放大、上一页/下一页与页码显示 */
public class PdfViewerActivity extends Activity {
    private PdfRenderer renderer;
    private ParcelFileDescriptor pfd;
    private int pageCount = 0;
    private int curPage = 0;
    private boolean rendering = false;
    private int renderToken = 0;

    private ZoomableImageView imageView;
    private TextView loading;
    private TextView tvPageTop;
    private TextView tvPageBottom;
    private TextView btnPrev, btnNext;
    private ChevronView arrowL, arrowR;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private java.util.concurrent.ExecutorService bg;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String path = getIntent().getStringExtra("path");
        String title = getIntent().getStringExtra("title");
        final File f = path == null ? null : new File(path);
        if (title == null || title.isEmpty()) title = f == null ? "PDF" : f.getName();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xF2000000);
        ToolbarIconView back = new ToolbarIconView(this);
        back.setIcon(ToolbarIconView.ICON_BACK);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 44)));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextSize(13f);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvPageTop = new TextView(this);
        tvPageTop.setText("— / —");
        tvPageTop.setTextSize(12f);
        tvPageTop.setTextColor(0xFFDDDDDD);
        tvPageTop.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 12), 0);
        bar.addView(tvPageTop);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        imageView = new ZoomableImageView(this);
        imageView.setBackgroundColor(Color.BLACK);
        imageView.setVisibility(View.INVISIBLE);
        imageView.setSwipeListener(new ZoomableImageView.SwipeListener() {
            @Override
            public void onSwipeMove(float dx) {
            }

            @Override
            public void onSwipeEnd(float dx) {
                if (imageView != null && imageView.isZoomed()) return;
                float threshold = Ui.dp(PdfViewerActivity.this, 62);
                if (dx <= -threshold) goPage(1);
                else if (dx >= threshold) goPage(-1);
            }

            @Override
            public void onSwipeCancel() {
            }
        });
        stage.addView(imageView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loading = new TextView(this);
        loading.setText("正在打开 PDF…");
        loading.setTextSize(12.5f);
        loading.setTextColor(0xFFDDDDDD);
        loading.setGravity(Gravity.CENTER);
        stage.addView(loading, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        arrowL = new ChevronView(this, true);
        arrowL.setVisibility(View.GONE);
        arrowL.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPage(-1);
            }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(Ui.dp(this, 50), Ui.dp(this, 50), Gravity.START | Gravity.CENTER_VERTICAL);
        alp.leftMargin = Ui.dp(this, 8);
        stage.addView(arrowL, alp);

        arrowR = new ChevronView(this, false);
        arrowR.setVisibility(View.GONE);
        arrowR.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPage(1);
            }
        });
        FrameLayout.LayoutParams arlp = new FrameLayout.LayoutParams(Ui.dp(this, 50), Ui.dp(this, 50), Gravity.END | Gravity.CENTER_VERTICAL);
        arlp.rightMargin = Ui.dp(this, 8);
        stage.addView(arrowR, arlp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(0xF2000000);
        btnPrev = navText("‹ 上一页", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPage(-1);
            }
        });
        bottom.addView(btnPrev, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        tvPageBottom = new TextView(this);
        tvPageBottom.setTextSize(12f);
        tvPageBottom.setTextColor(Color.WHITE);
        tvPageBottom.setGravity(Gravity.CENTER);
        bottom.addView(tvPageBottom, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnNext = navText("下一页 ›", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPage(1);
            }
        });
        bottom.addView(btnNext, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        setContentView(root);

        bg = java.util.concurrent.Executors.newSingleThreadExecutor();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (f == null || !f.exists()) throw new Exception("文件不存在");
                    pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    renderer = new PdfRenderer(pfd);
                    final int n = renderer.getPageCount();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            pageCount = n;
                            if (n <= 0) {
                                loading.setText("PDF 没有页面");
                                return;
                            }
                            curPage = 0;
                            updatePageLabels();
                            renderPage(0);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            String msg = t.getMessage();
                            loading.setText("无法打开 PDF：" + (msg == null ? t.getClass().getSimpleName() : msg));
                        }
                    });
                }
            }
        });
    }

    private TextView navText(String label, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12.5f);
        tv.setTextColor(Color.WHITE);
        tv.setGravity(Gravity.CENTER);
        tv.setOnClickListener(l);
        return tv;
    }

    private void goPage(int delta) {
        if (pageCount <= 0 || rendering) return;
        int target = curPage + delta;
        if (target < 0 || target >= pageCount) {
            Ui.toast(this, delta < 0 ? "已经是第一页" : "已经是最后一页");
            return;
        }
        curPage = target;
        updatePageLabels();
        renderPage(curPage);
    }

    private void updatePageLabels() {
        String s = pageCount > 0 ? ((curPage + 1) + " / " + pageCount) : "— / —";
        tvPageTop.setText(s);
        tvPageBottom.setText(s);
        boolean multi = pageCount > 1;
        arrowL.setVisibility(multi ? View.VISIBLE : View.GONE);
        arrowR.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (multi) {
            arrowL.setAlpha(curPage > 0 ? 0.95f : 0.25f);
            arrowR.setAlpha(curPage < pageCount - 1 ? 0.95f : 0.25f);
            btnPrev.setAlpha(curPage > 0 ? 1f : 0.35f);
            btnNext.setAlpha(curPage < pageCount - 1 ? 1f : 0.35f);
        }
        btnPrev.setEnabled(multi && curPage > 0);
        btnNext.setEnabled(multi && curPage < pageCount - 1);
    }

    private void renderPage(final int index) {
        if (renderer == null || index < 0 || index >= pageCount) return;
        rendering = true;
        final int token = ++renderToken;
        loading.setVisibility(View.VISIBLE);
        loading.setText("正在渲染第 " + (index + 1) + " 页…");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                Throwable err = null;
                synchronized (PdfViewerActivity.this) {
                    PdfRenderer.Page page = null;
                    try {
                        page = renderer.openPage(index);
                        int screenW = getResources().getDisplayMetrics().widthPixels;
                        int screenH = getResources().getDisplayMetrics().heightPixels;
                        int maxW = Math.max(screenW, 1080);
                        int pw = page.getWidth();
                        int ph = page.getHeight();
                        if (pw <= 0) pw = 1;
                        if (ph <= 0) ph = 1;
                        int w = Math.min(maxW, 1600);
                        int h = Math.max(1, Math.round((float) w * ph / pw));
                        if (h > screenH * 3) {
                            float k = (screenH * 3f) / h;
                            w = Math.max(1, Math.round(w * k));
                            h = Math.max(1, Math.round(h * k));
                        }
                        bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bm.eraseColor(Color.WHITE);
                        page.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    } catch (Throwable t) {
                        err = t;
                    } finally {
                        try { if (page != null) page.close(); } catch (Throwable ignored) {}
                    }
                }
                final Bitmap fbm = bm;
                final Throwable ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || token != renderToken) {
                            try { if (fbm != null) fbm.recycle(); } catch (Throwable ignored) {}
                            return;
                        }
                        rendering = false;
                        if (ferr != null || fbm == null) {
                            loading.setText("第 " + (index + 1) + " 页渲染失败");
                            loading.setVisibility(View.VISIBLE);
                            imageView.setVisibility(View.INVISIBLE);
                        } else {
                            imageView.resetZoom();
                            imageView.setImageBitmap(fbm);
                            imageView.setVisibility(View.VISIBLE);
                            loading.setVisibility(View.GONE);
                        }
                    }
                });
            }
        });
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    protected void onDestroy() {
        ++renderToken;
        try {
            if (bg != null) bg.shutdownNow();
        } catch (Throwable ignored) {}
        synchronized (this) {
            try { if (renderer != null) renderer.close(); } catch (Throwable ignored) {}
            renderer = null;
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
            pfd = null;
        }
        super.onDestroy();
    }
}