package com.cxfile.manager;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 资源库：按扩展名扫描本机存储，展示图片 / 音频 / 视频 / 文档 / 最新的文件（不显示文件夹）。
 * 主页面为分类按钮网格；分类结果支持九宫格（顶部显示汇总信息卡）与单/双列表（不显示信息卡）。
 */
public class LibraryBrowser {
    public static final int CAT_IMAGE = 0;
    public static final int CAT_AUDIO = 1;
    public static final int CAT_VIDEO = 2;
    public static final int CAT_DOC = 3;
    public static final int CAT_RECENT = 4;
    private static final int CAT_COUNT = 5;

    private static final String[] CAT_NAMES = {"图像", "音频", "视频", "文档", "新的文件"};
    private static final String[] CAT_ICONS = {"🖼️", "🎵", "🎬", "📄", "🕒"};
    private static final int[] CAT_ACCENTS = {0xFF7C3AED, 0xFF0D9488, 0xFFDC2626, 0xFF2563EB, 0xFF64748B};
    private static final int[] CAT_SOFTS = {0xFFEDE9FE, 0xFFCCFBF1, 0xFFFEE2E2, 0xFFDBEAFE, 0xFFE2E8F0};
    private static final int[] CAT_SOFTS_DARK = {0xFF2A2140, 0xFF143B3A, 0xFF431D22, 0xFF1B3150, 0xFF2A3240};

    private final MainActivity act;
    private final FrameLayout host;
    private final List<FileItem>[] cats;
    private final TextView[] countViews = new TextView[CAT_COUNT];

    private LinearLayout homeView;
    private LinearLayout resultView;
    private TextView homeStats;
    private TextView scanAction;
    private TextView cacheToggle;
    /** 是否在资源库显示应用缓存内容（Android/data、应用商城缓存、cache 目录等），默认关闭 */
    private boolean showAppCache = false;
    private TextView resultTitle;
    private TextView resultCount;
    private LinearLayout bigCard;
    private TextView bigTitle;
    private TextView bigSub;
    private TextView statTotal;
    private TextView statCount;
    private TextView statDate;
    private GridView gridView;
    private ListView listView;
    private TextView emptyView;
    private LinearLayout selectionBar;
    private TextView selCountView;
    private TextView selPropsBtn;
    private TextView selLocateBtn;
    private LibraryAdapter adapter;

    private boolean scanning = false;
    private boolean scanned = false;
    private volatile int scanToken = 0;
    private int currentCat = -1;
    private int totalScanned = 0;

    public LibraryBrowser(MainActivity act, FrameLayout host) {
        this.act = act;
        this.host = host;
        cats = new List[CAT_COUNT];
        for (int i = 0; i < CAT_COUNT; i++) cats[i] = new ArrayList<FileItem>();
        try {
            showAppCache = act.getSharedPreferences("cx", android.content.Context.MODE_PRIVATE)
                    .getBoolean("library_show_app_cache", false);
        } catch (Throwable ignored) {
            showAppCache = false;
        }
        adapter = new LibraryAdapter();
        buildViews();
        updateHomeInfo();
    }

    // ==================== 界面构建 ====================

