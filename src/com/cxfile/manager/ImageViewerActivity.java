package com.cxfile.manager;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用内图片查看器（同文件夹连续浏览）：
 * 点击一张图片即可进入，左右滑动或点左右两侧的箭头在同文件夹的图片间切换。
 * 支持本地文件 / content:// / SMB 经本机 HTTP 代理的图片，异步解码 + 内存缓存 + 预加载相邻图片。
 */
public class ImageViewerActivity extends Activity {
    private FrameLayout root;
    private ZoomableImageView image;
    private TextView tvTitle, tvCounter, tvHint;
    private ProgressBar loading;
    private ChevronView arrowLeft, arrowRight;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private LinearLayout infoPanel;
    private TextView infoText;
    private TextView tvSlideshow, tvInfo;
    private Bitmap currentBitmap;
    private String currentSrc;
    private boolean slideshowOn = false;
    private final java.util.HashMap<String, int[]> dims = new java.util.HashMap<>();

    private final Runnable slideRunnable = new Runnable() {
        @Override
        public void run() {
            if (!slideshowOn || isFinishing() || isDestroyed()) return;
            if (urls.size() > 1) {
                if (index >= urls.size() - 1) jumpTo(0);
                else requestSwitch(1);
            }
            ui.removeCallbacks(this);
            ui.postDelayed(this, 3200);
        }
    };

    private ArrayList<String> urls = new ArrayList<>();
    private ArrayList<String> titles = new ArrayList<>();
    private int index = 0;
    private int loadGen = 0;
    private int maxW = 1080, maxH = 1920;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService executor;
    private LruCache<String, Bitmap> cache;

    private boolean animating = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        maxW = getResources().getDisplayMetrics().widthPixels;
        maxH = getResources().getDisplayMetrics().heightPixels;
        if (maxW <= 0) maxW = 1080;
        if (maxH <= 0) maxH = 1920;

        urls = new ArrayList<>();
        titles = new ArrayList<>();
        ArrayList<String> iu = getIntent().getStringArrayListExtra("urls");
        ArrayList<String> it = getIntent().getStringArrayListExtra("titles");
        if (iu != null) {
            for (int i = 0; i < iu.size(); i++) {
                String u = iu.get(i);
                if (u == null || u.isEmpty()) continue;
                urls.add(u);
                String n = (it != null && i < it.size() && it.get(i) != null) ? it.get(i) : fileNameOf(u);
                titles.add(n);
            }
        }
        String single = getIntent().getStringExtra("url");
        String singleTitle = getIntent().getStringExtra("title");
        if (urls.isEmpty() && single != null && !single.isEmpty()) {
            urls.add(single);
            titles.add(singleTitle == null || singleTitle.isEmpty() ? fileNameOf(single) : singleTitle);
        }
        index = getIntent().getIntExtra("index", 0);
        if (index < 0 || index >= urls.size()) index = 0;

