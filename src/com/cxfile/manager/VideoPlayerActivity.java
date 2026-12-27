package com.cxfile.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;
import java.io.File;
import java.util.ArrayList;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.interfaces.IVLCVout;

/**
 * 应用内置视频播放器（自研控制层）：
 * TextureView + 系统 MediaPlayer（硬件解码，支持 http Range 边下边播 SMB 视频 / 本地文件）。
 * 支持：点击画面或黑边唤出/隐藏控制条、拖动进度、暂停/播放、旋转 90°、放大/缩小、适应/铺满、
 * 倍速 0.5x~2.0x、缓冲提示、错误提示及换其他播放器打开、左右边缘滑动返回。
 */
public class VideoPlayerActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};

    private FrameLayout root;
    private FrameLayout stage;
    private TextureView texture;
    private LinearLayout bottomPanel;
    private LinearLayout centerBox;
    private ProgressBar loading;
    private TextView hint;
    private TextView btnOther;
    private TextView tvTitle;
    private TextView tvCur, tvDur, btnSpeed, btnFit, btnFullscreen, btnDots;
    private PlaybackIconView btnPlay, btnPrev, btnNext;
    private boolean isFullscreenLandscape = false;
    private SeekBar seek;

    private MediaPlayer mp;
    private Surface surface;
    private boolean prepared = false;
    private boolean errored = false;
    private boolean pendingStart = false;

    // ===== 双播放引擎：系统 MediaPlayer（本地优先）+ LibVLC（软件解码/网络流优先） =====
    private static final int ENGINE_NONE = 0;
    private static final int ENGINE_LOCAL = 1;
    private static final int ENGINE_VLC = 2;
    private int engine = ENGINE_NONE;
    private boolean attemptedLocal = false;
    private boolean attemptedVlc = false;
    private String lastErrorText = "";
    private final Runnable localVideoWatchdog = new Runnable() {
        @Override
        public void run() {
            if (engine != ENGINE_LOCAL || mp == null || !prepared || errored) return;
            if (videoW > 0 && videoH > 0) return;
            boolean playing = false;
            try { playing = mp.isPlaying(); } catch (Throwable ignored) {}
            if (!playing) return;
            handleEngineFailure("系统播放器未能输出视频画面，切换 VLC 解码");
        }
    };
    private LibVLC vlcLib;
    private org.videolan.libvlc.MediaPlayer vlcPlayer;
    private boolean vlcPrepared = false;
    private boolean vlcEnded = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private int videoW = 0, videoH = 0;
    private int rotation = 0;      // 0 / 90 / 180 / 270
    private float zoom = 1.0f;
    private boolean fillMode = false; // false=适应，true=铺满
    private int speedIdx = 2;      // 1.0x
    private boolean controlsVisible = true;
    private boolean draggingSeek = false;
    private String url, title;
    private long lastTimeUpdate = 0;

    private float downX, downY;
    private boolean edgeTracking = false;
    private float edgePx, swipePx;

    // ===== 全屏手势：单击显隐控制条、长按 2x、左半屏亮度 / 右半屏音量上下滑动 =====
    private View gestureLayer;
    private TextView gestureHud;
    private GestureDetector gestureDetector;
    private AudioManager audioManager;
    private boolean holdSpeedActive = false;
    private boolean adjustActive = false;
    private int adjustMode = 0; // 1=亮度 2=音量
    private float brightnessStart = 0.5f;
    private int volumeStart = 0;
    private int volumeMax = 1;
    private final Runnable hudHideTask = new Runnable() {
        @Override
        public void run() {
            if (gestureHud != null) gestureHud.setVisibility(View.GONE);
        }
    };

    // ===== seek 防抖：拖动松手后只 seek 一次，并给跳转缓冲反馈/超时兜底 =====
    private boolean seekPending = false;
    private final Runnable seekTimeout = new Runnable() {
        @Override
        public void run() {
            seekPending = false;
            if (loading != null) loading.setVisibility(View.GONE);
            if (hint != null && prepared) hint.setVisibility(View.GONE);
        }
    };

    // ===== 同文件夹视频播放列表 =====
    private ArrayList<String> playlistUrls = new ArrayList<>();
    private ArrayList<String> playlistTitles = new ArrayList<>();
    private int curIndex = 0;
    private boolean playlistVisible = false;
    private FrameLayout playlistOverlay;
    /** 播放列表来源说明：默认「当前文件夹」，从搜索结果打开时为「搜索结果」 */
    private String listLabel = "当前文件夹";
    private LinearLayout playlistList;
    private TextView playlistHeader;
    private TextView btnPlaylist;
    /** 倍速 / 画面调节用的直角弹窗（替代系统圆角 AlertDialog） */
    private FrameLayout menuOverlay;

    private final Runnable hideTask = new Runnable() {
        @Override
        public void run() {
            if (!playlistVisible && prepared && isPlayingNow()) hideControls();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            ui.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        edgePx = dp(34);
        swipePx = dp(90);

        url = getIntent().getStringExtra("url");
        title = getIntent().getStringExtra("title");
        String lbl = getIntent().getStringExtra("listLabel");
        if (lbl != null && !lbl.isEmpty()) listLabel = lbl;
        ArrayList<String> pu = getIntent().getStringArrayListExtra("urls");
        ArrayList<String> pt = getIntent().getStringArrayListExtra("titles");
        if (pu != null && !pu.isEmpty()) {
            playlistUrls = new ArrayList<>();
            playlistTitles = new ArrayList<>();
            for (int i = 0; i < pu.size(); i++) {
                String u = pu.get(i);
                if (u == null || u.isEmpty()) continue;
                playlistUrls.add(u);
                String n = (pt != null && i < pt.size() && pt.get(i) != null && !pt.get(i).isEmpty()) ? pt.get(i) : ("视频 " + (playlistUrls.size()));
                playlistTitles.add(n);
            }
            curIndex = getIntent().getIntExtra("index", 0);
            if (curIndex < 0 || curIndex >= playlistUrls.size()) curIndex = 0;
            if (!playlistUrls.isEmpty()) {
                url = playlistUrls.get(curIndex);
                title = playlistTitles.get(curIndex);
            }
        }
        if (title == null || title.isEmpty()) title = "视频";
        // 顶栏只显示文件名：万一传进来的是带路径的，只取最后一段
        int slash = Math.max(title.lastIndexOf('/'), title.lastIndexOf('\\'));
        if (slash >= 0) title = title.substring(slash + 1);
        if (playlistUrls.isEmpty() && url != null && !url.isEmpty()) {
            playlistUrls.add(url);
            playlistTitles.add(title);
            curIndex = 0;
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        stage.setClipChildren(true);
        root.addView(stage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        texture = new TextureView(this);
        texture.setSurfaceTextureListener(this);
        stage.addView(texture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        // 全屏透明手势层：覆盖视频区与上下黑边，单击 / 长按 / 上下滑动统一在这里响应。
        // 顶部标题栏、底部控制条是 root 中更上层的子 View，按钮与进度条事件不会被本层抢走。
        gestureLayer = new View(this);
        gestureLayer.setBackgroundColor(0x00000000);
        gestureLayer.setClickable(true);
        gestureLayer.setFocusable(false);
        stage.addView(gestureLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        gestureDetector = new GestureDetector(this, new VideoGestureListener());
        gestureLayer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                try {
                    gestureDetector.onTouchEvent(event);
                } catch (Throwable ignored) {
                }
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (holdSpeedActive) endHoldSpeed();
                    if (adjustActive) {
                        adjustActive = false;
                        adjustMode = 0;
                        scheduleHudHide();
                    }
                }
                return true;
            }
        });

        // ===== 顶部条：‹ 关闭 + 文件名（只显示文件名）=====
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0x99000000);
        top.setPadding(dp(8), dp(7), dp(12), dp(7));
        TextView close = new TextView(this);
        close.setText("‹");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(27f);
        close.setPadding(dp(8), dp(0), dp(14), dp(2));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(close);
        tvTitle = new TextView(this);
        tvTitle.setText(buildTitle());
        tvTitle.setTextColor(0xFFFFFFFF);
        tvTitle.setTextSize(16.5f);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // ===== 中央：缓冲 / 错误提示 =====
        centerBox = new LinearLayout(this);
        centerBox.setOrientation(LinearLayout.VERTICAL);
        centerBox.setGravity(Gravity.CENTER);
        centerBox.setClickable(false);
        loading = new ProgressBar(this);
        loading.setIndeterminate(true);
        centerBox.addView(loading, new LinearLayout.LayoutParams(dp(34), dp(34)));
        hint = new TextView(this);
        hint.setTextColor(0xFFEEEEEE);
        hint.setTextSize(13f);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(20), dp(10), dp(20), dp(10));
        hint.setText("正在连接，缓冲中…");
        centerBox.addView(hint);
        btnOther = new TextView(this);
        btnOther.setText("用其他播放器打开");
        btnOther.setTextColor(0xFFFFFFFF);
        btnOther.setTextSize(13f);
        btnOther.setPadding(dp(14), dp(8), dp(14), dp(8));
        btnOther.setBackground(Ui.roundBg(0x55FFFFFF, 0x88FFFFFF, 6, this));
        btnOther.setVisibility(View.GONE);
        btnOther.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternal();
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(10);
        centerBox.addView(btnOther, olp);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(centerBox, clp);

        // ===== 底部控制面板 =====
        bottomPanel = new LinearLayout(this);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackgroundColor(0xAA000000);
        bottomPanel.setPadding(dp(4), dp(4), dp(4), dp(8));

        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        tvCur = timeText("00:00");
        seek = new SeekBar(this);
        seek.setMax(1000);
        tvDur = timeText("00:00");
        seekRow.addView(tvCur);
        seekRow.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seekRow.addView(tvDur);
        bottomPanel.addView(seekRow);

        // 底栏（参考播放器布局）：左侧「上一个 / 播放暂停 / 下一个」，右侧「倍速 / 列表 / ⋮ / 全屏」
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout leftGroup = new LinearLayout(this);
        leftGroup.setOrientation(LinearLayout.HORIZONTAL);
        leftGroup.setGravity(Gravity.CENTER_VERTICAL);
        btnPrev = new PlaybackIconView(this);
        btnPrev.setIcon(PlaybackIconView.ICON_PREV);
        btnPrev.setContentDescription("上一个");
        btnPrev.setBackground(Ui.roundBg(0x00000000, 0x33FFFFFF, 8, this));
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (curIndex > 0) {
                    switchVideo(curIndex - 1);
                } else {
                    Toast.makeText(VideoPlayerActivity.this, "已经是第一个视频", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        playLp.leftMargin = dp(2);
        playLp.rightMargin = dp(2);
        btnPlay = new PlaybackIconView(this);
        btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
        btnPlay.setContentDescription("播放");
        btnPlay.setBackground(Ui.roundBg(0x00000000, 0x33FFFFFF, 23, this));
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        btnNext = new PlaybackIconView(this);
        btnNext.setIcon(PlaybackIconView.ICON_NEXT);
        btnNext.setContentDescription("下一个");
        btnNext.setBackground(Ui.roundBg(0x00000000, 0x33FFFFFF, 8, this));
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (curIndex < playlistUrls.size() - 1) {
                    switchVideo(curIndex + 1);
                } else {
                    Toast.makeText(VideoPlayerActivity.this, "已经是最后一个视频", Toast.LENGTH_SHORT).show();
                }
            }
        });
        leftGroup.addView(btnPrev, new LinearLayout.LayoutParams(dp(40), dp(44)));
        leftGroup.addView(btnPlay, playLp);
        leftGroup.addView(btnNext, new LinearLayout.LayoutParams(dp(40), dp(44)));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.leftMargin = dp(4);
        btnRow.addView(leftGroup, leftLp);

        View rowSpacer = new View(this);
        btnRow.addView(rowSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout rightGroup = new LinearLayout(this);
        rightGroup.setOrientation(LinearLayout.HORIZONTAL);
        rightGroup.setGravity(Gravity.CENTER_VERTICAL);
        btnSpeed = navBtn("倍速 1.0x", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSpeedDialog();
            }
        });
        btnSpeed.setTextSize(11f);
        btnSpeed.setPadding(dp(5), dp(10), dp(5), dp(10));
        btnPlaylist = navBtn("列表", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPlaylist();
            }
        });
        btnPlaylist.setTextSize(11f);
        btnPlaylist.setPadding(dp(1), dp(10), dp(1), dp(10));
        btnDots = navBtn("⋮", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCanvasDialog();
            }
        });
        btnDots.setTextSize(17f);
        btnDots.setPadding(0, 0, 0, dp(4));
        btnFullscreen = navBtn("全屏", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFullscreen();
            }
        });
        btnFullscreen.setTextSize(11f);
        btnFullscreen.setPadding(dp(1), dp(10), dp(1), dp(10));
        TextView btnDownload = navBtn("下载", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String curUrl = url;
                String curTitle = title;
                if ((curUrl == null || curUrl.isEmpty()) && curIndex >= 0 && curIndex < playlistUrls.size()) {
                    curUrl = playlistUrls.get(curIndex);
                    curTitle = curIndex < playlistTitles.size() ? playlistTitles.get(curIndex) : null;
                }
                if (curUrl == null || curUrl.isEmpty()) {
                    Toast.makeText(VideoPlayerActivity.this, "当前没有可下载的视频", Toast.LENGTH_SHORT).show();
                    return;
                }
                DownloadUtil.downloadWithDialog(VideoPlayerActivity.this, curUrl,
                        DownloadUtil.guessNameFromUrl(curUrl, curTitle == null ? "video.mp4" : curTitle));
            }
        });
        btnDownload.setTextSize(11f);
        btnDownload.setPadding(dp(1), dp(10), dp(1), dp(10));
        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(dp(56), dp(44));
        r1.rightMargin = dp(1);
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(dp(34), dp(44));
        r2.rightMargin = dp(1);
        LinearLayout.LayoutParams r3 = new LinearLayout.LayoutParams(dp(24), dp(44));
        r3.rightMargin = dp(1);
        LinearLayout.LayoutParams r4 = new LinearLayout.LayoutParams(dp(32), dp(44));
        r4.rightMargin = dp(1);
        LinearLayout.LayoutParams r5 = new LinearLayout.LayoutParams(dp(34), dp(44));
        rightGroup.addView(btnSpeed, r1);
        rightGroup.addView(btnPlaylist, r2);
        rightGroup.addView(btnDots, r3);
        rightGroup.addView(btnFullscreen, r4);
        rightGroup.addView(btnDownload, r5);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rightLp.rightMargin = dp(2);
        btnRow.addView(rightGroup, rightLp);

        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        brlp.topMargin = dp(2);
        bottomPanel.addView(btnRow, brlp);
        root.addView(bottomPanel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // 手势调节 HUD（亮度 / 音量 / 长按倍速）：居中、近不透明直角面板，不拦截触摸
        gestureHud = new TextView(this);
        gestureHud.setTextColor(0xFFFFFFFF);
        gestureHud.setTextSize(15f);
        gestureHud.setGravity(Gravity.CENTER);
        gestureHud.setPadding(dp(24), dp(14), dp(24), dp(14));
        gestureHud.setBackground(Ui.roundBg(0xEE14181D, 0x66FFFFFF, 2, this));
        gestureHud.setVisibility(View.GONE);
        gestureHud.setClickable(false);
        root.addView(gestureHud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        buildPlaylistOverlay();
        updateNavButtons();

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                // 拖动过程中只预览目标时间，不逐帧 seek：
                // 高码率局域网视频频繁 seek 会堆积网络/解码请求，造成马赛克、灰屏与掉帧。
                if (fromUser && prepared) {
                    int dur = getDurationMs();
                    if (dur > 0) {
                        int ms = (int) ((long) dur * progress / 1000);
                        tvCur.setText(fmt(ms));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                draggingSeek = true;
                ui.removeCallbacks(hideTask);
                cancelSeekTimeout();
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                draggingSeek = false;
                int progress = sb.getProgress();
                int dur = getDurationMs();
                if (prepared && dur > 0) {
                    int ms = (int) ((long) dur * progress / 1000);
                    if (progress <= 0) ms = 0;
                    seekToMs(ms);
                    showSeekBuffering();
                    scheduleSeekTimeout();
                }
                showControls();
            }
        });

        if (url == null || url.isEmpty()) {
            showError("没有可播放的地址");
            return;
        }
        startPlayback();
    }

    private TextView timeText(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(12f);
        tv.setSingleLine(true);
        tv.setPadding(dp(6), 0, dp(6), 0);
        return tv;
    }

    private LinearLayout.LayoutParams ctrlLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(2);
        lp.rightMargin = dp(2);
        return lp;
    }

    private TextView ctrlBtn(String label, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(13f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(2), dp(10), dp(2), dp(10));
        b.setBackground(Ui.roundBg(0x33FFFFFF, 0x44FFFFFF, 5, this));
        b.setOnClickListener(l);
        return b;
    }

    private TextView topBarBtn(String label, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(13.5f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(10), dp(5), dp(10), dp(5));
        b.setBackground(Ui.roundBg(0x33FFFFFF, 0x66FFFFFF, 6, this));
        b.setOnClickListener(l);
        return b;
    }

    private TextView navBtn(String label, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(13f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(4), dp(10), dp(4), dp(10));
        b.setBackground(Ui.roundBg(0x33FFFFFF, 0x66FFFFFF, 8, this));
        b.setOnClickListener(l);
        return b;
    }

    private void showSpeedDialog() {
        final String[] labels = new String[SPEEDS.length];
        for (int i = 0; i < SPEEDS.length; i++) labels[i] = SPEEDS[i] + "x";
        showSquaredMenu("播放倍速", labels, speedIdx, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                speedIdx = which;
                applySpeed();
                showControls();
            }
        });
    }

    private void showCanvasDialog() {
        final String[] opts = {
                isFullscreenLandscape ? "退出全屏（恢复竖屏）" : "全屏观看（自动横屏放大）",
                "放大画面", "缩小画面", "旋转画面 90°",
                fillMode ? "适应屏幕" : "铺满屏幕", "重置画面"
        };
        showSquaredMenu("画面调节", opts, -1, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    toggleFullscreen();
                    return;
                } else if (which == 1) {
                    zoom = Math.min(4.0f, zoom * 1.25f);
                } else if (which == 2) {
                    zoom = Math.max(0.5f, zoom / 1.25f);
                } else if (which == 3) {
                    rotation = (rotation + 90) % 360;
                } else if (which == 4) {
                    fillMode = !fillMode;
                } else {
                    zoom = 1.0f;
                    rotation = 0;
                    fillMode = false;
                }
                updateVideoLayout();
                showControls();
            }
        });
    }

    /** 直角弹窗：方形面板 + 1dp 描边 + 方形条目，替代系统圆角 AlertDialog */
    private void showSquaredMenu(String title, String[] items, int checked, final DialogInterface.OnClickListener pick) {
        closeSquaredMenu();
        menuOverlay = new FrameLayout(this);
        menuOverlay.setBackgroundColor(0x88000000);
        menuOverlay.setClickable(true);
        menuOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSquaredMenu();
                showControls();
            }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.roundBg(0xFF141414, 0x59FFFFFF, 0, this));
        panel.setClickable(true);
        panel.setPadding(dp(10), dp(12), dp(10), dp(10));

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView titleTv = new TextView(this);
        titleTv.setText(title);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(15f);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        headerRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView closeTv = new TextView(this);
        closeTv.setText("关闭");
        closeTv.setTextColor(0xFF9FE8B8);
        closeTv.setTextSize(13.5f);
        closeTv.setGravity(Gravity.CENTER);
        closeTv.setPadding(dp(12), dp(6), dp(12), dp(6));
        closeTv.setBackground(Ui.roundBg(0x1FFFFFFF, 0x667DF0A4, 0, this));
        closeTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSquaredMenu();
                showControls();
            }
        });
        headerRow.addView(closeTv);
        panel.addView(headerRow);

        View line = new View(this);
        line.setBackgroundColor(0x44FFFFFF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f)));
        lineLp.topMargin = dp(8);
        lineLp.bottomMargin = dp(6);
        panel.addView(line, lineLp);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            boolean sel = i == checked;
            TextView row = new TextView(this);
            row.setText((sel ? "✓ " : "   ") + items[i]);
            row.setTextColor(sel ? 0xFF7DF0A4 : 0xFFE8E8E8);
            row.setTextSize(13.5f);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setPadding(dp(8), dp(11), dp(8), dp(11));
            row.setBackground(sel ? Ui.roundBg(0x2E7DF0A4, 0x997DF0A4, 0, this) : Ui.roundBg(0x00000000, 0x00000000, 0, this));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeSquaredMenu();
                    if (pick != null) pick.onClick(null, which);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(2);
            col.addView(row, lp);
        }
        sv.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(dp(272), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        menuOverlay.addView(panel, panelLp);
        root.addView(menuOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void closeSquaredMenu() {
        if (menuOverlay == null) return;
        ViewGroup parent = (ViewGroup) menuOverlay.getParent();
        if (parent != null) parent.removeView(menuOverlay);
        menuOverlay = null;
    }

    /** 全屏：自动转横屏并把画面铺到整个屏幕；再次点击退出恢复竖屏 */
    private void toggleFullscreen() {
        isFullscreenLandscape = !isFullscreenLandscape;
        try {
            if (isFullscreenLandscape) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            }
        } catch (Throwable ignored) {
        }
        if (btnFullscreen != null) btnFullscreen.setText(isFullscreenLandscape ? "退出" : "全屏");
        applyImmersiveFullscreen(isFullscreenLandscape);
        showControls();
        final Runnable relayout = new Runnable() {
            @Override
            public void run() {
                updateVideoLayout();
            }
        };
        ui.postDelayed(relayout, 120);
        ui.postDelayed(relayout, 350);
    }

    private void applyImmersiveFullscreen(boolean on) {
        try {
            View decor = getWindow().getDecorView();
            if (on) {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            } else {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                updateVideoLayout();
            }
        }, 60);
    }

    private void updateNavButtons() {
        if (btnPrev != null) btnPrev.setAlpha(playlistUrls.size() > 1 && curIndex > 0 ? 1f : 0.35f);
        if (btnNext != null) btnNext.setAlpha(playlistUrls.size() > 1 && curIndex < playlistUrls.size() - 1 ? 1f : 0.35f);
    }

    // ==================== 播放：系统 MediaPlayer + LibVLC 双引擎 ====================

    private static boolean isNetworkUrl(String u) {
        if (u == null) return false;
        String l = u.toLowerCase(java.util.Locale.ROOT);
        return l.startsWith("http://") || l.startsWith("https://")
                || l.startsWith("rtsp://") || l.startsWith("rtspu://")
                || l.startsWith("rtmp://") || l.startsWith("rtmps://")
                || l.startsWith("mms://") || l.startsWith("mmsh://")
                || l.startsWith("udp://") || l.startsWith("rtp://")
                || l.startsWith("ftp://") || l.startsWith("ftps://")
                || l.startsWith("smb://");
    }

    private static String messageOf(Throwable t) {
        if (t == null) return "未知错误";
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
    }

    private static int clampMs(long v) {
        if (v < 0) return 0;
        if (v > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) v;
    }

    private void startPlayback() {
        attemptedLocal = false;
        attemptedVlc = false;
        lastErrorText = "";
        prepared = false;
        errored = false;
        pendingStart = false;
        vlcPrepared = false;
        vlcEnded = false;
        videoW = 0;
        videoH = 0;
        if (url == null || url.isEmpty()) {
            showError("没有可播放的地址");
            return;
        }
        if (isNetworkUrl(url)) {
            // 网络流/网络共享：VLC 优先，失败后回退系统 MediaPlayer
            startVlcPlayback(false);
        } else {
            // 本地视频：系统 MediaPlayer 硬解优先，失败后回退 VLC 软件解码
            startLocalPlayback(false);
        }
    }

    /** 系统 MediaPlayer 引擎（本地解码优先 / VLC 网络失败时的回退） */
    private void startLocalPlayback(final boolean fallback) {
        clearCurrentPlayer();
        engine = ENGINE_LOCAL;
        attemptedLocal = true;
        prepared = false;
        errored = false;
        pendingStart = false;
        vlcPrepared = false;
        vlcEnded = false;
        videoW = 0;
        videoH = 0;
        loading.setVisibility(View.VISIBLE);
        hint.setVisibility(View.VISIBLE);
        hint.setText(fallback ? "切换系统播放器重试中…" : "正在加载…");
        btnOther.setVisibility(View.GONE);
        MediaPlayer p = null;
        try {
            p = new MediaPlayer();
            final MediaPlayer player = p;
            mp = p;
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            if (url.startsWith("content://")) {
                player.setDataSource(this, Uri.parse(url));
            } else {
                player.setDataSource(url);
            }
            if (surface != null) player.setSurface(surface);
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer m) {
                    if (mp != player || engine != ENGINE_LOCAL) return;
                    prepared = true;
                    errored = false;
                    pendingStart = false;
                    videoW = m.getVideoWidth();
                    videoH = m.getVideoHeight();
                    updateVideoLayout();
                    loading.setVisibility(View.GONE);
                    hint.setVisibility(View.GONE);
                    btnOther.setVisibility(View.GONE);
                    int dur = m.getDuration();
                    tvDur.setText(fmt(dur > 0 ? dur : 0));
                    try {
                        m.setLooping(false);
                    } catch (Throwable ignored) {
                    }
                    applySpeed();
                    if (surface == null || !surface.isValid()) {
                        pendingStart = true;
                    } else {
                        try {
                            m.start();
                        } catch (Throwable ignored) {
                        }
                    }
                    btnPlay.setIcon(PlaybackIconView.ICON_PAUSE); btnPlay.setContentDescription("暂停");
                    showControls();
                }
            });
            player.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer m, int width, int height) {
                    if (mp != player || engine != ENGINE_LOCAL) return;
                    if (width > 0 && height > 0) {
                        videoW = width;
                        videoH = height;
                        updateVideoLayout();
                    }
                }
            });
            player.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer m, int what, int extra) {
                    if (mp != player || engine != ENGINE_LOCAL) return false;
                    // 实测部分系统在视频解码器创建失败时只回调 info=805 + 负的 extra（而不触发 OnError）
                    if (what == 805 && extra < 0) {
                        handleEngineFailure("系统解码器不支持此视频编码，切换 VLC 解码");
                        return true;
                    }
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                        loading.setVisibility(View.VISIBLE);
                        hint.setVisibility(View.VISIBLE);
                        btnOther.setVisibility(View.GONE);
                        hint.setText("缓冲中…");
                    } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        loading.setVisibility(View.GONE);
                        hint.setVisibility(View.GONE);
                        btnOther.setVisibility(View.GONE);
                    }
                    return false;
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    if (mp != player || engine != ENGINE_LOCAL) return true;
                    String em;
                    if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) em = "播放服务中断";
                    else if (what == MediaPlayer.MEDIA_ERROR_TIMED_OUT) em = "连接超时";
                    else if (what == MediaPlayer.MEDIA_ERROR_UNSUPPORTED) em = "系统解码器不支持此视频/音频编码";
                    else if (what == MediaPlayer.MEDIA_ERROR_IO) em = "读取失败，网络可能已断开";
                    else em = "系统解码器无法解码此视频格式";
                    handleEngineFailure(em);
                    return true;
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    if (mp != player || engine != ENGINE_LOCAL) return;
                    btnPlay.setIcon(PlaybackIconView.ICON_PLAY); btnPlay.setContentDescription("重播");
                    showControls();
                    ui.removeCallbacks(hideTask);
                }
            });
            player.setOnSeekCompleteListener(new MediaPlayer.OnSeekCompleteListener() {
                @Override
                public void onSeekComplete(MediaPlayer m) {
                    if (mp != player || engine != ENGINE_LOCAL) return;
                    clearSeekUi();
                }
            });
            player.prepareAsync();
            // 某些机型系统解码器创建失败时不会走 OnError，而是只播音频、画面全黑；
            // 这里加一个兜底：播放开始后一段时间仍没有视频尺寸/画面，就判定系统解码失败并切换 VLC。
            ui.removeCallbacks(localVideoWatchdog);
            ui.postDelayed(localVideoWatchdog, 2200);
            ui.removeCallbacks(tick);
            ui.post(tick);
        } catch (Throwable t) {
            if (p != null && mp == p) {
                mp = null;
                try {
                    p.release();
                } catch (Throwable ignored) {
                }
            }
            handleEngineFailure("系统播放器启动失败：" + messageOf(t));
        }
    }

    /** LibVLC 引擎（VLC 自带 FFmpeg 软件解码；网络流优先 / 本地系统解码失败时回退） */
    private void startVlcPlayback(final boolean fallback) {
        clearCurrentPlayer();
        engine = ENGINE_VLC;
        attemptedVlc = true;
        prepared = false;
        errored = false;
        pendingStart = false;
        vlcPrepared = false;
        vlcEnded = false;
        videoW = 0;
        videoH = 0;
        loading.setVisibility(View.VISIBLE);
        hint.setVisibility(View.VISIBLE);
        hint.setText(fallback
                ? "切换 VLC 引擎解码中…"
                : (isNetworkUrl(url) ? "VLC 正在连接网络流…" : "正在启动 VLC 引擎…"));
        btnOther.setVisibility(View.GONE);
        try {
            ArrayList<String> opts = new ArrayList<>();
            opts.add("--no-video-title-show");
            opts.add("--no-snapshot-preview");
            opts.add("--network-caching=3000");
            opts.add("--file-caching=1000");
            opts.add("--live-caching=3000");
            final LibVLC lib = new LibVLC(getApplicationContext(), opts);
            vlcLib = lib;
            final org.videolan.libvlc.MediaPlayer vp = new org.videolan.libvlc.MediaPlayer(lib);
            vlcPlayer = vp;
            try {
                vp.setVolume(100);
            } catch (Throwable ignored) {
            }
            vp.setEventListener(new org.videolan.libvlc.MediaPlayer.EventListener() {
                @Override
                public void onEvent(org.videolan.libvlc.MediaPlayer.Event event) {
                    handleVlcEvent(vp, event);
                }
            });
            Media media;
            if (url.startsWith("content://") || isNetworkUrl(url) || url.startsWith("file://")) {
                // 网络流/URI 必须用 Uri 构造，否则 LibVLC 会把 "http://..." 当成普通文件路径去打开
                media = new Media(lib, Uri.parse(url));
            } else {
                media = new Media(lib, url);
            }
            // VLC 作为软件解码兜底：关闭 MediaCodec 硬解，走 LibVLC 内置 FFmpeg 解码器
            media.setHWDecoderEnabled(false, false);
            media.addOption(":network-caching=3000");
            media.addOption(":file-caching=1000");
            media.addOption(":live-caching=3000");
            vp.setMedia(media);
            media.release();
            pendingStart = true;
            maybeStartVlc();
            ui.removeCallbacks(tick);
            ui.post(tick);
        } catch (Throwable t) {
            handleEngineFailure("VLC 引擎启动失败：" + messageOf(t));
        }
    }

    private void clearCurrentPlayer() {
        ui.removeCallbacks(localVideoWatchdog);
        MediaPlayer oldMp = mp;
        mp = null;
        if (oldMp != null) {
            try {
                oldMp.reset();
            } catch (Throwable ignored) {
            }
            try {
                oldMp.release();
            } catch (Throwable ignored) {
            }
        }
        final org.videolan.libvlc.MediaPlayer oldVlc = vlcPlayer;
        final LibVLC oldLib = vlcLib;
        vlcPlayer = null;
        vlcLib = null;
        engine = ENGINE_NONE;
        prepared = false;
        pendingStart = false;
        vlcPrepared = false;
        vlcEnded = false;
        if (oldVlc != null) {
            try {
                oldVlc.setEventListener(null);
            } catch (Throwable ignored) {
            }
            try {
                oldVlc.getVLCVout().detachViews();
            } catch (Throwable ignored) {
            }
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        oldVlc.stop();
                    } catch (Throwable ignored) {
                    }
                    try {
                        oldVlc.release();
                    } catch (Throwable ignored) {
                    }
                    if (oldLib != null) {
                        try {
                            oldLib.release();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "vlc-release");
            t.setDaemon(true);
            t.start();
        } else if (oldLib != null) {
            try {
                oldLib.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private void attachVlcSurfaceIfNeeded() {
        if (engine != ENGINE_VLC || vlcPlayer == null) return;
        if (surface == null || !surface.isValid()) return;
        try {
            final org.videolan.libvlc.MediaPlayer vp = vlcPlayer;
            IVLCVout vout = vp.getVLCVout();
            if (!vout.areViewsAttached()) {
                // 直接绑定 TextureView（内部使用其 SurfaceTexture 输出），比只传裸 Surface 兼容性更好
                if (texture != null && texture.isAvailable()) {
                    vout.setVideoView(texture);
                    if (texture.getWidth() > 0 && texture.getHeight() > 0) {
                        vout.setWindowSize(texture.getWidth(), texture.getHeight());
                    }
                } else {
                    vout.setVideoSurface(surface, null);
                }
                vout.attachViews(new IVLCVout.OnNewVideoLayoutListener() {
                    @Override
                    public void onNewVideoLayout(IVLCVout v, int width, int height, int visibleWidth, int visibleHeight, int sarNum, int sarDen) {
                        int w = visibleWidth > 0 ? visibleWidth : width;
                        int h = visibleHeight > 0 ? visibleHeight : height;
                        if (sarNum > 0 && sarDen > 0) {
                            w = (int) Math.round((long) w * sarNum / sarDen);
                        }
                        final int vw = w;
                        final int vh = h;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (engine != ENGINE_VLC || vlcPlayer != vp) return;
                                if (vw > 0 && vh > 0) {
                                    videoW = vw;
                                    videoH = vh;
                                    updateVideoLayout();
                                }
                            }
                        });
                    }
                });
            }
        } catch (Throwable t) {
            handleEngineFailure("VLC 画面输出失败：" + messageOf(t));
        }
    }

    private void maybeStartVlc() {
        if (engine != ENGINE_VLC || vlcPlayer == null || !pendingStart) return;
        if (surface == null || !surface.isValid()) return;
        final org.videolan.libvlc.MediaPlayer vp = vlcPlayer;
        attachVlcSurfaceIfNeeded();
        if (engine != ENGINE_VLC || vlcPlayer != vp || !pendingStart) return;
        pendingStart = false;
        try {
            vp.play();
        } catch (Throwable t) {
            handleEngineFailure("VLC 播放启动失败：" + messageOf(t));
        }
    }

    private void handleVlcEvent(final org.videolan.libvlc.MediaPlayer vp, final org.videolan.libvlc.MediaPlayer.Event event) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (engine != ENGINE_VLC || vlcPlayer != vp || isFinishing()) return;
                switch (event.type) {
                    case org.videolan.libvlc.MediaPlayer.Event.Playing:
                        prepared = true;
                        errored = false;
                        vlcPrepared = true;
                        vlcEnded = false;
                        pendingStart = false;
                        clearSeekUi();
                        loading.setVisibility(View.GONE);
                        hint.setVisibility(View.GONE);
                        btnOther.setVisibility(View.GONE);
                        try {
                            vp.setVolume(100);
                        } catch (Throwable ignored) {
                        }
                        updateVlcVideoSize(vp);
                        int dur = clampMs(vp.getLength());
                        if (dur > 0) tvDur.setText(fmt(dur));
                        applySpeed();
                        btnPlay.setIcon(PlaybackIconView.ICON_PAUSE); btnPlay.setContentDescription("暂停");
                        showControls();
                        break;
                    case org.videolan.libvlc.MediaPlayer.Event.Buffering:
                        if (event.getBuffering() >= 100f) {
                            clearSeekUi();
                            if (prepared) {
                                loading.setVisibility(View.GONE);
                                hint.setVisibility(View.GONE);
                            }
                        } else {
                            loading.setVisibility(View.VISIBLE);
                            hint.setVisibility(View.VISIBLE);
                            hint.setText("VLC 缓冲中…");
                        }
                        break;
                    case org.videolan.libvlc.MediaPlayer.Event.Vout:
                    case org.videolan.libvlc.MediaPlayer.Event.ESAdded:
                        updateVlcVideoSize(vp);
                        break;
                    case org.videolan.libvlc.MediaPlayer.Event.EndReached:
                        vlcEnded = true;
                        btnPlay.setIcon(PlaybackIconView.ICON_PLAY); btnPlay.setContentDescription("重播");
                        showControls();
                        ui.removeCallbacks(hideTask);
                        break;
                    case org.videolan.libvlc.MediaPlayer.Event.EncounteredError:
                        handleEngineFailure("VLC 无法解码此视频或连接网络流失败");
                        break;
                    default:
                        break;
                }
            }
        });
    }

    private void updateVlcVideoSize(org.videolan.libvlc.MediaPlayer vp) {
        try {
            Media.VideoTrack track = vp.getCurrentVideoTrack();
            if (track != null && track.width > 0 && track.height > 0) {
                videoW = track.width;
                videoH = track.height;
                updateVideoLayout();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 当前引擎失败：另一套引擎还没试过就自动切换，两套都失败才报错 */
    private void handleEngineFailure(String msg) {
        lastErrorText = msg;
        boolean fromVlc = engine == ENGINE_VLC;
        boolean fromLocal = engine == ENGINE_LOCAL;
        if (fromVlc && !attemptedLocal) {
            startLocalPlayback(true);
            return;
        }
        if (fromLocal && !attemptedVlc) {
            startVlcPlayback(true);
            return;
        }
        showError("播放失败：" + msg);
    }

    private int getDurationMs() {
        try {
            if (engine == ENGINE_VLC && vlcPlayer != null) return clampMs(vlcPlayer.getLength());
            if (mp != null) return Math.max(0, mp.getDuration());
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private int getPositionMs() {
        try {
            if (engine == ENGINE_VLC && vlcPlayer != null) return clampMs(vlcPlayer.getTime());
            if (mp != null) return Math.max(0, mp.getCurrentPosition());
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private boolean isPlayingNow() {
        try {
            if (engine == ENGINE_VLC && vlcPlayer != null) return vlcPlayer.isPlaying();
            if (mp != null) return mp.isPlaying();
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void seekToMs(int ms) {
        try {
            if (engine == ENGINE_VLC && vlcPlayer != null) {
                if (vlcEnded) {
                    vlcEnded = false;
                    vlcPlayer.stop();
                    vlcPlayer.play();
                }
                vlcPlayer.setTime(ms, false);
            } else if (mp != null && prepared) {
                mp.seekTo(ms);
            }
        } catch (Throwable ignored) {
        }
    }

    private void showSeekBuffering() {
        seekPending = true;
        if (loading != null) loading.setVisibility(View.VISIBLE);
        if (hint != null) {
            hint.setVisibility(View.VISIBLE);
            hint.setText("正在跳转…");
        }
    }

    private void cancelSeekTimeout() {
        ui.removeCallbacks(seekTimeout);
    }

    private void scheduleSeekTimeout() {
        ui.removeCallbacks(seekTimeout);
        ui.postDelayed(seekTimeout, 2500);
    }

    /** seek 完成或缓冲结束时收起“跳转中”；仅处理 seek 触发的提示，避免关掉初始/普通缓冲 */
    private void clearSeekUi() {
        if (!seekPending) return;
        seekPending = false;
        cancelSeekTimeout();
        if (loading != null) loading.setVisibility(View.GONE);
        if (hint != null) hint.setVisibility(View.GONE);
    }

    // ==================== 手势：单击 / 长按倍速 / 亮度音量 ====================

    private void showHud(String text) {
        if (gestureHud == null) return;
        gestureHud.setText(text);
        gestureHud.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hudHideTask);
    }

    private void scheduleHudHide() {
        ui.removeCallbacks(hudHideTask);
        ui.postDelayed(hudHideTask, 650);
    }

    private void startHoldSpeed() {
        if (holdSpeedActive || !prepared || !isPlayingNow()) return;
        holdSpeedActive = true;
        setEngineRate(2.0f);
        showHud("2.0x 倍速播放中");
        if (gestureLayer != null) {
            try {
                gestureLayer.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            } catch (Throwable ignored) {
            }
        }
    }

    private void endHoldSpeed() {
        if (!holdSpeedActive) return;
        holdSpeedActive = false;
        applySpeed();
        showHud("恢复 " + SPEEDS[speedIdx] + "x");
        scheduleHudHide();
    }

    private void beginVerticalAdjust(MotionEvent e1) {
        adjustActive = true;
        float w = root.getWidth();
        // 左半屏：亮度；右半屏：音量（主流播放器习惯）
        adjustMode = (e1.getX() < (w > 0 ? w : getResources().getDisplayMetrics().widthPixels) / 2f) ? 1 : 2;
        try {
            float b = getWindow().getAttributes().screenBrightness;
            if (b < 0f) {
                try {
                    int sys = android.provider.Settings.System.getInt(
                            getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS);
                    b = sys / 255f;
                } catch (Throwable ignored) {
                    b = 0.5f;
                }
            }
            brightnessStart = Math.max(0.02f, Math.min(1f, b));
        } catch (Throwable ignored) {
            brightnessStart = 0.5f;
        }
        if (audioManager != null) {
            volumeMax = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            volumeStart = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        }
    }

    private void updateVerticalAdjust(MotionEvent e1, MotionEvent e2) {
        float h = root.getHeight();
        if (h <= 0) h = getResources().getDisplayMetrics().heightPixels;
        // 手指上滑为正：亮度 / 音量增大
        float upRatio = (e1.getY() - e2.getY()) / h;
        if (adjustMode == 1) {
            float b = Math.max(0.02f, Math.min(1f, brightnessStart + upRatio));
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = b;
            try {
                getWindow().setAttributes(lp);
            } catch (Throwable ignored) {
            }
            showHud("亮度 " + Math.round(b * 100) + "%");
        } else if (adjustMode == 2 && audioManager != null) {
            int v = Math.max(0, Math.min(volumeMax, Math.round(volumeStart + upRatio * volumeMax)));
            try {
                // 不弹系统音量条，使用应用内 HUD，避免和直角风格冲突
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
            } catch (Throwable ignored) {
            }
            showHud("音量 " + Math.round(v * 100f / volumeMax) + "%");
        }
    }

    private class VideoGestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onDown(MotionEvent e) {
            return true;
        }

        @Override
        public boolean onSingleTapUp(MotionEvent e) {
            toggleControls();
            return true;
        }

        @Override
        public void onLongPress(MotionEvent e) {
            startHoldSpeed();
        }

        @Override
        public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
            if (e1 == null || e2 == null) return false;
            float totalDx = e2.getX() - e1.getX();
            float totalDy = e2.getY() - e1.getY();
            if (!adjustActive) {
                if (Math.abs(totalDy) < dp(10)) return false;
                // 水平方向不抢占：左右边缘横滑返回仍由 dispatchTouchEvent 处理
                if (Math.abs(totalDy) <= Math.abs(totalDx)) return false;
                beginVerticalAdjust(e1);
            }
            updateVerticalAdjust(e1, e2);
            return true;
        }
    }

    private void togglePlay() {
        if (!prepared) return;
        if (engine == ENGINE_VLC && vlcPlayer != null) {
            final org.videolan.libvlc.MediaPlayer vp = vlcPlayer;
            try {
                if (vp.isPlaying()) {
                    vp.pause();
                    btnPlay.setIcon(PlaybackIconView.ICON_PLAY); btnPlay.setContentDescription("播放");
                    showControls();
                    ui.removeCallbacks(hideTask);
                } else {
                    int pos = getPositionMs();
                    int dur = getDurationMs();
                    if (vlcEnded || (dur > 0 && pos >= dur - 500)) {
                        vlcEnded = false;
                        vp.stop();
                        vp.play();
                    } else {
                        vp.play();
                    }
                    applySpeed();
                    btnPlay.setIcon(PlaybackIconView.ICON_PAUSE); btnPlay.setContentDescription("暂停");
                    showControls();
                }
            } catch (Throwable t) {
                Toast.makeText(this, "操作失败：" + messageOf(t), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (mp == null) return;
        try {
            if (mp.isPlaying()) {
                mp.pause();
                btnPlay.setIcon(PlaybackIconView.ICON_PLAY); btnPlay.setContentDescription("播放");
                showControls();
                ui.removeCallbacks(hideTask);
            } else {
                int pos = mp.getCurrentPosition();
                int dur = mp.getDuration();
                if (dur > 0 && pos >= dur - 500) mp.seekTo(0);
                mp.start();
                applySpeed();
                btnPlay.setIcon(PlaybackIconView.ICON_PAUSE); btnPlay.setContentDescription("暂停");
                showControls();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "操作失败：" + messageOf(t), Toast.LENGTH_SHORT).show();
        }
    }

    private void applySpeed() {
        float sp = SPEEDS[speedIdx];
        if (btnSpeed != null) btnSpeed.setText("倍速 " + sp + "x");
        if (!prepared) return;
        if (!setEngineRate(sp)) {
            Toast.makeText(this, "当前视频不支持倍速切换", Toast.LENGTH_SHORT).show();
        }
    }

    /** 设置底层播放速率；长按倍速等高频调用处静默处理失败，不弹 Toast */
    private boolean setEngineRate(float sp) {
        if (engine == ENGINE_VLC && vlcPlayer != null) {
            try {
                vlcPlayer.setRate(sp);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
        if (mp == null) return false;
        try {
            boolean wasPlaying = mp.isPlaying();
            android.media.PlaybackParams pp = mp.getPlaybackParams();
            pp.setSpeed(sp);
            mp.setPlaybackParams(pp);
            if (!wasPlaying) mp.pause();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void updateProgress() {
        if (!prepared || draggingSeek) return;
        try {
            int pos = getPositionMs();
            int dur = getDurationMs();
            if (dur > 0) {
                seek.setProgress((int) ((long) pos * 1000 / dur));
                tvDur.setText(fmt(dur));
            }
            long now = System.currentTimeMillis();
            if (now - lastTimeUpdate > 350) {
                lastTimeUpdate = now;
                tvCur.setText(fmt(pos));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String fmt(int ms) {
        if (ms < 0) ms = 0;
        int s = ms / 1000;
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int sec = s % 60;
        if (h > 0) return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec);
        return String.format(java.util.Locale.ROOT, "%02d:%02d", m, sec);
    }

    // ==================== 画面缩放 / 旋转 / 比例 ====================

    private void updateVideoLayout() {
        if (texture == null || stage == null) return;
        int sw = stage.getWidth();
        int sh = stage.getHeight();
        if (sw <= 0 || sh <= 0) {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            sw = dm.widthPixels;
            sh = dm.heightPixels;
        }
        if (videoW <= 0 || videoH <= 0) {
            texture.setRotation(0);
            texture.setLayoutParams(new FrameLayout.LayoutParams(sw, sh, Gravity.CENTER));
            if (engine == ENGINE_VLC && vlcPlayer != null) {
                try {
                    vlcPlayer.getVLCVout().setWindowSize(sw, sh);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        boolean rot = (rotation % 180) != 0;
        double vw = rot ? videoH : videoW;   // 旋转后的视觉宽高比
        double vh = rot ? videoW : videoH;
        double sFit = Math.min(sw / vw, sh / vh);
        double sFill = Math.max(sw / vw, sh / vh);
        double s = (fillMode ? sFill : sFit) * zoom;
        double visualW = vw * s;
        double visualH = vh * s;
        int viewW, viewH;
        if (rot) {
            viewW = (int) Math.round(visualH);
            viewH = (int) Math.round(visualW);
        } else {
            viewW = (int) Math.round(visualW);
            viewH = (int) Math.round(visualH);
        }
        viewW = Math.max(1, viewW);
        viewH = Math.max(1, viewH);
        texture.setRotation(rotation);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(viewW, viewH, Gravity.CENTER);
        texture.setLayoutParams(lp);
        texture.requestLayout();
        // TextureView 不会像 SurfaceView 那样自动把 View 尺寸同步给 LibVLC，必须显式告知输出窗口大小，
        // 否则 VLC 会把画面按原视频像素大小画在 SurfaceTexture 左下角，看起来就是一小块或黑屏。
        if (engine == ENGINE_VLC && vlcPlayer != null) {
            try {
                vlcPlayer.getVLCVout().setWindowSize(viewW, viewH);
            } catch (Throwable ignored) {
            }
        }
    }

    // ==================== 播放列表 ====================

    private String buildTitle() {
        String t = title == null ? "视频" : title;
        if (playlistUrls.size() > 1) {
            return t + "  (" + (curIndex + 1) + "/" + playlistUrls.size() + ")";
        }
        return t;
    }

    private void buildPlaylistOverlay() {
        playlistOverlay = new FrameLayout(this);
        playlistOverlay.setBackgroundColor(0x77000000);
        playlistOverlay.setClickable(true);
        playlistOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePlaylist();
            }
        });
        playlistOverlay.setVisibility(View.GONE);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        // 直角面板：纯方形底 + 1dp 描边，没有任何圆角
        panel.setBackground(Ui.roundBg(0xFF141414, 0x59FFFFFF, 0, this));
        panel.setClickable(true);
        panel.setPadding(dp(8), dp(12), dp(8), dp(10));
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        playlistHeader = new TextView(this);
        playlistHeader.setTextColor(0xFFFFFFFF);
        playlistHeader.setTextSize(15f);
        playlistHeader.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        headerRow.addView(playlistHeader, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView closeTv = new TextView(this);
        closeTv.setText("关闭");
        closeTv.setTextColor(0xFF9FE8B8);
        closeTv.setTextSize(13.5f);
        closeTv.setGravity(Gravity.CENTER);
        closeTv.setPadding(dp(12), dp(6), dp(12), dp(6));
        closeTv.setBackground(Ui.roundBg(0x1FFFFFFF, 0x667DF0A4, 0, this));
        closeTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePlaylist();
            }
        });
        headerRow.addView(closeTv);
        panel.addView(headerRow);

        View line = new View(this);
        line.setBackgroundColor(0x44FFFFFF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f)));
        lineLp.topMargin = dp(8);
        lineLp.bottomMargin = dp(6);
        panel.addView(line, lineLp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(true);
        playlistList = new LinearLayout(this);
        playlistList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(playlistList, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(dp(304), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        playlistOverlay.addView(panel, panelLp);
        root.addView(playlistOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static String fileNameOf(String p) {
        if (p == null) return "";
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    private void rebuildPlaylistRows() {
        if (playlistList == null) return;
        ThumbLoader.init(this);
        playlistList.removeAllViews();
        for (int i = 0; i < playlistUrls.size(); i++) {
            final int idx = i;
            final String itemUrl = playlistUrls.get(i);
            String name = i < playlistTitles.size() ? playlistTitles.get(i) : fileNameOf(itemUrl);
            name = fileNameOf(name);
            boolean cur = i == curIndex;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(6), dp(6), dp(6));
            row.setBackground(cur ? Ui.roundBg(0x2E7DF0A4, 0x997DF0A4, 0, this) : Ui.roundBg(0x00000000, 0x00000000, 0, this));

            // 序号（当前项显示 ▶）
            TextView no = new TextView(this);
            no.setText(cur ? "▶" : String.valueOf(i + 1));
            no.setTextColor(cur ? 0xFF7DF0A4 : 0xFF9A9A9A);
            no.setTextSize(11.5f);
            no.setGravity(Gravity.CENTER);
            row.addView(no, new LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT));

            // 视频封面缩略图（直角，带 1dp 边框）
            FrameLayout thumbBox = new FrameLayout(this);
            thumbBox.setBackground(Ui.roundBg(0xFF0F0F0F, 0x4DFFFFFF, 0, this));
            final ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setTag(itemUrl);
            thumbBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final TextView ph = new TextView(this);
            ph.setText("🎞");
            ph.setTextSize(15f);
            ph.setTextColor(0xFF777777);
            ph.setGravity(Gravity.CENTER);
            thumbBox.addView(ph, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(dp(76), dp(44));
            thumbLp.rightMargin = dp(8);
            row.addView(thumbBox, thumbLp);

            // 文件名
            TextView nameTv = new TextView(this);
            nameTv.setText(name);
            nameTv.setTextColor(cur ? 0xFF7DF0A4 : 0xFFE8E8E8);
            nameTv.setTextSize(13.5f);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(nameTv, nameLp);

            loadPlaylistThumb(itemUrl, thumb, ph);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx == curIndex) {
                        hidePlaylist();
                        return;
                    }
                    hidePlaylist();
                    switchVideo(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(3);
            playlistList.addView(row, lp);

            // 直角分隔线
            if (i < playlistUrls.size() - 1) {
                View sep = new View(this);
                sep.setBackgroundColor(0x1FFFFFFF);
                LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
                sepLp.leftMargin = dp(6);
                sepLp.rightMargin = dp(6);
                playlistList.addView(sep, sepLp);
            }
        }
    }

    /** 播放列表里加载某个视频的封面（本地文件 / SMB·网络代理地址都走同一套取帧） */
    private void loadPlaylistThumb(final String itemUrl, final ImageView thumb, final TextView ph) {
        final FileItem it = new FileItem();
        it.path = itemUrl;
        it.name = fileNameOf(itemUrl);
        it.kind = FileItem.KIND_VIDEO;
        it.isDir = false;
        if (itemUrl != null && !itemUrl.startsWith("http")) {
            File f = new File(itemUrl);
            it.size = f.length();
            it.mtime = f.lastModified();
        }
        Bitmap cached = ThumbLoader.cached(it);
        if (cached != null) {
            thumb.setImageBitmap(cached);
            ph.setVisibility(View.GONE);
            return;
        }
        ThumbLoader.request(it, new ThumbLoader.Callback() {
            @Override
            public void onThumb(String key, Bitmap bmp) {
                if (bmp == null) return;
                if (thumb.getTag() == null || !thumb.getTag().equals(itemUrl)) return;
                thumb.setImageBitmap(bmp);
                ph.setVisibility(View.GONE);
            }
        });
    }

    private void openPlaylist() {
        if (playlistUrls.isEmpty()) return;
        rebuildPlaylistRows();
        playlistHeader.setText("播放列表  (" + (curIndex + 1) + "/" + playlistUrls.size() + ") · " + listLabel);
        playlistVisible = true;
        playlistOverlay.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideTask);
        showControls();
    }

    private void hidePlaylist() {
        playlistVisible = false;
        if (playlistOverlay != null) playlistOverlay.setVisibility(View.GONE);
        showControls();
    }

    private void releasePlayer() {
        ui.removeCallbacks(tick);
        clearCurrentPlayer();
    }

    private void switchVideo(int idx) {
        if (idx < 0 || idx >= playlistUrls.size() || idx == curIndex) return;
        curIndex = idx;
        url = playlistUrls.get(idx);
        title = idx < playlistTitles.size() ? playlistTitles.get(idx) : fileNameOf(url);
        int slash = Math.max(title.lastIndexOf('/'), title.lastIndexOf('\\'));
        if (slash >= 0) title = title.substring(slash + 1);
        if (tvTitle != null) tvTitle.setText(buildTitle());

        releasePlayer();
        attemptedLocal = false;
        attemptedVlc = false;
        lastErrorText = "";
        prepared = false;
        errored = false;
        pendingStart = false;
        videoW = 0;
        videoH = 0;
        rotation = 0;
        zoom = 1.0f;
        fillMode = false;
        if (btnFit != null) btnFit.setText("铺满");
        draggingSeek = false;
        if (seek != null) seek.setProgress(0);
        if (tvCur != null) tvCur.setText("00:00");
        if (tvDur != null) tvDur.setText("00:00");
        if (btnPlay != null) {
            btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
            btnPlay.setContentDescription("播放");
        }
        if (loading != null) loading.setVisibility(View.VISIBLE);
        if (hint != null) {
            hint.setText("正在加载…");
            hint.setVisibility(View.VISIBLE);
        }
        if (btnOther != null) btnOther.setVisibility(View.GONE);
        if (playlistHeader != null) playlistHeader.setText("播放列表  (" + (curIndex + 1) + "/" + playlistUrls.size() + ")");
        updateNavButtons();
        updateVideoLayout();
        startPlayback();
        showControls();
    }

    // ==================== 控制条显隐 ====================

    private void toggleControls() {
        if (controlsVisible) hideControls();
        else showControls();
    }

    private void showControls() {
        controlsVisible = true;
        if (bottomPanel != null) bottomPanel.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideTask);
        if (!playlistVisible && prepared && isPlayingNow()) ui.postDelayed(hideTask, 3500);
    }

    private void hideControls() {
        controlsVisible = false;
        if (bottomPanel != null) bottomPanel.setVisibility(View.GONE);
        ui.removeCallbacks(hideTask);
    }

    // ==================== 错误 / 外部播放器 ====================

    private void showError(String msg) {
        loading.setVisibility(View.GONE);
        hint.setVisibility(View.VISIBLE);
        hint.setText(msg);
        btnOther.setVisibility(View.VISIBLE);
        showControls();
        ui.removeCallbacks(hideTask);
    }

    private void openExternal() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            Uri u;
            if (url.startsWith("content://") || url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
                u = Uri.parse(url);
            } else {
                u = MiniProvider.uriFor(new File(url).getAbsoluteFile());
            }
            i.setDataAndType(u, "video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "没有找到其他可用的播放器", Toast.LENGTH_SHORT).show();
        }
    }

    // ==================== 手势：左右边缘滑动返回 + 点击切换 ====================

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (playlistVisible) return super.dispatchTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX();
                downY = ev.getRawY();
                edgeTracking = downX <= edgePx || downX >= root.getWidth() - edgePx;
                break;
            case MotionEvent.ACTION_MOVE:
                if (edgeTracking) {
                    float dx = ev.getRawX() - downX;
                    float dy = ev.getRawY() - downY;
                    boolean fromLeft = downX <= edgePx && dx > swipePx && Math.abs(dy) < Math.abs(dx) * 1.2f;
                    boolean fromRight = downX >= root.getWidth() - edgePx && -dx > swipePx && Math.abs(dy) < Math.abs(dx) * 1.2f;
                    if (fromLeft || fromRight) {
                        edgeTracking = false;
                        finish();
                        return true;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                edgeTracking = false;
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    // ==================== 生命周期 / Surface ====================

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
        try {
            surface = new Surface(st);
            if (engine == ENGINE_VLC && vlcPlayer != null) {
                if (pendingStart) maybeStartVlc();
                else attachVlcSurfaceIfNeeded();
            } else if (mp != null) {
                mp.setSurface(surface);
                if (prepared && pendingStart) {
                    pendingStart = false;
                    try {
                        mp.start();
                    } catch (Throwable ignored) {
                    }
                }
            }
            updateVideoLayout();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
        updateVideoLayout();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (engine == ENGINE_VLC && vlcPlayer != null) {
            try {
                vlcPlayer.getVLCVout().detachViews();
            } catch (Throwable ignored) {
            }
        }
        try {
            if (surface != null) surface.release();
        } catch (Throwable ignored) {
        }
        surface = null;
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (playlistVisible) {
                hidePlaylist();
                return true;
            }
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (menuOverlay != null) {
            closeSquaredMenu();
            showControls();
            return;
        }
        if (playlistVisible) {
            hidePlaylist();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            if (prepared && isPlayingNow()) {
                if (engine == ENGINE_VLC && vlcPlayer != null) vlcPlayer.pause();
                else if (mp != null) mp.pause();
                if (btnPlay != null) {
            btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
            btnPlay.setContentDescription("播放");
        }
                showControls();
                ui.removeCallbacks(hideTask);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
        try {
            if (surface != null) surface.release();
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}