    private void buildViews() {
        homeView = buildHomeView();
        resultView = buildResultView();
        resultView.setVisibility(View.GONE);
        host.addView(homeView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host.addView(resultView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout buildHomeView() {
        LinearLayout page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.COLOR_BG);

        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        LinearLayout content = new LinearLayout(act);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 20));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 标题行
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("资源库");
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView backFile = new TextView(act);
        backFile.setText("返回文件");
        backFile.setTextSize(11.5f);
        backFile.setTextColor(Ui.COLOR_PRIMARY);
        backFile.setPadding(Ui.dp(act, 8), Ui.dp(act, 5), Ui.dp(act, 8), Ui.dp(act, 5));
        backFile.setClickable(true);
        backFile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.exitLibrary();
            }
        });
        head.addView(backFile);

        scanAction = new TextView(act);
        scanAction.setText("重新扫描");
        scanAction.setTextSize(11.5f);
        scanAction.setTextColor(Ui.COLOR_PRIMARY);
        scanAction.setPadding(Ui.dp(act, 8), Ui.dp(act, 5), Ui.dp(act, 4), Ui.dp(act, 5));
        scanAction.setClickable(true);
        scanAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (scanning) Ui.toast(act, "正在扫描，请稍候…");
                else startScan();
            }
        });
        head.addView(scanAction);

        cacheToggle = new TextView(act);
        cacheToggle.setTextSize(11f);
        cacheToggle.setTypeface(Typeface.DEFAULT_BOLD);
        cacheToggle.setPadding(Ui.dp(act, 7), Ui.dp(act, 4), Ui.dp(act, 7), Ui.dp(act, 4));
        cacheToggle.setClickable(true);
        refreshCacheToggleStyle();
        cacheToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAppCache = !showAppCache;
                try {
                    act.getSharedPreferences("cx", android.content.Context.MODE_PRIVATE)
                            .edit().putBoolean("library_show_app_cache", showAppCache).apply();
                } catch (Throwable ignored) {}
                refreshCacheToggleStyle();
                Ui.toast(act, showAppCache ? "已显示应用缓存内容，正在重新扫描…" : "已隐藏应用缓存内容，正在重新扫描…");
                startScan();
            }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(act, 4);
        head.addView(cacheToggle, tlp);
        content.addView(head);

        homeStats = new TextView(act);
        homeStats.setTextSize(11.5f);
        homeStats.setTextColor(Ui.COLOR_SUB);
        homeStats.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 12));
        content.addView(homeStats);

        // 5 个分类按钮：3 列排布（第 1 行 3 个，第 2 行 2 个）
        for (int row = 0; row < 2; row++) {
            LinearLayout line = new LinearLayout(act);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                final int idx = row * 3 + col;
                if (idx >= CAT_COUNT) {
                    // 占位，保证第二行前两个卡片和第一行等宽对齐
                    View spacer = new View(act);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1, 1f);
                    slp.leftMargin = Ui.dp(act, 4);
                    slp.rightMargin = Ui.dp(act, 4);
                    line.addView(spacer, slp);
                    continue;
                }
                line.addView(buildCategoryCard(idx), cardLp());
            }
            content.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView note = new TextView(act);
        note.setTextSize(11f);
        note.setTextColor(Ui.COLOR_SUB);
        note.setLineSpacing(Ui.dp(act, 2), 1f);
        note.setPadding(Ui.dp(act, 2), Ui.dp(act, 14), Ui.dp(act, 2), 0);
        note.setText("按文件扩展名自动归类，不显示文件夹。\n「新的文件」按修改时间列出最近文件；九宫格模式顶部显示汇总信息，单列表 / 双列表不显示。\n右上角「应用缓存：关」默认隐藏 Android/data、Android/media、应用商店与 cache 目录中的缓存图片/视频，避免商城缓存图标等混进图库；需要时点一下切到「开」重新扫描。");
        content.addView(note);

        return page;
    }

    private void refreshCacheToggleStyle() {
        if (cacheToggle == null) return;
        cacheToggle.setText(showAppCache ? "应用缓存：开" : "应用缓存：关");
        cacheToggle.setTextColor(showAppCache ? Ui.COLOR_PRIMARY : Ui.COLOR_SUB);
        cacheToggle.setBackground(Ui.roundBg(showAppCache ? (Ui.dark ? 0xFF1B2A22 : 0xFFEAF6EE) : Ui.COLOR_BG,
                showAppCache ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, act));
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(act, 4);
        lp.rightMargin = Ui.dp(act, 4);
        lp.topMargin = Ui.dp(act, 5);
        lp.bottomMargin = Ui.dp(act, 5);
        return lp;
    }

    private View buildCategoryCard(final int idx) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12));
        card.setMinimumHeight(Ui.dp(act, 112));
        card.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, act));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCategory(idx);
            }
        });

        FrameLayout iconBox = new FrameLayout(act);
        int boxSize = Ui.dp(act, 48);
        iconBox.setBackground(Ui.roundBg(Ui.dark ? CAT_SOFTS_DARK[idx] : CAT_SOFTS[idx], CAT_ACCENTS[idx], 0, act));
        EmojiTextView icon = new EmojiTextView(act);
        icon.setText(CAT_ICONS[idx]);
        icon.setTextSize(24f);
        Ui.styleEmoji(icon, false);
        iconBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(iconBox, new LinearLayout.LayoutParams(boxSize, boxSize));

        TextView name = new TextView(act);
        name.setText(CAT_NAMES[idx]);
        name.setTextSize(13f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.COLOR_TEXT);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(act, 7);
        card.addView(name, nlp);

        TextView cnt = new TextView(act);
        cnt.setText("—");
        cnt.setTextSize(10.5f);
        cnt.setTextColor(Ui.COLOR_SUB);
        cnt.setGravity(Gravity.CENTER);
        cnt.setSingleLine(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(act, 2);
        card.addView(cnt, clp);
        countViews[idx] = cnt;
        return card;
    }

    private LinearLayout buildResultView() {
        LinearLayout page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.COLOR_BG);

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(act, 8), Ui.dp(act, 7), Ui.dp(act, 10), Ui.dp(act, 7));
        top.setBackgroundColor(Ui.COLOR_HEADER_BG);
        TextView back = new TextView(act);
        back.setText("‹ 资源库");
        back.setTextSize(12.5f);
        back.setTextColor(Ui.COLOR_PRIMARY);
        back.setPadding(Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4));
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHome(false);
            }
        });
        top.addView(back);
        resultTitle = new TextView(act);
        resultTitle.setTextSize(13.5f);
        resultTitle.setTypeface(Typeface.DEFAULT_BOLD);
        resultTitle.setTextColor(Ui.COLOR_TEXT);
        resultTitle.setSingleLine(true);
        resultTitle.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(resultTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultCount = new TextView(act);
        resultCount.setTextSize(11.5f);
        resultCount.setTextColor(Ui.COLOR_SUB);
        resultCount.setPadding(Ui.dp(act, 6), 0, Ui.dp(act, 4), 0);
        top.addView(resultCount);
        page.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 九宫格顶部汇总卡（单列表 / 双列表隐藏）
        bigCard = new LinearLayout(act);
        bigCard.setOrientation(LinearLayout.VERTICAL);
        bigCard.setBackground(Ui.roundBg(Ui.COLOR_CARD_BG, Ui.COLOR_CARD_BORDER, 0, act));
        bigCard.setPadding(Ui.dp(act, 10), Ui.dp(act, 9), Ui.dp(act, 10), Ui.dp(act, 9));
        bigCard.setVisibility(View.GONE);
        LinearLayout bigHead = new LinearLayout(act);
        bigHead.setOrientation(LinearLayout.HORIZONTAL);
        bigHead.setGravity(Gravity.CENTER_VERTICAL);
        EmojiTextView bigIcon = new EmojiTextView(act);
        bigIcon.setText("🗂️");
        Ui.styleEmoji(bigIcon, false);
        bigIcon.setTextSize(21f);
        bigIcon.setGravity(Gravity.CENTER);
        bigHead.addView(bigIcon, new LinearLayout.LayoutParams(Ui.dp(act, 34), Ui.dp(act, 34)));
        LinearLayout bigText = new LinearLayout(act);
        bigText.setOrientation(LinearLayout.VERTICAL);
        bigTitle = new TextView(act);
        bigTitle.setTextSize(13f);
        bigTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bigTitle.setTextColor(Ui.COLOR_TEXT);
        bigTitle.setSingleLine(true);
        bigSub = new TextView(act);
        bigSub.setTextSize(10f);
        bigSub.setTextColor(Ui.COLOR_SUB);
        bigSub.setSingleLine(true);
        bigText.addView(bigTitle);
        bigText.addView(bigSub);
        bigHead.addView(bigText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bigCard.addView(bigHead);
        LinearLayout stats = new LinearLayout(act);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = Ui.dp(act, 8);
        bigCard.addView(stats, stlp);
        statTotal = addBigStat(stats, "总大小");
        statCount = addBigStat(stats, "文件数量");
        statDate = addBigStat(stats, "最新修改");
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bclp.leftMargin = Ui.dp(act, 8);
        bclp.rightMargin = Ui.dp(act, 8);
        bclp.topMargin = Ui.dp(act, 6);
        page.addView(bigCard, bclp);

        FrameLayout body = new FrameLayout(act);
        gridView = new GridView(act);
        gridView.setNumColumns(3);
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setHorizontalSpacing(Ui.dp(act, 2));
        gridView.setVerticalSpacing(Ui.dp(act, 4));
        gridView.setPadding(Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 14));
        gridView.setClipToPadding(false);
        gridView.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        gridView.setVisibility(View.GONE);
        body.addView(gridView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        listView = new ListView(act);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(0, 0, 0, Ui.dp(act, 14));
        listView.setClipToPadding(false);
        listView.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        listView.setVisibility(View.GONE);
        body.addView(listView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(act);
        emptyView.setTextSize(12.5f);
        emptyView.setTextColor(Ui.COLOR_SUB);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16));
        emptyView.setVisibility(View.GONE);
        body.addView(emptyView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 勾选操作栏：长按条目勾选后出现，可看属性 / 所在位置 / 全选 / 取消
        selectionBar = new LinearLayout(act);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.setBackgroundColor(Ui.COLOR_BOTTOM_BG);
        selectionBar.setPadding(Ui.dp(act, 8), Ui.dp(act, 6), Ui.dp(act, 8), Ui.dp(act, 6));
        selectionBar.setVisibility(View.GONE);
        View selLine = new View(act);
        selLine.setBackgroundColor(Ui.COLOR_DIVIDER);

        selCountView = new TextView(act);
        selCountView.setTextSize(11.5f);
        selCountView.setTypeface(Typeface.DEFAULT_BOLD);
        selCountView.setTextColor(Ui.COLOR_TEXT);
        selCountView.setSingleLine(true);
        selCountView.setText("已选 0 项");
        selectionBar.addView(selCountView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        selPropsBtn = makeSelButton("属性", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<FileItem> sel = adapter.selectedItems();
                if (sel.size() != 1) {
                    Ui.toast(act, "请只勾选 1 个文件后再查看属性");
                    return;
                }
                act.showProperties(sel.get(0));
            }
        });
        selLocateBtn = makeSelButton("所在位置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<FileItem> sel = adapter.selectedItems();
                if (sel.size() != 1) {
                    Ui.toast(act, "请只勾选 1 个文件后再定位所在位置");
                    return;
                }
                FileItem target = sel.get(0);
                adapter.clearSelection();
                act.locateLibraryFile(target);
            }
        });
        TextView selAllBtn = makeSelButton("全选", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                adapter.selectAll();
            }
        });
        TextView selCancelBtn = makeSelButton("取消", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                adapter.clearSelection();
            }
        });
        selectionBar.addView(selPropsBtn);
        selectionBar.addView(selLocateBtn);
        selectionBar.addView(selAllBtn);
        selectionBar.addView(selCancelBtn);

        LinearLayout selWrap = new LinearLayout(act);
        selWrap.setOrientation(LinearLayout.VERTICAL);
        selWrap.addView(selLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 1)));
        selWrap.addView(selectionBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(selWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return page;
    }

    private TextView makeSelButton(String label, View.OnClickListener click) {
        TextView b = new TextView(act);
        b.setText(label);
        b.setTextSize(11.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.COLOR_TEXT);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(Ui.dp(act, 8), Ui.dp(act, 6), Ui.dp(act, 8), Ui.dp(act, 6));
        b.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, act));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(act, 4);
        b.setLayoutParams(lp);
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    private TextView addBigStat(LinearLayout row, String label) {
        LinearLayout cell = new LinearLayout(act);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = new TextView(act);
        val.setTextSize(12f);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setTextColor(Ui.COLOR_TEXT);
        val.setGravity(Gravity.CENTER);
        val.setSingleLine(true);
        val.setText("—");
        cell.addView(val, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView lab = new TextView(act);
        lab.setText(label);
        lab.setTextSize(9.5f);
        lab.setTextColor(Ui.COLOR_SUB);
        lab.setGravity(Gravity.CENTER);
        lab.setSingleLine(true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(act, 1);
        cell.addView(lab, llp);
        return val;
    }

    // ==================== 页面切换 ====================

    public void openHome(boolean rescan) {
        if (adapter != null) adapter.clearSelection();
        currentCat = -1;
        resultView.setVisibility(View.GONE);
        homeView.setVisibility(View.VISIBLE);
        updateHomeInfo();
        if (rescan || !scanned) startScan();
    }

    public boolean handleBack() {
        if (currentCat >= 0) {
            if (adapter != null && adapter.selecting) {
                adapter.clearSelection();
                return true;
            }
            openHome(false);
            return true;
        }
        return false;
    }

    private void showCategory(int cat) {
        if (cat < 0 || cat >= CAT_COUNT) return;
        currentCat = cat;
        if (adapter != null) adapter.clearSelection();
        homeView.setVisibility(View.GONE);
        resultView.setVisibility(View.VISIBLE);
        resultTitle.setText(CAT_NAMES[cat]);
        bindCategory(true);
    }

    private void bindCategory(boolean resetScroll) {
        if (currentCat < 0) return;
        List<FileItem> list = cats[currentCat];
        adapter.setItems(new ArrayList<FileItem>(list));
        resultCount.setText(list.size() + " 个文件");
        updateSummary(list);
        updateResultLayout();
        if (resetScroll) {
            gridView.setSelection(0);
            listView.setSelection(0);
        }
        if (list.isEmpty()) {
            emptyView.setText(scanning ? "正在扫描存储…" : "没有找到相关文件");
            emptyView.setVisibility(View.VISIBLE);
        } else {
            emptyView.setVisibility(View.GONE);
        }
    }

    private void updateSummary(List<FileItem> list) {
        long total = 0;
        long newest = 0;
        for (FileItem it : list) {
            total += Math.max(0, it.size);
            if (it.mtime > newest) newest = it.mtime;
        }
        bigTitle.setText(CAT_NAMES[currentCat]);
        bigSub.setText("资源库 · 本机存储 · 按修改时间排序");
        statTotal.setText(Ui.fmtSize(total));
        statCount.setText(list.size() + " 个");
        statDate.setText(newest > 0 ? Ui.fmtDate(newest) : "—");
    }

    private void updateResultLayout() {
        boolean grid = act.getViewMode() == MainActivity.MODE_GRID;
        bigCard.setVisibility(grid ? View.VISIBLE : View.GONE);
        if (grid) {
            listView.setAdapter(null);
            gridView.setAdapter(adapter);
            gridView.setVisibility(View.VISIBLE);
            listView.setVisibility(View.GONE);
        } else {
            gridView.setAdapter(null);
            listView.setAdapter(adapter);
            gridView.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);
        }
        adapter.setGrid(grid);
    }

    public void onViewModeChanged() {
        if (currentCat >= 0) {
            updateResultLayout();
            bindCategory(false);
        }
    }

    public void refreshDisplay() {
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    /** 适配器勾选状态变化后刷新勾选栏 */
    private void updateSelectionBar() {
        if (selectionBar == null || adapter == null) return;
        boolean show = currentCat >= 0 && adapter.selecting;
        selectionBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        int n = adapter.selected.size();
        selCountView.setText("已选 " + n + " 项");
        float alpha = n == 1 ? 1f : 0.4f;
        selPropsBtn.setAlpha(alpha);
        selLocateBtn.setAlpha(alpha);
    }

    public boolean isScanning() {
        return scanning;
    }

    private void updateHomeInfo() {
        if (homeStats == null) return;
        if (scanning) {
            homeStats.setText("正在扫描本机存储… 已发现 " + totalScanned + " 个文件");
            if (scanAction != null) scanAction.setText("扫描中…");
        } else if (!scanned) {
            homeStats.setText("点击分类查看本机文件");
            if (scanAction != null) scanAction.setText("重新扫描");
        } else {
            int total = 0;
            for (int i = 0; i < CAT_COUNT - 1; i++) total += cats[i].size();
            homeStats.setText("已扫描 " + totalScanned + " 个文件 · 图像 " + cats[CAT_IMAGE].size()
                    + " · 音频 " + cats[CAT_AUDIO].size() + " · 视频 " + cats[CAT_VIDEO].size()
                    + " · 文档 " + cats[CAT_DOC].size() + " · 最近 " + cats[CAT_RECENT].size());
            if (scanAction != null) scanAction.setText("重新扫描");
        }
        for (int i = 0; i < CAT_COUNT; i++) {
            if (countViews[i] == null) continue;
            if (scanning && !scanned) countViews[i].setText("扫描中…");
            else countViews[i].setText(cats[i].size() + " 个文件");
        }
    }

    private void updateScanProgress(final int token, final int found) {
        if (token != scanToken) return;
        totalScanned = found;
        updateHomeInfo();
        if (currentCat >= 0 && cats[currentCat].isEmpty() && emptyView != null) {
            emptyView.setText("正在扫描存储… 已发现 " + found + " 个文件");
            emptyView.setVisibility(View.VISIBLE);
        }
    }

    // ==================== 扫描本机存储 ====================

    public void startScan() {
        final int token = ++scanToken;
        scanning = true;
        scanned = false;
        totalScanned = 0;
        // 开始新一轮扫描先清空旧结果，避免切换「应用缓存」后仍看到上一轮缓存图片
        for (int i = 0; i < CAT_COUNT; i++) {
            if (cats[i] != null) cats[i].clear();
            if (countViews[i] != null) countViews[i].setText(scanning ? "扫描中…" : "0 个文件");
        }
        updateHomeInfo();
        if (currentCat >= 0) bindCategory(false);
        final List<File> roots = collectStorageRoots();
        act.bg.execute(new Runnable() {
            @Override
            public void run() {
                final List<FileItem> imgs = new ArrayList<FileItem>();
                final List<FileItem> auds = new ArrayList<FileItem>();
                final List<FileItem> vids = new ArrayList<FileItem>();
                final List<FileItem> docs = new ArrayList<FileItem>();
                final List<FileItem> recents = new ArrayList<FileItem>();
                final Set<String> seenFiles = new HashSet<String>();
                final int[] found = {0};
                final long[] lastPost = {0};
                final boolean showHidden = Ui.showHiddenFiles;
                final boolean includeAppCache = showAppCache;
                for (File root : roots) {
                    if (token != scanToken) return;
                    if (root == null || !root.exists() || !root.isDirectory()) continue;
                    ArrayDeque<File> stack = new ArrayDeque<File>();
                    stack.push(root);
                    while (!stack.isEmpty()) {
                        if (token != scanToken) return;
                        File dir = stack.pop();
                        File[] arr;
                        try {
                            arr = dir.listFiles();
                        } catch (Throwable t) {
                            arr = null;
                        }
                        if (arr == null) continue;
                        for (File f : arr) {
                            if (f == null) continue;
                            String fn = f.getName();
                            if (fn == null || fn.isEmpty()) continue;
                            String abs = f.getAbsolutePath();
                            if ("lost+found".equalsIgnoreCase(fn)) continue;
                            boolean cachePath = isAppCachePath(abs);
                            boolean hiddenName = fn.startsWith(".");
                            if (!includeAppCache) {
                                // 应用缓存关闭：所有隐藏文件/目录（.thumbnails、.cache、各应用点开头目录）都不进入资源库
                                if (hiddenName || cachePath) continue;
                            } else if (!showHidden && hiddenName && !cachePath) {
                                continue;
                            }
                            boolean isDir;
                            try {
                                isDir = f.isDirectory();
                            } catch (Throwable t) {
                                isDir = false;
                            }
                            if (isDir) {
                                stack.push(f);
                                continue;
                            }
                            if (!seenFiles.add(abs)) continue;
                            found[0]++;
                            FileItem it;
                            try {
                                it = FileItem.local(f);
                            } catch (Throwable t) {
                                continue;
                            }
                            String ext = extOf(fn);
                            if (isImageExt(ext)) imgs.add(it);
                            else if (isAudioExt(ext)) auds.add(it);
                            else if (isVideoExt(ext)) vids.add(it);
                            else if (isDocExt(ext)) docs.add(it);
                            recents.add(it);
                            long now = System.currentTimeMillis();
                            if (now - lastPost[0] > 350) {
                                lastPost[0] = now;
                                final int cnt = found[0];
                                act.ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        updateScanProgress(token, cnt);
                                    }
                                });
                            }
                        }
                        if (found[0] > 200000) break;
                    }
                    if (found[0] > 200000) break;
                }
                if (token != scanToken) return;
                sortByTimeDesc(imgs);
                sortByTimeDesc(auds);
                sortByTimeDesc(vids);
                sortByTimeDesc(docs);
                sortByTimeDesc(recents);
                if (recents.size() > 300) {
                    recents.subList(300, recents.size()).clear();
                }
                final List<FileItem> fimgs = imgs, fauds = auds, fvids = vids, fdocs = docs, frecents = recents;
                final int total = found[0];
                act.ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != scanToken) return;
                        cats[CAT_IMAGE] = fimgs;
                        cats[CAT_AUDIO] = fauds;
                        cats[CAT_VIDEO] = fvids;
                        cats[CAT_DOC] = fdocs;
                        cats[CAT_RECENT] = frecents;
                        scanning = false;
                        scanned = true;
                        totalScanned = total;
                        updateHomeInfo();
                        if (currentCat >= 0) bindCategory(true);
                    }
                });
            }
        });
    }

    /** 判断路径是否属于应用缓存 / 应用数据（Android 目录、隐藏缓存目录、缩略图、应用商店缓存等） */
    private static boolean isAppCachePath(String abs) {
        if (abs == null) return false;
        String p = abs.replace('\\', '/').toLowerCase(Locale.ROOT);
        // 整个 Android 目录都为应用数据/应用缓存（Android/data、Android/obb、Android/media 等）
        if (p.contains("/android/") || p.endsWith("/android")) return true;
        String[] segs = p.split("/");
        for (String seg : segs) {
            if (seg.isEmpty()) continue;
            if (seg.contains("cache") || seg.contains("thumb") || seg.contains("appstore")
                    || seg.contains("appmarket") || seg.contains("app_store")
                    || seg.contains("应用商店") || seg.contains("应用商城") || seg.contains("软件商店")
                    || seg.contains("icon_cache") || seg.contains("image_cache")
                    || seg.equals("tmp") || seg.equals("temp") || seg.equals("temporary")
                    || seg.equals("glide") || seg.equals("okhttp") || seg.equals("picasso")
                    || seg.equals("imageloader") || seg.equals("image_loader") || seg.equals("lottie")
                    || seg.equals("webview") || seg.equals("code_cache") || seg.equals("no_backup")
                    || seg.equals("databases") || seg.equals("shared_prefs")
                    || seg.equals("crash") || seg.equals("crashlog") || seg.equals("logs")
                    || seg.equals("debug") || seg.equals("traces") || seg.equals("anr")) {
                return true;
            }
        }
        return false;
    }

    private List<File> collectStorageRoots() {
        List<File> roots = new ArrayList<File>();
        Set<String> seen = new LinkedHashSet<String>();
        try {
            File base = Environment.getExternalStorageDirectory();
            if (base != null && !seen.contains(base.getAbsolutePath())) {
                seen.add(base.getAbsolutePath());
                roots.add(base);
            }
        } catch (Throwable ignored) {
        }
        try {
            File[] dirs = act.getExternalFilesDirs(null);
            if (dirs != null) {
                for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    int idx = p.indexOf("/Android/data/");
                    String root = idx > 0 ? p.substring(0, idx) : p;
                    if (seen.add(root)) roots.add(new File(root));
                }
            }
        } catch (Throwable ignored) {
        }
        return roots;
    }

    private static void sortByTimeDesc(List<FileItem> list) {
        Collections.sort(list, new Comparator<FileItem>() {
            @Override
            public int compare(FileItem a, FileItem b) {
                int r = Long.compare(b.mtime, a.mtime);
                if (r != 0) return r;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static String extOf(String name) {
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isImageExt(String e) {
        return e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("gif") || e.equals("webp")
                || e.equals("bmp") || e.equals("heic") || e.equals("heif") || e.equals("tif") || e.equals("tiff");
    }

    private static boolean isAudioExt(String e) {
        return e.equals("mp3") || e.equals("flac") || e.equals("wav") || e.equals("aac") || e.equals("ogg")
                || e.equals("oga") || e.equals("opus") || e.equals("m4a") || e.equals("m4b") || e.equals("wma")
                || e.equals("ape") || e.equals("amr") || e.equals("mid") || e.equals("midi");
    }

    private static boolean isVideoExt(String e) {
        return e.equals("mp4") || e.equals("mkv") || e.equals("avi") || e.equals("mov") || e.equals("wmv")
                || e.equals("flv") || e.equals("ts") || e.equals("m4v") || e.equals("3gp") || e.equals("rmvb")
                || e.equals("rm") || e.equals("webm") || e.equals("mpg") || e.equals("mpeg");
    }

    private static boolean isDocExt(String e) {
        return e.equals("txt") || e.equals("md") || e.equals("json") || e.equals("xml") || e.equals("csv")
                || e.equals("ini") || e.equals("conf") || e.equals("html") || e.equals("htm") || e.equals("pdf")
                || e.equals("doc") || e.equals("docx") || e.equals("xls") || e.equals("xlsx") || e.equals("ppt")
                || e.equals("pptx") || e.equals("log") || e.equals("epub") || e.equals("rtf") || e.equals("odt")
                || e.equals("ods") || e.equals("odp");
    }

    // ==================== 列表 / 九宫格适配器 ====================

    private class LibraryAdapter extends BaseAdapter {
        private List<FileItem> items = new ArrayList<FileItem>();
        private boolean grid = false;
        final Set<String> selected = new LinkedHashSet<String>();
        boolean selecting = false;

        void setItems(List<FileItem> list) {
            items = list == null ? new ArrayList<FileItem>() : list;
            // 只保留仍在当前列表里的勾选项（切换视图模式时保持勾选，重新扫描/换分类时清掉失效项）
            Set<String> keep = new HashSet<String>();
            for (FileItem it : items) {
                if (it != null && selected.contains(it.key())) keep.add(it.key());
            }
            selected.clear();
            selected.addAll(keep);
            selecting = !selected.isEmpty();
            notifyDataSetChanged();
            updateSelectionBar();
        }

        void toggleSelect(FileItem it) {
            if (it == null) return;
            boolean was = selecting;
            if (selected.contains(it.key())) selected.remove(it.key());
            else selected.add(it.key());
            selecting = !selected.isEmpty();
            notifyDataSetChanged();
            updateSelectionBar();
            if (!was && selecting) Ui.toast(act, "已勾选 1 项：可继续点选多项，或用下方「属性」「所在位置」");
        }

        /** 点条目右侧勾选框：未勾选时直接勾上该项，已在勾选时切换 */
        void clickCheck(FileItem it) {
            if (it == null) return;
            if (!selecting) {
                selecting = true;
                selected.add(it.key());
                notifyDataSetChanged();
                updateSelectionBar();
                Ui.toast(act, "已勾选 1 项：可继续点选多项，或用下方「属性」「所在位置」");
            } else {
                toggleSelect(it);
            }
        }

        void selectAll() {
            selecting = true;
            selected.clear();
            for (FileItem it : items) {
                if (it != null) selected.add(it.key());
            }
            notifyDataSetChanged();
            updateSelectionBar();
        }

        void clearSelection() {
            if (selected.isEmpty() && !selecting) return;
            selected.clear();
            selecting = false;
            notifyDataSetChanged();
            updateSelectionBar();
        }

        List<FileItem> selectedItems() {
            List<FileItem> out = new ArrayList<FileItem>();
            for (FileItem it : items) {
                if (it != null && selected.contains(it.key())) out.add(it);
            }
            return out;
        }

        void setGrid(boolean g) {
            if (grid == g) return;
            grid = g;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView != null && convertView.getTag() instanceof Holder) {
                h = (Holder) convertView.getTag();
                if (h.isGrid != grid) h = null;
            } else {
                h = null;
            }
            if (h == null) {
                h = grid ? buildGrid() : buildRow();
                h.root.setTag(h);
                convertView = h.root;
            }
            final FileItem it = items.get(position);
            h.name.setText(it.name);
            String time = it.mtime > 0 ? Ui.fmtTime(it.mtime) : "";
            if (grid) {
                if (Ui.showFileSize) h.info.setText(Ui.fmtSize(it.size));
                else h.info.setText(time);
            } else {
                String parentName = "";
                try {
                    File f = new File(it.path);
                    File p = f.getParentFile();
                    if (p != null) parentName = p.getName();
                } catch (Throwable ignored) {
                }
                StringBuilder sb = new StringBuilder();
                if (Ui.showFileSize) sb.append(Ui.fmtSize(it.size));
                if (!time.isEmpty()) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(time);
                }
                if (!parentName.isEmpty()) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(parentName);
                }
                h.info.setText(sb.toString());
            }
            boolean isSel = selected.contains(it.key());
            if (isSel) {
                h.root.setBackground(Ui.roundBg(Ui.COLOR_SELECT, Ui.COLOR_PRIMARY, 0, act));
            } else if (grid) {
                h.root.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, act));
            } else {
                h.root.setBackgroundColor(position % 2 == 0 ? Ui.COLOR_BG : Ui.COLOR_ROW_ALT);
            }
            if (h.check != null) {
                h.check.setText(isSel ? "✓" : "");
                h.check.setBackground(Ui.checkBoxBg(act, isSel));
                h.check.setTag(it);
            }
            bindThumb(h, it);
            h.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selecting || selected.contains(it.key())) {
                        toggleSelect(it);
                        return;
                    }
                    List<FileItem> snap = new ArrayList<FileItem>(items);
                    act.openLibraryFile(snap, it);
                }
            });
            h.root.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    toggleSelect(it);
                    return true;
                }
            });
            return h.root;
        }

        private void bindThumb(final Holder h, final FileItem it) {
            final ImageView iv = h.thumb;
            final TextView ic = h.icon;
            ic.setText(it.emoji());
            ic.setTextSize(grid ? 23f : 15f);
            boolean thumbsOn = Ui.showThumbnails && it.hasThumbnail();
            if (thumbsOn && ThumbLoader.cached(it) != null) {
                String key = ThumbLoader.keyOf(it);
                iv.setTag(key);
                iv.setImageBitmap(ThumbLoader.cached(it));
                iv.setVisibility(View.VISIBLE);
                ic.setVisibility(View.GONE);
            } else if (thumbsOn) {
                final String key = ThumbLoader.keyOf(it);
                iv.setTag(key);
                iv.setImageDrawable(null);
                iv.setVisibility(View.INVISIBLE);
                ic.setVisibility(View.VISIBLE);
                ThumbLoader.request(it, new ThumbLoader.Callback() {
                    @Override
                    public void onThumb(String k, Bitmap bmp) {
                        if (bmp != null && k.equals(iv.getTag()) && Ui.showThumbnails) {
                            iv.setImageBitmap(bmp);
                            iv.setVisibility(View.VISIBLE);
                            ic.setVisibility(View.GONE);
                        }
                    }
                });
            } else {
                iv.setTag(null);
                iv.setImageDrawable(null);
                iv.setVisibility(View.INVISIBLE);
                ic.setVisibility(View.VISIBLE);
            }
        }

        private FrameLayout makeThumbBox(int sizeDp) {
            FrameLayout box = new FrameLayout(act);
            int s = Ui.dp(act, sizeDp);
            box.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            ImageView thumb = new ImageView(act);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            EmojiTextView icon = new EmojiTextView(act);
            Ui.styleEmoji(icon, true);
            box.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return box;
        }

        private Holder buildRow() {
            Holder h = new Holder();
            h.isGrid = false;
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(act, 46));
            row.setPadding(Ui.dp(act, 8), Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4));
            row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout iconBox = new FrameLayout(act);
            iconBox.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 32), Ui.dp(act, 32)));
            ImageView thumb = new ImageView(act);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            EmojiTextView icon = new EmojiTextView(act);
            icon.setTextSize(15f);
            Ui.styleEmoji(icon, true);
            iconBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(iconBox);

            LinearLayout textBox = new LinearLayout(act);
            textBox.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tbp.leftMargin = Ui.dp(act, 7);
            textBox.setLayoutParams(tbp);
            TextView name = new TextView(act);
            name.setTextSize(12.5f);
            name.setTextColor(Ui.COLOR_TEXT);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            TextView info = new TextView(act);
            info.setTextSize(10f);
            info.setTextColor(Ui.COLOR_SUB);
            info.setSingleLine(true);
            info.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            textBox.addView(name);
            textBox.addView(info);
            row.addView(textBox);

            TextView check = new TextView(act);
            check.setTextSize(11.5f);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            check.setTextColor(0xFFFFFFFF);
            check.setGravity(Gravity.CENTER);
            int cbSize = Ui.dp(act, 18);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cbSize, cbSize);
            cp.leftMargin = Ui.dp(act, 4);
            cp.rightMargin = Ui.dp(act, 2);
            check.setLayoutParams(cp);
            check.setClickable(true);
            check.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Object tag = v.getTag();
                    if (tag instanceof FileItem) clickCheck((FileItem) tag);
                }
            });
            row.addView(check);

            h.root = row;
            h.thumb = thumb;
            h.icon = icon;
            h.name = name;
            h.info = info;
            h.check = check;
            return h;
        }

        private Holder buildGrid() {
            Holder h = new Holder();
            h.isGrid = true;
            FrameLayout root = new FrameLayout(act);
            root.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(Ui.dp(act, 3), Ui.dp(act, 5), Ui.dp(act, 3), Ui.dp(act, 5));
            root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout thumbBox = new FrameLayout(act);
            int boxSize = Ui.dp(act, 58);
            thumbBox.setLayoutParams(new LinearLayout.LayoutParams(boxSize, boxSize));
            thumbBox.setBackgroundColor(Ui.COLOR_ROW_ALT);
            ImageView thumb = new ImageView(act);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            EmojiTextView icon = new EmojiTextView(act);
            icon.setTextSize(23f);
            Ui.styleEmoji(icon, true);
            thumbBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            col.addView(thumbBox);

            TextView name = new TextView(act);
            name.setTextSize(10.5f);
            name.setTextColor(Ui.COLOR_TEXT);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(act, 3);
            col.addView(name, nlp);

            TextView info = new TextView(act);
            info.setTextSize(9f);
            info.setTextColor(Ui.COLOR_SUB);
            info.setGravity(Gravity.CENTER);
            info.setSingleLine(true);
            info.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(info, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView check = new TextView(act);
            check.setTextSize(10f);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            check.setTextColor(0xFFFFFFFF);
            check.setGravity(Gravity.CENTER);
            int cbSize = Ui.dp(act, 16);
            FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cbSize, cbSize, Gravity.TOP | Gravity.END);
            cp.topMargin = Ui.dp(act, 4);
            cp.rightMargin = Ui.dp(act, 4);
            root.addView(check, cp);
            check.setClickable(true);
            check.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Object tag = v.getTag();
                    if (tag instanceof FileItem) clickCheck((FileItem) tag);
                }
            });

            h.root = root;
            h.thumb = thumb;
            h.icon = icon;
            h.name = name;
            h.info = info;
            h.check = check;
            return h;
        }
    }

    private static class Holder {
        boolean isGrid;
        View root;
        ImageView thumb;
        TextView icon;
        TextView name;
        TextView info;
        TextView check;
    }
}