        int kb = (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 1024 / 8);
        if (kb < 4 * 1024) kb = 4 * 1024;
        cache = new LruCache<String, Bitmap>(kb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value == null ? 0 : Math.max(1, value.getByteCount() / 1024);
            }
        };
        executor = Executors.newFixedThreadPool(2);

        buildUi();
        if (urls.isEmpty()) {
            loading.setVisibility(View.GONE);
            tvHint.setText("没有可显示的图片");
            tvHint.setVisibility(View.VISIBLE);
            return;
        }
        updateLabels();
        loadCurrent();
        preloadNeighbors();
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        image = new ZoomableImageView(this);
        image.setBackgroundColor(Color.BLACK);
        root.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        image.setSwipeListener(new ZoomableImageView.SwipeListener() {
            @Override
            public void onSwipeMove(float dx) {
                if (animating) return;
                boolean canGo = (dx < 0 && index < urls.size() - 1) || (dx > 0 && index > 0);
                float move = dx * 0.55f;
                if (!canGo) move *= 0.25f;
                image.setTranslationX(move);
            }

            @Override
            public void onSwipeEnd(float dx) {
                if (animating) {
                    image.setTranslationX(0);
                    return;
                }
                float threshold = dp(62);
                if (dx <= -threshold && index < urls.size() - 1) {
                    requestSwitch(1);
                    return;
                }
                if (dx >= threshold && index > 0) {
                    requestSwitch(-1);
                    return;
                }
                image.animate().translationX(0).setDuration(140).start();
            }

            @Override
            public void onSwipeCancel() {
                image.animate().translationX(0).setDuration(120).start();
            }
        });

        loading = new ProgressBar(this);
        loading.setIndeterminate(true);
        root.addView(loading, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));

        tvHint = new TextView(this);
        tvHint.setTextColor(0xFFDDDDDD);
        tvHint.setTextSize(13.5f);
        tvHint.setGravity(Gravity.CENTER);
        tvHint.setPadding(dp(20), 0, dp(20), 0);
        tvHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        hlp.topMargin = dp(64);
        root.addView(tvHint, hlp);

        // 顶部：关闭 + 文件名 + 序号
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0x99000000);
        topBar.setPadding(dp(8), dp(7), dp(12), dp(7));
        TextView close = new TextView(this);
        close.setText("‹ 关闭");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(14f);
        close.setPadding(dp(6), dp(4), dp(12), dp(4));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        topBar.addView(close);
        tvTitle = new TextView(this);
        tvTitle.setTextColor(0xFFFFFFFF);
        tvTitle.setTextSize(13.5f);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvCounter = new TextView(this);
        tvCounter.setTextColor(0xFFFFFFFF);
        tvCounter.setTextSize(12.5f);
        tvCounter.setSingleLine(true);
        tvCounter.setPadding(dp(8), 0, dp(2), 0);
        topBar.addView(tvCounter);
        root.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // 左右两侧箭头
        arrowLeft = makeArrow(true);
        arrowLeft.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSwitch(-1);
            }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.START | Gravity.CENTER_VERTICAL);
        alp.leftMargin = dp(8);
        root.addView(arrowLeft, alp);

        arrowRight = makeArrow(false);
        arrowRight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestSwitch(1);
            }
        });
        FrameLayout.LayoutParams arlp = new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.END | Gravity.CENTER_VERTICAL);
        arlp.rightMargin = dp(8);
        root.addView(arrowRight, arlp);

        // 底部多功能工具栏（直角硬朗风格）：旋转 / 缩小 / 放大 / 适应 / 幻灯片 / 信息 / 分享
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setBackgroundColor(0xCC000000);
        bottomBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bottomBar.addView(makeBottomButton("旋转", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.rotateBy(90f);
            }
        }));
        bottomBar.addView(makeBottomButton("－", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.zoomOut();
            }
        }));
        bottomBar.addView(makeBottomButton("＋", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.zoomIn();
            }
        }));
        bottomBar.addView(makeBottomButton("适应", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.fitToScreen();
            }
        }));
        tvSlideshow = makeBottomButton("幻灯", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSlideshow();
            }
        });
        bottomBar.addView(tvSlideshow);
        tvInfo = makeBottomButton("信息", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleInfo();
            }
        });
        bottomBar.addView(tvInfo);
        bottomBar.addView(makeBottomButton("分享", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareCurrent();
            }
        }));
        bottomBar.addView(makeBottomButton("下载", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String src = currentSrc;
                if (src == null || src.isEmpty()) {
                    Ui.toast(ImageViewerActivity.this, "当前没有可下载的图片");
                    return;
                }
                String title = (index >= 0 && index < titles.size()) ? titles.get(index) : null;
                DownloadUtil.downloadWithDialog(ImageViewerActivity.this, src,
                        DownloadUtil.guessNameFromUrl(src, title == null ? "image.jpg" : title));
            }
        }));
        root.addView(bottomBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        infoPanel = new LinearLayout(this);
        infoPanel.setOrientation(LinearLayout.VERTICAL);
        infoPanel.setBackgroundColor(0xEE101010);
        infoPanel.setPadding(dp(10), dp(8), dp(10), dp(8));
        infoPanel.setVisibility(View.GONE);
        infoText = new TextView(this);
        infoText.setTextColor(0xFFDDDDDD);
        infoText.setTextSize(11.5f);
        infoText.setLineSpacing(dp(2), 1f);
        infoPanel.addView(infoText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        ilp.leftMargin = dp(8);
        ilp.rightMargin = dp(8);
        ilp.bottomMargin = dp(52);
        root.addView(infoPanel, ilp);
    }

    private TextView makeBottomButton(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(11.5f);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setClickable(true);
        t.setPadding(0, dp(7), 0, dp(7));
        t.setBackground(Ui.roundBg(0xFF171717, 0x44FFFFFF, 0, this));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(2);
        lp.rightMargin = dp(2);
        t.setLayoutParams(lp);
        return t;
    }

    private void jumpTo(int target) {
        if (animating || target < 0 || target >= urls.size()) return;
        index = target;
        image.animate().cancel();
        image.setTranslationX(0f);
        image.setAlpha(1f);
        updateLabels();
        loadCurrent();
    }

    private void toggleSlideshow() {
        if (urls.size() <= 1) {
            Ui.toast(this, "只有一张图片，无需幻灯片");
            return;
        }
        slideshowOn = !slideshowOn;
        ui.removeCallbacks(slideRunnable);
        if (slideshowOn) ui.postDelayed(slideRunnable, 3200);
        if (tvSlideshow != null) tvSlideshow.setText(slideshowOn ? "停止" : "幻灯");
        Ui.toast(this, slideshowOn ? "幻灯片已开启（3.2 秒/张）" : "幻灯片已停止");
    }

    private void toggleInfo() {
        boolean show = infoPanel.getVisibility() != View.VISIBLE;
        infoPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (tvInfo != null) tvInfo.setText(show ? "收起" : "信息");
        if (show) updateInfoPanel();
    }

    private void updateInfoPanel() {
        if (infoText == null) return;
        StringBuilder sb = new StringBuilder();
        String title = (index >= 0 && index < titles.size() && titles.get(index) != null) ? titles.get(index) : "";
        String name = fileNameOf(title);
        sb.append("名称：").append(name);
        String src = currentSrc == null ? "" : currentSrc;
        if (sb.length() > 0) sb.append("\n");
        sb.append("序号：").append((index + 1)).append(" / ").append(urls.size());
        int[] d = null;
        synchronized (dims) {
            d = dims.get(src);
        }
        if (d != null) sb.append("\n尺寸：").append(d[0]).append(" × ").append(d[1]).append(" 像素");
        else if (currentBitmap != null) sb.append("\n尺寸：").append(currentBitmap.getWidth()).append(" × ").append(currentBitmap.getHeight()).append(" 像素");
        String localPath = localPathOf(src);
        if (localPath != null) {
            File f = new File(localPath);
            if (f.exists()) sb.append("\n大小：").append(Ui.fmtSize(f.length()));
            sb.append("\n路径：").append(localPath);
        } else {
            sb.append("\n来源：").append(src);
        }
        infoText.setText(sb.toString());
    }

    private String localPathOf(String src) {
        if (src == null || src.isEmpty()) return null;
        if (src.startsWith("content://") || src.startsWith("http://") || src.startsWith("https://")) return null;
        if (src.startsWith("file://")) return Uri.parse(src).getPath();
        return src;
    }

    private void shareCurrent() {
        final String src = currentSrc;
        if (src == null || src.isEmpty()) {
            Ui.toast(this, "当前没有可分享的图片");
            return;
        }
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            if (src.startsWith("http://") || src.startsWith("https://")) {
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, src);
            } else {
                Uri uri;
                if (src.startsWith("content://")) {
                    uri = Uri.parse(src);
                } else {
                    String p = localPathOf(src);
                    File f = p == null ? null : new File(p);
                    if (f == null || !f.exists()) {
                        Ui.toast(this, "文件不存在，无法分享");
                        return;
                    }
                    uri = MiniProvider.uriFor(f);
                }
                send.setType("image/*");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.setClipData(ClipData.newRawUri("image", uri));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(Intent.createChooser(send, "分享图片"));
        } catch (Throwable t) {
            Ui.toast(this, "分享失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private ChevronView makeArrow(boolean left) {
        return new ChevronView(this, left);
    }

    private static String fileNameOf(String p) {
        if (p == null) return "图片";
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    private void updateLabels() {
        String t = (index >= 0 && index < titles.size()) ? titles.get(index) : "";
        tvTitle.setText(fileNameOf(t));
        int total = urls.size();
        boolean multi = total > 1;
        tvCounter.setVisibility(multi ? View.VISIBLE : View.GONE);
        arrowLeft.setVisibility(multi ? View.VISIBLE : View.GONE);
        arrowRight.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (multi) {
            tvCounter.setText((index + 1) + " / " + total);
            arrowLeft.setAlpha(index > 0 ? 0.9f : 0.22f);
            arrowRight.setAlpha(index < total - 1 ? 0.9f : 0.22f);
        }
        if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) updateInfoPanel();
    }

    // ==================== 切换（箭头点击 / 左右滑动） ====================

    private void requestSwitch(final int delta) {
        if (animating) return;
        final int target = index + delta;
        if (target < 0 || target >= urls.size()) {
            image.animate().translationX(0).setDuration(120).start();
            return;
        }
        animating = true;
        image.setInputLocked(true);
        final int w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        final float outX = delta > 0 ? -w : w;
        image.animate().cancel();
        image.animate().translationX(outX).alpha(0.75f).setDuration(150).withEndAction(new Runnable() {
            @Override
            public void run() {
                index = target;
                updateLabels();
                float inStart = delta > 0 ? w : -w;
                image.setTranslationX(inStart);
                image.setAlpha(1f);
                loadCurrent();
                image.animate().translationX(0).alpha(1f).setDuration(190).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        animating = false;
                        image.setTranslationX(0);
                        image.setInputLocked(false);
                    }
                }).start();
            }
        }).start();
    }

    // ==================== 加载 / 解码 ====================

    private void loadCurrent() {
        final int gen = ++loadGen;
        if (index < 0 || index >= urls.size()) return;
        final String src = urls.get(index);
        currentSrc = src;
        currentBitmap = null;
        Bitmap hit = cache.get(src);
        if (hit != null) {
            currentBitmap = hit;
            image.setRotationDegrees(0f);
            image.setImageBitmap(hit);
            loading.setVisibility(View.GONE);
            tvHint.setVisibility(View.GONE);
            if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) updateInfoPanel();
            preloadNeighbors();
            return;
        }
        image.setRotationDegrees(0f);
        image.setImageBitmap(null);
        loading.setVisibility(View.VISIBLE);
        tvHint.setText("加载中…");
        tvHint.setVisibility(View.VISIBLE);
        if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) updateInfoPanel();
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    final Bitmap bm = decode(src);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed() || gen != loadGen) return;
                            loading.setVisibility(View.GONE);
                            if (bm != null) {
                                cache.put(src, bm);
                                currentBitmap = bm;
                                tvHint.setVisibility(View.GONE);
                                image.setRotationDegrees(0f);
                                image.setImageBitmap(bm);
                            } else {
                                tvHint.setText("无法加载这张图片");
                                tvHint.setVisibility(View.VISIBLE);
                            }
                            if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) updateInfoPanel();
                            preloadNeighbors();
                        }
                    });
                }
            });
        } catch (Throwable t) {
            loading.setVisibility(View.GONE);
            tvHint.setText("无法加载这张图片");
            tvHint.setVisibility(View.VISIBLE);
        }
    }

    private void preloadNeighbors() {
        final int cur = index;
        for (final int delta : new int[]{1, -1}) {
            final int pos = cur + delta;
            if (pos < 0 || pos >= urls.size()) continue;
            final String src = urls.get(pos);
            if (cache.get(src) != null) continue;
            try {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || cache.get(src) != null) return;
                        Bitmap bm = decode(src);
                        if (bm != null) cache.put(src, bm);
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    private Bitmap decode(String src) {
        if (src == null || src.isEmpty()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            InputStream in1 = openStream(src);
            if (in1 == null) return null;
            try {
                BitmapFactory.decodeStream(in1, null, bounds);
            } finally {
                try { in1.close(); } catch (Throwable ignored) {}
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            synchronized (dims) {
                dims.put(src, new int[]{bounds.outWidth, bounds.outHeight});
            }
            int limitW = maxW + maxW / 2;
            int limitH = maxH + maxH / 2;
            int sample = 1;
            while ((bounds.outWidth / sample) > limitW || (bounds.outHeight / sample) > limitH) {
                sample *= 2;
            }
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            InputStream in2 = openStream(src);
            if (in2 == null) return null;
            Bitmap bm;
            try {
                bm = BitmapFactory.decodeStream(in2, null, opt);
            } finally {
                try { in2.close(); } catch (Throwable ignored) {}
            }
            if (bm == null) return null;
            try { bm = applyExif(src, bm); } catch (Throwable ignored) {}
            return bm;
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap applyExif(String src, Bitmap bm) {
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            InputStream in = openStream(src);
            if (in == null) return bm;
            try {
                ExifInterface exif = new ExifInterface(in);
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } finally {
                try { in.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            return bm;
        }
        if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) return bm;
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
            case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
            case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1f, -1f); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(270); m.postScale(-1f, 1f); break;
            default: return bm;
        }
        try {
            Bitmap out = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            if (out != bm) bm.recycle();
            return out;
        } catch (Throwable t) {
            return bm;
        }
    }

    private InputStream openStream(String src) throws Exception {
        if (src.startsWith("content://")) {
            return getContentResolver().openInputStream(Uri.parse(src));
        }
        if (src.startsWith("http://") || src.startsWith("https://")) {
            HttpURLConnection c = (HttpURLConnection) new URL(src).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(40000);
            c.setInstanceFollowRedirects(true);
            return c.getInputStream();
        }
        String p = src;
        if (p.startsWith("file://")) p = Uri.parse(p).getPath();
        return new FileInputStream(new File(p));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (slideshowOn) {
            ui.removeCallbacks(slideRunnable);
            ui.postDelayed(slideRunnable, 3200);
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(slideRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            loadGen++;
            slideshowOn = false;
            ui.removeCallbacks(slideRunnable);
            if (executor != null) executor.shutdownNow();
            ui.removeCallbacksAndMessages(null);
            if (cache != null) cache.evictAll();
            image.setImageDrawable(null);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}