package com.cxfile.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/** 应用内置音频播放器：支持同文件夹播放列表、进度拖动、播放/暂停/上一首/下一首图标控制 */
public class AudioPlayerActivity extends Activity {
    private final ArrayList<String> urls = new ArrayList<>();
    private final ArrayList<String> titles = new ArrayList<>();
    private int curIndex = 0;

    private MediaPlayer mp;
    private boolean prepared = false;
    private boolean draggingSeek = false;
    private boolean released = false;

    private TextView tvTitle, tvSub, tvState, tvCur, tvDur, btnPlaylist;
    private SeekBar seek;
    private PlaybackIconView btnPlay, btnPrev, btnNext;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (released) return;
            updateProgress();
            ui.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.applyTheme(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        ArrayList<String> pu = getIntent().getStringArrayListExtra("urls");
        ArrayList<String> pt = getIntent().getStringArrayListExtra("titles");
        if (pu != null && !pu.isEmpty()) {
            for (int i = 0; i < pu.size(); i++) {
                String u = pu.get(i);
                if (u == null || u.isEmpty()) continue;
                urls.add(u);
                String n = (pt != null && i < pt.size() && pt.get(i) != null && !pt.get(i).isEmpty())
                        ? pt.get(i) : ("音频 " + (urls.size()));
                int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
                if (slash >= 0) n = n.substring(slash + 1);
                titles.add(n);
            }
            curIndex = getIntent().getIntExtra("index", 0);
            if (curIndex < 0 || curIndex >= urls.size()) curIndex = 0;
        }
        if (urls.isEmpty()) {
            String u = getIntent().getStringExtra("url");
            String t = getIntent().getStringExtra("title");
            if (u != null && !u.isEmpty()) {
                urls.add(u);
                titles.add(t == null || t.isEmpty() ? "音频" : t);
            }
        }

        buildUi();
        if (urls.isEmpty()) {
            setState("没有可播放的音频");
            return;
        }
        prepareCurrent(true);
    }

