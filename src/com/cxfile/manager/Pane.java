package com.cxfile.manager;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ListView;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public class Pane {
    public interface Host {
        void onPaneActivated(Pane p);

        void onSelectionChanged(Pane p);

        void openItem(Pane p, FileItem it);
    }

    public final MainActivity act;
    public final boolean isLeft;
    public final LinearLayout view;
    public final LinearLayout headerBar;
    public final TextView header;
    public final ProgressBar headerSpinner;
    private boolean loading = false;
    public final ListView list;
    public final GridView grid;
    public final LinearLayout bigCard;
    private final TextView bigIcon;
    private final TextView bigName;
    private final TextView bigPath;
    private final TextView valSize;
    private final TextView valDirs;
    private final TextView valFiles;
    private final TextView valDate;
    private final TextView labSize;
    private final TextView labDirs;
    private final TextView labFiles;
    private final TextView labDate;
    private LinearLayout searchDateRow;
    private TextView valDateMin, valDateMax, labDateMin, labDateMax;
    /** 当前窗格是否正在展示搜索结果（搜索覆盖当前目录列表，返回/刷新/进目录后退出） */
    public boolean searchMode = false;
    public boolean searchRunning = false;
    public MainActivity.SearchSpec activeSearch = null;
    private int bigCardToken = 0;
    private DirStats stats;
    public final TextView empty;
    public final PaneAdapter adapter;
    public Location loc;
    private boolean gridMode = false;
    private int loadToken = 0;
    /** 最近一次目录加载是否因超时结束（刷新按钮据此提示“刷新超时”） */
    public boolean lastLoadTimedOut = false;

    /** 回调包装：保证对上层（如刷新按钮）只回调一次，回调内异常不影响界面 */
    private static final class Once implements Runnable {
        private Runnable inner;
        private boolean ran;

        Once(Runnable r) {
            inner = r;
        }

        @Override
        public void run() {
            if (ran) return;
            ran = true;
            Runnable r = inner;
            inner = null;
            if (r != null) {
                try {
                    r.run();
                } catch (Throwable ignored) {
                }
            }
        }
    }
    /** 待定位并高亮的条目 key（从搜索结果「长按定位」时设置，下一次加载完成后生效） */
    private String pendingRevealKey = null;
    /** 0名称↑ 1名称↓ 2大小↑ 3大小↓ 4时间↑ 5时间↓ 6类型↑ 7类型↓ */
    public int sortMode = 0;

    // ===== 窗格内压缩包预览（不抢占整个屏幕，双栏时只占当前窗格；九宫格模式同样用九宫格展示） =====
    public final FrameLayout rootBox;
    public File archiveFile = null;
    // 远端（SMB）压缩包：远程随机读取，不下载整个压缩包
    public String archiveSmbServerId = null;
    public String archiveSmbShare = null;
    public String archiveSmbRel = null;
    public String archiveSmbName = null;
    public String archiveDir = "";
    public String archiveErr = null;
    private boolean archiveLoading = false;
    private List<ZipUtil.EntryInfo> archiveEntries = new ArrayList<>();
    private View previewOverlay = null;
    // 压缩包内多图预览：缩放 + 左右切换
    private int previewToken = 0;
    private TextView previewTitleView;
    private TextView previewLoadingView;
    private ZoomableImageView previewImageView;
    private ChevronView previewArrowL, previewArrowR;
    private final List<FileItem> previewItems = new ArrayList<>();
    private int previewIdx = 0;

    public boolean isSmbArchive() {
        return archiveSmbRel != null;
    }

    public boolean inArchive() {
        return archiveFile != null || archiveSmbRel != null;
    }

    /** 当前预览的压缩包显示名（只显示文件名，不带路径） */
    public String arcName() {
        if (archiveFile != null) return archiveFile.getName();
        return archiveSmbName == null ? "压缩包" : archiveSmbName;
    }

    /** 当前压缩包在远端共享里的父目录（带 /） */
    public String arcSmbParentDir() {
        if (archiveSmbRel == null) return "";
        int i = archiveSmbRel.lastIndexOf('/');
        return i < 0 ? "" : archiveSmbRel.substring(0, i + 1);
    }

    // ===== 滚动位置记忆：进入子目录/打开文件返回后回到原来的滑动位置（并持久化，进程被系统回收后仍记得） =====
    private static final java.util.HashMap<String, int[]> scrollMem = new java.util.HashMap<>();
    private static boolean scrollMemLoaded = false;
    private boolean scrollUserTouched = false;
    private int scrollRestoreGen = 0;
    private boolean skipNextLoadSave = false;
    /** 正在对齐滚动位置：期间不把过渡状态写回记忆，也不启动第二套恢复 */
    private boolean scrollRestoreActive = false;

    private static synchronized void loadScrollMem(android.content.Context c) {
        if (scrollMemLoaded) return;
        scrollMemLoaded = true;
        try {
            String data = c.getSharedPreferences("cx_scroll", android.content.Context.MODE_PRIVATE).getString("data", "");
            if (data == null || data.isEmpty()) return;
            for (String line : data.split("\n")) {
                if (line.isEmpty()) continue;
                String[] parts = line.split(",");
                if (parts.length != 3) continue;
                try {
                    String key = new String(android.util.Base64.decode(parts[0], android.util.Base64.NO_WRAP), "UTF-8");
                    scrollMem.put(key, new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2])});
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void persistScrollMem(android.content.Context c) {
        try {
            StringBuilder sb = new StringBuilder();
            for (java.util.Map.Entry<String, int[]> e : scrollMem.entrySet()) {
                if (e.getValue() == null) continue;
                String k = android.util.Base64.encodeToString(e.getKey().getBytes("UTF-8"), android.util.Base64.NO_WRAP);
                sb.append(k).append(',').append(e.getValue()[0]).append(',').append(e.getValue()[1]).append('\n');
            }
            c.getSharedPreferences("cx_scroll", android.content.Context.MODE_PRIVATE).edit().putString("data", sb.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    private String currentScrollKey() {
        if (archiveFile != null) return "A:" + archiveFile.getAbsolutePath() + "#" + archiveDir;
        if (archiveSmbRel != null) return "A:smb:" + archiveSmbServerId + "/" + archiveSmbShare + "/" + archiveSmbRel + "#" + archiveDir;
        if (loc == null) return null;
        if (loc.type == Location.LOCAL) return "L:" + loc.path;
        if (loc.type == Location.SMB_SHARE) return (loc.netProto > 0 ? ("N" + loc.netProto + ":") : "S:") + loc.serverId + "|" + loc.share + "|" + loc.path;
        return "X:" + loc.type + ":" + loc.serverId + ":" + loc.path;
    }

    /** 记录当前窗格列表/九宫格的滚动位置 */
    public void saveScroll() {
        if (scrollRestoreActive) return;
        String key = currentScrollKey();
        if (key == null) return;
        try {
            int pos;
            int top;
            View first;
            if (gridMode) {
                first = grid.getChildAt(0);
                pos = grid.getFirstVisiblePosition();
                top = first == null ? 0 : (first.getTop() - grid.getPaddingTop());
            } else {
                first = list.getChildAt(0);
                pos = list.getFirstVisiblePosition();
                top = first == null ? 0 : (first.getTop() - list.getPaddingTop());
            }
            if (pos < 0) pos = 0;
            // 数据还没加载出来 / 视图还没布局时不要把已记住的位置覆盖成 0
            if (adapter == null || adapter.getCount() <= 0 || first == null) return;
            int[] old = scrollMem.get(key);
            if (old != null && old[0] == pos && old[1] == top) return;
            if (scrollMem.size() > 600) scrollMem.clear();
            scrollMem.put(key, new int[]{pos, top});
            persistScrollMem(act);
        } catch (Throwable ignored) {
        }
    }

    private android.view.ViewTreeObserver.OnPreDrawListener scrollPreDraw;

    private void removeScrollPreDraw() {
        if (scrollPreDraw == null) return;
        try {
            View t = gridMode ? grid : list;
            if (t != null && t.getViewTreeObserver().isAlive()) {
                t.getViewTreeObserver().removeOnPreDrawListener(scrollPreDraw);
            }
        } catch (Throwable ignored) {
        }
        scrollPreDraw = null;
    }

    private void endScrollRestore() {
        removeScrollPreDraw();
        scrollRestoreActive = false;
    }

    /**
     * 参考 CX 文件管理器的做法：不靠“回到顶部后再延时滑下去”，而是把滚动位置当成加载结果的一部分——
     * 数据一换上去就在同一个 UI 消息里立刻 setSelection/setSelectionFromTop 把目标行钉进视口，
     * 再在首帧绘制前的 OnPreDraw 里用 scrollListBy 补齐那一行被切掉的像素并跳过未对齐帧；
     * 全程只做一次，不再用延时重试去二次拨动列表（延时重试就是之前“抽搐 / 先闪顶部再跳到底部”的来源）。
     */
    private void restoreScroll(final String key) {
        if (key == null) return;
        final int[] saved = scrollMem.get(key);
        if (saved == null) {
            // 目标层没有记忆位置：取消上一次还没结束的恢复，避免旧监听器影响新目录
            scrollRestoreGen++;
            removeScrollPreDraw();
            scrollRestoreActive = false;
            return;
        }
        final int[] gen = {++scrollRestoreGen};
        scrollUserTouched = false;
        removeScrollPreDraw();
        if (adapter == null || adapter.getCount() <= 0) { scrollRestoreActive = false; return; }
        final AbsListView target = gridMode ? grid : list;
        if (target == null) return;
        final int rpos = Math.max(0, Math.min(saved[0], adapter.getCount() - 1));
        final int top = saved[1];
        scrollRestoreActive = true;
        // 关键一步（CX 做法）：和 setItems 在同一个 UI 消息里立刻定位，下一帧首布局就在目标附近，不会从顶部开始画
        if (gridMode) {
            grid.setSelection(rpos);
        } else {
            list.setSelectionFromTop(rpos, top);
        }
        final int[] tries = {0};
        final android.view.ViewTreeObserver.OnPreDrawListener l = new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (gen[0] != scrollRestoreGen || scrollUserTouched) {
                    endScrollRestore();
                    return true;
                }
                try {
                    if (adapter == null || adapter.getCount() <= 0) {
                        endScrollRestore();
                        return true;
                    }
                    int p = Math.max(0, Math.min(rpos, adapter.getCount() - 1));
                    if (gridMode) {
                        // 九宫格：setSelection 只能把目标行带到顶部，y 偏移被忽略，这里在首帧前用 scrollListBy 补齐像素
                        int idx = p - grid.getFirstVisiblePosition();
                        if (idx >= 0 && idx < grid.getChildCount()) {
                            View cv = grid.getChildAt(idx);
                            int curTop = cv.getTop() - grid.getPaddingTop();
                            // scrollListBy 正数 = 内容上移（露出更后面的条目）。目标 top 通常为负（首行被顶部切掉），
                            // 所以需要上移 curTop - top 像素，而不是反过来。
                            int adjust = curTop - top;
                            if (Math.abs(adjust) <= 1 || ++tries[0] > 6) {
                                endScrollRestore();
                                return true;
                            }
                            grid.scrollListBy(adjust);
                            return false; // 跳过还没对齐的这一帧
                        }
                        if (++tries[0] > 8) {
                            endScrollRestore();
                            return true;
                        }
                        grid.setSelection(p);
                        return false;
                    } else {
                        // 单/双列表：setSelectionFromTop 原生支持任意偏移
                        if (isListAt(p, top) || ++tries[0] > 4 || isListClampedAtBottom(p, top)) {
                            endScrollRestore();
                            return true;
                        }
                        list.setSelectionFromTop(p, top);
                        return false;
                    }
                } catch (Throwable t) {
                    endScrollRestore();
                    return true;
                }
            }
        };
        scrollPreDraw = l;
        target.getViewTreeObserver().addOnPreDrawListener(l);
        // 兜底：视图被隐藏/未附着导致 preDraw 一直不来时，解除恢复中标记，避免挡住后续正常保存
        target.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (gen[0] == scrollRestoreGen && scrollRestoreActive) endScrollRestore();
            }
        }, 700);
    }

    /** 压缩包内切换目录后：有该层记忆就恢复原位置，没有就明确回到顶部 */
    private void restoreArchiveScrollAfterRows(final String key) {
        if (key != null && scrollMem.containsKey(key)) {
            restoreScroll(key);
            return;
        }
        scrollRestoreGen++;
        removeScrollPreDraw();
        scrollRestoreActive = false;
        try {
            if (gridMode) {
                if (grid.getCount() > 0) grid.setSelection(0);
            } else {
                if (list.getCount() > 0) list.setSelection(0);
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean isListAt(int pos, int top) {
        int f = list.getFirstVisiblePosition();
        if (f != pos) return false;
        View c = list.getChildAt(0);
        if (c == null) return false;
        int curTop = c.getTop() - list.getPaddingTop();
        return Math.abs(curTop - top) <= 1;
    }

    /** 已经滑到最底部、位置被系统夹住时，不再为了凑像素反复 setSelectionFromTop */
    private boolean isListClampedAtBottom(int pos, int top) {
        if (list.getCount() <= 0) return true;
        if (list.getFirstVisiblePosition() + list.getChildCount() < adapter.getCount()) return false;
        View last = list.getChildAt(list.getChildCount() - 1);
        if (last == null) return false;
        int bottomGap = list.getHeight() - list.getPaddingBottom() - last.getBottom();
        return bottomGap <= 2;
    }

    /** 刷新前后条目完全一致时直接复用旧列表，不 notifyDataSetChanged、不重排，也就不会有任何闪动 */
    private static boolean sameItems(List<FileItem> a, List<FileItem> b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            FileItem x = a.get(i), y = b.get(i);
            if (x == y) continue;
            if (x == null || y == null) return false;
            if (x.isDir != y.isDir || x.isServerNode != y.isServerNode || x.isShareNode != y.isShareNode) return false;
            if (x.isSmb != y.isSmb || x.netProto != y.netProto || !eq(x.serverId, y.serverId)) return false;
            if (x.kind != y.kind || x.size != y.size || x.mtime != y.mtime) return false;
            if (!eq(x.name, y.name) || !eq(x.path, y.path) || !eq(x.share, y.share)) return false;
        }
        return true;
    }

    private static boolean eq(String x, String y) {
        return x == null ? y == null : x.equals(y);
    }

    private void clearArchiveFields() {
        archiveFile = null;
        archiveSmbServerId = null;
        archiveSmbShare = null;
        archiveSmbRel = null;
        archiveSmbName = null;
        archiveDir = "";
        archiveErr = null;
        archiveLoading = false;
        archiveEntries = new ArrayList<>();
        archivePasswordAsked = false;
    }

    private boolean archivePasswordAsked = false;

    public boolean isArchiveLoading() {
        return archiveLoading;
    }

    /** 压缩包当前层目录下的条目（含隐含目录），用于显示/选择 */
    static class ArcRow {
        String path;
        String name;
        boolean isDir;
        long size;
    }

    public Pane(MainActivity act, boolean isLeft) {
        loadScrollMem(act);
        this.act = act;
        this.isLeft = isLeft;
        view = new LinearLayout(act);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setBackgroundColor(Ui.COLOR_BG);

        // 窗格路径条：路径文字 + 右侧加载转圈（进入大文件夹 / 网络目录加载期间显示）
        headerBar = new LinearLayout(act);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setBackgroundColor(Ui.COLOR_HEADER_BG);
        header = new TextView(act);
        header.setTextSize(10.5f);
        header.setSingleLine(true);
        header.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        header.setPadding(Ui.dp(act, 7), Ui.dp(act, 3), Ui.dp(act, 2), Ui.dp(act, 3));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setTextColor(Ui.COLOR_HEADER_TEXT);
        headerBar.addView(header, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        headerSpinner = new ProgressBar(act, null, android.R.attr.progressBarStyleSmall);
        headerSpinner.setIndeterminate(true);
        try {
            headerSpinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.COLOR_HEADER_TEXT));
        } catch (Throwable ignored) {
        }
        headerSpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams hsp = new LinearLayout.LayoutParams(Ui.dp(act, 16), Ui.dp(act, 16));
        hsp.rightMargin = Ui.dp(act, 7);
        headerBar.addView(headerSpinner, hsp);
        view.addView(headerBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(act, 26)));
        headerBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.onPaneActivated(Pane.this);
                act.onHeaderClicked(Pane.this);
            }
        });

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        view.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 九宫格模式顶部：当前文件夹信息卡（大小 / 创建日期 / 文件夹数 / 文件数）
        bigCard = new LinearLayout(act);
        bigCard.setOrientation(LinearLayout.VERTICAL);
        bigCard.setBackground(Ui.roundBg(Ui.COLOR_CARD_BG, Ui.COLOR_CARD_BORDER, 0, act));
        bigCard.setPadding(Ui.dp(act, 10), Ui.dp(act, 9), Ui.dp(act, 10), Ui.dp(act, 9));
        bigCard.setVisibility(View.GONE);

        LinearLayout bigRow = new LinearLayout(act);
        bigRow.setOrientation(LinearLayout.HORIZONTAL);
        bigRow.setGravity(Gravity.CENTER_VERTICAL);
        bigIcon = new EmojiTextView(act);
        bigIcon.setText("📁");
        bigIcon.setTextSize(26);
        Ui.styleEmoji(bigIcon, false);
        bigRow.addView(bigIcon, new LinearLayout.LayoutParams(Ui.dp(act, 38), Ui.dp(act, 38)));
        LinearLayout bigTexts = new LinearLayout(act);
        bigTexts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btlp.leftMargin = Ui.dp(act, 9);
        bigTexts.setLayoutParams(btlp);
        bigName = new TextView(act);
        bigName.setTextSize(13.5f);
        bigName.setTypeface(Typeface.DEFAULT_BOLD);
        bigName.setTextColor(Ui.COLOR_TEXT);
        bigName.setSingleLine(true);
        bigName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bigPath = new TextView(act);
        bigPath.setTextSize(9.5f);
        bigPath.setTextColor(Ui.COLOR_SUB);
        bigPath.setSingleLine(true);
        bigPath.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bigTexts.addView(bigName);
        bigTexts.addView(bigPath);
        bigRow.addView(bigTexts);
        bigCard.addView(bigRow);

        LinearLayout statRow = new LinearLayout(act);
        statRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srp.topMargin = Ui.dp(act, 8);
        TextView[] tmpLab = new TextView[1];
        valSize = addStatCell(act, statRow, "总大小", tmpLab); labSize = tmpLab[0];
        valDirs = addStatCell(act, statRow, "文件夹", tmpLab); labDirs = tmpLab[0];
        valFiles = addStatCell(act, statRow, "文件", tmpLab); labFiles = tmpLab[0];
        valDate = addStatCell(act, statRow, "创建日期", tmpLab); labDate = tmpLab[0];
        bigCard.addView(statRow, srp);

        // 搜索结果的第二行统计：最早/最晚创建时间（普通目录信息卡隐藏）
        searchDateRow = new LinearLayout(act);
        searchDateRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sdrp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sdrp.topMargin = Ui.dp(act, 6);
        valDateMin = addStatCell(act, searchDateRow, "最早创建", tmpLab); labDateMin = tmpLab[0];
        valDateMax = addStatCell(act, searchDateRow, "最晚创建", tmpLab); labDateMax = tmpLab[0];
        searchDateRow.setVisibility(View.GONE);
        bigCard.addView(searchDateRow, sdrp);

        LinearLayout.LayoutParams bigLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bigLp.leftMargin = Ui.dp(act, 3);
        bigLp.rightMargin = Ui.dp(act, 3);
        bigLp.topMargin = Ui.dp(act, 4);
        bigLp.bottomMargin = Ui.dp(act, 4);
        body.addView(bigCard, bigLp);

        FrameLayout box = new FrameLayout(act);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        body.addView(box, boxLp);

        list = new ListView(act);
        list.setDivider(PaneAdapter.divider(Ui.COLOR_DIVIDER));
        list.setDividerHeight(1);
        list.setCacheColorHint(Ui.COLOR_BG);
        list.setVerticalScrollBarEnabled(true);
        list.setFastScrollEnabled(false);
        box.addView(list, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        grid = new GridView(act);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(Ui.dp(act, 2));
        grid.setVerticalSpacing(Ui.dp(act, 2));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setPadding(Ui.dp(act, 3), Ui.dp(act, 4), Ui.dp(act, 3), Ui.dp(act, 4));
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Ui.COLOR_BG);
        grid.setVerticalScrollBarEnabled(true);
        grid.setVisibility(View.GONE);
        box.addView(grid, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        empty = new TextView(act);
        empty.setTextSize(12.5f);
        empty.setTextColor(Ui.COLOR_SUB);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16));
        box.addView(empty, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        adapter = new PaneAdapter(act, this);
        list.setAdapter(adapter);
        android.widget.AbsListView.OnScrollListener touchWatch = new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int scrollState) {
                if (scrollState == android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) {
                    scrollUserTouched = true;
                    scrollRestoreGen++;
                    endScrollRestore();
                }
            }

            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
            }
        };
        list.setOnScrollListener(touchWatch);
        grid.setOnScrollListener(touchWatch);

        // 像 MT 管理器一样：点窗格任意位置（包括空白区）即激活该窗格
        View.OnTouchListener activateTouch = new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    act.onPaneActivated(Pane.this);
                }
                return false;
            }
        };
        list.setOnTouchListener(activateTouch);

        AdapterView.OnItemClickListener itemClick = new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View v, int position, long id) {
                if (position < 0 || position >= adapter.items.size()) return;
                handleItemClick(adapter.items.get(position));
            }
        };
        list.setOnItemClickListener(itemClick);
        grid.setOnTouchListener(activateTouch);
        grid.setOnItemClickListener(itemClick);

        AdapterView.OnItemLongClickListener longClick = new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View v, int position, long id) {
                if (position < 0 || position >= adapter.items.size()) return true;
                act.onPaneActivated(Pane.this);
                adapter.toggleSelect(adapter.items.get(position));
                return true;
            }
        };
        list.setOnItemLongClickListener(longClick);
        grid.setOnItemLongClickListener(longClick);

        rootBox = new FrameLayout(act);
        rootBox.setBackgroundColor(Ui.COLOR_BG);
        rootBox.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void handleItemClick(FileItem it) {
        act.onPaneActivated(Pane.this);
        if (inArchive()) {
            if (it.isDir) {
                saveScroll();
                archiveDir = it.path.endsWith("/") ? it.path : (it.path + "/");
                rebuildArchiveRows();
                restoreArchiveScrollAfterRows(currentScrollKey());
                return;
            }
            if (isImageName(it.name) || isTextName(it.name)) {
                showArchivePreview(it);
                return;
            }
            String lowArc = it.name == null ? "" : it.name.toLowerCase(Locale.ROOT);
            if (lowArc.endsWith(".pdf") || lowArc.endsWith(".docx") || MainActivity.isAudioName(lowArc)
                    || MainActivity.isSmbVideoName(lowArc)) {
                Ui.toast(act, "压缩包内暂不支持直接播放/查看此类型，请先解压后再打开");
                return;
            }
            adapter.toggleSelect(it);
            return;
        }
        if (adapter.selecting) {
            adapter.toggleSelect(it);
        } else if (searchMode) {
            // 搜索结果：文件夹直接进入（同时退出搜索）；文件按结果列表打开（媒体可左右切换/播放列表）
            if (it.isDir || it.isServerNode || it.isShareNode) {
                enter(it);
            } else {
                act.openItemFromSearch(Pane.this, it);
            }
        } else if (it.isDir || it.isServerNode || it.isShareNode) {
            enter(it);
        } else {
            act.openItem(Pane.this, it);
        }
    }

    /** 列表 / 九宫格模式切换（九宫格模式顶部显示大预览卡片，下方 3 列网格） */
    public void setGridMode(boolean g) {
        boolean attachedRight = g ? (grid.getAdapter() == adapter) : (list.getAdapter() == adapter);
        if (gridMode == g && attachedRight) {
            refreshBigCard();
            return;
        }
        saveScroll();
        String key = currentScrollKey();
        gridMode = g;
        if (g) {
            list.setAdapter(null);
            grid.setAdapter(adapter);
        } else {
            grid.setAdapter(null);
            list.setAdapter(adapter);
        }
        adapter.setGrid(g);
        list.setVisibility(g ? View.GONE : View.VISIBLE);
        grid.setVisibility(g ? View.VISIBLE : View.GONE);
        bigCard.setVisibility((g || searchMode) ? View.VISIBLE : View.GONE);
        refreshBigCard();
        restoreScroll(key);
    }

    public boolean isGridMode() {
        return gridMode;
    }

    private static TextView addStatCell(android.content.Context c, LinearLayout row, String label, TextView[] labelOut) {
        LinearLayout cell = new LinearLayout(c);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = new TextView(c);
        val.setTextSize(12f);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setTextColor(Ui.COLOR_TEXT);
        val.setGravity(Gravity.CENTER);
        val.setSingleLine(true);
        val.setText("—");
        cell.addView(val, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView lab = new TextView(c);
        lab.setText(label);
        lab.setTextSize(9f);
        lab.setTextColor(Ui.COLOR_SUB);
        lab.setGravity(Gravity.CENTER);
        lab.setSingleLine(true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(c, 1);
        cell.addView(lab, llp);
        if (labelOut != null) labelOut[0] = lab;
        return val;
    }

    /** 当前文件夹统计信息 */
    public static class DirStats {
        public long totalSize = -1;
        public int dirs = 0;
        public int files = 0;
        public long created = 0;
    }

    private DirStats computeStats(Location l, List<FileItem> items) {
        DirStats st = new DirStats();
        if (items == null) return st;
        for (FileItem it : items) {
            if (it.isDir || it.isServerNode || it.isShareNode) st.dirs++;
            else st.files++;
        }
        if (l.type == Location.LOCAL) {
            File dir = new File(l.path);
            long created = dir.lastModified();
            try {
                created = java.nio.file.Files.readAttributes(dir.toPath(), java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();
            } catch (Throwable ignored) {
            }
            st.created = created;
            long total = 0;
            java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
            stack.push(dir);
            int guard = 0;
            while (!stack.isEmpty() && guard < 30000) {
                File d = stack.pop();
                File[] arr = d.listFiles();
                if (arr == null) continue;
                for (File f : arr) {
                    guard++;
                    if (f.isDirectory()) {
                        stack.push(f);
                    } else {
                        total += f.length();
                    }
                }
            }
            st.totalSize = total;
        } else if (l.type == Location.SMB_SHARE) {
            long sum = 0;
            for (FileItem it : items) if (!it.isDir && it.size > 0) sum += it.size;
            st.totalSize = sum;
        }
        return st;
    }

    private void setBigLabels(String size, String dirs, String files, String date) {
        if (labSize != null) labSize.setText(size);
        if (labDirs != null) labDirs.setText(dirs);
        if (labFiles != null) labFiles.setText(files);
        if (labDate != null) labDate.setText(date);
    }

    private long fileCreated(File f) {
        try {
            return java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();
        } catch (Throwable ignored) {
            return f.lastModified();
        }
    }

    /** 勾选条目后：九宫格顶部大卡片改为显示所选文件/文件夹的信息 */
    private void showSelectionBigCard(final int token) {
        final List<FileItem> sel = adapter.selectedItems();
        if (sel.isEmpty()) return;
        if (searchDateRow != null) searchDateRow.setVisibility(View.GONE);
        if (sel.size() > 1) {
            bigIcon.setText("☑");
            bigName.setText("已选 " + sel.size() + " 项");
            bigPath.setText(inArchive() ? ("压缩包 · " + arcName() + (archiveDir.isEmpty() ? "" : " / " + stripSlash(archiveDir)))
                    : (loc == null ? "" : loc.title()));
            setBigLabels("总大小", "文件夹", "文件", "创建日期");
            long sum = 0;
            boolean sizeKnown = true;
            int dirs = 0, files = 0;
            for (FileItem x : sel) {
                if (x.isDir || x.isServerNode || x.isShareNode) dirs++;
                else {
                    files++;
                    if (x.size >= 0) sum += x.size;
                    else sizeKnown = false;
                }
            }
            valSize.setText(sizeKnown ? Ui.fmtSize(sum) : "—");
            valDirs.setText(String.valueOf(dirs));
            valFiles.setText(files > 0 ? String.valueOf(files) : "—");
            valDate.setText("—");
            return;
        }
        final FileItem it = sel.get(0);
        bigIcon.setText(it.emoji());
        bigName.setText("已选：" + it.name);
        setBigLabels("总大小", "文件夹", "文件", "创建日期");
        if (inArchive()) {
            bigPath.setText("压缩包内 · " + arcName() + (it.path == null || it.path.isEmpty() ? "" : " / " + it.path));
            if (!it.isDir) {
                valSize.setText(Ui.fmtSize(it.size));
                valDirs.setText("—");
                valFiles.setText("—");
                valDate.setText("—");
                return;
            }
            // 压缩包内文件夹：从中央目录统计其下所有子文件夹、文件与总大小
            String prefix = it.path == null ? "" : (it.path.endsWith("/") ? it.path : it.path + "/");
            LinkedHashSet<String> subDirs = new LinkedHashSet<>();
            long sum = 0;
            int files = 0;
            for (ZipUtil.EntryInfo e : archiveEntries) {
                String key = stripSlash(ZipUtil.normEntryName(e.name));
                if (key.isEmpty() || !key.startsWith(prefix)) continue;
                String rel = key.substring(prefix.length());
                if (rel.isEmpty()) continue;
                boolean isDir = e.isDir || e.name.endsWith("/");
                if (isDir) {
                    subDirs.add(rel);
                } else {
                    files++;
                    sum += Math.max(0, e.size);
                }
                int idx = rel.lastIndexOf('/');
                while (idx > 0) {
                    subDirs.add(rel.substring(0, idx));
                    idx = rel.substring(0, idx).lastIndexOf('/');
                }
            }
            valSize.setText(Ui.fmtSize(sum));
            valDirs.setText(String.valueOf(subDirs.size()));
            valFiles.setText(String.valueOf(files));
            valDate.setText("—");
            return;
        }
        if (it.isSmb || it.netProto > 0) {
            if (it.netProto > 0) {
                NetManager.Server srv = NetManager.find(it.serverId);
                bigPath.setText("网络 · " + NetManager.protoName(it.netProto) + " · "
                        + (srv != null ? srv.host : "?") + (it.path == null ? "" : it.path));
            } else {
                bigPath.setText("局域网 · " + (it.share == null ? "" : it.share) + "/" + (it.path == null ? "" : it.path));
            }
            valSize.setText(it.isDir ? "—" : Ui.fmtSize(it.size));
            valDirs.setText("—");
            valFiles.setText("—");
            valDate.setText(it.mtime > 0 ? Ui.fmtDate(it.mtime) : "—");
            return;
        }
        final File f = new File(it.path);
        bigPath.setText(f.getAbsolutePath());
        if (!it.isDir) {
            valSize.setText(Ui.fmtSize(f.length()));
            valDirs.setText("—");
            valFiles.setText("—");
            valDate.setText(Ui.fmtDate(fileCreated(f)));
            return;
        }
        // 本地文件夹：后台递归统计子文件夹数、文件数、总大小、创建日期
        valSize.setText("…");
        valDirs.setText("…");
        valFiles.setText("…");
        valDate.setText("…");
        final String wantKey = it.key();
        act.bg.execute(new Runnable() {
            @Override
            public void run() {
                long total = 0;
                int dirs = 0, files = 0;
                java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
                stack.push(f);
                int guard = 0;
                while (!stack.isEmpty() && guard < 30000) {
                    File d = stack.pop();
                    File[] arr = d.listFiles();
                    if (arr == null) continue;
                    for (File c : arr) {
                        guard++;
                        if (c.isDirectory()) {
                            dirs++;
                            stack.push(c);
                        } else {
                            files++;
                            total += c.length();
                        }
                    }
                }
                final long fTotal = total;
                final int fDirs = dirs;
                final int fFiles = files;
                final long fCreated = fileCreated(f);
                act.ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != bigCardToken || (!gridMode && !searchMode) || act.isFinishing() || act.isDestroyed()) return;
                        if (adapter == null || !adapter.selecting || adapter.selected.size() != 1 || !adapter.selected.contains(wantKey)) return;
                        valSize.setText(Ui.fmtSize(fTotal));
                        valDirs.setText(String.valueOf(fDirs));
                        valFiles.setText(String.valueOf(fFiles));
                        valDate.setText(Ui.fmtDate(fCreated));
                    }
                });
            }
        });
    }

    /** 刷新九宫格顶部的「当前文件夹信息卡」；有勾选时改为展示所选文件/文件夹的信息 */
    public void refreshBigCard() {
        if (bigCard == null) return;
        if (!gridMode && !searchMode) return;
        final int token = ++bigCardToken;
        if (adapter != null && adapter.selecting && !adapter.selected.isEmpty()) {
            showSelectionBigCard(token);
            return;
        }
        if (searchMode && activeSearch != null) {
            renderSearchBigCard();
            return;
        }
        if (searchDateRow != null) searchDateRow.setVisibility(View.GONE);
        resetBigCardTextSize();
        if (archiveFile != null || archiveSmbRel != null) {
            bigIcon.setText("📦");
            setBigLabels("总大小", "文件夹", "文件", "创建日期");
            bigName.setText(arcName() + (archiveDir.isEmpty() ? "" : " / " + stripSlash(archiveDir)));
            if (archiveSmbRel != null) {
                SmbManager.Server sv = SmbManager.find(archiveSmbServerId);
                bigPath.setText("远端压缩包 · smb://" + (sv == null ? "" : sv.host) + "/" + archiveSmbShare + "/" + archiveSmbRel + "（在线读取，不整包下载）");
            } else {
                bigPath.setText("压缩包 · " + archiveFile.getAbsolutePath());
            }
            if (archiveLoading) {
                valSize.setText("…");
                valDirs.setText("…");
                valFiles.setText("…");
                valDate.setText("…");
                return;
            }
            DirStats ast = archiveStats();
            valSize.setText(Ui.fmtSize(ast.totalSize));
            valDirs.setText(String.valueOf(ast.dirs));
            valFiles.setText(String.valueOf(ast.files));
            valDate.setText("—");
            return;
        }
        if (loc == null) return;
        bigIcon.setText("📁");
        setBigLabels("总大小", "文件夹", "文件", "创建日期");
        String title = loc.title();
        String name;
        if (loc.type == Location.LOCAL) {
            File f = new File(loc.path);
            String n = f.getName();
            if ("/storage/emulated/0".equals(loc.path)) n = "内部存储";
            else if ("/storage".equals(loc.path)) n = "存储设备";
            name = (n == null || n.isEmpty()) ? loc.path : n;
        } else if (loc.type == Location.SMB_ROOT) {
            name = "网络位置";
        } else {
            int idx = title.lastIndexOf('/');
            name = idx >= 0 && idx < title.length() - 1 ? title.substring(idx + 1) : title;
        }
        bigName.setText(name);
        bigPath.setText(title);
        if (loc.type == Location.SMB_ROOT) bigPath.setText("网络位置（SMB / FTP / FTPS / WebDAV）");
        DirStats st = stats;
        if (st == null) {
            valSize.setText("…");
            valDirs.setText("…");
            valFiles.setText("…");
            valDate.setText("…");
            return;
        }
        valSize.setText(st.totalSize < 0 ? "—" : Ui.fmtSize(st.totalSize));
        valDirs.setText(String.valueOf(st.dirs));
        valFiles.setText(String.valueOf(st.files));
        valDate.setText(st.created > 0 ? Ui.fmtDate(st.created) : "—");
    }

    /** 搜索结果顶部信息卡：总大小 / 文件夹数 / 文件数 / 总项数 + 最早、最晚创建时间 */
    private void resetBigCardTextSize() {
        if (valSize != null) valSize.setTextSize(12f);
        if (valDirs != null) valDirs.setTextSize(12f);
        if (valFiles != null) valFiles.setTextSize(12f);
        if (valDate != null) valDate.setTextSize(12f);
        if (valDateMin != null) valDateMin.setTextSize(12f);
        if (valDateMax != null) valDateMax.setTextSize(12f);
    }

    private void renderSearchBigCard() {
        final MainActivity.SearchSpec spec = activeSearch;
        if (spec == null) return;
        bigCard.setVisibility(View.VISIBLE);
        bigIcon.setText("🔎");
        // 单/双列表窗格较窄：数字与日期字号略收一点，避免四列统计被裁切
        float vs = gridMode ? 12f : 10f;
        if (valSize != null) valSize.setTextSize(vs);
        if (valDirs != null) valDirs.setTextSize(vs);
        if (valFiles != null) valFiles.setTextSize(vs);
        if (valDate != null) valDate.setTextSize(vs);
        if (valDateMin != null) valDateMin.setTextSize(gridMode ? 12f : 11f);
        if (valDateMax != null) valDateMax.setTextSize(gridMode ? 12f : 11f);
        setBigLabels("总大小", "文件夹", "文件", "共几项");
        if (searchDateRow != null) {
            searchDateRow.setVisibility(View.VISIBLE);
            if (labDateMin != null) labDateMin.setText("最早创建");
            if (labDateMax != null) labDateMax.setText("最晚创建");
        }
        String kw = spec.keyword == null ? "" : spec.keyword.trim();
        String head = kw.isEmpty() ? "搜索结果" : "搜索「" + kw + "」";
        bigPath.setText(spec.shortFilterSummary() + " · 范围：" + (loc == null ? "" : loc.title()));
        if (searchRunning) {
            bigName.setText(head + " · 正在搜索…");
            valSize.setText("…"); valDirs.setText("…"); valFiles.setText("…"); valDate.setText("…");
            if (valDateMin != null) valDateMin.setText("…");
            if (valDateMax != null) valDateMax.setText("…");
            return;
        }
        List<FileItem> items = adapter == null ? null : adapter.items;
        int dirs = 0, files = 0, total = items == null ? 0 : items.size();
        long sum = 0;
        long earliest = 0, latest = 0;
        if (items != null) {
            for (FileItem it : items) {
                if (it == null) continue;
                if (it.isDir || it.isServerNode || it.isShareNode) {
                    dirs++;
                } else {
                    files++;
                    if (it.size > 0) sum += it.size;
                }
                long ct = it.ctime > 0 ? it.ctime : it.mtime;
                if (ct > 0) {
                    if (earliest == 0 || ct < earliest) earliest = ct;
                    if (latest == 0 || ct > latest) latest = ct;
                }
            }
        }
        bigName.setText(head + " · 共 " + total + " 项");
        valSize.setText(Ui.fmtSize(sum));
        valDirs.setText(String.valueOf(dirs));
        valFiles.setText(String.valueOf(files));
        valDate.setText(String.valueOf(total));
        if (valDateMin != null) valDateMin.setText(earliest > 0 ? Ui.fmtDate(earliest) : "—");
        if (valDateMax != null) valDateMax.setText(latest > 0 ? Ui.fmtDate(latest) : "—");
    }

    /** 开始搜索：先把当前窗格切到「搜索结果」状态并显示加载占位，实际遍历由 MainActivity 在后台执行 */
    public void showSearchLoading(MainActivity.SearchSpec spec) {
        if (spec == null) return;
        saveScroll();
        closePreviewOverlay();
        if (inArchive()) clearArchiveFields();
        searchMode = true;
        searchRunning = true;
        activeSearch = spec;
        adapter.selected.clear();
        adapter.selecting = false;
        adapter.setItems(new ArrayList<FileItem>());
        header.setText(displayTitle());
        empty.setText("正在搜索，请稍候…");
        empty.setVisibility(View.VISIBLE);
        bigCard.setVisibility(View.VISIBLE);
        setLoading(true);
        refreshBigCard();
        act.onSelectionChanged(this);
    }

    /** 搜索结束：将结果直接放进当前窗格（九宫格/单列表/双列表一致），并刷新顶部搜索结果卡片 */
    public void applySearchResults(MainActivity.SearchSpec spec, List<FileItem> found, String err, Runnable onDone) {
        if (!searchMode || activeSearch != spec) {
            if (onDone != null) {
                try { onDone.run(); } catch (Throwable ignored) {}
            }
            return;
        }
        searchRunning = false;
        setLoading(false);
        List<FileItem> data = found == null ? new ArrayList<FileItem>() : found;
        if (err == null) {
            sort(data, sortMode);
            adapter.setItems(data);
            if (data.isEmpty()) {
                empty.setText("没有找到匹配项，可点「搜索」调整关键词或过滤条件");
                empty.setVisibility(View.VISIBLE);
            } else {
                empty.setVisibility(View.GONE);
            }
            try { grid.setSelection(0); list.setSelection(0); } catch (Throwable ignored) {}
        } else {
            adapter.setItems(new ArrayList<FileItem>());
            empty.setText("搜索失败：" + err);
            empty.setVisibility(View.VISIBLE);
        }
        header.setText(displayTitle());
        refreshBigCard();
        act.onSelectionChanged(this);
        if (onDone != null) {
            try { onDone.run(); } catch (Throwable ignored) {}
        }
    }

    /** 退出搜索结果，回到搜索前所在目录的普通列表/九宫格 */
    public boolean exitSearchMode() {
        if (!searchMode) return false;
        searchMode = false;
        searchRunning = false;
        activeSearch = null;
        adapter.selected.clear();
        adapter.selecting = false;
        if (searchDateRow != null) searchDateRow.setVisibility(View.GONE);
        bigCard.setVisibility(gridMode ? View.VISIBLE : View.GONE);
        setLoading(false);
        if (loc != null) {
            header.setText(displayTitle());
            load();
        }
        act.onSelectionChanged(this);
        return true;
    }

    /** 顶部路径栏显示：搜索结果状态下显示「搜索：…」，否则显示当前目录 */
    public String displayTitle() {
        if (searchMode && activeSearch != null) {
            String k = activeSearch.keyword == null ? "" : activeSearch.keyword.trim();
            String t = k.isEmpty() ? "搜索结果" : ("搜索：" + k);
            return t + " · " + (loc == null ? "" : loc.title());
        }
        return loc == null ? "" : loc.title();
    }

    public void setActive(boolean a) {
        int bg = a ? Ui.COLOR_HEADER_ACTIVE_BG : Ui.COLOR_HEADER_BG;
        int fg = a ? Ui.COLOR_HEADER_ACTIVE_TEXT : Ui.COLOR_HEADER_TEXT;
        if (headerBar != null) headerBar.setBackgroundColor(bg);
        header.setBackgroundColor(bg);
        header.setTextColor(fg);
        try {
            if (headerSpinner != null) headerSpinner.setIndeterminateTintList(ColorStateList.valueOf(fg));
        } catch (Throwable ignored) {
        }
        view.setBackgroundColor(a ? Ui.COLOR_PANE_ACTIVE_BG : Ui.COLOR_BG);
        rootBox.setBackgroundColor(a ? Ui.COLOR_PANE_ACTIVE_BG : Ui.COLOR_BG);
    }

    public boolean isLoading() {
        return loading;
    }

    /** 加载状态切换：同时在路径条右侧显示/隐藏转圈，并通知主界面顶栏路径旁的转圈 */
    private void setLoading(boolean v) {
        if (headerSpinner != null) headerSpinner.setVisibility(v ? View.VISIBLE : View.GONE);
        if (loading == v) return;
        loading = v;
        try {
            act.onLoadingChanged(this, v);
        } catch (Throwable ignored) {
        }
    }

    /** 切到某个目录并在列表加载完成后自动选中、滚到并高亮指定条目（搜索结果「长按 → 定位」用） */
    public void revealInLocation(Location l, FileItem target) {
        pendingRevealKey = target == null ? null : target.key();
        setLocation(l);
    }

    private void applyPendingReveal() {
        final String key = pendingRevealKey;
        pendingRevealKey = null;
        if (key == null || adapter == null) return;
        int idx = -1;
        for (int i = 0; i < adapter.getCount(); i++) {
            FileItem f = (FileItem) adapter.getItem(i);
            if (f != null && key.equals(f.key())) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            act.ui.post(new Runnable() {
                @Override
                public void run() {
                    Ui.toast(act, "该文件不在当前目录里（可能已被移动或删除）");
                }
            });
            return;
        }
        adapter.selected.clear();
        adapter.selected.add(key);
        adapter.selecting = true;
        adapter.notifyDataSetChanged();
        final int p = idx;
        final AbsListView target = gridMode ? grid : list;
        if (target != null) {
            target.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (gridMode) {
                            // 九宫格：把该行放到视口靠上位置
                            grid.setSelection(p);
                        } else {
                            // 单 / 双列表：把该行放到视口上部，保留一点上文
                            list.setSelectionFromTop(p, Ui.dp(act, 56));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        act.onSelectionChanged(this);
        refreshBigCard();
    }

    public void setLocation(Location l) {
        if (l.type == Location.SMB_SERVER) {
            SmbManager.Server s = SmbManager.find(l.serverId);
            if (s != null && s.share != null && !s.share.isEmpty()) {
                l = Location.smbShare(l.serverId, s.share, "/");
            }
        }
        if (l.type == Location.SMB_SHARE) l.path = Location.norm(l.path);
        saveScroll();
        if (searchMode) {
            searchMode = false;
            searchRunning = false;
            activeSearch = null;
            searchDateRow.setVisibility(View.GONE);
            bigCard.setVisibility(gridMode ? View.VISIBLE : View.GONE);
            setLoading(false);
        }
        this.loc = l;
        skipNextLoadSave = true;
        closePreviewOverlay();
        clearArchiveFields();
        adapter.selected.clear();
        adapter.selecting = false;
        header.setText(l.title());
        load();
        act.onSelectionChanged(this);
    }

    public void load() {
        load(null, false);
    }

    public void load(final Runnable onDone) {
        load(onDone, false);
    }

    /** 返回前台时的静默刷新：不覆盖已记住的滚动位置，内容没变就不碰视图 */
    public void loadAutoRefresh() {
        load(null, true);
    }

    public void load(final Runnable onDone, final boolean autoRefresh) {
        final Runnable once = onDone == null ? null : new Once(onDone);
        if (searchMode) {
            if (!autoRefresh && activeSearch != null) {
                setLoading(true);
                act.runSearchForPane(this, activeSearch, once);
            } else if (once != null) {
                once.run();
            }
            return;
        }
        if (inArchive()) {
            reloadArchive(once);
            return;
        }
        final Location l = loc;
        final int token = ++loadToken;
        lastLoadTimedOut = false;
        if (skipNextLoadSave) skipNextLoadSave = false;
        else if (!autoRefresh) saveScroll();
        final String scrollKey = currentScrollKey();
        header.setText(l.title());
        // 进入文件夹 / 网络目录时立即在路径旁转圈；后台静默刷新不显示，避免返回时闪一下
        if (!autoRefresh) setLoading(true);
        // 超时兜底：SMB 等网络请求一旦卡死（连接异常、协议栈等待），加载圈和刷新按钮也不能永远转下去
        final boolean netLoc = l.type != Location.LOCAL;
        final Runnable timeoutRun = new Runnable() {
            @Override
            public void run() {
                if (token != loadToken) return;
                loadToken++; // 作废这次迟到的回调
                lastLoadTimedOut = true;
                setLoading(false);
                if (netLoc && l.serverId != null) {
                    // 释放可能已经卡死的 SMB 连接，下次刷新 / 重进用全新连接
                    act.resetSmbContextLater(l.serverId);
                }
                if (adapter.getCount() == 0) {
                    empty.setText("加载超时，请检查网络连接后重试");
                    empty.setVisibility(View.VISIBLE);
                }
                act.showTopTip("加载超时，请检查网络后重试");
                if (once != null) once.run();
            }
        };
        act.ui.postDelayed(timeoutRun, netLoc ? 15000 : 10000);
        try {
            act.bg.execute(new Runnable() {
                @Override
                public void run() {
                    List<FileItem> res = null;
                    String err = null;
                    try {
                        res = loadItems(l);
                        // 「显示系统隐藏文件」关闭时，过滤 . 开头的隐藏文件/文件夹（本地、Root 与 SMB 统一生效）
                        if (res != null && !Ui.showHiddenFiles) {
                            List<FileItem> filtered = new ArrayList<>();
                            for (FileItem item : res) {
                                if (item == null) continue;
                                if (item.name != null && item.name.startsWith(".")) continue;
                                filtered.add(item);
                            }
                            res = filtered;
                        }
                    } catch (Throwable t) {
                        err = friendly(t);
                    }
                    final List<FileItem> fres = res;
                    final String ferr = err;
                    final List<FileItem> listForStats = res;
                    act.ui.post(new Runnable() {
                        @Override
                        public void run() {
                            act.ui.removeCallbacks(timeoutRun);
                            if (act.isFinishing() || act.isDestroyed()) {
                                if (once != null) once.run();
                                return;
                            }
                            if (token != loadToken) {
                                if (once != null) once.run();
                                return;
                            }
                            setLoading(false);
                            if (fres != null) sort(fres, sortMode);
                            stats = null;
                            // 刷新结果和当前列表完全一致（例如只是从文件查看器返回）：什么都不动，视图保持原位，零闪动
                            boolean unchanged = ferr == null && adapter.getCount() > 0 && sameItems(adapter.items, fres);
                            if (!unchanged) {
                                adapter.setItems(fres);
                                if (ferr != null) {
                                    empty.setText("加载失败：" + ferr);
                                    empty.setVisibility(View.VISIBLE);
                                } else if (adapter.getCount() == 0) {
                                    if (l.type == Location.SMB_ROOT) {
                                        empty.setText("还没有网络服务器\n点右上角「⋮」→「网络位置」扫描或添加");
                                    } else {
                                        empty.setText("空文件夹");
                                    }
                                    empty.setVisibility(View.VISIBLE);
                                } else {
                                    empty.setVisibility(View.GONE);
                                }
                                refreshBigCard();
                                // 同一个 UI 消息里立刻恢复滚动（数据刚换上去就定位，不等下一帧）
                                if (fres != null) restoreScroll(scrollKey);
                            } else if (ferr != null) {
                                empty.setText("加载失败：" + ferr);
                                empty.setVisibility(View.VISIBLE);
                            }
                            if (!unchanged) act.onSelectionChanged(Pane.this);
                            // 搜索结果的「定位」：不论目录列表是否变化，加载完成后都选中并滚到该条目
                            if (pendingRevealKey != null) applyPendingReveal();
                            if (once != null) once.run();
                        }
                    });
                    // 统计信息（递归统计大小/文件夹数/文件数/创建日期）在列表展示后台单独计算，不拖慢刷新反馈
                    DirStats dst = null;
                    if (err == null) {
                        try {
                            dst = computeStats(l, listForStats);
                        } catch (Throwable ignored) {
                        }
                    }
                    final DirStats fst = dst;
                    if (fst != null) {
                        act.ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (act.isFinishing() || act.isDestroyed()) return;
                                if (token != loadToken) return;
                                stats = fst;
                                refreshBigCard();
                            }
                        });
                    }
                }
            });
        } catch (Throwable ignored) {
            act.ui.removeCallbacks(timeoutRun);
            lastLoadTimedOut = true;
            setLoading(false);
            if (once != null) once.run();
        }
    }

    private static String friendly(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) c = c.getCause();
        String m = c.getMessage();
        if (m == null || m.isEmpty()) m = c.getClass().getSimpleName();
        return m;
    }

    private List<FileItem> loadItems(Location l) throws Exception {
        List<FileItem> out = new ArrayList<>();
        if (l.type == Location.LOCAL) {
            File dir = new File(l.path);
            if (!dir.exists() || !dir.isDirectory()) {
                // 受限目录（如 Android/data、/data/data）普通 API 可能连 exists 都返回 false，交给已授权的 Root / Shizuku 列举
                if (RootShell.isGranted()) {
                    try {
                        return RootShell.listDir(l.path);
                    } catch (Exception re) {
                        if (!dir.exists() && !ShizukuShell.isGranted()) throw new java.io.IOException("目录不存在");
                        if (!ShizukuShell.isGranted()) throw new java.io.IOException(re.getMessage() == null ? "没有读取权限" : re.getMessage());
                    }
                }
                if (ShizukuShell.isGranted()) {
                    try {
                        return ShizukuShell.listDir(l.path);
                    } catch (Exception se) {
                        if (!dir.exists()) throw new java.io.IOException("目录不存在");
                        throw new java.io.IOException(se.getMessage() == null ? "没有读取权限" : se.getMessage());
                    }
                }
                if (!dir.exists()) throw new java.io.IOException("目录不存在");
                throw new java.io.IOException("不是文件夹");
            }
            File[] arr = dir.listFiles();
            if (arr == null) {
                if (RootShell.isGranted()) {
                    // Android/data、Android/obb 等受限目录：Root 模式下以内置 su 会话读取
                    try {
                        return RootShell.listDir(l.path);
                    } catch (Exception re) {
                        if (!ShizukuShell.isGranted()) throw new java.io.IOException(re.getMessage() == null ? "没有读取权限" : re.getMessage());
                    }
                }
                if (ShizukuShell.isGranted()) {
                    // 已安装并授权 Shizuku：以 ADB shell 身份读取 Android/data、Android/obb
                    try {
                        return ShizukuShell.listDir(l.path);
                    } catch (Exception se) {
                        throw new java.io.IOException(se.getMessage() == null ? "没有读取权限" : se.getMessage());
                    }
                }
                throw new java.io.IOException("没有读取权限");
            }
            for (File f : arr) {
                out.add(FileItem.local(f));
            }
            return out;
        }
        if (l.type == Location.SMB_ROOT) {
            for (SmbManager.Server s : SmbManager.servers()) {
                FileItem it = new FileItem();
                it.name = s.label() + "  ·  " + s.host;
                it.isDir = true;
                it.isSmb = true;
                it.isServerNode = true;
                it.serverId = s.id;
                it.path = s.id;
                it.kind = FileItem.KIND_FOLDER;
                out.add(it);
            }
            for (NetManager.Server s : NetManager.servers()) {
                FileItem it = new FileItem();
                it.name = s.label() + "  ·  " + NetManager.protoName(s.proto) + "  ·  " + NetManager.hostPort(s);
                it.isDir = true;
                it.isSmb = false;
                it.netProto = s.proto;
                it.isServerNode = true;
                it.serverId = s.id;
                it.path = s.id;
                it.kind = FileItem.KIND_FOLDER;
                out.add(it);
            }
            return out;
        }
        if (l.type == Location.SMB_SERVER) {
            SmbManager.Server s = SmbManager.find(l.serverId);
            if (s == null) throw new java.io.IOException("服务器配置已删除");
            return SmbManager.listShares(s);
        }
        if (l.type == Location.SMB_SHARE) {
            if (l.netProto > 0) {
                NetManager.Server s = NetManager.find(l.serverId);
                if (s == null) throw new java.io.IOException("服务器配置已删除");
                return NetManager.list(s, l.path);
            }
            SmbManager.Server s = SmbManager.find(l.serverId);
            if (s == null) throw new java.io.IOException("服务器配置已删除");
            return SmbManager.list(s, l.share, l.path);
        }
        return out;
    }

    public void enter(FileItem it) {
        if (it.isServerNode) {
            if (it.netProto > 0) {
                NetManager.Server s = NetManager.find(it.serverId);
                if (s == null) return;
                setLocation(Location.netShare(s.proto, s.id, "", "/"));
            } else {
                SmbManager.Server s = SmbManager.find(it.serverId);
                if (s == null) return;
                setLocation(Location.smbServer(it.serverId));
            }
        } else if (it.isShareNode) {
            setLocation(Location.smbShare(it.serverId, it.share, "/"));
        } else if (it.netProto > 0) {
            setLocation(Location.netShare(it.netProto, it.serverId, it.share, it.path));
        } else if (it.isSmb) {
            setLocation(Location.smbShare(it.serverId, it.share, it.path));
        } else {
            setLocation(Location.local(it.path));
        }
    }

    public boolean goUp() {
        if (searchMode) {
            exitSearchMode();
            return true;
        }
        if (inArchive()) {
            goUpArchive();
            return true;
        }
        if (loc == null) return false;
        if (loc.type == Location.LOCAL) {
            if ("/".equals(loc.path)) return false;
            File parent = new File(loc.path).getParentFile();
            if (parent == null) return false;
            setLocation(Location.local(parent.getAbsolutePath()));
            return true;
        }
        if (loc.type == Location.SMB_SHARE) {
            if ("/".equals(loc.path)) {
                if (loc.netProto > 0) {
                    setLocation(Location.smbRoot());
                } else {
                    SmbManager.Server s = SmbManager.find(loc.serverId);
                    if (s != null && (s.share == null || s.share.isEmpty())) {
                        setLocation(Location.smbServer(loc.serverId));
                    } else {
                        setLocation(Location.smbRoot());
                    }
                }
            } else {
                String p = loc.path;
                p = p.substring(0, p.length() - 1); // 去掉结尾 /
                int idx = p.lastIndexOf('/');
                String parent = idx <= 0 ? "/" : p.substring(0, idx + 1);
                if (loc.netProto > 0) setLocation(Location.netShare(loc.netProto, loc.serverId, loc.share, parent));
                else setLocation(Location.smbShare(loc.serverId, loc.share, parent));
            }
            return true;
        }
        if (loc.type == Location.SMB_SERVER) {
            setLocation(Location.smbRoot());
            return true;
        }
        return false;
    }

    // ==================== 窗格内压缩包预览 ====================

    static String stripSlash(String n) {
        while (n.endsWith("/")) n = n.substring(0, n.length() - 1);
        return n;
    }

    static String arcBaseName(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    static String arcParentOf(String key) {
        int i = key.lastIndexOf('/');
        return i < 0 ? "" : key.substring(0, i + 1);
    }

    static boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif")
                || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    static boolean isTextName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".markdown") || n.endsWith(".json") || n.endsWith(".xml")
                || n.endsWith(".log") || n.endsWith(".csv") || n.endsWith(".ini") || n.endsWith(".conf")
                || n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".xhtml") || n.endsWith(".java")
                || n.endsWith(".py") || n.endsWith(".js") || n.endsWith(".jsx") || n.endsWith(".ts") || n.endsWith(".tsx")
                || n.endsWith(".css") || n.endsWith(".scss") || n.endsWith(".sh") || n.endsWith(".bat") || n.endsWith(".ps1")
                || n.endsWith(".yaml") || n.endsWith(".yml") || n.endsWith(".toml") || n.endsWith(".properties")
                || n.endsWith(".c") || n.endsWith(".cpp") || n.endsWith(".h") || n.endsWith(".hpp") || n.endsWith(".cs")
                || n.endsWith(".go") || n.endsWith(".rs") || n.endsWith(".php") || n.endsWith(".rb") || n.endsWith(".sql")
                || n.endsWith(".vue") || n.endsWith(".gradle") || n.endsWith(".srt") || n.endsWith(".ass")
                || n.endsWith(".tex") || n.endsWith(".mk");
    }

    /** 在当前窗格内进入压缩包预览（头部变包名，列表/九宫格展示包内条目） */
    public void openArchive(FileItem it) {
        if (it.isSmb) {
            String low = it.name == null ? "" : it.name.toLowerCase(java.util.Locale.ROOT);
            if (!low.endsWith(".zip")) {
                Ui.toast(act, "局域网压缩包支持在线预览/解压 zip；7z/rar 等请先下载到本机");
                return;
            }
            if (archiveSmbRel != null && it.path != null && it.path.equals(archiveSmbRel)) return;
            saveScroll();
            closePreviewOverlay();
            clearArchiveFields();
            archiveSmbServerId = it.serverId;
            archiveSmbShare = it.share;
            archiveSmbRel = it.path;
            archiveSmbName = it.name;
            archiveLoading = true;
            adapter.selected.clear();
            adapter.selecting = false;
            adapter.setItems(new ArrayList<FileItem>());
            header.setText(it.name);
            empty.setText("正在读取远端压缩包目录…");
            empty.setVisibility(View.VISIBLE);
            refreshBigCard();
            reloadArchiveSmb(null);
            return;
        }
        File f = new File(it.path);
        if (!f.isFile()) {
            Ui.toast(act, "压缩包不存在");
            return;
        }
        saveScroll();
        closePreviewOverlay();
        clearArchiveFields();
        archiveFile = f;
        archiveLoading = true;
        adapter.selected.clear();
        adapter.selecting = false;
        adapter.setItems(new ArrayList<FileItem>());
        header.setText(f.getName());
        empty.setText("正在读取压缩包…");
        empty.setVisibility(View.VISIBLE);
        reloadArchive(null);
    }

    private void goUpArchive() {
        closePreviewOverlay();
        if (archiveDir != null && !archiveDir.isEmpty()) {
            saveScroll();
            String p = stripSlash(archiveDir);
            int i = p.lastIndexOf('/');
            archiveDir = i < 0 ? "" : p.substring(0, i + 1);
            rebuildArchiveRows();
            restoreArchiveScrollAfterRows(currentScrollKey());
            return;
        }
        // 退出压缩包预览，回到之前所在目录：保留进入压缩包前记住的本地/网络目录滚动位置，
        // 不能拿压缩包里的行号覆盖外层目录的位置（否则退出后外层文件夹会跳回最上面）。
        saveScroll();
        clearArchiveFields();
        adapter.selected.clear();
        adapter.selecting = false;
        skipNextLoadSave = true;
        load();
    }

    /** 读取压缩包（自动区分本机 / 远端 SMB） */
    public void reloadArchive(Runnable onDone) {
        final Runnable once = onDone == null ? null : new Once(onDone);
        if (archiveSmbRel != null) {
            reloadArchiveSmb(once);
            return;
        }
        final File arc = archiveFile;
        if (arc == null) {
            if (once != null) once.run();
            return;
        }
        saveScroll();
        archiveLoading = true;
        header.setText(arc.getName() + (archiveDir.isEmpty() ? "" : " / " + stripSlash(archiveDir)));
        setLoading(true);
        try {
            act.bg.execute(new Runnable() {
                @Override
                public void run() {
                    final List<ZipUtil.EntryInfo> list = new ArrayList<>();
                    final String err = ZipUtil.listEntries(arc, list);
                    act.ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (act.isFinishing() || act.isDestroyed()) {
                                if (once != null) once.run();
                                return;
                            }
                            if (archiveFile != arc) {
                                if (once != null) once.run();
                                return;
                            }
                            setLoading(false);
                            archiveLoading = false;
                            if (err != null && ZipUtil.isPasswordError(err) && !archivePasswordAsked) {
                                archivePasswordAsked = true;
                                final boolean wrong = err.startsWith("密码错误");
                                archiveErr = wrong ? "密码错误，请重新输入密码" : "压缩包已加密，请输入密码";
                                archiveEntries = list;
                                rebuildArchiveRows();
                                act.promptArchivePassword(arc, wrong ? "密码错误，请重新输入解压密码" : "压缩包已加密，请输入解压密码", new Runnable() {
                                    @Override
                                    public void run() {
                                        archivePasswordAsked = false;
                                        reloadArchive(once);
                                    }
                                });
                                return;
                            }
                            if (err == null) act.commitPendingPasswordBook(arc);
                            archiveErr = err;
                            archiveEntries = list;
                            rebuildArchiveRows();
                            restoreArchiveScrollAfterRows(currentScrollKey());
                            if (once != null) once.run();
                        }
                    });
                }
            });
        } catch (Throwable t) {
            setLoading(false);
            archiveLoading = false;
            archiveErr = "读取失败：" + t.getMessage();
            rebuildArchiveRows();
            restoreArchiveScrollAfterRows(currentScrollKey());
            if (once != null) once.run();
        }
    }

    /** 读取远端 SMB zip 的中央目录（只拉目录，不下载整包） */
    private void reloadArchiveSmb(final Runnable onDone) {
        final Runnable once = onDone == null ? null : new Once(onDone);
        final String sid = archiveSmbServerId;
        final String share = archiveSmbShare;
        final String rel = archiveSmbRel;
        if (rel == null) {
            if (once != null) once.run();
            return;
        }
        saveScroll();
        archiveLoading = true;
        header.setText(arcName() + (archiveDir.isEmpty() ? "" : " / " + stripSlash(archiveDir)));
        setLoading(true);
        empty.setText("正在读取远端压缩包目录…");
        empty.setVisibility(View.VISIBLE);
        refreshBigCard();
        try {
            act.bg.execute(new Runnable() {
                @Override
                public void run() {
                    List<ZipUtil.EntryInfo> list = null;
                    String err = null;
                    try {
                        SmbManager.Server s = SmbManager.find(sid);
                        if (s == null) throw new java.io.IOException("找不到网络位置，请重新连接");
                        list = SmbZip.list(s, share, rel);
                    } catch (Throwable t) {
                        String m = t.getMessage();
                        err = "读取失败：" + (m == null ? t.getClass().getSimpleName() : m);
                        if (m != null && m.contains("password") || err.contains("encrypt") || err.contains("PASSWORD")) {
                            err = "读取失败：该压缩包已加密，暂不支持在线读取；请先下载后用密码解压";
                        }
                    }
                    final List<ZipUtil.EntryInfo> flist = list == null ? new ArrayList<ZipUtil.EntryInfo>() : list;
                    final String ferr = err;
                    act.ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (act.isFinishing() || act.isDestroyed()) {
                                if (once != null) once.run();
                                return;
                            }
                            if (archiveSmbRel == null || !rel.equals(archiveSmbRel) || archiveSmbServerId == null || !archiveSmbServerId.equals(sid)) {
                                if (once != null) once.run();
                                return;
                            }
                            setLoading(false);
                            archiveLoading = false;
                            archiveErr = ferr;
                            archiveEntries = flist;
                            rebuildArchiveRows();
                            restoreArchiveScrollAfterRows(currentScrollKey());
                            if (once != null) once.run();
                        }
                    });
                }
            });
        } catch (Throwable t) {
            setLoading(false);
            archiveLoading = false;
            archiveErr = "读取失败：" + t.getMessage();
            rebuildArchiveRows();
            restoreArchiveScrollAfterRows(currentScrollKey());
            if (once != null) once.run();
        }
    }

    /** 按当前 archiveDir 重新生成条目（复用每次 listEntries 的结果） */
    private void rebuildArchiveRows() {
        if (archiveFile == null && archiveSmbRel == null) return;
        closePreviewOverlay();
        header.setText(arcName() + (archiveDir.isEmpty() ? "" : " / " + stripSlash(archiveDir)));
        if (archiveErr != null) {
            adapter.selected.clear();
            adapter.selecting = false;
            adapter.setItems(new ArrayList<FileItem>());
            empty.setText(archiveErr);
            empty.setVisibility(View.VISIBLE);
            stats = null;
            refreshBigCard();
            act.onSelectionChanged(this);
            return;
        }
        HashMap<String, ArcRow> map = new LinkedHashMap<>();
        LinkedHashSet<String> dirs = new LinkedHashSet<>();
        for (ZipUtil.EntryInfo e : archiveEntries) {
            String key = stripSlash(ZipUtil.normEntryName(e.name));
            if (key.isEmpty()) continue;
            boolean isDir = e.isDir || e.name.endsWith("/");
            if (isDir) dirs.add(key);
            int idx = key.lastIndexOf('/');
            while (idx > 0) {
                String anc = key.substring(0, idx);
                dirs.add(anc);
                idx = anc.lastIndexOf('/');
            }
        }
        for (ZipUtil.EntryInfo e : archiveEntries) {
            String key = stripSlash(ZipUtil.normEntryName(e.name));
            if (key.isEmpty()) continue;
            boolean isDir = e.isDir || e.name.endsWith("/");
            if (arcParentOf(key).equals(archiveDir) && !map.containsKey(key)) {
                ArcRow r = new ArcRow();
                r.path = key;
                r.name = arcBaseName(key);
                r.isDir = isDir;
                r.size = isDir ? 0 : e.size;
                map.put(key, r);
            }
        }
        for (String d : dirs) {
            if (arcParentOf(d).equals(archiveDir) && !map.containsKey(d)) {
                ArcRow r = new ArcRow();
                r.path = d;
                r.name = arcBaseName(d);
                r.isDir = true;
                r.size = 0;
                map.put(d, r);
            }
        }
        List<FileItem> items = new ArrayList<>();
        for (ArcRow r : map.values()) {
            FileItem fi = new FileItem();
            fi.name = r.name;
            fi.isDir = r.isDir;
            fi.size = r.size;
            fi.mtime = 0;
            fi.path = r.path; // 包内相对路径（不带结尾 /），作为选中 key
            fi.kind = r.isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(r.name);
            if (archiveFile != null) {
                fi.archiveSource = archiveFile.getAbsolutePath();
                fi.archiveEntry = r.path;
            }
            items.add(fi);
        }
        sort(items, sortMode);
        adapter.setItems(items);
        if (items.isEmpty()) {
            empty.setText("这个文件夹是空的");
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
        refreshBigCard();
        act.onSelectionChanged(this);
    }

    /** 压缩包预览时刷新顶部信息卡（按当前层条目统计） */
    private DirStats archiveStats() {
        DirStats st = new DirStats();
        long sum = 0;
        for (FileItem it : adapter.items) {
            if (it.isDir) st.dirs++;
            else {
                st.files++;
                if (it.size > 0) sum += it.size;
            }
        }
        st.totalSize = sum;
        st.created = 0;
        return st;
    }

    // ---------- 压缩包内图片 / 文档应用内预览（浮层只覆盖当前窗格） ----------

    public boolean closePreviewOverlay() {
        previewToken++;
        if (previewOverlay != null) {
            rootBox.removeView(previewOverlay);
            previewOverlay = null;
            previewTitleView = null;
            previewLoadingView = null;
            previewImageView = null;
            previewArrowL = null;
            previewArrowR = null;
            previewItems.clear();
            return true;
        }
        return false;
    }

    private void showArchivePreview(final FileItem it) {
        closePreviewOverlay();
        final File arc = archiveFile;
        final String smbSid = archiveSmbServerId, smbShare = archiveSmbShare, smbRel = archiveSmbRel;
        if (arc == null && smbRel == null) return;
        final boolean image = isImageName(it.name);
        final LinearLayout lay = new LinearLayout(act);
        lay.setOrientation(LinearLayout.VERTICAL);
        lay.setBackgroundColor(image ? 0xFF000000 : Ui.COLOR_BG);
        lay.setClickable(true);

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(image ? 0xCC000000 : Ui.COLOR_BAR_BG);
        TextView close = Ui.barButton(act, "‹ 关闭", 0xFFFFFFFF, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePreviewOverlay();
            }
        });
        close.setTextSize(12f);
        bar.addView(close);
        TextView title = new TextView(act);
        title.setTextSize(12f);
        title.setTextColor(0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        title.setText("预览：" + it.name + (it.size >= 0 ? "  (" + Ui.fmtSize(it.size) + ")" : ""));
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        lay.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(act, 36)));

        final FrameLayout content = new FrameLayout(act);
        content.setBackgroundColor(image ? 0xFF000000 : Ui.COLOR_BG);
        lay.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        rootBox.addView(lay, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        previewOverlay = lay;

        if (image) {
            setupArchiveImagePreview(content, title, it, arc, smbSid, smbShare, smbRel);
            return;
        }

        final TextView loading = new TextView(act);
        loading.setText("正在读取文档…");
        loading.setTextSize(12f);
        loading.setTextColor(Ui.COLOR_SUB);
        loading.setGravity(Gravity.CENTER);
        content.addView(loading, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final int maxBytes = 1024 * 1024;
        act.bg.execute(new Runnable() {
            @Override
            public void run() {
                byte[] data = null;
                String err = null;
                try {
                    if (arc != null) {
                        data = ZipUtil.readEntryBytes(arc, it.path, maxBytes);
                    } else {
                        SmbManager.Server sv = SmbManager.find(smbSid);
                        if (sv == null) throw new java.io.IOException("找不到网络位置");
                        data = SmbZip.readEntry(sv, smbShare, smbRel, it.path, maxBytes);
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                    if (err == null) err = t.getClass().getSimpleName();
                }
                final byte[] fdata = data;
                final String ferr = err;
                act.ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (lay != previewOverlay || act.isFinishing()) return;
                        content.removeAllViews();
                        if (ferr != null || fdata == null) {
                            TextView tv = new TextView(act);
                            tv.setTextSize(12.5f);
                            tv.setTextColor(Ui.COLOR_TEXT);
                            tv.setGravity(Gravity.CENTER);
                            tv.setPadding(Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16), Ui.dp(act, 16));
                            tv.setText("无法预览：" + (ferr == null ? "内容为空" : ferr));
                            content.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
                            return;
                        }
                        String txt = decodeText(fdata);
                        ScrollView sv = new ScrollView(act);
                        sv.setBackgroundColor(Ui.COLOR_BG);
                        TextView tv = new TextView(act);
                        tv.setTextSize(12.5f);
                        tv.setTextColor(Ui.COLOR_TEXT);
                        tv.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8));
                        tv.setTextIsSelectable(true);
                        tv.setText(txt);
                        sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        content.addView(sv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                    }
                });
            }
        });
    }

    // ---------- 压缩包内图片预览：同目录多图左右箭头/滑动切换 + 双指/双击缩放 ----------

    private void setupArchiveImagePreview(final FrameLayout content, final TextView title, final FileItem clicked,
                                          final File arc, final String smbSid, final String smbShare, final String smbRel) {
        previewItems.clear();
        int start = -1;
        for (FileItem x : adapter.items) {
            if (!x.isDir && isImageName(x.name)) {
                if (x.path.equals(clicked.path)) start = previewItems.size();
                previewItems.add(x);
            }
        }
        if (start < 0) {
            previewItems.clear();
            previewItems.add(clicked);
            start = 0;
        }
        previewIdx = start;
        previewTitleView = title;

        previewImageView = new ZoomableImageView(act);
        previewImageView.setBackgroundColor(0xFF000000);
        previewImageView.setVisibility(View.INVISIBLE);
        previewImageView.setSwipeListener(new ZoomableImageView.SwipeListener() {
            @Override
            public void onSwipeMove(float dx) {
                if (previewImageView == null) return;
                boolean canGo = (dx < 0 && previewIdx < previewItems.size() - 1) || (dx > 0 && previewIdx > 0);
                float move = dx * 0.55f;
                if (!canGo) move *= 0.25f;
                previewImageView.setTranslationX(move);
            }

            @Override
            public void onSwipeEnd(float dx) {
                if (previewImageView == null) return;
                float threshold = Ui.dp(act, 62);
                if (dx <= -threshold && previewIdx < previewItems.size() - 1) {
                    switchArchiveImage(1, arc, smbSid, smbShare, smbRel);
                    return;
                }
                if (dx >= threshold && previewIdx > 0) {
                    switchArchiveImage(-1, arc, smbSid, smbShare, smbRel);
                    return;
                }
                previewImageView.animate().translationX(0).setDuration(140).start();
            }

            @Override
            public void onSwipeCancel() {
                if (previewImageView != null) {
                    previewImageView.animate().translationX(0).setDuration(120).start();
                }
            }
        });
        content.addView(previewImageView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));


        if (previewImageView != null) {
            content.addView(ViewerBar.build(act, previewImageView), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }

        previewLoadingView = new TextView(act);
        previewLoadingView.setText("正在读取图片…");
        previewLoadingView.setTextSize(12f);
        previewLoadingView.setTextColor(0xFFDDDDDD);
        previewLoadingView.setGravity(Gravity.CENTER);
        content.addView(previewLoadingView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        previewArrowL = new ChevronView(act, true);
        previewArrowL.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchArchiveImage(-1, arc, smbSid, smbShare, smbRel);
            }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(Ui.dp(act, 54), Ui.dp(act, 54), Gravity.START | Gravity.CENTER_VERTICAL);
        alp.leftMargin = Ui.dp(act, 8);
        content.addView(previewArrowL, alp);

        previewArrowR = new ChevronView(act, false);
        previewArrowR.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchArchiveImage(1, arc, smbSid, smbShare, smbRel);
            }
        });
        FrameLayout.LayoutParams arlp = new FrameLayout.LayoutParams(Ui.dp(act, 54), Ui.dp(act, 54), Gravity.END | Gravity.CENTER_VERTICAL);
        arlp.rightMargin = Ui.dp(act, 8);
        content.addView(previewArrowR, arlp);

        updateArchiveImageArrows();
        loadArchiveImage(previewIdx, arc, smbSid, smbShare, smbRel);
    }

    private void switchArchiveImage(int delta, File arc, String smbSid, String smbShare, String smbRel) {
        if (previewItems.isEmpty() || previewImageView == null) return;
        int target = previewIdx + delta;
        if (target < 0 || target >= previewItems.size()) {
            previewImageView.animate().translationX(0).setDuration(120).start();
            return;
        }
        loadArchiveImage(target, arc, smbSid, smbShare, smbRel);
    }

    private void updateArchiveImageArrows() {
        if (previewArrowL == null || previewArrowR == null) return;
        int n = previewItems.size();
        boolean multi = n > 1;
        previewArrowL.setVisibility(multi ? View.VISIBLE : View.GONE);
        previewArrowR.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (multi) {
            previewArrowL.setAlpha(previewIdx > 0 ? 0.9f : 0.22f);
            previewArrowR.setAlpha(previewIdx < n - 1 ? 0.9f : 0.22f);
        }
    }

    private void loadArchiveImage(final int idx, final File arc, final String smbSid, final String smbShare, final String smbRel) {
        if (previewImageView == null || idx < 0 || idx >= previewItems.size()) return;
        previewIdx = idx;
        final int token = ++previewToken;
        final FileItem item = previewItems.get(idx);
        previewImageView.animate().cancel();
        previewImageView.setTranslationX(0);
        previewImageView.setRotationDegrees(0f);
        previewImageView.setVisibility(View.INVISIBLE);
        previewLoadingView.setVisibility(View.VISIBLE);
        previewLoadingView.setText("正在读取图片…");
        updateArchiveImageArrows();
        if (previewTitleView != null) {
            previewTitleView.setText("预览：" + item.name + (previewItems.size() > 1 ? "  (" + (idx + 1) + "/" + previewItems.size() + ")" : ""));
        }
        act.bg.execute(new Runnable() {
            @Override
            public void run() {
                byte[] data = null;
                String err = null;
                try {
                    if (arc != null) {
                        data = ZipUtil.readEntryBytes(arc, item.path, 48 * 1024 * 1024);
                    } else {
                        SmbManager.Server sv = SmbManager.find(smbSid);
                        if (sv == null) throw new java.io.IOException("找不到网络位置");
                        data = SmbZip.readEntry(sv, smbShare, smbRel, item.path, 48 * 1024 * 1024);
                    }
                } catch (Throwable t) {
                    err = t.getMessage();
                    if (err == null) err = t.getClass().getSimpleName();
                }
                final byte[] fdata = data;
                final String ferr = err;
                act.ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != previewToken || previewImageView == null || act.isFinishing()) return;
                        if (ferr != null || fdata == null) {
                            previewLoadingView.setText("无法预览：" + (ferr == null ? "内容为空" : ferr));
                            previewLoadingView.setVisibility(View.VISIBLE);
                            return;
                        }
                        Bitmap bmp = decodeBitmap(fdata);
                        if (bmp == null) {
                            previewLoadingView.setText("图片解码失败（可能是不支持的图片格式）");
                            previewLoadingView.setVisibility(View.VISIBLE);
                            return;
                        }
                        previewLoadingView.setVisibility(View.GONE);
                        previewImageView.setImageBitmap(bmp);
                        previewImageView.setVisibility(View.VISIBLE);
                        if (previewTitleView != null) {
                            previewTitleView.setText("预览：" + item.name + "  (" + bmp.getWidth() + "×" + bmp.getHeight() + ")"
                                    + (previewItems.size() > 1 ? "  (" + (previewIdx + 1) + "/" + previewItems.size() + ")" : ""));
                        }
                    }
                });
            }
        });
    }

    private static Bitmap decodeBitmap(byte[] data) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim > 0 && maxDim / sample > 2400) sample *= 2;
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opt);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String decodeText(byte[] data) {
        String s;
        try {
            s = new String(data, "UTF-8");
            if (s.indexOf('\uFFFD') >= 0) {
                try {
                    s = new String(data, "GB18030");
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            s = new String(data);
        }
        if (s.length() > 300000) {
            s = s.substring(0, 300000) + "\n\n…（内容过长，仅显示前 300000 个字符）";
        }
        return s;
    }

    // ---------- 排序 ----------

    public void sort(List<FileItem> list, int mode) {
        final int m = mode;
        Collections.sort(list, new Comparator<FileItem>() {
            @Override
            public int compare(FileItem a, FileItem b) {
                if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
                int r;
                switch (m / 2) {
                    case 0:
                        r = a.name.compareToIgnoreCase(b.name);
                        break;
                    case 1:
                        r = Long.compare(a.size, b.size);
                        break;
                    case 2:
                        r = Long.compare(a.mtime, b.mtime);
                        break;
                    default:
                        r = ext(a.name).compareToIgnoreCase(ext(b.name));
                }
                if ((m % 2) == 1) r = -r;
                return r;
            }
        });
    }

    private static String ext(String n) {
        int i = n.lastIndexOf('.');
        return i >= 0 ? n.substring(i + 1).toLowerCase(Locale.ROOT) : "";
    }
}