    private void buildUi() {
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

        TextView tvBar = new TextView(this);
        tvBar.setText("音频播放器");
        tvBar.setTextSize(13f);
        tvBar.setTextColor(Ui.COLOR_ON_BAR);
        bar.addView(tvBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        center.setPadding(Ui.dp(this, 18), Ui.dp(this, 22), Ui.dp(this, 18), Ui.dp(this, 6));
        root.addView(center, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout art = new FrameLayout(this);
        art.setBackground(Ui.roundBg(Ui.COLOR_CARD_BG, Ui.COLOR_CARD_BORDER, 70, this));
        TextView note = new TextView(this);
        note.setText("♪");
        note.setTextSize(54f);
        note.setTextColor(Ui.COLOR_PRIMARY);
        note.setGravity(Gravity.CENTER);
        art.addView(note, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        center.addView(art, new LinearLayout.LayoutParams(Ui.dp(this, 140), Ui.dp(this, 140)));

        tvTitle = new TextView(this);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(Ui.COLOR_TEXT);
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 22);
        center.addView(tvTitle, tlp);

        tvSub = new TextView(this);
        tvSub.setTextSize(11f);
        tvSub.setTextColor(Ui.COLOR_SUB);
        tvSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 6);
        center.addView(tvSub, slp);

        tvState = new TextView(this);
        tvState.setTextSize(11.5f);
        tvState.setTextColor(Ui.COLOR_PRIMARY);
        tvState.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = Ui.dp(this, 8);
        center.addView(tvState, stlp);

        seek = new SeekBar(this);
        seek.setMax(1000);
        try {
            seek.setProgressTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY));
            seek.setThumbTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY));
        } catch (Throwable ignored) {}
        LinearLayout.LayoutParams sklp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sklp.topMargin = Ui.dp(this, 18);
        sklp.leftMargin = Ui.dp(this, 10);
        sklp.rightMargin = Ui.dp(this, 10);
        root.addView(seek, sklp);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && prepared && mp != null) {
                    try {
                        long dur = mp.getDuration();
                        if (dur > 0) tvCur.setText(fmt((long) (dur * progress / 1000.0)));
                    } catch (Throwable ignored) {}
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                draggingSeek = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                draggingSeek = false;
                if (prepared && mp != null) {
                    try {
                        long dur = mp.getDuration();
                        if (dur > 0) mp.seekTo((int) (dur * seekBar.getProgress() / 1000.0));
                    } catch (Throwable ignored) {}
                }
            }
        });

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        times.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        tvCur = new TextView(this);
        tvCur.setText("00:00");
        tvCur.setTextSize(11f);
        tvCur.setTextColor(Ui.COLOR_SUB);
        times.addView(tvCur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvDur = new TextView(this);
        tvDur.setText("00:00");
        tvDur.setTextSize(11f);
        tvDur.setTextColor(Ui.COLOR_SUB);
        tvDur.setGravity(Gravity.END);
        times.addView(tvDur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(times, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 8));

        btnPrev = new PlaybackIconView(this);
        btnPrev.setIcon(PlaybackIconView.ICON_PREV);
        btnPrev.setIconColor(Ui.COLOR_TEXT);
        btnPrev.setContentDescription("上一首");
        btnPrev.setBackground(Ui.roundBg(0x00000000, 0x33000000, 26, this));
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchTrack(-1);
            }
        });
        controls.addView(btnPrev, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));

        btnPlay = new PlaybackIconView(this);
        btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
        btnPlay.setIconColor(0xFFFFFFFF);
        btnPlay.setContentDescription("播放");
        btnPlay.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, 0x00000000, 34, this));
        btnPlay.setElevation(Ui.dp(this, 3));
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.dp(this, 68), Ui.dp(this, 68));
        plp.leftMargin = Ui.dp(this, 22);
        plp.rightMargin = Ui.dp(this, 22);
        controls.addView(btnPlay, plp);

        btnNext = new PlaybackIconView(this);
        btnNext.setIcon(PlaybackIconView.ICON_NEXT);
        btnNext.setIconColor(Ui.COLOR_TEXT);
        btnNext.setContentDescription("下一首");
        btnNext.setBackground(Ui.roundBg(0x00000000, 0x33000000, 26, this));
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchTrack(1);
            }
        });
        controls.addView(btnNext, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        root.addView(controls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnPlaylist = new TextView(this);
        btnPlaylist.setTextSize(12f);
        btnPlaylist.setTextColor(Ui.COLOR_TEXT);
        btnPlaylist.setGravity(Gravity.CENTER);
        btnPlaylist.setPadding(Ui.dp(this, 18), Ui.dp(this, 9), Ui.dp(this, 18), Ui.dp(this, 9));
        btnPlaylist.setBackground(Ui.roundBg(Ui.COLOR_HEADER_BG, Ui.COLOR_DIVIDER, 18, this));
        btnPlaylist.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPlaylist();
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        blp.bottomMargin = Ui.dp(this, 20);
        root.addView(btnPlaylist, blp);

        setContentView(root);
        updateNav();
    }

    private void setState(String s) {
        if (tvState != null) tvState.setText(s);
    }

    private void updateNav() {
        int n = urls.size();
        if (tvTitle != null) tvTitle.setText(n > 0 && curIndex < titles.size() ? titles.get(curIndex) : "音频");
        if (tvSub != null) {
            String type = urls.size() == 1 ? "单曲" : "同一文件夹音频";
            tvSub.setText(type + " · " + (n > 0 ? (curIndex + 1) + " / " + n : "0 / 0"));
        }
        if (btnPlaylist != null) btnPlaylist.setText("播放列表  " + (n > 0 ? (curIndex + 1) + " / " + n : "0 / 0"));
        if (btnPrev != null) {
            btnPrev.setAlpha(n > 1 && curIndex > 0 ? 1f : 0.3f);
        }
        if (btnNext != null) {
            btnNext.setAlpha(n > 1 && curIndex < n - 1 ? 1f : 0.3f);
        }
    }

    private void prepareCurrent(final boolean autoPlay) {
        if (released || urls.isEmpty()) return;
        releasePlayer();
        prepared = false;
        ui.removeCallbacks(tick);
        updateNav();
        if (seek != null) seek.setProgress(0);
        if (tvCur != null) tvCur.setText("00:00");
        if (tvDur != null) tvDur.setText("00:00");
        if (btnPlay != null) {
            btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
            btnPlay.setContentDescription("播放");
        }
        setState("正在加载音频…");
        final String u = urls.get(curIndex);
        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(u);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mediaPlayer) {
                    if (released || mediaPlayer != mp) return;
                    prepared = true;
                    try {
                        int d = mediaPlayer.getDuration();
                        if (tvDur != null && d > 0) tvDur.setText(fmt(d));
                    } catch (Throwable ignored) {}
                    setState("正在播放");
                    if (btnPlay != null) {
                        btnPlay.setIcon(PlaybackIconView.ICON_PAUSE);
                        btnPlay.setContentDescription("暂停");
                    }
                    if (autoPlay) {
                        try { mediaPlayer.start(); } catch (Throwable ignored) {}
                        ui.removeCallbacks(tick);
                        ui.post(tick);
                    } else {
                        if (btnPlay != null) btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
                        setState("已暂停");
                    }
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    if (released || mediaPlayer != mp) return;
                    if (curIndex < urls.size() - 1) {
                        curIndex++;
                        prepareCurrent(true);
                    } else {
                        if (btnPlay != null) {
                            btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
                            btnPlay.setContentDescription("播放");
                        }
                        if (seek != null) seek.setProgress(1000);
                        setState("播放结束");
                    }
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mediaPlayer, int what, int extra) {
                    if (released) return true;
                    prepared = false;
                    if (btnPlay != null) btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
                    setState("无法播放此音频格式，可尝试用其他应用打开");
                    Ui.toast(AudioPlayerActivity.this, "无法播放「" + (curIndex < titles.size() ? titles.get(curIndex) : "音频") + "」");
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            prepared = false;
            setState("无法播放此音频：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private void releasePlayer() {
        if (mp != null) {
            try { mp.reset(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
            mp = null;
        }
        prepared = false;
    }

    private void togglePlay() {
        if (mp == null || !prepared) {
            if (urls.isEmpty()) return;
            prepareCurrent(true);
            return;
        }
        try {
            if (mp.isPlaying()) {
                mp.pause();
                if (btnPlay != null) {
                    btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
                    btnPlay.setContentDescription("播放");
                }
                setState("已暂停");
            } else {
                int pos = 0, dur = 0;
                try { pos = mp.getCurrentPosition(); dur = mp.getDuration(); } catch (Throwable ignored) {}
                if (dur > 0 && pos >= dur - 250) {
                    mp.seekTo(0);
                }
                mp.start();
                if (btnPlay != null) {
                    btnPlay.setIcon(PlaybackIconView.ICON_PAUSE);
                    btnPlay.setContentDescription("暂停");
                }
                setState("正在播放");
                ui.removeCallbacks(tick);
                ui.post(tick);
            }
        } catch (Throwable t) {
            setState("播放失败：" + t.getMessage());
        }
    }

    private void switchTrack(int delta) {
        if (urls.size() <= 1) return;
        int target = curIndex + delta;
        if (target < 0 || target >= urls.size()) {
            Ui.toast(this, delta < 0 ? "已经是第一首" : "已经是最后一首");
            return;
        }
        curIndex = target;
        prepareCurrent(true);
    }

    private void showPlaylist() {
        if (urls.isEmpty()) return;
        final String[] items = new String[titles.size()];
        for (int i = 0; i < titles.size(); i++) {
            items[i] = titles.get(i);
        }
        new AlertDialog.Builder(this)
                .setTitle("播放列表 · 当前文件夹")
                .setSingleChoiceItems(items, curIndex, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        if (which != curIndex) {
                            curIndex = which;
                            prepareCurrent(true);
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void updateProgress() {
        if (released || !prepared || mp == null || draggingSeek) return;
        try {
            int pos = mp.getCurrentPosition();
            int dur = mp.getDuration();
            if (dur > 0) {
                if (seek != null) seek.setProgress(Math.max(0, Math.min(1000, (int) ((long) pos * 1000 / dur))));
                if (tvCur != null) tvCur.setText(fmt(pos));
                if (tvDur != null) tvDur.setText(fmt(dur));
            }
        } catch (Throwable ignored) {}
    }

    private static String fmt(long ms) {
        if (ms < 0) ms = 0;
        long total = ms / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.ROOT, "%02d:%02d", m, s);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切到后台时暂停播放，避免用户离开后声音一直响；回来后可手动继续
        try {
            if (prepared && mp != null && mp.isPlaying()) {
                mp.pause();
                if (btnPlay != null) {
                    btnPlay.setIcon(PlaybackIconView.ICON_PLAY);
                    btnPlay.setContentDescription("播放");
                }
                setState("已暂停");
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        released = true;
        ui.removeCallbacks(tick);
        releasePlayer();
        super.onDestroy();
    }
}