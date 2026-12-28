package com.cxfile.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.os.SystemClock;
import android.content.res.ColorStateList;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jcifs.smb.SmbFile;
import jcifs.smb.SmbRandomAccessFile;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity implements Pane.Host {

    public final Handler ui = new Handler(Looper.getMainLooper());
    public final ExecutorService bg = Executors.newCachedThreadPool();

    private LinearLayout rootView;
    private FrameLayout libraryBox;
    private LibraryBrowser library;
    private boolean libraryOpen = false;
    private FrameLayout drawerHost;
    private FrameLayout drawerOverlay;
    private LinearLayout drawerPanel;
    private LinearLayout morePanel;
    /** 二级菜单面板：分别从左侧 / 右侧再次滑出，覆盖在一级面板之上 */
    private LinearLayout leftSubPanel;
    private LinearLayout rightSubPanel;
    private boolean drawerOpen = false;
    private boolean moreOpen = false;
    private boolean leftSubOpen = false;
    private boolean rightSubOpen = false;
    private String leftSubKind = "";
    private String rightSubKind = "";
    private static final String SUB_PERM = "perm";
    private static final String SUB_SORT = "sort";
    private static final String SUB_NETWORK = "network";
    private static final String SUB_NET_FORM = "net_form";
    private static final String SUB_SMB_FORM = "smb_form";
    private static final String SUB_NET_MANAGE = "net_manage";
    private static final String SUB_SCAN = "scan";
    private static final String SUB_THEME = "theme";
    private static final String SUB_ABOUT = "about";
    /** 项目原地址与 Release 最新版本查询接口（GitHub） */
    private static final String REPO_URL = "https://github.com/sunang456/agmanager";
    private static final String RELEASES_API = "https://api.github.com/repos/sunang456/agmanager/releases/latest";
    private TextView aboutUpdateStatus;
    private LinearLayout aboutUpdateActions;
    private boolean aboutChecking = false;
    private static final String SUB_SEARCH = "search";
    private static final String SUB_BOOKMARK = "bookmark";
    private static final String SUB_JUMP = "jump";
    private static final String SUB_TRASH = "trash";
    /** 访问权限二级页的滚动位置（执行 Root 命令刷新页面时保持不跳回顶部） */
    private int permScrollY = 0;
    private int rightPermScrollY = 0;
    /** 等待通知权限结果后启动的后台下载任务 */
    private List<FileItem> pendingBgDownload;
    /** 搜索二级页的输入框与结果容器 */
    private EditText searchInput;
    private LinearLayout searchResultsBox;
    private String lastSearchQuery = "";
    /** 搜索类型过滤：0 全部 / 1 图片 / 2 视频 / 3 音频 / 4 文档 / 5 压缩包 / 6 安装包 */
    private int searchFilter = 0;
    private static final String[] SEARCH_FILTER_LABELS = {"全部", "图片", "视频", "音频", "文档", "压缩包", "安装包"};

    // ===== 新版居中直角搜索弹窗（关键词 + AI 本地解析 + 自定义过滤） =====
    private static final int TYPE_IMAGE = 1;
    private static final int TYPE_VIDEO = 2;
    private static final int TYPE_AUDIO = 4;
    private static final int TYPE_DOC = 8;
    private static final int TYPE_ARCHIVE = 16;
    private static final int TYPE_APK = 32;
    private static final int TYPE_FOLDER = 64;
    private static final int TYPE_ALL = 127;
    private static final int MAX_SEARCH_RESULTS = 5000;
    private FrameLayout searchModalOverlay = null;
    private View modalInputOverlay = null;
    private View taskOverlay = null;
    private TextView archiveFab = null;
    private SearchSpec lastSearchSpec = null;
    private TextView searchAiHintView = null;

    /** 一次搜索的完整条件（可在「刷新 / 重新搜索」时原样重跑） */
    public static class SearchSpec {
        public Location rootLoc;
        public String keyword = "";
        public String aiText = "";
        public int typeMask = TYPE_ALL;
        public String customExts = "";
        public String exclude = "";
        public long minSize = -1;   // 字节，-1 不限
        public long maxSize = -1;
        public long minTime = -1;   // 修改时间起止毫秒，-1 不限
        public long maxTime = -1;
        public boolean recursive = true;
        public boolean includeHidden = false;
        // 运行前预处理
        public transient java.util.List<String> extList = new ArrayList<String>();
        public transient java.util.List<String> excludeList = new ArrayList<String>();
        public transient String keywordLower = "";

        public void prepareForRun() {
            extList = splitTokens(customExts, true);
            excludeList = splitTokens(exclude, false);
            keywordLower = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        }

        static java.util.List<String> splitTokens(String raw, boolean isExt) {
            java.util.ArrayList<String> out = new java.util.ArrayList<String>();
            if (raw == null) return out;
            String[] arr = raw.split("[,，;；\\s]+");
            for (String a : arr) {
                if (a == null) continue;
                String t = a.trim().toLowerCase(Locale.ROOT);
                if (t.isEmpty()) continue;
                if (isExt && t.startsWith(".")) t = t.substring(1);
                if (!t.isEmpty() && !out.contains(t)) out.add(t);
            }
            return out;
        }

        public String shortFilterSummary() {
            java.util.ArrayList<String> parts = new java.util.ArrayList<String>();
            String kw = keyword == null ? "" : keyword.trim();
            if (!kw.isEmpty()) parts.add("关键词「" + kw + "」");
            if (customExts != null && !customExts.trim().isEmpty()) {
                parts.add("后缀：" + customExts.trim());
            } else if (typeMask != TYPE_ALL) {
                parts.add("类型：" + typeNames(typeMask));
            }
            if (exclude != null && !exclude.trim().isEmpty()) parts.add("排除：" + exclude.trim());
            if (minSize >= 0 || maxSize >= 0) {
                if (minSize >= 0 && maxSize >= 0) parts.add("大小：" + Ui.fmtSize(minSize) + "～" + Ui.fmtSize(maxSize));
                else if (minSize >= 0) parts.add("大小：≥" + Ui.fmtSize(minSize));
                else parts.add("大小：≤" + Ui.fmtSize(maxSize));
            }
            if (minTime > 0 || maxTime > 0) {
                String a = minTime > 0 ? Ui.fmtDate(minTime) : "最早";
                String b = maxTime > 0 ? Ui.fmtDate(maxTime) : "最新";
                parts.add("修改时间：" + a + "～" + b);
            }
            if (!recursive) parts.add("仅当前目录");
            if (includeHidden) parts.add("含隐藏文件");
            if (parts.isEmpty()) parts.add("全部文件");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(parts.get(i));
            }
            return sb.toString();
        }
    }

    private static String typeNames(int mask) {
        if (mask == TYPE_ALL || mask == 0) return "全部";
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        if ((mask & TYPE_IMAGE) != 0) out.add("图片");
        if ((mask & TYPE_VIDEO) != 0) out.add("视频");
        if ((mask & TYPE_AUDIO) != 0) out.add("音频");
        if ((mask & TYPE_DOC) != 0) out.add("文档");
        if ((mask & TYPE_ARCHIVE) != 0) out.add("压缩包");
        if ((mask & TYPE_APK) != 0) out.add("安装包");
        if ((mask & TYPE_FOLDER) != 0) out.add("文件夹");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append("/");
            sb.append(out.get(i));
        }
        return sb.toString();
    }
    /** 最近一次搜索的结果列表：搜索结果里打开图片/视频/音频时，用搜索结果里同类型条目作为查看器/播放器列表 */
    private List<FileItem> searchFoundRef = new ArrayList<>();
    /** 非空时 collectMediaList 改从该列表（搜索结果）收集媒体，而不是当前窗格里的同目录条目 */
    private List<FileItem> searchMediaScope = null;
    /** 内置 Root 终端：上次执行的命令与输出 */
    private String rootTermCmd = "";
    private String rootTermOut = "";
    private boolean rootTermRunning = false;
    private LinearLayout panesBox;
    private View divider;
    private LinearLayout bottomBar;
    private LinearLayout bottomButtons;
    private TextView topPath;
    private ProgressBar topLoading;
    private ToolbarIconView btnSwapPane;
    private ToolbarIconView btnTopMore;
    private ToolbarIconView btnTopSearch;
    private TextView paneTipView;
    private Runnable paneTipHide;
    private Pane left, right, active;
    private boolean landscape;
    public static final int MODE_DUAL = 0;
    public static final int MODE_SINGLE = 1;
    public static final int MODE_GRID = 2;
    private int viewMode = MODE_DUAL;
    /** 开屏默认显示模式（默认九宫格），可在右上角「更多选项」中修改 */
    private int defaultViewMode = MODE_GRID;

    private TextView topRefreshLabel, bottomRefreshLabel;
    private ProgressBar topRefreshSpin, bottomRefreshSpin;
    private boolean refreshing = false;
    private int refreshPending = 0;
    private long refreshStartAt = 0;
    /** 刷新代次：每次刷新 +1，迟到的旧回调 / 旧超时任务据此作废 */
    private int refreshGen = 0;
    /** 刷新按钮的超时兜底任务：底层加载无论怎么异常，都不会让刷新按钮永久转圈 */
    private Runnable refreshWatchdog = null;

    private List<FileItem> clipboard;
    private boolean clipCut;
    private boolean permDialogShown = false;
    private File taskResultFile;
    private String lastSearchDir = "";
    /** 当前任务是否被用户点了「取消」 */
    public volatile boolean taskCancelled = false;

    /** Shizuku 授权请求码与回调 */
    private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 0x5348;
    private boolean shizukuListenersRegistered = false;
    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != SHIZUKU_PERMISSION_REQUEST_CODE) return;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            Ui.toast(MainActivity.this, shizukuGranted() ? "Shizuku 已授权" : "Shizuku 授权未通过");
                            refreshPermissionPageAfterResume();
                        }
                    });
                }
            };
    private final Shizuku.OnBinderReceivedListener shizukuBinderListener =
            new Shizuku.OnBinderReceivedListener() {
                @Override
                public void onBinderReceived() {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshPermissionPageAfterResume();
                        }
                    });
                }
            };
    private final Shizuku.OnBinderDeadListener shizukuBinderDeadListener =
            new Shizuku.OnBinderDeadListener() {
                @Override
                public void onBinderDead() {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshPermissionPageAfterResume();
                        }
                    });
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        Ui.loadPrefs(this);
        setTheme(Ui.dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        registerShizukuListeners();
        ThumbLoader.init(this);
        AppIconLoader.init(this);
        ZipUtil.setTempDir(getCacheDir());
        syncPasswordBookToZipUtil();
        SmbManager.load(this);
        NetManager.load(this);
        // 开屏固定按「开屏默认显示」设置打开，默认九宫格模式
        defaultViewMode = Ui.loadDefaultViewMode(this, MODE_GRID);
        viewMode = defaultViewMode;
        if (viewMode < MODE_DUAL || viewMode > MODE_GRID) {
            viewMode = MODE_GRID;
            defaultViewMode = MODE_GRID;
        }
        buildUi();

        String base = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (base == null || base.isEmpty()) base = "/";
        left = new Pane(this, true);
        right = new Pane(this, false);
        active = left;
        arrangePanes();
        String dl = base + "/Download";
        Location startup = BookmarkStore.loadStartup(this);
        if (startup == null || !isStartupLocationUsable(startup)) {
            startup = Location.local(base);
        }
        left.setLocation(startup);
        right.setLocation(Location.local(new File(dl).isDirectory() ? dl : base));
        left.setActive(true);
        right.setActive(false);
        refreshBottomBar();

        ensurePermissions();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    TrashBin.purgeExpired(getApplicationContext());
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private boolean resumedOnce = false;

    @Override
    protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            if (permDialogShown) {
                permDialogShown = false;
                if (left != null) left.load();
                if (right != null) right.load();
            }
        }
        // 从文件查看器 / 其他应用返回时静默刷新双窗格：内容没变就完全不碰列表（保持原位置零闪动），
        // 有新文件（例如刚解压出来的）时才换数据并立刻恢复到原滚动位置
        if (resumedOnce && left != null && right != null) {
            left.loadAutoRefresh();
            right.loadAutoRefresh();
        }
        resumedOnce = true;
        refreshPermissionPageAfterResume();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean any = false;
        for (int r : grantResults) if (r == PackageManager.PERMISSION_GRANTED) any = true;
        if (requestCode == 2 || requestCode == 3) {
            Ui.toast(this, any ? "权限已授权" : "权限未授权，可稍后在此重新申请");
        } else if (requestCode == 4) {
            Ui.toast(this, any ? "通知权限已授权，后台下载会显示进度通知" : "未授权通知权限：仍可后台下载，但通知栏不会显示进度");
            final List<FileItem> pending = pendingBgDownload;
            pendingBgDownload = null;
            if (pending != null && !pending.isEmpty()) {
                startBackgroundDownload(pending);
            }
        }
        refreshPermissionPageAfterResume();
    }

    /** 从系统设置/授权页返回后，刷新当前打开的权限二级页或文件位置一级页 */
    private void refreshPermissionPageAfterResume() {
        if (leftSubOpen && SUB_PERM.equals(leftSubKind)) {
            fillPermissionPanel(leftSubPanel, true);
        } else if (rightSubOpen && SUB_PERM.equals(rightSubKind)) {
            fillPermissionPanel(rightSubPanel, false);
        } else if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) {
            fillTrashPanel(leftSubPanel);
        } else if (drawerOpen) {
            populateDrawer();
        }
    }

    private void ensurePermissions() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager() && !permDialogShown) {
                permDialogShown = true;
                new AlertDialog.Builder(this)
                        .setTitle("需要文件访问权限")
                        .setMessage("为了读取手机存储里的文件，请在接下来的系统页面里开启「允许访问所有文件」（所有文件访问权限）。")
                        .setPositiveButton("去开启", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                try {
                                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                            Uri.parse("package:" + getPackageName())));
                                } catch (Throwable t) {
                                    try {
                                        startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        })
                        .setNegativeButton("稍后", null)
                        .show();
            }
        } else if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    // ==================== UI 构建 ====================

    private void buildUi() {
        rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setBackgroundColor(Ui.COLOR_BG);

        // —— 顶部工具条
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Ui.COLOR_BAR_BG);
        rootView.addView(topBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 42)));

        ToolbarIconView btnLoc = new ToolbarIconView(this);
        btnLoc.setIcon(ToolbarIconView.ICON_MENU);
        btnLoc.setContentDescription("文件位置");
        btnLoc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDrawer();
            }
        });
        topBar.addView(btnLoc, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 42)));

        topPath = new TextView(this);
        topPath.setTextSize(12);
        topPath.setTextColor(Ui.COLOR_ON_BAR);
        topPath.setSingleLine(true);
        topPath.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        topPath.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(topPath, tpl);
        topPath.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (libraryOpen) return;
                if (active != null) onHeaderClicked(active);
            }
        });

        // 顶栏路径文字旁的加载转圈：当前窗格进入文件夹 / 网络目录加载时显示
        topLoading = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        topLoading.setIndeterminate(true);
        try {
            topLoading.setIndeterminateTintList(ColorStateList.valueOf(Ui.COLOR_ON_BAR));
        } catch (Throwable ignored) {
        }
        topLoading.setVisibility(View.GONE);
        LinearLayout.LayoutParams tllp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18));
        tllp.rightMargin = Ui.dp(this, 3);
        topBar.addView(topLoading, tllp);

        btnSwapPane = new ToolbarIconView(this);
        btnSwapPane.setIcon(ToolbarIconView.ICON_SWAP);
        btnSwapPane.setContentDescription("切换窗格");
        btnSwapPane.setVisibility(viewMode != MODE_DUAL ? View.VISIBLE : View.GONE);
        btnSwapPane.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (viewMode == MODE_DUAL) return;
                switchActivePane();
                showPaneTip("已切换到" + (active == left ? "左窗格" : "右窗格"));
            }
        });
        topBar.addView(btnSwapPane, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        btnTopSearch = new ToolbarIconView(this);
        btnTopSearch.setIcon(ToolbarIconView.ICON_SEARCH);
        btnTopSearch.setContentDescription("搜索");
        btnTopSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchDialog();
            }
        });
        topBar.addView(btnTopSearch, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 42)));

        btnTopMore = new ToolbarIconView(this);
        btnTopMore.setIcon(ToolbarIconView.ICON_MORE);
        btnTopMore.setContentDescription("更多选项");
        btnTopMore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMorePanel();
            }
        });
        topBar.addView(btnTopMore, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 42)));

        // —— 中间双窗格容器
        panesBox = new LinearLayout(this);
        panesBox.setOrientation(LinearLayout.HORIZONTAL);
        rootView.addView(panesBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // —— 资源库容器（从左侧「文件位置」进入；隐藏窗格与底部文件操作栏）
        libraryBox = new FrameLayout(this);
        libraryBox.setBackgroundColor(Ui.COLOR_BG);
        libraryBox.setVisibility(View.GONE);
        rootView.addView(libraryBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // —— 底部操作栏
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setBackgroundColor(Ui.COLOR_BOTTOM_BG);
        View line = new View(this);
        line.setBackgroundColor(Ui.COLOR_DIVIDER);
        bottomBar.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setFillViewport(true);
        bottomButtons = new LinearLayout(this);
        bottomButtons.setOrientation(LinearLayout.HORIZONTAL);
        bottomButtons.setGravity(Gravity.CENTER_VERTICAL);
        bottomButtons.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        hsv.addView(bottomButtons, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
        bottomBar.addView(hsv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
        rootView.addView(bottomBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        drawerHost = new FrameLayout(this);
        drawerHost.setBackgroundColor(Ui.COLOR_BG);
        drawerHost.addView(rootView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(drawerHost);
        // 压缩包预览时右下角的直角悬浮「解压」按钮
        archiveFab = new TextView(this);
        archiveFab.setText("解压");
        archiveFab.setTextSize(13.5f);
        archiveFab.setTypeface(Typeface.DEFAULT_BOLD);
        archiveFab.setTextColor(0xFFFFFFFF);
        archiveFab.setGravity(Gravity.CENTER);
        archiveFab.setSingleLine(true);
        archiveFab.setIncludeFontPadding(false);
        archiveFab.setPadding(Ui.dp(this, 16), Ui.dp(this, 11), Ui.dp(this, 16), Ui.dp(this, 11));
        archiveFab.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, Ui.COLOR_PRIMARY_DARK, 0, this));
        archiveFab.setElevation(Ui.dp(this, 6));
        archiveFab.setVisibility(View.GONE);
        archiveFab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Pane p = active;
                if (p == null || !p.inArchive()) return;
                if (p.adapter.selected.isEmpty()) archiveExtractDialog(p, true, v);
                else archiveExtractDialog(p, false, v);
            }
        });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.BOTTOM);
        fabLp.rightMargin = Ui.dp(this, 14);
        fabLp.bottomMargin = Ui.dp(this, 60);
        drawerHost.addView(archiveFab, fabLp);
        buildDrawerOverlay();
    }

    // ==================== 左侧「文件位置」卡片 + 右侧「更多选项」面板 ====================

    private interface PanelFill {
        void fill(LinearLayout panel);
    }

    private void buildDrawerOverlay() {
        drawerOverlay = new FrameLayout(this);
        drawerOverlay.setBackgroundColor(0x66000000);
        drawerOverlay.setClickable(true);
        drawerOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        drawerOverlay.setVisibility(View.GONE);

        drawerPanel = makeSlidePanel();
        drawerPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(panelWidth(310, 0.86f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        drawerOverlay.addView(drawerPanel, plp);

        morePanel = makeSlidePanel();
        morePanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(panelWidth(320, 0.88f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        drawerOverlay.addView(morePanel, mlp);

        // 二级菜单面板：同样贴边全高，打开时覆盖在一级面板之上，从同一侧再次滑出
        leftSubPanel = makeSlidePanel();
        leftSubPanel.setVisibility(View.GONE);
        leftSubPanel.setElevation(Ui.dp(this, 24));
        FrameLayout.LayoutParams lslp = new FrameLayout.LayoutParams(panelWidth(310, 0.86f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        drawerOverlay.addView(leftSubPanel, lslp);

        rightSubPanel = makeSlidePanel();
        rightSubPanel.setVisibility(View.GONE);
        rightSubPanel.setElevation(Ui.dp(this, 24));
        FrameLayout.LayoutParams rslp = new FrameLayout.LayoutParams(panelWidth(320, 0.88f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        drawerOverlay.addView(rightSubPanel, rslp);

        drawerHost.addView(drawerOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout makeSlidePanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        // 左右滑出面板统一为直角矩形、贴边全高
        panel.setBackground(Ui.roundBg(Ui.COLOR_BOTTOM_BG, 0x00000000, 16, this));
        panel.setElevation(Ui.dp(this, 14));
        return panel;
    }

    private int panelWidth(int dp, float fraction) {
        return Math.min(Ui.dp(this, dp), (int) (getResources().getDisplayMetrics().widthPixels * fraction));
    }

    private void showDrawer() {
        if (drawerOverlay == null || drawerPanel == null) return;
        closeSubPanelsImmediate();
        if (moreOpen) hideMoreImmediate();
        moreOpen = false;
        if (morePanel != null) morePanel.setVisibility(View.GONE);
        populateDrawer();
        drawerPanel.setVisibility(View.VISIBLE);
        drawerOpen = true;
        drawerOverlay.setVisibility(View.VISIBLE);
        drawerOverlay.animate().cancel();
        drawerOverlay.setAlpha(0f);
        drawerOverlay.animate().alpha(1f).setDuration(180).start();
        drawerPanel.animate().cancel();
        drawerPanel.setTranslationX(-Ui.dp(this, 340));
        drawerPanel.animate().translationX(0f).setDuration(230).start();
    }

    /** 打开左侧二级菜单：从左边再次滑出一层新面板，盖在一级「文件位置」面板之上 */
    private void openLeftSub(String kind, final PanelFill fill) {
        if (drawerOverlay == null || leftSubPanel == null) return;
        if (rightSubOpen) closeRightSubImmediate();
        if (moreOpen) hideMoreImmediate();
        moreOpen = false;
        if (morePanel != null) morePanel.setVisibility(View.GONE);
        leftSubKind = kind;
        leftSubOpen = true;
        drawerOverlay.setVisibility(View.VISIBLE);
        drawerOverlay.animate().cancel();
        drawerOverlay.setAlpha(1f);
        leftSubPanel.removeAllViews();
        fill.fill(leftSubPanel);
        leftSubPanel.setVisibility(View.VISIBLE);
        leftSubPanel.bringToFront();
        leftSubPanel.animate().cancel();
        leftSubPanel.setTranslationX(-panelWidth(340, 0.92f));
        leftSubPanel.animate().translationX(0f).setDuration(230).start();
    }

    /** 打开右侧二级菜单：从右边再次滑出一层新面板，盖在一级「更多选项」面板之上 */
    private void openRightSub(String kind, final PanelFill fill) {
        if (drawerOverlay == null || rightSubPanel == null) return;
        if (leftSubOpen) closeLeftSubImmediate();
        if (drawerOpen) hideDrawerImmediate();
        drawerOpen = false;
        if (drawerPanel != null) drawerPanel.setVisibility(View.GONE);
        rightSubKind = kind;
        rightSubOpen = true;
        boolean wasVisible = drawerOverlay.getVisibility() == View.VISIBLE;
        drawerOverlay.setVisibility(View.VISIBLE);
        drawerOverlay.animate().cancel();
        if (!wasVisible) {
            drawerOverlay.setAlpha(0f);
            drawerOverlay.animate().alpha(1f).setDuration(180).start();
        } else if (drawerOverlay.getAlpha() < 1f) {
            drawerOverlay.animate().alpha(1f).setDuration(150).start();
        }
        rightSubPanel.removeAllViews();
        fill.fill(rightSubPanel);
        rightSubPanel.setVisibility(View.VISIBLE);
        rightSubPanel.bringToFront();
        rightSubPanel.animate().cancel();
        rightSubPanel.setTranslationX(Ui.dp(this, 380));
        rightSubPanel.animate().translationX(0f).setDuration(230).start();
    }

    /** 二级菜单内部切换页面（例如 网络位置 -> 添加 FTP 表单），不重新滑出 */
    private void replaceRightSub(String kind, final PanelFill fill) {
        if (rightSubPanel == null) return;
        rightSubKind = kind;
        rightSubOpen = true;
        rightSubPanel.animate().cancel();
        rightSubPanel.setVisibility(View.VISIBLE);
        rightSubPanel.setTranslationX(0f);
        rightSubPanel.removeAllViews();
        fill.fill(rightSubPanel);
        rightSubPanel.bringToFront();
    }

    private void hideLeftSub() {
        if (!leftSubOpen || leftSubPanel == null) return;
        leftSubOpen = false;
        leftSubKind = "";
        final int w = leftSubPanel.getWidth() > 0 ? leftSubPanel.getWidth() : panelWidth(340, 0.92f);
        leftSubPanel.animate().cancel();
        leftSubPanel.animate().translationX(-w - Ui.dp(this, 8)).setDuration(190)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!leftSubOpen && leftSubPanel != null) leftSubPanel.setVisibility(View.GONE);
                    }
                }).start();
    }

    private void hideRightSub() {
        if (!rightSubOpen || rightSubPanel == null) return;
        rightSubOpen = false;
        rightSubKind = "";
        searchInput = null;
        searchResultsBox = null;
        final int w = rightSubPanel.getWidth() > 0 ? rightSubPanel.getWidth() : panelWidth(340, 0.92f);
        rightSubPanel.animate().cancel();
        rightSubPanel.animate().translationX(w + Ui.dp(this, 8)).setDuration(190)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!rightSubOpen && rightSubPanel != null) rightSubPanel.setVisibility(View.GONE);
                        if (!drawerOpen && !moreOpen && !leftSubOpen && !rightSubOpen && drawerOverlay != null) {
                            drawerOverlay.setVisibility(View.GONE);
                        }
                    }
                }).start();
        if (!drawerOpen && !moreOpen && drawerOverlay != null) {
            drawerOverlay.animate().cancel();
            drawerOverlay.animate().alpha(0f).setDuration(170).start();
        }
    }

    private void closeLeftSubImmediate() {
        leftSubOpen = false;
        leftSubKind = "";
        if (leftSubPanel != null) {
            leftSubPanel.animate().cancel();
            leftSubPanel.setVisibility(View.GONE);
            leftSubPanel.setTranslationX(-Ui.dp(this, 360));
        }
    }

    private void closeRightSubImmediate() {
        rightSubOpen = false;
        rightSubKind = "";
        searchInput = null;
        searchResultsBox = null;
        if (rightSubPanel != null) {
            rightSubPanel.animate().cancel();
            rightSubPanel.setVisibility(View.GONE);
            rightSubPanel.setTranslationX(Ui.dp(this, 380));
        }
    }

    private void closeSubPanelsImmediate() {
        closeLeftSubImmediate();
        closeRightSubImmediate();
    }

    /** 从右侧「更多选项」或左侧「权限管理」打开权限二级页 */
    private void openPermissionSub(final boolean fromLeft) {
        if (fromLeft) {
            if (!drawerOpen) showDrawer();
            permScrollY = 0;
            openLeftSub(SUB_PERM, new PanelFill() {
                @Override
                public void fill(LinearLayout panel) {
                    fillPermissionPanel(panel, true);
                }
            });
        } else {
            if (!moreOpen) showMorePanel();
            rightPermScrollY = 0;
            openRightSub(SUB_PERM, new PanelFill() {
                @Override
                public void fill(LinearLayout panel) {
                    fillPermissionPanel(panel, false);
                }
            });
        }
    }

    /** 从右上角菜单/权限入口统一打开右侧权限设置二级页 */
    private void openPermissionPanel() {
        openPermissionSub(false);
    }

    private void hideDrawer() {
        if (!drawerOpen || drawerOverlay == null || drawerPanel == null) return;
        drawerOpen = false;
        drawerPanel.animate().cancel();
        drawerPanel.animate().translationX(-drawerPanel.getWidth() - Ui.dp(this, 8)).setDuration(190)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!drawerOpen && drawerPanel != null) drawerPanel.setVisibility(View.GONE);
                        if (!drawerOpen && !moreOpen && !leftSubOpen && !rightSubOpen && drawerOverlay != null) drawerOverlay.setVisibility(View.GONE);
                    }
                }).start();
        drawerOverlay.animate().cancel();
        drawerOverlay.animate().alpha(0f).setDuration(170).start();
    }

    private void hideDrawerImmediate() {
        if (!drawerOpen) return;
        drawerOpen = false;
        if (drawerPanel != null) {
            drawerPanel.animate().cancel();
            drawerPanel.setVisibility(View.GONE);
            drawerPanel.setTranslationX(-Ui.dp(this, 360));
        }
    }

    private void showMorePanel() {
        if (drawerOverlay == null || morePanel == null) return;
        closeSubPanelsImmediate();
        if (drawerOpen) hideDrawerImmediate();
        drawerOpen = false;
        if (drawerPanel != null) drawerPanel.setVisibility(View.GONE);
        populateMorePanel();
        morePanel.setVisibility(View.VISIBLE);
        moreOpen = true;
        drawerOverlay.setVisibility(View.VISIBLE);
        drawerOverlay.animate().cancel();
        drawerOverlay.setAlpha(0f);
        drawerOverlay.animate().alpha(1f).setDuration(180).start();
        morePanel.animate().cancel();
        morePanel.setTranslationX(Ui.dp(this, 360));
        morePanel.animate().translationX(0f).setDuration(230).start();
    }

    private void hideMorePanel() {
        if (!moreOpen || drawerOverlay == null || morePanel == null) return;
        moreOpen = false;
        morePanel.animate().cancel();
        morePanel.animate().translationX(morePanel.getWidth() + Ui.dp(this, 8)).setDuration(190)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!moreOpen && morePanel != null) morePanel.setVisibility(View.GONE);
                        if (!drawerOpen && !moreOpen && !leftSubOpen && !rightSubOpen && drawerOverlay != null) drawerOverlay.setVisibility(View.GONE);
                    }
                }).start();
        drawerOverlay.animate().cancel();
        drawerOverlay.animate().alpha(0f).setDuration(170).start();
    }

    private void hideMoreImmediate() {
        if (!moreOpen) return;
        moreOpen = false;
        if (morePanel != null) {
            morePanel.animate().cancel();
            morePanel.setVisibility(View.GONE);
            morePanel.setTranslationX(Ui.dp(this, 380));
        }
    }

    private void hideAllPanels() {
        if (leftSubOpen) closeLeftSubImmediate();
        if (rightSubOpen) closeRightSubImmediate();
        if (drawerOpen) {
            hideDrawer();
            return;
        }
        if (moreOpen) {
            hideMorePanel();
            return;
        }
        if (drawerOverlay != null && drawerOverlay.getVisibility() == View.VISIBLE) {
            drawerOverlay.animate().cancel();
            drawerOverlay.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (!drawerOpen && !moreOpen && !leftSubOpen && !rightSubOpen && drawerOverlay != null) {
                        drawerOverlay.setVisibility(View.GONE);
                    }
                }
            }).start();
        }
    }

    /** 立即收起全部面板（执行跳转/打开位置时使用，避免动画残留） */
    private void closeAllPanelsNow() {
        closeSubPanelsImmediate();
        hideDrawerImmediate();
        hideMoreImmediate();
        if (drawerOverlay != null) {
            drawerOverlay.animate().cancel();
            drawerOverlay.setVisibility(View.GONE);
            drawerOverlay.setAlpha(0f);
        }
    }

    /** 左侧面板：文件位置 + 常用目录 + 访问权限入口 */
    private void populateDrawer() {
        permScrollY = 0;
        drawerPanel.removeAllViews();
        addPanelHeader(drawerPanel, "文件位置", "选择当前窗格的浏览位置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDrawer();
            }
        });

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 16));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        drawerPanel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        String base = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (base == null || base.isEmpty()) base = "/";

        addDrawerSection(content, "资源库");
        addDrawerItemAngular(content, "资源库", libraryOpen, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDrawer();
                enterLibraryHome();
            }
        });

        addDrawerSection(content, "文件管理");
        final int trashCount = TrashBin.load(this).size();
        addDrawerItemAngular(content, "回收站（" + trashCount + " 项 · 保留 " + TrashBin.getKeepDays(this) + " 天）", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLeftSub(SUB_TRASH, new PanelFill() {
                    @Override
                    public void fill(LinearLayout panel) {
                        fillTrashPanel(panel);
                    }
                });
            }
        });

        addDrawerSection(content, "常用位置");
        final List<String> locLabels = new ArrayList<>();
        final List<Location> locs = new ArrayList<>();

        // —— 常用文件夹快捷入口（图片、相机、下载、文档、音乐、视频）
        locLabels.add("内部存储");
        locs.add(Location.local(base));
        addStandardDir(locLabels, locs, base, "图片（Pictures）", "Pictures");
        addStandardDir(locLabels, locs, base, "相册 / 相机（DCIM）", "DCIM");
        addStandardDir(locLabels, locs, base, "下载目录（Download）", "Download");
        addStandardDir(locLabels, locs, base, "文档（Documents）", "Documents");
        addStandardDir(locLabels, locs, base, "音乐（Music）", "Music");
        addStandardDir(locLabels, locs, base, "视频（Movies）", "Movies");
        // Android/data 等受限目录：有「所有文件访问权限」时可直接浏览
        if (new File(base, "Android/data").isDirectory()) {
            locLabels.add("应用数据（Android/data）");
            locs.add(Location.local(base + "/Android/data"));
        }
        // —— 存储卡 / 根目录 / 网络
        try {
            File[] dirs = getExternalFilesDirs(null);
            if (dirs != null) {
                for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    String inner = Environment.getExternalStorageDirectory().getAbsolutePath();
                    if (p.startsWith(inner)) continue;
                    int idx = p.indexOf("/Android/data/");
                    String root = idx > 0 ? p.substring(0, idx) : p;
                    if (!sameText(root, base)) {
                        locLabels.add("存储卡  " + root);
                        locs.add(Location.local(root));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        locLabels.add("根目录 /");
        locs.add(Location.local("/"));
        locLabels.add("网络位置（SMB / FTP / FTPS / WebDAV）");
        locs.add(Location.smbRoot());

        final Location curLoc = active != null ? active.loc : null;
        for (int i = 0; i < locs.size(); i++) {
            final Location loc = locs.get(i);
            boolean on = curLoc != null && sameLocation(curLoc, loc);
            addDrawerItemAngular(content, locLabels.get(i), on, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideDrawer();
                    exitLibrary();
                    if (active != null) active.setLocation(loc);
                }
            });
        }
    }

    /** 进入资源库主页（左侧三条杠 → 资源库） */
    public void enterLibraryHome() {
        if (libraryBox == null) return;
        libraryOpen = true;
        if (library == null) library = new LibraryBrowser(this, libraryBox);
        if (panesBox != null) panesBox.setVisibility(View.GONE);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);
        libraryBox.setVisibility(View.VISIBLE);
        if (btnSwapPane != null) btnSwapPane.setVisibility(View.GONE);
        if (btnTopSearch != null) btnTopSearch.setVisibility(View.GONE);
        if (topPath != null) topPath.setText("资源库");
        updateTopLoading();
        library.openHome(true);
    }

    /** 资源库长按勾选后点「所在位置」：退出资源库，切到该文件所在目录并滚动高亮它 */
    public void locateLibraryFile(FileItem f) {
        if (f == null || f.path == null) return;
        File parent = new File(f.path).getParentFile();
        String dir = parent == null ? "/" : parent.getAbsolutePath();
        exitLibrary();
        if (active != null) active.revealInLocation(Location.local(dir), f);
    }

    /** 退出资源库，回到文件窗格 */
    public void exitLibrary() {
        if (!libraryOpen) return;
        libraryOpen = false;
        if (libraryBox != null) libraryBox.setVisibility(View.GONE);
        if (panesBox != null) panesBox.setVisibility(View.VISIBLE);
        if (bottomBar != null) bottomBar.setVisibility(View.VISIBLE);
        if (btnTopSearch != null) btnTopSearch.setVisibility(View.VISIBLE);
        if (btnSwapPane != null) btnSwapPane.setVisibility(viewMode != MODE_DUAL ? View.VISIBLE : View.GONE);
        if (topPath != null && active != null && active.loc != null) topPath.setText(active.displayTitle());
        updateTopLoading();
        refreshBottomBar();
    }

    public int getViewMode() {
        return viewMode;
    }

    /** 资源库分类点击打开文件：图片/视频/音频使用同一分类列表作为连续浏览列表 */
    public void openLibraryFile(List<FileItem> list, FileItem clicked) {
        if (clicked == null || clicked.path == null) return;
        if (clicked.kind == FileItem.KIND_IMAGE || (Pane.isImageName(clicked.name) && clicked.kind != FileItem.KIND_VIDEO)) {
            ArrayList<String> urls = new ArrayList<String>();
            ArrayList<String> titles = new ArrayList<String>();
            if (list != null) {
                for (FileItem f : list) {
                    if (f == null || f.isDir || f.path == null) continue;
                    if (f.kind == FileItem.KIND_IMAGE || Pane.isImageName(f.name)) {
                        urls.add(f.path);
                        titles.add(f.name);
                    }
                }
            }
            int idx = urls.indexOf(clicked.path);
            if (idx < 0) {
                urls.add(0, clicked.path);
                titles.add(0, clicked.name);
                idx = 0;
            }
            try {
                Intent vi = new Intent(this, ImageViewerActivity.class);
                vi.putStringArrayListExtra("urls", urls);
                vi.putStringArrayListExtra("titles", titles);
                vi.putExtra("index", idx);
                startActivity(vi);
            } catch (Throwable t) {
                Ui.toast(this, "无法打开图片: " + t.getMessage());
            }
            return;
        }
        if (clicked.kind == FileItem.KIND_VIDEO || isSmbVideoName(clicked.name)) {
            ArrayList<String> urls = new ArrayList<String>();
            ArrayList<String> titles = new ArrayList<String>();
            if (list != null) {
                for (FileItem f : list) {
                    if (f == null || f.isDir || f.path == null) continue;
                    if (f.kind == FileItem.KIND_VIDEO || isSmbVideoName(f.name)) {
                        urls.add(f.path);
                        titles.add(f.name);
                    }
                }
            }
            int idx = urls.indexOf(clicked.path);
            if (idx < 0) {
                urls.add(0, clicked.path);
                titles.add(0, clicked.name);
                idx = 0;
            }
            try {
                Intent vi = new Intent(this, VideoPlayerActivity.class);
                vi.putStringArrayListExtra("urls", urls);
                vi.putStringArrayListExtra("titles", titles);
                vi.putExtra("index", idx);
                vi.putExtra("url", urls.get(idx));
                vi.putExtra("title", titles.get(idx));
                startActivity(vi);
            } catch (Throwable t) {
                Ui.toast(this, "无法打开播放器: " + t.getMessage());
            }
            return;
        }
        if (clicked.kind == FileItem.KIND_AUDIO || isAudioName(clicked.name)) {
            ArrayList<String> urls = new ArrayList<String>();
            ArrayList<String> titles = new ArrayList<String>();
            if (list != null) {
                for (FileItem f : list) {
                    if (f == null || f.isDir || f.path == null) continue;
                    if (f.kind == FileItem.KIND_AUDIO || isAudioName(f.name)) {
                        urls.add(f.path);
                        titles.add(f.name);
                    }
                }
            }
            int idx = urls.indexOf(clicked.path);
            if (idx < 0) {
                urls.add(0, clicked.path);
                titles.add(0, clicked.name);
                idx = 0;
            }
            try {
                Intent ai = new Intent(this, AudioPlayerActivity.class);
                ai.putStringArrayListExtra("urls", urls);
                ai.putStringArrayListExtra("titles", titles);
                ai.putExtra("index", idx);
                ai.putExtra("url", urls.get(idx));
                ai.putExtra("title", titles.get(idx));
                startActivity(ai);
            } catch (Throwable t) {
                Ui.toast(this, "无法打开音频播放器: " + t.getMessage());
            }
            return;
        }
        File f = new File(clicked.path);
        if (!f.exists()) {
            Ui.toast(this, "文件不存在");
            return;
        }
        if (!openBuiltInFile(f, clicked.name)) openLocalFile(f);
    }

    private static boolean sameText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void addStandardDir(List<String> labels, List<Location> locs, String base, String label, String sub) {
        File d = new File(base, sub);
        if (d.isDirectory()) {
            labels.add(label);
            locs.add(Location.local(d.getAbsolutePath()));
        }
    }

    /** 直角卡片式入口：权限管理 · 临时 Root / Shizuku */
    private void addPermissionEntryCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        card.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPermissionSub(true);
            }
        });

        TextView title = new TextView(this);
        title.setText("权限管理 · 临时 Root / Shizuku  ›");
        title.setTextSize(13.5f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_PRIMARY);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText(fileAccessSummary() + "\nRoot：" + rootShortStatus() + "  ·  Shizuku：" + shizukuShortStatus());
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.COLOR_SUB);
        sub.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 5);
        card.addView(sub, slp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        parent.addView(card, lp);
    }

    private String fileAccessSummary() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager() ? "所有文件访问：已开启" : "所有文件访问：未开启";
        }
        boolean ok = checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return ok ? "存储权限：已授权" : "存储权限：未授权";
    }

    private String rootShortStatus() {
        if (RootShell.isRequesting()) return "正在申请…";
        int st = RootShell.getState();
        if (st == RootShell.STATE_GRANTED) return "已获取（uid=0）";
        if (st == RootShell.STATE_DENIED) return "未通过";
        return "未申请";
    }

    private String shizukuShortStatus() {
        if (shizukuInstalledVersion() == null) return "未安装";
        if (!shizukuAlive()) return "已安装·未启动";
        return shizukuGranted() ? "已授权" : "已安装·待授权";
    }

    private String shizukuInstalledVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return pi.versionName != null ? pi.versionName : "?";
        } catch (Throwable t) {
            return null;
        }
    }

    /** 二级菜单页：访问权限 / 临时 Root / Shizuku（可在左侧或右侧二级面板中打开） */
    private void fillPermissionPanel(final LinearLayout panel, final boolean fromLeft) {
        if (panel == null) return;
        int savedY = fromLeft ? permScrollY : rightPermScrollY;
        for (int i = 0; i < panel.getChildCount(); i++) {
            View ch = panel.getChildAt(i);
            if (ch instanceof ScrollView) savedY = ((ScrollView) ch).getScrollY();
        }
        if (fromLeft) permScrollY = savedY; else rightPermScrollY = savedY;
        panel.removeAllViews();
        addSubHeader(panel, "权限设置", "路径访问 · 通知 · 后台下载 · 临时 Root · Shizuku", new Runnable() {
            @Override
            public void run() {
                if (fromLeft) {
                    populateDrawer();
                    hideLeftSub();
                } else {
                    hideRightSub();
                }
            }
        });

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 18));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        final int restoreY = savedY;
        final ScrollView restoreSv = sv;
        sv.post(new Runnable() {
            @Override
            public void run() {
                restoreSv.scrollTo(0, restoreY);
            }
        });

        // ========== 路径访问与通知 ==========
        addDrawerSection(content, "路径访问与通知");
        if (Build.VERSION.SDK_INT >= 30) {
            final boolean all = Environment.isExternalStorageManager();
            addPermCard(content,
                    "所有文件访问权限",
                    all ? "已开启" : "未开启",
                    all,
                    all ? "可以读取手机存储、下载目录和 Android/data 等目录"
                        : "Android 11 及以上需要开启「所有文件访问」，才能浏览完整存储和 Android/data",
                    all ? null : "去开启",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openAllFilesSettings();
                        }
                    });
        } else {
            boolean read = checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            boolean write = checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            boolean both = read && write;
            addPermCard(content,
                    "存储读写权限",
                    both ? "已授权" : (read ? "仅读取已授权" : "未授权"),
                    both,
                    "读取图片、下载和其他目录，并在存储中新建、复制、删除文件",
                    both ? null : "申请授权",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            requestPermissions(new String[]{
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
                        }
                    });
        }
        if (Build.VERSION.SDK_INT >= 33) {
            boolean img = checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean vid = checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            boolean aud = checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
            int n = (img ? 1 : 0) + (vid ? 1 : 0) + (aud ? 1 : 0);
            boolean allMedia = n == 3;
            addPermCard(content,
                    "媒体读取权限（图片 / 视频 / 音频）",
                    allMedia ? "已授权（3 / 3）" : (n == 0 ? "未授权" : "部分已授权（" + n + " / 3）"),
                    allMedia,
                    "Android 13 及以上按媒体类型授权；图片、视频、音乐缩略图和查看器会用到",
                    allMedia ? null : "申请授权",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            requestPermissions(new String[]{
                                    android.Manifest.permission.READ_MEDIA_IMAGES,
                                    android.Manifest.permission.READ_MEDIA_VIDEO,
                                    android.Manifest.permission.READ_MEDIA_AUDIO}, 3);
                        }
                    });
        }

        // 通知权限：后台下载进度与完成通知
        if (Build.VERSION.SDK_INT >= 33) {
            final boolean notifOk = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
            addPermCard(content,
                    "通知权限（后台下载进度）",
                    notifOk ? "已授权" : "未授权",
                    notifOk,
                    "勾选文件后台下载大文件时，在通知栏显示实时进度、取消按钮和完成提示；Android 13 及以上需要授予通知权限",
                    notifOk ? null : "去授权",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (Build.VERSION.SDK_INT >= 33) {
                                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 4);
                            }
                        }
                    });
        } else {
            addPermCard(content,
                    "通知权限（后台下载进度）",
                    "已授权（系统默认开启）",
                    true,
                    "后台下载时会在通知栏显示实时进度和完成提示",
                    null, null);
        }

        // 后台保活：忽略电池优化，避免系统省电策略中断长时间后台下载
        boolean batteryOk = true;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {
        }
        final boolean batteryOkNow = batteryOk;
        addPermCard(content,
                "后台运行（电池优化）",
                batteryOkNow ? "不受限制" : "可能被系统清理",
                batteryOkNow,
                "长时间后台下载建议将 AG管理器 设为「不受限制」；部分手机在省电模式下仍可能限制后台网络",
                batteryOkNow ? null : "去设置",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                        } catch (Throwable t) {
                            try {
                                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Throwable ignored) {
                                Ui.toast(MainActivity.this, "无法打开系统设置");
                            }
                        }
                    }
                });

        // ========== 临时 Root（内置持久 su 会话 + 高权限执行） ==========
        addDrawerSection(content, "临时 Root（内置）");
        boolean rRequesting = RootShell.isRequesting();
        int rState = RootShell.getState();
        boolean rOk = RootShell.isGranted();
        String rStatus = rRequesting ? "正在申请…" : (rOk ? "已获取（uid=0）" : (rState == RootShell.STATE_DENIED ? "未通过 / 不可用" : "未申请"));
        String rDesc;
        if (rRequesting) rDesc = "正在等待 Root 管理器授权，请在弹出的窗口中点「允许」…";
        else if (rOk) rDesc = "内置持久 su 会话已就绪（uid=0）。无需 Shizuku：可直接浏览 /Android/data、/data 等受限目录，查看/删除/重命名受限文件，并在下方 Root 终端执行命令；释放或退出应用后会话关闭。";
        else if (rState == RootShell.STATE_IDLE) rDesc = "不依赖 Shizuku 的独立临时 Root：点击后由 Magisk / KernelSU / APatch 等 Root 管理器弹窗确认，授权后本应用内置持久 su 会话用于高权限执行，仅本次运行有效。设备未 Root 时不可用。";
        else rDesc = RootShell.getDetail().isEmpty() ? "未获取到 Root 授权；请确认设备已 Root 并在 Root 管理器中允许本应用。" : RootShell.getDetail();
        final String rBtn;
        if (rRequesting) rBtn = null;
        else if (rOk) rBtn = "释放临时 Root";
        else if (rState == RootShell.STATE_DENIED) rBtn = "重新申请";
        else rBtn = "申请临时 Root";
        final boolean wasOk = rOk;
        addPermCard(content,
                "内置临时 Root（su）",
                rStatus,
                rOk,
                rDesc,
                rBtn,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (wasOk) releaseTemporaryRoot();
                        else requestTemporaryRoot();
                    }
                });

        if (rOk) {
            addRootTerminalCard(content);
            addDrawerSection(content, "Root 文件访问");
            addDrawerItemAngular(content, "打开 /Android/data", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openRootDir(Environment.getExternalStorageDirectory().getAbsolutePath() + "/Android/data");
                }
            });
            addDrawerItemAngular(content, "打开 /data/data", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openRootDir("/data/data");
                }
            });
        }

        // ========== Shizuku ==========
        addDrawerSection(content, "Shizuku（ADB 临时权限）");
        String ver = shizukuInstalledVersion();
        boolean installed = ver != null;
        boolean alive = installed && shizukuAlive();
        boolean granted = alive && shizukuGranted();
        String shizukuStatus;
        String shizukuDesc;
        String shizukuBtn;
        if (!installed) {
            shizukuStatus = "未安装";
            shizukuDesc = "未检测到 Shizuku。安装并启动 Shizuku 后，可在不 Root 的情况下通过 ADB 获得临时高权限。";
            shizukuBtn = "了解 Shizuku";
        } else if (!alive) {
            shizukuStatus = "已安装 · 服务未启动";
            shizukuDesc = "已检测到 Shizuku v" + ver + "，但服务尚未运行。请先打开 Shizuku，通过无线调试或连接电脑启动服务后再回来申请授权。";
            shizukuBtn = "打开 Shizuku 启动服务";
        } else if (!granted) {
            shizukuStatus = "已安装 · 待授权";
            shizukuDesc = "本应用已接入 Shizuku API。点击「申请 Shizuku 授权」后，Shizuku 会弹出授权窗口；允许后本应用会出现在 Shizuku 的「应用管理」列表中，并可获得 ADB 级临时权限。";
            shizukuBtn = "申请 Shizuku 授权";
        } else {
            shizukuStatus = "已授权 · v" + ver;
            shizukuDesc = "Shizuku 授权已生效，本应用已出现在 Shizuku 的「应用管理」列表中。已可通过 Shizuku（ADB shell 身份）浏览 Android/data、Android/obb 等受限目录并读取其中的文件；退出应用后授权仍由 Shizuku 管理，可随时撤回。";
            shizukuBtn = "打开 Shizuku";
        }
        final boolean shizukuGrantedNow = granted;
        final boolean shizukuAliveNow = alive;
        addPermCard(content,
                "Shizuku",
                shizukuStatus,
                granted,
                shizukuDesc,
                shizukuBtn,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (shizukuGrantedNow) {
                            openShizuku();
                        } else if (shizukuAliveNow) {
                            requestShizukuPermission();
                        } else {
                            openShizuku();
                        }
                    }
                });
        if (installed) {
            addDrawerItemAngular(content, "打开 Shizuku 应用管理", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openShizuku();
                }
            });
        }

        // ========== 其他 ==========
        addDrawerSection(content, "其他");
        addDrawerItemAngular(content, "打开系统应用权限设置", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                } catch (Throwable t) {
                    Ui.toast(MainActivity.this, "无法打开系统设置");
                }
            }
        });
        if (Build.VERSION.SDK_INT >= 26) {
            addDrawerItemAngular(content, "打开系统通知设置", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        Intent ni = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        ni.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                        startActivity(ni);
                    } catch (Throwable t) {
                        Ui.toast(MainActivity.this, "无法打开系统通知设置");
                    }
                }
            });
        }
    }

    /** 直角权限状态卡片 */
    private void addPermCard(LinearLayout parent, String titleText, String statusText, boolean ok,
                             String descText, String buttonLabel, View.OnClickListener buttonClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        card.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, ok ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, this));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(13.5f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView status = new TextView(this);
        status.setText(statusText);
        status.setTextSize(10.5f);
        status.setTextColor(ok ? Ui.COLOR_PRIMARY : Ui.COLOR_SUB);
        status.setSingleLine(true);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        status.setBackground(Ui.roundBg(ok ? Ui.COLOR_SELECT : (Ui.dark ? 0xFF2A2D31 : 0xFFF1F5F9), 0, 0, this));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = Ui.dp(this, 8);
        titleRow.addView(status, stlp);
        card.addView(titleRow);

        TextView desc = new TextView(this);
        desc.setText(descText);
        desc.setTextSize(10.5f);
        desc.setTextColor(Ui.COLOR_SUB);
        desc.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 6);
        card.addView(desc, dlp);

        if (buttonLabel != null && buttonClick != null) {
            TextView btn = new TextView(this);
            btn.setText(buttonLabel);
            btn.setTextSize(12f);
            btn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            btn.setTextColor(0xFFFFFFFF);
            btn.setGravity(Gravity.CENTER);
            btn.setSingleLine(true);
            btn.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
            int btnFill = Ui.dark ? Ui.darken(Ui.COLOR_PRIMARY, 0.22f) : Ui.COLOR_PRIMARY;
            btn.setBackground(Ui.roundBg(btnFill, 0, 0, this));
            btn.setClickable(true);
            btn.setOnClickListener(buttonClick);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(this, 10);
            blp.gravity = Gravity.END;
            card.addView(btn, blp);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        parent.addView(card, lp);
    }

    private void reloadPermissionUi() {
        if (leftSubOpen && SUB_PERM.equals(leftSubKind)) {
            fillPermissionPanel(leftSubPanel, true);
        } else if (rightSubOpen && SUB_PERM.equals(rightSubKind)) {
            fillPermissionPanel(rightSubPanel, false);
        } else if (drawerOpen) {
            populateDrawer();
        }
    }

    private void openAllFilesSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable ignored) {
                Ui.toast(this, "无法打开所有文件访问设置");
            }
        }
    }

    private void requestTemporaryRoot() {
        if (RootShell.isRequesting()) return;
        rootTermOut = "";
        rootTermRunning = false;
        reloadPermissionUi();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = RootShell.request();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Ui.toast(MainActivity.this, ok ? "已获取临时 Root（uid=0）" : "未获取到 Root 权限");
                        if (ok) {
                            // 若窗格正停在之前没有权限的受限目录，授权成功后立即重新加载
                            try { if (left != null) left.load(); } catch (Throwable ignored) {}
                            try { if (right != null) right.load(); } catch (Throwable ignored) {}
                        }
                        reloadPermissionUi();
                    }
                });
            }
        });
    }

    private void releaseTemporaryRoot() {
        RootShell.release();
        rootTermOut = "";
        rootTermRunning = false;
        Ui.toast(this, "已释放临时 Root（su 会话已关闭）");
        try { if (left != null) left.load(); } catch (Throwable ignored) {}
        try { if (right != null) right.load(); } catch (Throwable ignored) {}
        reloadPermissionUi();
    }

    /** 内置 Root 终端卡片：在同一个持久 su 会话里执行高权限命令 */
    private void addRootTerminalCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        card.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));

        TextView title = new TextView(this);
        title.setText("内置 Root 终端");
        title.setTextSize(13.5f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("命令直接在当前 su 会话中执行，例如：ls -l /data/data、cat /proc/mounts、id");
        desc.setTextSize(10.5f);
        desc.setTextColor(Ui.COLOR_SUB);
        desc.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 5);
        card.addView(desc, dlp);

        final EditText input = new EditText(this);
        input.setTextSize(12f);
        input.setTextColor(Ui.COLOR_TEXT);
        input.setHintTextColor(Ui.COLOR_SUB);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setSingleLine(true);
        input.setHint("输入要执行的 Root 命令");
        input.setText(rootTermCmd == null ? "" : rootTermCmd);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        input.setBackground(Ui.roundBg(Ui.dark ? 0xFF121418 : 0xFFF6F8FA, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 8);
        card.addView(input, ilp);

        TextView run = new TextView(this);
        run.setText(rootTermRunning ? "执行中…" : "执行命令");
        run.setTextSize(12f);
        run.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        run.setTextColor(0xFFFFFFFF);
        run.setGravity(Gravity.CENTER);
        run.setSingleLine(true);
        run.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        int btnFill = Ui.dark ? Ui.darken(Ui.COLOR_PRIMARY, 0.22f) : Ui.COLOR_PRIMARY;
        run.setBackground(Ui.roundBg(btnFill, 0, 0, this));
        run.setClickable(true);
        run.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rootTermRunning) return;
                final String cmd = input.getText().toString().trim();
                if (cmd.isEmpty()) {
                    Ui.toast(MainActivity.this, "请输入要执行的命令");
                    return;
                }
                if (!RootShell.isGranted()) {
                    Ui.toast(MainActivity.this, "请先申请临时 Root");
                    return;
                }
                rootTermCmd = cmd;
                rootTermRunning = true;
                rootTermOut = "> " + cmd + "\n执行中…";
                reloadPermissionUi();
                bg.execute(new Runnable() {
                    @Override
                    public void run() {
                        RootShell.Result res = RootShell.exec(cmd, 15000);
                        String text = res.output.trim().isEmpty() ? "(无输出)" : res.output;
                        if (text.length() > 4000) text = text.substring(0, 4000) + "\n…（输出过长已截断）";
                        final String finalText = "> " + cmd + "\n" + text + "\n[退出码 " + res.exitCode + "]";
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                rootTermRunning = false;
                                rootTermOut = finalText;
                                reloadPermissionUi();
                            }
                        });
                    }
                });
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 8);
        rlp.gravity = Gravity.END;
        card.addView(run, rlp);

        if (rootTermOut != null && !rootTermOut.isEmpty()) {
            TextView out = new TextView(this);
            out.setText(rootTermOut);
            out.setTextSize(10.5f);
            out.setTypeface(android.graphics.Typeface.MONOSPACE);
            out.setTextColor(Ui.COLOR_TEXT);
            out.setBackground(Ui.roundBg(Ui.dark ? 0xFF121418 : 0xFFF6F8FA, Ui.COLOR_DIVIDER, 0, this));
            out.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            out.setLineSpacing(Ui.dp(this, 2), 1f);
            out.setTextIsSelectable(true);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = Ui.dp(this, 8);
            card.addView(out, olp);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        parent.addView(card, lp);
    }

    /** Root 模式下跳转到受限目录（先关闭所有面板） */
    private void openRootDir(String path) {
        closeAllPanelsNow();
        if (active == null) active = left;
        exitLibrary();
        if (active != null) active.setLocation(Location.local(path));
    }

    private void registerShizukuListeners() {
        if (shizukuListenersRegistered) return;
        try {
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener);
            Shizuku.addBinderDeadListener(shizukuBinderDeadListener);
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
            shizukuListenersRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterShizukuListeners() {
        if (!shizukuListenersRegistered) return;
        try { Shizuku.removeBinderReceivedListener(shizukuBinderListener); } catch (Throwable ignored) {}
        try { Shizuku.removeBinderDeadListener(shizukuBinderDeadListener); } catch (Throwable ignored) {}
        try { Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener); } catch (Throwable ignored) {}
        shizukuListenersRegistered = false;
    }

    private boolean shizukuAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean shizukuGranted() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 向 Shizuku 发起运行时授权申请；同意后本应用会出现在 Shizuku「应用管理」列表 */
    private void requestShizukuPermission() {
        if (!shizukuAlive()) {
            Ui.toast(this, "请先启动 Shizuku 服务");
            openShizuku();
            return;
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                Ui.toast(this, "Shizuku 已授权");
                refreshPermissionPageAfterResume();
                return;
            }
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
        } catch (Throwable t) {
            Ui.toast(this, "无法申请 Shizuku 授权，请确认 Shizuku 服务已启动");
            refreshPermissionPageAfterResume();
        }
    }

    private void openShizuku() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/")));
        } catch (Throwable t) {
            Ui.toast(this, "无法打开 Shizuku 页面");
        }
    }

    /** 直角样式的面板条目（左上角「文件位置 / 访问权限」面板使用） */
    private void addDrawerItemAngular(LinearLayout parent, String label, boolean on, View.OnClickListener click) {
        TextView item = new TextView(this);
        item.setText(on ? label + "  ✓" : label);
        item.setTextSize(13.5f);
        item.setTextColor(on ? Ui.COLOR_PRIMARY : Ui.COLOR_TEXT);
        item.setSingleLine(true);
        item.setEllipsize(TextUtils.TruncateAt.END);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        item.setBackground(Ui.roundBg(on ? Ui.COLOR_SELECT : 0x00000000, on ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, this));
        item.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 5);
        parent.addView(item, lp);
    }

    /** 右侧面板：更多选项（视图模式、配色、权限、关于） */
    private void populateMorePanel() {
        morePanel.removeAllViews();
        addPanelHeader(morePanel, "更多选项", "视图、配色与其他设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
            }
        });

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 16));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        morePanel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "视图模式");
        addDrawerItem(content, "双列表模式", viewMode == MODE_DUAL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setViewMode(MODE_DUAL);
            }
        });
        addDrawerItem(content, "单列表模式", viewMode == MODE_SINGLE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setViewMode(MODE_SINGLE);
            }
        });
        addDrawerItem(content, "九宫格模式（文件夹信息 + 3列网格）", viewMode == MODE_GRID, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setViewMode(MODE_GRID);
            }
        });

        addDrawerSection(content, "显示设置");
        addDrawerItem(content, "显示图片 / 视频缩略图", Ui.showThumbnails, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.setShowThumbnails(MainActivity.this, !Ui.showThumbnails);
                refreshListDisplay();
                Ui.toast(MainActivity.this, Ui.showThumbnails ? "已显示图片 / 视频缩略图" : "已隐藏缩略图，只显示默认图标");
                populateMorePanel();
            }
        });
        addDrawerItem(content, "显示文件大小", Ui.showFileSize, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.setShowFileSize(MainActivity.this, !Ui.showFileSize);
                refreshListDisplay();
                Ui.toast(MainActivity.this, Ui.showFileSize ? "已显示文件大小" : "已隐藏文件大小");
                populateMorePanel();
            }
        });
        addDrawerItem(content, "显示系统隐藏文件", Ui.showHiddenFiles, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.setShowHiddenFiles(MainActivity.this, !Ui.showHiddenFiles);
                // 切换隐藏文件显示后立即重新加载两个窗格
                try { if (left != null) left.load(); } catch (Throwable ignored) {}
                try { if (right != null) right.load(); } catch (Throwable ignored) {}
                Ui.toast(MainActivity.this, Ui.showHiddenFiles ? "已显示系统隐藏文件" : "已隐藏系统隐藏文件");
                populateMorePanel();
            }
        });

        addDrawerSection(content, "开屏默认显示");
        addDrawerItem(content, "九宫格模式", defaultViewMode == MODE_GRID, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setDefaultViewMode(MODE_GRID);
            }
        });
        addDrawerItem(content, "单列表模式", defaultViewMode == MODE_SINGLE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setDefaultViewMode(MODE_SINGLE);
            }
        });
        addDrawerItem(content, "双列表模式", defaultViewMode == MODE_DUAL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                setDefaultViewMode(MODE_DUAL);
            }
        });

        addDrawerSection(content, "书签与开屏路径");
        addDrawerItem(content, "将当前路径新增为书签", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addCurrentBookmark();
            }
        });
        Location curLoc = activeLocation();
        Location startupLoc = BookmarkStore.loadStartup(this);
        boolean isStartup = BookmarkStore.sameLocation(startupLoc, curLoc);
        addDrawerItem(content, "记录当前路径为开屏路径", isStartup, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                recordCurrentAsStartup();
            }
        });
        addDrawerItem(content, "书签文件夹  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBookmarkSub();
            }
        });

        addDrawerSection(content, "文件工具");
        addDrawerItem(content, "排序  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSortSub();
            }
        });
        addDrawerItem(content, "密码管理  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                showPasswordBookDialog();
            }
        });
        addDrawerItem(content, "下载列表  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMorePanel();
                showDownloadHistoryDialog();
            }
        });
        addDrawerItem(content, "网络位置（SMB / FTP / FTPS / WebDAV）  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNetworkSub();
            }
        });

        addDrawerSection(content, "外观");
        addDrawerItem(content, "配色  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openThemeSub();
            }
        });

        addDrawerSection(content, "其他");
        addDrawerItem(content, "权限设置（访问路径 / 通知 / 后台下载 / Shizuku）  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPermissionSub(false);
            }
        });
        addDrawerItem(content, "关于 / 使用说明（v" + appVersionName() + "）  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAboutSub();
            }
        });
    }

    private void addPanelHeader(LinearLayout panel, String titleText, String subText, View.OnClickListener closeClick) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 10));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(18f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        titleBox.addView(title);
        TextView sub = new TextView(this);
        sub.setText(subText);
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.COLOR_SUB);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("×");
        close.setTextSize(22f);
        close.setTextColor(Ui.COLOR_TEXT);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 6));
        close.setOnClickListener(closeClick);
        header.addView(close);
        panel.addView(header);

        View line = new View(this);
        line.setBackgroundColor(Ui.COLOR_DIVIDER);
        panel.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));
    }

    /** 二级菜单面板头部：‹ 返回一级菜单 + 标题 + 关闭 */
    private void addSubHeader(final LinearLayout panel, String titleText, String subText, final Runnable onBack) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 10));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(Ui.COLOR_PRIMARY);
        back.setGravity(Gravity.CENTER);
        back.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 4));
        back.setContentDescription("返回上一级");
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onBack != null) onBack.run();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tblp.leftMargin = Ui.dp(this, 2);
        header.addView(titleBox, tblp);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(17.5f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(title);

        TextView sub = new TextView(this);
        sub.setText(subText == null ? "" : subText);
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.COLOR_SUB);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(sub);

        TextView close = new TextView(this);
        close.setText("×");
        close.setTextSize(22f);
        close.setTextColor(Ui.COLOR_TEXT);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 6));
        close.setContentDescription("关闭菜单");
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        header.addView(close);
        panel.addView(header);

        View line = new View(this);
        line.setBackgroundColor(Ui.COLOR_DIVIDER);
        panel.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));
    }

    /** 二级菜单里的直角按钮：主按钮实心主题色，次按钮描边 */
    private TextView addPanelButton(LinearLayout parent, String label, boolean primary, View.OnClickListener click) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextSize(13f);
        btn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        int btnFill = Ui.dark ? Ui.darken(Ui.COLOR_PRIMARY, 0.22f) : Ui.COLOR_PRIMARY;
        if (primary) {
            btn.setTextColor(0xFFFFFFFF);
            btn.setBackground(Ui.roundBg(btnFill, 0, 0, this));
        } else {
            btn.setTextColor(Ui.COLOR_TEXT);
            btn.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        }
        btn.setClickable(true);
        btn.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        parent.addView(btn, lp);
        return btn;
    }

    private TextView subNote(String text) {
        TextView tv = new TextView(this);
        tv.setText(text == null ? "" : text);
        tv.setTextSize(11.5f);
        tv.setTextColor(Ui.COLOR_SUB);
        tv.setLineSpacing(Ui.dp(this, 2), 1f);
        tv.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        return tv;
    }

    private static boolean sameLocation(Location a, Location b) {
        if (a == null || b == null) return false;
        if (a.type != b.type) return false;
        if (!eqStr(a.path, b.path)) return false;
        if (!eqStr(a.serverId, b.serverId)) return false;
        return eqStr(a.share, b.share);
    }

    private static boolean eqStr(String x, String y) {
        return x == null ? y == null : x.equals(y);
    }

    private void addDrawerSection(LinearLayout parent, String label) {
        TextView sec = new TextView(this);
        sec.setText(label);
        sec.setTextSize(11.5f);
        sec.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        sec.setTextColor(Ui.COLOR_PRIMARY);
        sec.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 4));
        parent.addView(sec);
    }

    private void addDrawerItem(LinearLayout parent, String label, boolean on, View.OnClickListener click) {
        TextView item = new TextView(this);
        item.setText(on ? label + "  ✓" : label);
        item.setTextSize(13.5f);
        item.setTextColor(on ? Ui.COLOR_PRIMARY : Ui.COLOR_TEXT);
        item.setSingleLine(true);
        item.setEllipsize(TextUtils.TruncateAt.END);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        item.setBackground(Ui.roundBg(on ? 0x22FFFFFF : 0x00000000, 0x33FFFFFF, 9, this));
        item.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 3);
        parent.addView(item, lp);
    }

    private void arrangePanes() {
        if (left == null || right == null) return;
        landscape = true;
        panesBox.removeAllViews();
        panesBox.setOrientation(LinearLayout.HORIZONTAL);
        if (viewMode == MODE_DUAL) {
            // 双列表：竖屏、横屏都是左右等宽双栏（MT 管理器样式）
            left.setGridMode(false);
            right.setGridMode(false);
            panesBox.addView(left.rootBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            addDivider(true);
            panesBox.addView(right.rootBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        } else {
            Pane p = active != null ? active : left;
            boolean g = viewMode == MODE_GRID;
            left.setGridMode(g);
            right.setGridMode(g);
            panesBox.addView(p.rootBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
    }

    private void setViewMode(int mode) {
        if (mode == viewMode) return;
        viewMode = mode;
        getSharedPreferences("cx", 0).edit().putInt("view_mode", mode).apply();
        if (btnSwapPane != null) btnSwapPane.setVisibility(!libraryOpen && viewMode != MODE_DUAL ? View.VISIBLE : View.GONE);
        arrangePanes();
        if (libraryOpen) {
            if (topPath != null) topPath.setText("资源库");
            if (library != null) library.onViewModeChanged();
        }
        refreshBottomBar();
        String[] names = {"双列表模式", "单列表模式", "九宫格模式"};
        Ui.toast(this, "已切换为" + names[mode]);
    }

    /** 设置开屏默认显示模式；同时切换到该视图，下次启动按此模式打开 */
    private void setDefaultViewMode(int mode) {
        if (mode < MODE_DUAL || mode > MODE_GRID) mode = MODE_GRID;
        defaultViewMode = mode;
        Ui.saveDefaultViewMode(this, mode);
        if (viewMode != mode) setViewMode(mode);
        String[] names = {"双列表模式", "单列表模式", "九宫格模式"};
        Ui.toast(this, "开屏默认已设为" + names[mode]);
    }

    /** 切换「显示文件大小」后刷新两个窗格的条目文字（不重新读目录，保持滚动位置） */
    private void refreshListDisplay() {
        try {
            if (left != null && left.adapter != null) left.adapter.notifyDataSetChanged();
        } catch (Throwable ignored) {
        }
        try {
            if (right != null && right.adapter != null) right.adapter.notifyDataSetChanged();
        } catch (Throwable ignored) {
        }
        if (libraryOpen && library != null) {
            try { library.refreshDisplay(); } catch (Throwable ignored) {
            }
        }
    }

    private void switchActivePane() {
        if (left == null || right == null) return;
        Pane p = active == left ? right : left;
        active = p;
        left.setActive(active == left);
        right.setActive(active == right);
        if (!libraryOpen && topPath != null && active != null && active.loc != null) topPath.setText(active.displayTitle());
        updateTopLoading();
        arrangePanes();
        refreshBottomBar();
    }

    /** 顶栏路径旁的加载转圈只在当前窗格加载时显示 */
    private void updateTopLoading() {
        if (topLoading == null) return;
        boolean show = !libraryOpen && active != null && active.isLoading();
        topLoading.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    public void onLoadingChanged(Pane p, boolean loading) {
        if (p == active) updateTopLoading();
    }

    /** 右上角滑出的切换提示（显示在屏幕右侧） */
    private void showPaneTip(String msg) {
        if (drawerHost == null) return;
        if (paneTipView == null) {
            TextView tv = new TextView(this);
            tv.setTextSize(13f);
            tv.setTextColor(0xFFFFFFFF);
            tv.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xE6202124);
            tv.setBackground(bg);
            tv.setElevation(Ui.dp(this, 8));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            lp.rightMargin = Ui.dp(this, 14);
            drawerHost.addView(tv, lp);
            paneTipView = tv;
        }
        paneTipView.setText(msg);
        paneTipView.setVisibility(View.VISIBLE);
        paneTipView.setAlpha(0f);
        paneTipView.setTranslationX(Ui.dp(this, 18));
        paneTipView.animate().alpha(1f).translationX(0f).setDuration(180).start();
        if (paneTipHide != null) ui.removeCallbacks(paneTipHide);
        paneTipHide = new Runnable() {
            @Override
            public void run() {
                if (paneTipView == null) return;
                paneTipView.animate().alpha(0f).translationX(Ui.dp(MainActivity.this, 18)).setDuration(220).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (paneTipView != null) paneTipView.setVisibility(View.GONE);
                    }
                }).start();
            }
        };
        ui.postDelayed(paneTipHide, 1500);
    }

    private void addDivider(boolean horizontal) {
        divider = new View(this);
        divider.setBackgroundColor(Ui.COLOR_DIVIDER);
        if (horizontal) {
            panesBox.addView(divider, new LinearLayout.LayoutParams(Ui.dp(this, 1), LinearLayout.LayoutParams.MATCH_PARENT));
        } else {
            panesBox.addView(divider, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        arrangePanes();
    }

    // ==================== Pane.Host ====================

    @Override
    public void onPaneActivated(Pane p) {
        if (active == p) {
            if (!libraryOpen && topPath != null && p != null && p.loc != null) topPath.setText(p.displayTitle());
            updateTopLoading();
            return;
        }
        active = p;
        left.setActive(p == left);
        right.setActive(p == right);
        if (!libraryOpen && topPath != null && p != null && p.loc != null) topPath.setText(p.displayTitle());
        updateTopLoading();
        refreshBottomBar();
    }

    @Override
    public void onSelectionChanged(Pane p) {
        if (p == active) refreshBottomBar();
        if (!libraryOpen && topPath != null && active != null && active.loc != null) topPath.setText(active.displayTitle());
        updateTopLoading();
    }

    private Pane other(Pane p) {
        return p == left ? right : left;
    }

    // ==================== 底部栏 ====================

    private void refreshBottomBar() {
        if (bottomButtons == null || active == null) return;
        if (archiveFab != null) archiveFab.setVisibility(View.GONE);
        bottomButtons.removeAllViews();
        if (!libraryOpen && topPath != null && active != null && active.loc != null) topPath.setText(active.displayTitle());
        updateTopLoading();
        if (active.inArchive()) {
            refreshArchiveBottomBar();
            return;
        }
        if (active.searchMode) {
            addBottomBtn("← 返回", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    active.exitSearchMode();
                }
            });
            addBottomBtn("搜索", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSearchModal();
                }
            });
            View bottomRefresh = buildRefreshButton(false);
            bottomButtons.addView(bottomRefresh);
            applyRefreshVisual(refreshing);
            addDotsBtn();
            return;
        }
        addBottomBtn("← 返回", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                active.goUp();
            }
        });
        addBottomBtn("新建", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newMenu(v);
            }
        });
        View bottomRefresh = buildRefreshButton(false);
        bottomButtons.addView(bottomRefresh);
        applyRefreshVisual(refreshing);
        addDotsBtn();
    }

    /** 压缩包预览时的底部工具栏：返回 / 解压选中(N) / 解压全部 / ⋮（全选当前、清空勾选） */
    private void refreshArchiveBottomBar() {
        final Pane p = active;
        if (archiveFab != null) {
            archiveFab.setText(p.adapter.selected.isEmpty() ? "解压" : "解压选中(" + p.adapter.selected.size() + ")");
            archiveFab.setVisibility(View.VISIBLE);
        }
        addBottomBtn("← 返回", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                p.goUp();
            }
        });
        addBottomBtn("解压选中(" + p.adapter.selected.size() + ")", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (p.adapter.selected.isEmpty()) {
                    Ui.toast(MainActivity.this, "请先点条目右侧的方框勾选要解压的文件/文件夹");
                    return;
                }
                archiveExtractDialog(p, false, v);
            }
        });
        addBottomBtn("解压全部", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                archiveExtractDialog(p, true, v);
            }
        });
        addDotsBtn();
    }

    /** 右下角「⋮」按钮：排序、搜索、网络以及勾选文件后的批量操作都收进这里 */
    private void addDotsBtn() {
        TextView b = Ui.barButton(this, "⋮", Ui.COLOR_BOTTOM_TEXT, null);
        b.setTextSize(22f);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = Ui.dp(this, 1);
        lp.rightMargin = Ui.dp(this, 1);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDotsMenu(v);
            }
        });
        bottomButtons.addView(b, lp);
    }

    /** 解析分卷文件名的卷号信息：返回 {合并标识, 压缩包基础名, 卷号数字}，不是分卷返回 null */
    private static String[] splitVolumeMeta(String name) {
        if (name == null) return null;
        String low = name.toLowerCase(Locale.ROOT);
        String[] markers = {".7z.", ".zip.", ".rar."};
        for (String m : markers) {
            int idx = low.lastIndexOf(m);
            if (idx < 0 || idx + m.length() >= name.length()) continue;
            String tail = name.substring(idx + m.length());
            String digits = simpleVolumeDigits(tail);
            if (digits != null) {
                String base = name.substring(0, idx + m.length() - 1);
                return new String[]{base.toLowerCase(Locale.ROOT), base, digits};
            }
        }
        if (low.endsWith(".rar")) {
            int pi = low.lastIndexOf(".part");
            if (pi >= 0 && pi + 5 < name.length() - 4) {
                String tail = name.substring(pi + 5, name.length() - 4);
                String digits = simpleVolumeDigits(tail);
                if (digits != null) {
                    String base = name.substring(0, pi);
                    return new String[]{base.toLowerCase(Locale.ROOT) + ".part", base, digits};
                }
            }
        }
        return null;
    }

    private static String simpleVolumeDigits(String tail) {
        if (tail == null || tail.isEmpty()) return null;
        if (tail.charAt(0) < '0' || tail.charAt(0) > '9') return null;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
            else if (c > 127) continue;
            else return null;
        }
        return digits.length() == 0 ? null : digits.toString();
    }

    private static int compareVolumeDigits(String a, String b) {
        String x = a, y = b;
        while (x.length() > 1 && x.charAt(0) == '0') x = x.substring(1);
        while (y.length() > 1 && y.charAt(0) == '0') y = y.substring(1);
        if (x.length() != y.length()) return x.length() - y.length();
        return x.compareTo(y);
    }

    /** 同时框选多个分卷（如 .7z.001/.002/.003）时，找出应作为解压入口的第一卷；不构成同一组返回 null */
    private static FileItem resolveSelectedSplitStart(List<FileItem> sel) {
        if (sel == null || sel.size() < 2) return null;
        String commonKey = null;
        String minDigits = null;
        FileItem start = null;
        for (FileItem it : sel) {
            if (it == null || it.isDir || it.isServerNode || it.isShareNode || it.isNet()) return null;
            String[] meta = splitVolumeMeta(it.name);
            if (meta == null) return null;
            if (commonKey == null) commonKey = meta[0];
            else if (!commonKey.equals(meta[0])) return null;
            if (start == null || compareVolumeDigits(meta[2], minDigits) < 0) {
                start = it;
                minDigits = meta[2];
            }
        }
        return start;
    }

    private void showDotsMenu(final View anchor) {
        final Pane p = active;
        if (p == null) return;
        final List<String> labels = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (p.inArchive()) {
            labels.add("密码本");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    showPasswordBookDialog();
                }
            });
            labels.add("全选当前");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    p.adapter.selectAll();
                    Ui.toast(MainActivity.this, "已勾选当前目录 " + p.adapter.getCount() + " 项");
                }
            });
            labels.add("清空勾选");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    p.adapter.clearSelection();
                }
            });
        } else if (p.adapter.selecting) {
            // 勾选状态下的菜单只显示文件操作，不再混杂排序/搜索/网络
            labels.add("全选");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    p.adapter.selectAll();
                }
            });
            labels.add("清空勾选");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    p.adapter.clearSelection();
                }
            });
            labels.add("复制");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    doCopyOrMove(false);
                }
            });
            labels.add("移动");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    doCopyOrMove(true);
                }
            });
            labels.add("删除");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    confirmDelete();
                }
            });
            labels.add("压缩");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    compressDialog();
                }
            });
            final List<FileItem> selForExtract = p.adapter.selectedItems();
            // 只有恰好勾选了一个受支持的压缩包时才显示「解压缩」，普通文件/文件夹不显示
            boolean canExtract = selForExtract.size() == 1
                    && selForExtract.get(0) != null
                    && !selForExtract.get(0).isDir
                    && !selForExtract.get(0).isServerNode
                    && !selForExtract.get(0).isShareNode
                    && FileItem.isSupportedArchive(selForExtract.get(0).name);
            if (canExtract) {
                labels.add("解压缩");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        extractDialog(p, selForExtract.get(0), anchor);
                    }
                });
            }
            // 同时框选同一组分卷时，在右下角 ⋮ 菜单里提供「解压」入口（自动合并整组分卷）
            final FileItem splitStart = selForExtract.size() >= 2 ? resolveSelectedSplitStart(selForExtract) : null;
            if (splitStart != null) {
                labels.add("解压（合并分卷）");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        extractDialog(p, splitStart, anchor);
                    }
                });
            }
            if (selForExtract.size() == 1 && selForExtract.get(0) != null) {
                if (p.searchMode) {
                    final FileItem locItem = selForExtract.get(0);
                    labels.add("所在位置");
                    acts.add(new Runnable() {
                        @Override
                        public void run() {
                            locateSelectedSearchResult(p, locItem);
                        }
                    });
                }
                labels.add("属性");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        showProperties(selForExtract.get(0));
                    }
                });
            }
            final List<FileItem> remoteForDownload = new ArrayList<>();
            for (FileItem x : selForExtract) {
                if (x != null && !x.isDir && !x.isServerNode && !x.isShareNode && x.isNet()) remoteForDownload.add(x);
            }
            if (!remoteForDownload.isEmpty()) {
                labels.add("下载");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        downloadSelectedToPublic(remoteForDownload);
                    }
                });
            }
            labels.add("重命名");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    List<FileItem> sel = p.adapter.selectedItems();
                    if (sel.isEmpty()) return;
                    if (sel.size() == 1) {
                        renameDialog(sel.get(0));
                    } else {
                        batchRenameDialog(sel);
                    }
                }
            });
            boolean hasFile = false;
            for (FileItem x : selForExtract) {
                if (x != null && !x.isDir && !x.isServerNode && !x.isShareNode) {
                    hasFile = true;
                    break;
                }
            }
            if (hasFile) {
                labels.add("用其他应用打开");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        openSelectedWithOtherApp(p);
                    }
                });
            }
            labels.add("取消选择");
            acts.add(new Runnable() {
                @Override
                public void run() {
                    p.adapter.clearSelection();
                }
            });
        } else {
            // 排序 / 网络已移到右上角「更多选项」，搜索改为右上角放大镜按钮
            if (p.searchMode) {
                labels.add("重新搜索");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        openSearchModal();
                    }
                });
                labels.add("退出搜索结果");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        p.exitSearchMode();
                    }
                });
            }
            if (clipboard != null && !clipboard.isEmpty()) {
                labels.add("粘贴");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        doPaste();
                    }
                });
                labels.add("取消剪切板");
                acts.add(new Runnable() {
                    @Override
                    public void run() {
                        clipboard = null;
                        refreshBottomBar();
                    }
                });
            }
        }
        if (labels.isEmpty()) {
            Ui.toast(this, "剪贴板为空，可先勾选文件后复制或剪切");
            return;
        }
        Ui.showMenu(this, anchor, labels, -1, new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                try {
                    acts.get(which).run();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 勾选后点「用其他应用打开」：单个文件走系统选择器，多个本地文件走批量分享 */
    private void openSelectedWithOtherApp(final Pane p) {
        List<FileItem> sel = p.adapter.selectedItems();
        List<FileItem> files = new ArrayList<>();
        for (FileItem it : sel) {
            if (it != null && !it.isDir && !it.isServerNode && !it.isShareNode) files.add(it);
        }
        if (files.isEmpty()) {
            Ui.toast(this, "勾选的不是文件，请勾选文件后再试");
            return;
        }
        if (files.size() == 1) {
            final FileItem f = files.get(0);
            if (f.netProto > 0 || f.isSmb) {
                taskResultFile = null;
                runTask("正在下载 " + f.name, true, "已下载", new Task() {
                    @Override
                    public String run(ZipUtil.Progress prog) {
                        try {
                            taskResultFile = downloadPublicFileOrThrow(f, prog);
                            return null;
                        } catch (Throwable t) {
                            taskResultFile = null;
                            String m = t.getMessage();
                            return "下载失败：" + (m == null || m.isEmpty() ? t.getClass().getSimpleName() : m);
                        }
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        if (taskResultFile != null) DownloadUtil.openSavedFile(MainActivity.this, taskResultFile);
                    }
                });
            } else {
                DownloadUtil.openSavedFile(MainActivity.this, new File(f.path));
            }
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        for (FileItem f : files) {
            if (f.isNet()) {
                Ui.toast(this, "网络文件请单个选中后再用其他应用打开");
                return;
            }
            uris.add(MiniProvider.uriFor(new File(f.path)));
        }
        try {
            Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE);
            send.setType("*/*");
            send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "用其他应用打开");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (Throwable t) {
            Ui.toast(this, "没有可接收这些文件的应用");
        }
    }

    /** 压缩包预览里选择解压目标（菜单锚定被点按钮），再按选中/全部解压 */
    private void archiveExtractDialog(final Pane p, final boolean all, final View anchor) {
        final File arc = p.archiveFile;
        final boolean remote = p.isSmbArchive();
        if (arc == null && !remote) return;
        if (p.isArchiveLoading()) {
            Ui.toast(this, "还在读取压缩包，请稍候");
            return;
        }
        if (p.archiveErr != null) {
            Ui.toast(this, p.archiveErr);
            return;
        }
        if (remote) {
            archiveExtractDialogRemote(p, all, anchor);
            return;
        }
        final String base = stripExt(arc.getName());
        File parent = arc.getParentFile();
        if (parent == null) parent = new File("/sdcard");
        final List<String> labels = new ArrayList<>();
        final List<File> dests = new ArrayList<>();
        labels.add("解压到 " + base + "/（新建文件夹）");
        dests.add(new File(parent, base));
        labels.add("解压到压缩包当前目录");
        dests.add(parent);
        Pane op = other(p);
        if (op != null && op.loc != null && op.loc.type == Location.LOCAL) {
            File od = new File(op.loc.path);
            if (od.isDirectory() && !od.getAbsolutePath().equals(parent.getAbsolutePath())) {
                labels.add("解压到另一窗格 " + base + "/（新建）");
                dests.add(new File(od, base));
                labels.add("解压到另一窗格当前目录");
                dests.add(od);
            }
        }
        Ui.showMenu(this, anchor, labels, -1, new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                final File dest = dests.get(which);
                final LinkedHashSet<String> only;
                if (all) {
                    only = null;
                } else {
                    only = new LinkedHashSet<>();
                    for (FileItem it : p.adapter.selectedItems()) only.add(it.path);
                    if (only.isEmpty()) return;
                }
                extractPaneArchiveWithPassword(p, arc, dest, only, null);
            }
        });
    }

    /** 远端 SMB 压缩包解压：按需流式读取条目，可直接写回远端共享目录，也可解压到本机 */
    private void archiveExtractDialogRemote(final Pane p, final boolean all, final View anchor) {
        final String sid = p.archiveSmbServerId;
        final String share = p.archiveSmbShare;
        final String rel = p.archiveSmbRel;
        final String name = p.arcName();
        final String base = stripExt(name);
        final String parentDir = p.arcSmbParentDir();
        final File dlRoot = new File(android.os.Environment.getExternalStorageDirectory(), "Download");
        final List<String> labels = new ArrayList<>();
        final List<Integer> kinds = new ArrayList<>(); // 0 本机目录 1 远端目录
        final List<File> localDests = new ArrayList<>();
        final List<String> remoteDests = new ArrayList<>();

        labels.add("在远端解压到 " + base + "/（同目录新建）");
        kinds.add(1);
        remoteDests.add(parentDir + base + "/");
        localDests.add(null);

        labels.add("在远端解压到压缩包当前目录");
        kinds.add(1);
        remoteDests.add(parentDir);
        localDests.add(null);

        labels.add("解压到本机 Download/" + base + "/");
        kinds.add(0);
        remoteDests.add(null);
        localDests.add(new File(dlRoot, base));

        Pane op = other(p);
        if (op != null && op.loc != null && op.loc.type == Location.LOCAL) {
            File od = new File(op.loc.path);
            if (od.isDirectory()) {
                labels.add("解压到本机另一窗格 " + base + "/（新建）");
                kinds.add(0);
                remoteDests.add(null);
                localDests.add(new File(od, base));
                labels.add("解压到本机另一窗格当前目录");
                kinds.add(0);
                remoteDests.add(null);
                localDests.add(od);
            }
        }

        Ui.showMenu(this, anchor, labels, -1, new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                final LinkedHashSet<String> only;
                if (all) {
                    only = null;
                } else {
                    only = new LinkedHashSet<>();
                    for (FileItem it : p.adapter.selectedItems()) only.add(it.path);
                    if (only.isEmpty()) return;
                }
                final int kind = kinds.get(which);
                final File ldest = localDests.get(which);
                final String rdest = remoteDests.get(which);
                final SmbManager.Server srv = SmbManager.find(sid);
                if (srv == null) {
                    Ui.toast(MainActivity.this, "找不到网络位置，请重新连接");
                    return;
                }
                final String doneMsg = kind == 1 ? "已在远端解压到 " + rdest : "已解压到 " + (ldest == null ? "" : ldest.getAbsolutePath());
                runTask("正在解压 " + name, true, doneMsg, new Task() {
                    @Override
                    public String run(ZipUtil.Progress prog) {
                        try {
                            SmbZip.Writer w;
                            if (kind == 0) {
                                ensureDir(ldest);
                                w = SmbZip.localWriter(ldest);
                            } else {
                                w = SmbZip.smbWriter(srv, share, rdest);
                            }
                            return SmbZip.extract(srv, share, rel, only, w, prog, new SmbZip.Cancel() {
                                @Override
                                public boolean cancelled() {
                                    return taskCancelled;
                                }
                            });
                        } catch (Throwable t) {
                            String m = t.getMessage();
                            return "解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
                        }
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        reloadPanes();
                    }
                });
            }
        });
    }

    /** 刷新按钮：点击后「刷新」两字变成转圈 ProgressBar，刷新完成再恢复文字并顶部提示 */
    private View buildRefreshButton(final boolean top) {
        FrameLayout box = new FrameLayout(this);
        final TextView label = new TextView(this);
        label.setText("刷新");
        label.setTextSize(top ? 12f : 12f);
        label.setTextColor(top ? Ui.COLOR_ON_BAR : Ui.COLOR_BOTTOM_TEXT);
        label.setGravity(Gravity.CENTER);
        label.setPadding(Ui.dp(this, top ? 9 : 10), Ui.dp(this, top ? 7 : 5), Ui.dp(this, top ? 9 : 10), Ui.dp(this, top ? 7 : 5));
        label.setSingleLine(true);
        box.addView(label, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        ProgressBar spin = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        spin.setIndeterminate(true);
        try {
            spin.setIndeterminateTintList(ColorStateList.valueOf(top ? Ui.COLOR_ON_BAR : Ui.COLOR_BOTTOM_TEXT));
        } catch (Throwable ignored) {
        }
        int ss = Ui.dp(this, top ? 16 : 17);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ss, ss, Gravity.CENTER);
        spin.setVisibility(View.GONE);
        box.addView(spin, slp);

        View.OnClickListener click = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRefreshWithFeedback();
            }
        };
        box.setOnClickListener(click);
        label.setOnClickListener(click);
        spin.setOnClickListener(click);

        if (top) {
            topRefreshLabel = label;
            topRefreshSpin = spin;
            box.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            box.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        } else {
            bottomRefreshLabel = label;
            bottomRefreshSpin = spin;
            box.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            blp2.leftMargin = Ui.dp(this, 1);
            blp2.rightMargin = Ui.dp(this, 1);
            box.setLayoutParams(blp2);
        }
        return box;
    }

    private void applyRefreshVisual(boolean spinning) {
        if (topRefreshLabel != null) topRefreshLabel.setVisibility(spinning ? View.INVISIBLE : View.VISIBLE);
        if (topRefreshSpin != null) topRefreshSpin.setVisibility(spinning ? View.VISIBLE : View.GONE);
        if (bottomRefreshLabel != null) bottomRefreshLabel.setVisibility(spinning ? View.INVISIBLE : View.VISIBLE);
        if (bottomRefreshSpin != null) bottomRefreshSpin.setVisibility(spinning ? View.VISIBLE : View.GONE);
    }

    /** 刷新左右窗格：按钮转圈动画 + 完成时顶部弹提示（动画至少展示 450ms，避免一闪而过看不见） */
    private void doRefreshWithFeedback() {
        if (refreshing || left == null || right == null) return;
        refreshing = true;
        final int gen = ++refreshGen;
        refreshStartAt = android.os.SystemClock.uptimeMillis();
        refreshPending = 2;
        applyRefreshVisual(true);
        cancelRefreshWatchdog();
        refreshWatchdog = new Runnable() {
            @Override
            public void run() {
                if (!refreshing || gen != refreshGen) return;
                refreshing = false;
                refreshPending = 0;
                applyRefreshVisual(false);
                showTopTip("刷新超时，请检查网络后重试");
            }
        };
        // 超时兜底（17 秒）：即使某个窗格的加载回调丢失 / SMB 卡死，刷新的转圈也一定会停下
        ui.postDelayed(refreshWatchdog, 17000);
        final Runnable one = new Runnable() {
            @Override
            public void run() {
                if (!refreshing || gen != refreshGen) return;
                refreshPending--;
                if (refreshPending > 0) return;
                long elapsed = android.os.SystemClock.uptimeMillis() - refreshStartAt;
                long remain = 450 - elapsed;
                final Runnable finish = new Runnable() {
                    @Override
                    public void run() {
                        if (!refreshing || gen != refreshGen) return;
                        refreshing = false;
                        cancelRefreshWatchdog();
                        applyRefreshVisual(false);
                        boolean timedOut = (left != null && left.lastLoadTimedOut) || (right != null && right.lastLoadTimedOut);
                        showTopTip(timedOut ? "刷新超时，请检查网络后重试" : "刷新完成");
                    }
                };
                if (remain > 0) ui.postDelayed(finish, remain);
                else ui.post(finish);
            }
        };
        // 某个窗格同步抛异常时也计为完成一次，绝不把 refreshPending 卡在 1
        try { left.load(one); } catch (Throwable ignored) { one.run(); }
        try { right.load(one); } catch (Throwable ignored) { one.run(); }
    }

    private void cancelRefreshWatchdog() {
        if (refreshWatchdog != null) {
            try { ui.removeCallbacks(refreshWatchdog); } catch (Throwable ignored) {}
            refreshWatchdog = null;
        }
    }

    /** 应用内顶部提示条（系统 Toast 在 Android 11+ 会忽略重力强制显示在底部，所以自绘一条在最上方弹出） */
    void showTopTip(String msg) {
        try {
            final FrameLayout content = (FrameLayout) findViewById(android.R.id.content);
            if (content == null) return;
            final TextView tip = new TextView(this);
            tip.setText(msg);
            tip.setTextSize(12.5f);
            tip.setTextColor(0xFFFFFFFF);
            tip.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
            tip.setBackground(Ui.roundBg(0xE6202124, 0x00000000, 6, this));
            tip.setElevation(Ui.dp(this, 4));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = Ui.dp(this, 58);
            tip.setAlpha(0f);
            content.addView(tip, lp);
            tip.animate().alpha(1f).setDuration(140).start();
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    tip.animate().alpha(0f).setDuration(260).withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                content.removeView(tip);
                            } catch (Throwable ignored) {
                            }
                        }
                    }).start();
                }
            }, 1500);
        } catch (Throwable ignored) {
        }
    }

    private void addBottomBtn(String label, View.OnClickListener l) {
        TextView b = Ui.barButton(this, label, Ui.COLOR_BOTTOM_TEXT, l);
        b.setTextSize(13.5f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = Ui.dp(this, 1);
        lp.rightMargin = Ui.dp(this, 1);
        bottomButtons.addView(b, lp);
    }

    // ==================== 顶部按钮 ====================

    private void showLocationMenu(View anchor) {
        final List<String> labels = new ArrayList<>();
        final List<Location> locs = new ArrayList<>();
        labels.add("内部存储");
        locs.add(Location.local(Environment.getExternalStorageDirectory().getAbsolutePath()));
        // SD 卡
        try {
            File[] dirs = getExternalFilesDirs(null);
            if (dirs != null) {
                for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    String inner = Environment.getExternalStorageDirectory().getAbsolutePath();
                    if (p.startsWith(inner)) continue;
                    int idx = p.indexOf("/Android/data/");
                    String root = idx > 0 ? p.substring(0, idx) : p;
                    labels.add("存储卡  " + root);
                    locs.add(Location.local(root));
                }
            }
        } catch (Throwable ignored) {
        }
        labels.add("根目录 /");
        locs.add(Location.local("/"));
        labels.add("网络位置 (SMB / FTP / FTPS / WebDAV)");
        locs.add(Location.smbRoot());
        labels.add("下载目录");
        locs.add(Location.local(Environment.getExternalStorageDirectory().getAbsolutePath() + "/Download"));

        Ui.showMenu(this, anchor, labels, -1, new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                active.setLocation(locs.get(which));
            }
        });
    }

    public void onHeaderClicked(final Pane p) {
        if (p.searchMode) {
            openSearchModal();
            return;
        }
        if (p.loc.type == Location.LOCAL) {
            openJumpSub(p);
        } else {
            copyText(p.loc.title());
            Ui.toast(this, "已复制路径");
        }
    }

    /** 点击顶栏路径：从右侧滑出与二级面板同风格的「跳转路径」面板 */
    private void openJumpSub(final Pane p) {
        openRightSub(SUB_JUMP, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillJumpPanel(panel, p);
            }
        });
    }

    private void fillJumpPanel(final LinearLayout panel, final Pane p) {
        addSubHeader(panel, "跳转路径", "输入本地绝对路径", new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 20));

        TextView cur = new TextView(this);
        cur.setText("当前路径");
        cur.setTextSize(11.5f);
        cur.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        cur.setTextColor(Ui.COLOR_PRIMARY);
        content.addView(cur);

        TextView curPath = new TextView(this);
        curPath.setText(p.loc.title());
        curPath.setTextSize(11.5f);
        curPath.setTextColor(Ui.COLOR_SUB);
        curPath.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 8));
        content.addView(curPath);

        TextView lab = new TextView(this);
        lab.setText("目标路径");
        lab.setTextSize(11.5f);
        lab.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        lab.setTextColor(Ui.COLOR_PRIMARY);
        content.addView(lab);

        final EditText et = new EditText(this);
        et.setText(p.loc.path);
        et.setSingleLine(true);
        et.setTextSize(13f);
        et.setTextColor(Ui.COLOR_TEXT);
        et.setHintTextColor(Ui.COLOR_SUB);
        et.setHint("例如 /storage/emulated/0/Download");
        et.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etlp.topMargin = Ui.dp(this, 6);
        content.addView(et, etlp);

        addPanelButton(content, "跳转到此路径", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String path = et.getText().toString().trim();
                if (path.isEmpty()) {
                    Ui.toast(MainActivity.this, "请输入目标路径");
                    return;
                }
                if (!path.startsWith("/")) path = "/" + path;
                closeAllPanelsNow();
                p.setLocation(Location.local(path));
            }
        });
        addPanelButton(content, "复制当前路径", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyText(p.loc.title());
                Ui.toast(MainActivity.this, "已复制当前路径");
            }
        });
        addPanelButton(content, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideRightSub();
            }
        });
        content.addView(subNote("支持本地绝对路径（以 / 开头）；网络路径请通过右上角「更多选项 → 网络位置」打开。"));
        panel.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void copyText(String s) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("path", s));
        } catch (Throwable ignored) {
        }
    }

    private void showMoreMenu(View anchor) {
        final List<String> items = new ArrayList<>();
        final List<Integer> actions = new ArrayList<>();
        // 0..2 视图模式；3 切换窗格；4 设置/配色；5 权限设置；6 关于
        items.add("双列表模式");
        actions.add(0);
        items.add("单列表模式");
        actions.add(1);
        items.add("九宫格模式（文件夹信息 + 3列网格）");
        actions.add(2);
        items.add("设置 / 配色");
        actions.add(4);
        items.add("密码管理");
        actions.add(7);
        items.add("下载列表");
        actions.add(8);
        items.add("权限设置（访问路径 / 通知）");
        actions.add(5);
        items.add("关于 / 使用说明");
        actions.add(6);
        Ui.showMenu(this, anchor, items, viewMode == MODE_DUAL ? 0 : (viewMode == MODE_SINGLE ? 1 : 2), new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                int act = actions.get(which);
                switch (act) {
                    case 0:
                        setViewMode(MODE_DUAL);
                        break;
                    case 1:
                        setViewMode(MODE_SINGLE);
                        break;
                    case 2:
                        setViewMode(MODE_GRID);
                        break;
                    case 3:
                        switchActivePane();
                        break;
                    case 4:
                        showSettings();
                        break;
                    case 5:
                        openPermissionPanel();
                        break;
                    case 7:
                        showPasswordBookDialog();
                        break;
                    case 8:
                        showDownloadHistoryDialog();
                        break;
                    default:
                        showAbout();
                        break;
                }
            }
        });
    }

    /** 配色：右侧二级面板，不再弹居中窗口 */
    private void showSettings() {
        openThemeSub();
    }

    private void openThemeSub() {
        openRightSub(SUB_THEME, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillThemePanel(panel);
            }
        });
    }

    private void fillThemePanel(final LinearLayout panel) {
        addSubHeader(panel, "配色", "点一下色块立即切换主配色；深色 / 浅色跟随系统自动适配", new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 18));
        sv.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        box.addView(subNote("点一下色块立即切换主配色；深色 / 浅色跟随系统自动适配"));
        final int cur = Ui.loadThemeIndex(this);
        int cols = 4;
        LinearLayout row = null;
        for (int i = 0; i < Ui.THEME_COLORS.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Ui.dp(this, 6);
                box.addView(row, rlp);
            }
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClickable(true);
            cell.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            View dot = new View(this);
            int ds = Ui.dp(this, 40);
            android.graphics.drawable.GradientDrawable sw = Ui.swatch(Ui.THEME_COLORS[i]);
            if (i == cur) sw.setStroke(Math.max(2, Ui.dp(this, 2.2f)), Ui.COLOR_TEXT);
            dot.setBackground(sw);
            dot.setElevation(Ui.dp(this, 2));
            cell.addView(dot, new LinearLayout.LayoutParams(ds, ds));

            TextView nm = new TextView(this);
            nm.setText(Ui.THEME_NAMES[i] + (i == cur ? " ✓" : ""));
            nm.setTextSize(10.5f);
            nm.setGravity(Gravity.CENTER);
            nm.setTextColor(i == cur ? Ui.COLOR_PRIMARY : Ui.COLOR_SUB);
            nm.setSingleLine(true);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(this, 5);
            cell.addView(nm, nlp);

            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    getSharedPreferences(Ui.PREF, 0).edit().putInt(Ui.KEY_THEME, idx).apply();
                    Ui.toast(MainActivity.this, "已切换为「" + Ui.THEME_NAMES[idx] + "」配色");
                    recreate();
                }
            });
        }
    }

    /** 关于：右侧二级面板 */
    private void showAbout() {
        openAboutSub();
    }

    private void openAboutSub() {
        openRightSub(SUB_ABOUT, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillAboutPanel(panel);
            }
        });
    }

    private void fillAboutPanel(final LinearLayout panel) {
        aboutUpdateStatus = null;
        aboutUpdateActions = null;
        addSubHeader(panel, "关于 / 使用说明", "AG管理器 v" + appVersionName(), new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 22));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "版本与更新");
        LinearLayout verBox = new LinearLayout(this);
        verBox.setOrientation(LinearLayout.VERTICAL);
        verBox.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        verBox.setBackground(Ui.roundBg(Ui.COLOR_CARD_BG, Ui.COLOR_CARD_BORDER, 0, this));
        TextView verMain = new TextView(this);
        verMain.setText("当前版本  v" + appVersionName());
        verMain.setTextSize(16f);
        verMain.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        verMain.setTextColor(Ui.COLOR_TEXT);
        verBox.addView(verMain);
        TextView verSub = new TextView(this);
        verSub.setText("versionCode " + appVersionCode() + " · 包名 " + getPackageName() + " · The Unlicense");
        verSub.setTextSize(10.5f);
        verSub.setTextColor(Ui.COLOR_SUB);
        verSub.setPadding(0, Ui.dp(this, 4), 0, 0);
        verBox.addView(verSub);
        LinearLayout.LayoutParams vblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vblp.topMargin = Ui.dp(this, 5);
        content.addView(verBox, vblp);

        addDrawerItem(content, "检查更新（查询 GitHub 最新 Release）", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkForUpdates();
            }
        });
        TextView status = new TextView(this);
        status.setText("点击「检查更新」会联网查询 GitHub 上 sunang456/agmanager 的最新 Release；\n如果最新版本号大于当前版本，会在这里显示可更新的版本和下载按钮。");
        status.setTextSize(11.5f);
        status.setTextColor(Ui.COLOR_SUB);
        status.setLineSpacing(Ui.dp(this, 2), 1f);
        status.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 4));
        content.addView(status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        aboutUpdateStatus = status;

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setVisibility(View.GONE);
        content.addView(actions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        aboutUpdateActions = actions;

        addDrawerSection(content, "项目原地址");
        TextView repo = new TextView(this);
        repo.setText("项目原地址（GitHub）  ›");
        repo.setTextSize(13.5f);
        repo.setTextColor(Ui.COLOR_TEXT);
        repo.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        repo.setBackground(Ui.roundBg(0x00000000, 0x33FFFFFF, 9, this));
        repo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternalUrl(REPO_URL);
            }
        });
        repo.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyRepoUrl();
                return true;
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 3);
        content.addView(repo, rlp);
        TextView repoUrl = new TextView(this);
        repoUrl.setText(REPO_URL + "\n点一下用浏览器打开，长按复制地址");
        repoUrl.setTextSize(10.5f);
        repoUrl.setTextColor(Ui.COLOR_SUB);
        repoUrl.setLineSpacing(Ui.dp(this, 2), 1f);
        repoUrl.setPadding(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 8));
        repoUrl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternalUrl(REPO_URL);
            }
        });
        repoUrl.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                copyRepoUrl();
                return true;
            }
        });
        content.addView(repoUrl, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addDrawerSection(content, "使用说明");
        TextView usageBtn = makeAboutButton("使用说明（按主题分栏阅读）  ›", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUsageDialog();
            }
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = Ui.dp(this, 4);
        content.addView(usageBtn, ulp);
        TextView usageNote = new TextView(this);
        usageNote.setText("点击按钮打开独立说明页，按 Markdown 风格分栏展示常用操作，不再把整段文字堆在关于页里。");
        usageNote.setTextSize(10.5f);
        usageNote.setTextColor(Ui.COLOR_SUB);
        usageNote.setLineSpacing(Ui.dp(this, 2), 1f);
        usageNote.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 6), Ui.dp(this, 14));
        content.addView(usageNote, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private FrameLayout usageOverlay = null;

    private void closeUsageDialog() {
        if (usageOverlay == null) return;
        try {
            ViewGroup parent = (ViewGroup) usageOverlay.getParent();
            if (parent != null) parent.removeView(usageOverlay);
        } catch (Throwable ignored) {
        }
        usageOverlay = null;
    }

    /** 使用说明：以 Markdown（## 小节 + - 要点）风格渲染成分栏卡片，避免整段文字挤在一起 */
    private void openUsageDialog() {
        if (usageOverlay != null) return;
        if (propsOverlay != null) closeProperties();
        hideAllPanels();

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, Ui.dp(this, 4));

        View stripe = new View(this);
        stripe.setBackgroundColor(Ui.COLOR_PRIMARY);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3));
        slp.bottomMargin = Ui.dp(this, 8);
        body.addView(stripe, slp);

        TextView intro = new TextView(this);
        intro.setText("AG管理器 使用说明 · v" + appVersionName() + "\n按主题分栏展示，向下滚动阅读；点击下方各自主题卡片查看要点。");
        intro.setTextSize(11.5f);
        intro.setTextColor(Ui.COLOR_SUB);
        intro.setLineSpacing(Ui.dp(this, 3), 1f);
        intro.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 8));
        body.addView(intro, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String[] lines = USAGE_MARKDOWN.split("\n");
        String curTitle = null;
        LinearLayout curCard = null;
        for (String raw : lines) {
            if (raw == null) continue;
            if (raw.startsWith("## ")) {
                curTitle = raw.substring(3).trim();
                curCard = new LinearLayout(this);
                curCard.setOrientation(LinearLayout.VERTICAL);
                curCard.setBackground(Ui.roundBg(Ui.COLOR_CARD_BG, Ui.COLOR_CARD_BORDER, 0, this));
                curCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                View bar = new View(this);
                bar.setBackgroundColor(Ui.COLOR_PRIMARY);
                head.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 4), Ui.dp(this, 16)));
                TextView title = new TextView(this);
                title.setText(curTitle);
                title.setTextSize(13.5f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setTextColor(Ui.COLOR_PRIMARY);
                title.setPadding(Ui.dp(this, 8), 0, 0, 0);
                head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                curCard.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = Ui.dp(this, 8);
                body.addView(curCard, clp);
                continue;
            }
            if (curCard == null || raw.trim().isEmpty()) continue;
            int level = 0;
            String text = raw;
            if (raw.startsWith("  - ")) {
                level = 1;
                text = raw.substring(4);
            } else if (raw.startsWith("- ")) {
                text = raw.substring(2);
            } else {
                continue;
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 6);
            if (level > 0) rlp.leftMargin = Ui.dp(this, 14);
            TextView dot = new TextView(this);
            dot.setText(level > 0 ? "–" : "•");
            dot.setTextSize(level > 0 ? 12f : 13f);
            dot.setTextColor(level > 0 ? Ui.COLOR_SUB : Ui.COLOR_PRIMARY);
            dot.setPadding(0, 0, Ui.dp(this, 6), 0);
            row.addView(dot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView item = new TextView(this);
            item.setText(mdInline(text));
            item.setTextSize(12.3f);
            item.setTextColor(Ui.COLOR_TEXT);
            item.setLineSpacing(Ui.dp(this, 3), 1.08f);
            row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            curCard.addView(row, rlp);
        }

        final FrameLayout overlay = Ui.angularDialog(this, "使用说明", body, 0.94f, new Runnable() {
            @Override
            public void run() {
                closeUsageDialog();
            }
        });
        usageOverlay = overlay;
        addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 渲染 Markdown 行内 **加粗** 与 `代码` 标记 */
    private static CharSequence mdInline(String s) {
        String text = s == null ? "" : s.replace("`", "");
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int i = 0;
        while (i < text.length()) {
            int a = text.indexOf("**", i);
            if (a < 0) {
                sb.append(text.substring(i));
                break;
            }
            sb.append(text.substring(i, a));
            int b = text.indexOf("**", a + 2);
            if (b < 0) {
                sb.append(text.substring(a));
                break;
            }
            int st = sb.length();
            sb.append(text, a + 2, b);
            sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = b + 2;
        }
        return sb;
    }

    private static final String USAGE_MARKDOWN =
            "## 一、界面与窗格\n"
            + "- **双窗格**：竖屏、横屏都固定为左列表 | 右列表；点击哪个窗格，底部操作就作用于哪个窗格。\n"
            + "- **顶部栏**：左侧 ☰ 打开文件位置与快捷入口；路径文字可点击跳转；右侧是切换窗格、搜索放大镜与更多选项 ⋮。\n"
            + "- **三种视图**：九宫格（默认开屏）、单列表、双列表；在右上角「更多选项」中切换，也可设置开屏默认视图。\n"
            + "- **底部栏**：返回、新建、刷新、⋮；勾选文件后变为批量操作（复制、移动、删除、压缩、解压、属性等）。\n"
            + "- 系统返回键会优先关闭弹窗 / 二级面板 / 搜索结果，再退出当前页面。\n"
            + "## 二、文件位置、书签与开屏路径\n"
            + "- 点击左上角 ☰ 打开「文件位置」：内部存储、图片、相机、下载、文档、音乐、视频、应用数据、根目录、网络位置与回收站。\n"
            + "- 在右上角「更多选项」中可将当前路径 **设为开屏路径** 或 **加入书签**。\n"
            + "- 「书签文件夹」从右侧滑出二级面板，点击打开书签，也可在面板内删除书签。\n"
            + "- 点击顶部路径文字打开「跳转路径」面板，可输入绝对路径跳转或复制当前路径。\n"
            + "## 三、文件管理\n"
            + "- **新建**：支持新建文件夹与 12 种常用文件模板。\n"
            + "- **复制 / 移动 / 重命名 / 删除**：勾选后在底部批量操作执行；本地删除会先移入回收站。\n"
            + "- **回收站**：左上角 ☰ → 回收站，可恢复、永久删除、清空，并可设置保留天数（1–3650 天）。\n"
            + "- **属性**：勾选单个文件后，右上角 ⋮ → 属性（或资源库底部「属性」），可查看路径、大小、修改 / 创建时间、来源、读写权限与隐藏属性，并解析视频 / 音频编码、图像分辨率、PDF 页数、文本编码等格式详情。\n"
            + "- **重命名 / 批量重命名**：单选文件时只弹出一个大窗口重命名当前文件，不再显示预览或单独的「更改扩展名」入口；多选后同一「重命名」入口打开批量重命名，里面的「高级选项」支持查找替换、前后缀、新扩展名与删除干扰词（如填 删掉,干扰 可把 .7z.0删掉01 恢复为 .7z.001）。加密 7z/RAR 解压或预览时会弹窗要求输入密码。\n"
            + "## 四、搜索\n"
            + "- 点击右上角放大镜（⋮ 旁）打开居中的直角搜索弹窗。\n"
            + "- 默认只保留：**关键词** + **文件类型单选**（全部 / 图片 / 视频 / 音频 / 文档 / 压缩包 / 安装包 / 文件夹），以及最下方「递归搜索子文件夹」「包含隐藏文件」两个勾选项。\n"
            + "- 点击弹窗底部「**高级搜索（大小 / 后缀 / 排除 / 时间）**」按需展开：\n"
            + "  - 自定义后缀：如 `psd,ai,log`，填了以后只搜这些后缀。\n"
            + "  - 排除关键词或后缀：如 `cache,tmp,.log`，含这些的文件夹会跳过。\n"
            + "  - 文件大小：最小 / 最大 MB，可只填一个，附「不限 / 小于10M / 10–100M / 大于100M」快捷项。\n"
            + "  - 修改时间：起止日期 `yyyy-MM-dd`，附「不限 / 今天 / 近7天 / 近30天 / 今年」快捷项。\n"
            + "- 搜索结果直接显示在当前窗格（九宫格 / 单列表 / 双列表一致），顶部卡片显示总大小、文件夹数、文件数、总项数、最早 / 最晚创建日期。\n"
            + "- 结果带缩略图与真实文件名；点击图片放大并左右切换，点击视频播放并把本次搜索结果加入播放列表；长按勾选后可查看属性和「所在位置」高亮。\n"
            + "## 五、压缩包\n"
            + "- 支持 zip / jar / 7z / tar / tar.gz / tgz / gz / rar（含 RAR5）预览与解压，支持分卷压缩包（.7z.001、.zip.001、.z01、.part1.rar 等）；也可以一次框选整组分卷，在右下角 ⋮ 菜单点「解压（合并分卷）」。\n"
            + "- 点击压缩包在当前窗格内预览，包内图片、文本可直接打开；预览时右下角有悬浮「解压」按钮，支持按勾选解压或整包解压并显示实时进度。\n"
            + "- 7z 使用 Commons Compress + XZ；RAR / RAR5 使用 junrar；SMB 上的 zip 可在线读取并按需解压。\n"
            + "- 加密 7z / RAR 会弹出直角密码框（点外部不会消失），可保存到「密码管理」（更多 → 文件工具 → 密码管理），下次自动尝试密码本中的密码。\n"
            + "## 六、网络存储与后台下载\n"
            + "- 网络位置支持 SMB（SMB2 / SMB3）、FTP、FTPS（显式 TLS）、WebDAV（HTTP / HTTPS）。\n"
            + "- 支持网络目录浏览、搜索、上传、新建、重命名、删除、压缩包在线预览 / 解压。\n"
            + "- 网络图片 / 视频 / 音频可在线预览播放；文本、PDF、HTML 等文档优先内置预览。\n"
            + "- 勾选网络文件后 ⋮ → 下载：小文件直接下载，大文件走前台服务后台下载，通知栏实时显示进度并支持取消。\n"
            + "- 无法预览的文件保存到 `Download/AG管理器`，APK 下载完成后自动拉起系统安装器。\n"
            + "## 七、资源库与媒体\n"
            + "- 进入方式：左上角 ☰ → 资源库；按图像、音频、视频、文档、最近文件分类汇总，不显示文件夹。\n"
            + "- 右上角「应用缓存：关 / 开」控制是否包含 Android/data、应用商城与 cache 目录中的缓存图片 / 视频，默认关闭。\n"
            + "- 长按资源库条目进入勾选，底部操作栏支持「属性」「所在位置」「全选」「取消」。\n"
            + "- 点「所在位置」会退出资源库，跳到文件所在目录并自动滚动高亮目标。\n"
            + "- 图片查看器支持旋转、缩放、适应屏幕、幻灯片、信息面板与左右切换；视频播放器支持系统 MediaPlayer + LibVLC 双引擎、倍速、旋转、缩放与播放列表。\n"
            + "## 八、权限、Root 与 Shizuku\n"
            + "- 右上角「更多选项 → 权限设置」统一管理：所有文件访问权限、存储 / 媒体权限、通知权限、后台运行电池优化。\n"
            + "- 临时 Root：内置 su 会话、Root 终端与受限文件访问。\n"
            + "- Shizuku：授权后可浏览并访问 Android/data、Android/obb 等受限目录；应用图标只显示在应用目录本身这一层。\n"
            + "- 进入无权限目录会给出中文原因提示，例如 Shizuku 仅 ADB 权限、SELinux 限制或读取被拒绝。\n"
            + "## 九、关于与更新\n"
            + "- 左上角 ☰ → 关于 / 使用说明：显示当前版本号、versionCode、项目原地址与检查更新。\n"
            + "- 点击「检查更新」查询 GitHub 最新 Release；发现新版本会显示下载按钮，下载完成后可直接安装覆盖。\n"
            + "- 项目仓库：`github.com/sunang456/agmanager`（The Unlicense 协议，源码公开）。\n";

    private String appVersionName() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private long appVersionCode() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** GitHub Release 信息（检查更新使用） */
    private static class UpdateInfo {
        String tag = "";
        String version = "";
        String htmlUrl = "";
        String apkUrl = "";
        String apkName = "";
        long apkSize = 0;
        String publishedAt = "";
    }

    private static int[] parseVersionParts(String v) {
        if (v == null) return new int[]{0};
        String t = v.trim();
        while (t.startsWith("v") || t.startsWith("V")) t = t.substring(1);
        java.util.ArrayList<Integer> nums = new java.util.ArrayList<>();
        int i = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (c >= '0' && c <= '9') {
                int j = i;
                while (j < t.length() && t.charAt(j) >= '0' && t.charAt(j) <= '9') j++;
                try {
                    nums.add(Integer.parseInt(t.substring(i, j)));
                } catch (Throwable ignored) {
                    nums.add(0);
                }
                i = j;
            } else {
                i++;
            }
        }
        if (nums.isEmpty()) return new int[]{0};
        int[] r = new int[nums.size()];
        for (int k = 0; k < r.length; k++) r[k] = nums.get(k);
        return r;
    }

    /** 比较版本号：a > b 返回 1，a < b 返回 -1，相同返回 0 */
    private static int compareVersions(String a, String b) {
        int[] pa = parseVersionParts(a);
        int[] pb = parseVersionParts(b);
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? pa[i] : 0;
            int y = i < pb.length ? pb[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    private UpdateInfo fetchLatestRelease() throws Exception {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(RELEASES_API).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(15000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "AGManager/" + appVersionName());
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
            br.close();
        }
        try { conn.disconnect(); } catch (Throwable ignored) {}
        if (code >= 400) throw new IOException("GitHub 返回 HTTP " + code);
        org.json.JSONObject o = new org.json.JSONObject(sb.toString());
        UpdateInfo info = new UpdateInfo();
        info.tag = o.optString("tag_name", "");
        info.version = (info.tag.startsWith("v") || info.tag.startsWith("V")) ? info.tag.substring(1) : info.tag;
        info.htmlUrl = o.optString("html_url", REPO_URL + "/releases/latest");
        info.publishedAt = o.optString("published_at", "");
        org.json.JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                org.json.JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                String url = a.optString("browser_download_url", "");
                if (name.toLowerCase(Locale.ROOT).endsWith(".apk") && !url.isEmpty()) {
                    info.apkName = name;
                    info.apkUrl = url;
                    info.apkSize = a.optLong("size", 0);
                    break;
                }
            }
        }
        return info;
    }

    private void checkForUpdates() {
        if (aboutChecking) {
            Ui.toast(this, "正在检查更新…");
            return;
        }
        if (aboutUpdateStatus == null) return;
        aboutChecking = true;
        if (aboutUpdateActions != null) {
            aboutUpdateActions.removeAllViews();
            aboutUpdateActions.setVisibility(View.GONE);
        }
        aboutUpdateStatus.setTextColor(Ui.COLOR_SUB);
        aboutUpdateStatus.setText("正在检查更新：查询 GitHub 最新 Release…");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                UpdateInfo info = null;
                String err = null;
                try {
                    info = fetchLatestRelease();
                } catch (Throwable t) {
                    String m = t.getMessage();
                    if (t instanceof java.net.UnknownHostException) m = "网络不可用或无法连接 GitHub";
                    else if (t instanceof java.net.SocketTimeoutException) m = "连接 GitHub 超时";
                    else if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
                    err = m;
                }
                final UpdateInfo fi = info;
                final String fe = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        aboutChecking = false;
                        final TextView st = aboutUpdateStatus;
                        final LinearLayout act = aboutUpdateActions;
                        if (st == null || act == null) return;
                        if (fe != null) {
                            st.setTextColor(Ui.COLOR_SUB);
                            st.setText("检查更新失败：" + fe + "\n请检查网络后重试，或点下方项目地址到网页查看最新版本。");
                            return;
                        }
                        if (fi == null || fi.version == null || fi.version.isEmpty()) {
                            st.setTextColor(Ui.COLOR_SUB);
                            st.setText("检查更新失败：GitHub 返回的内容里没有版本号。");
                            return;
                        }
                        final String cur = appVersionName();
                        int cmp = compareVersions(cur, fi.version);
                        if (cmp < 0) {
                            st.setTextColor(Ui.COLOR_PRIMARY);
                            StringBuilder msg = new StringBuilder();
                            msg.append("发现新版本  v").append(fi.version).append("（当前 v").append(cur).append("）");
                            if (fi.publishedAt != null && !fi.publishedAt.isEmpty()) {
                                String d = fi.publishedAt.replace("T", " ");
                                if (d.endsWith("Z")) d = d.substring(0, d.length() - 1);
                                msg.append("\n发布时间：").append(d).append(" UTC");
                            }
                            if (fi.apkUrl != null && !fi.apkUrl.isEmpty()) msg.append("\n可更新：点下方按钮下载 APK，下载完成后直接安装覆盖。");
                            else msg.append("\n该 Release 没有附带 APK 文件，可点下方「查看发布页面」手动下载。");
                            st.setText(msg.toString());
                            act.removeAllViews();
                            act.setVisibility(View.VISIBLE);
                            if (fi.apkUrl != null && !fi.apkUrl.isEmpty()) {
                                String size = fi.apkSize > 0 ? " · " + Ui.fmtSize(fi.apkSize) : "";
                                final String apkName = (fi.apkName != null && !fi.apkName.isEmpty()) ? fi.apkName : ("AGManager-v" + fi.version + ".apk");
                                TextView dl = makeAboutButton("可更新：立即下载 v" + fi.version + "（APK" + size + "）", true, new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        DownloadUtil.downloadWithDialog(MainActivity.this, fi.apkUrl, apkName);
                                    }
                                });
                                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                                lp.topMargin = Ui.dp(MainActivity.this, 6);
                                act.addView(dl, lp);
                            }
                            TextView rel = makeAboutButton("查看发布页面 / 更新说明  ›", false, new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    openExternalUrl(fi.htmlUrl);
                                }
                            });
                            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                            rlp.topMargin = Ui.dp(MainActivity.this, 5);
                            act.addView(rel, rlp);
                        } else {
                            st.setTextColor(Ui.COLOR_SUB);
                            st.setText("已是最新版本（v" + cur + "），GitHub 最新版本为 v" + fi.version + "。");
                        }
                    }
                });
            }
        });
    }

    private TextView makeAboutButton(String text, boolean primary, View.OnClickListener click) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(13f);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        if (primary) {
            int fill = Ui.dark ? Ui.darken(Ui.COLOR_PRIMARY, 0.22f) : Ui.COLOR_PRIMARY;
            v.setTextColor(0xFFFFFFFF);
            v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            v.setBackground(Ui.roundBg(fill, 0, 0, this));
        } else {
            v.setTextColor(Ui.COLOR_PRIMARY);
            v.setBackground(Ui.roundBg(Ui.COLOR_SELECT, Ui.COLOR_PRIMARY, 0, this));
        }
        v.setClickable(true);
        v.setOnClickListener(click);
        return v;
    }

    private void openExternalUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            copyRepoUrl();
            Ui.toast(this, "没有可用浏览器，项目地址已复制到剪贴板");
        }
    }

    private void copyRepoUrl() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("AGManager 项目地址", REPO_URL));
            Ui.toast(this, "已复制项目地址：" + REPO_URL);
        } catch (Throwable t) {
            Ui.toast(this, "复制失败");
        }
    }

    private String aboutMessage() {
        return "· 双窗格：竖屏、横屏都是左右两栏；点哪个窗格，底部操作就作用于哪个窗格\n"
                + "· 左上角三条横杠打开「文件位置」面板：内部存储、图片、相册/相机、下载、文档、音乐、视频、应用数据、根目录与网络快捷入口；访问权限统一放在右上角「更多选项」中\n"
                + "· 右上角「更多选项」：视图模式、显示图片 / 视频缩略图、显示文件大小、显示系统隐藏文件、开屏默认显示；可直接「将当前路径新增为书签」「记录当前路径为开屏路径」；点「书签文件夹 / 排序 / 网络位置 / 配色 / 权限设置 / 关于」会从右侧再次滑出二级面板\n"
                + "· 二级面板左上角「‹」返回一级菜单，右上角「×」关闭全部面板；按系统返回键也会先退回上一级\n"
                + "· 书签与开屏路径：书签保存当前活动窗格的本地或网络路径，点「书签文件夹」进入二级面板可点击打开或删除；开屏路径保存后下次启动自动打开该位置\n"
                + "· 右上角「更多选项 → 访问权限（临时 Root / Shizuku）」：所有文件访问权限、存储/媒体权限、内置临时 Root（su，持久会话 + Root 终端 + 受限文件访问）、Shizuku 接入与授权申请（授权后可通过 Shizuku 访问 Android/data、Android/obb）\n"
                + "· 点击顶栏路径会从右侧滑出直角风格的「跳转路径」面板，可输入本地绝对路径跳转或复制当前路径\n"
                + "· 网络位置：支持 SMB（SMB2/SMB3）、FTP、FTPS（显式 TLS）、WebDAV（HTTP / HTTPS）；支持目录浏览、搜索、下载打开、上传、新建、重命名、删除与压缩包预览/解压\n"
                + "· 顶栏放大镜：从右侧滑出搜索二级面板，在当前目录内搜索并在面板内列出结果\n"
                + "· 底部：返回、新建、刷新、⋮（勾选后的批量操作与粘贴）\n"
                + "· 每个条目右侧有勾选框，勾选后在底部点「解压缩」；长按也可多选\n"
                + "· 九宫格顶部信息卡显示当前文件夹的总大小、创建日期、文件夹数和文件数\n"
                + "· 配色可切换：森林绿 / 天空蓝 / 香芋紫 / 蜜桃粉 / 活力橙 / 青碧 / 落日红 / 石墨灰\n"
                + "· 内置查看器/播放器：视频（系统 MediaPlayer + LibVLC 双引擎）、音频播放器、图片查看器、文本/代码/CSV 查看器、Word(docx) 纯文本查看、HTML/HTM/SVG 查看器、PDF 查看器、压缩包预览\n"
                + "· 解压支持 7-Zip 引擎：7z、zip（自动识别 GBK 中文名）、rar、tar、tar.gz/tgz、gz\n"
                + "· 勾选网络文件后点「⋮ → 下载」会转入后台下载前台服务：通知栏显示实时进度、可取消，切到其他应用或息屏也会继续下载大文件；完成通知可点回应用\n"
                + "· 右上角「更多选项 → 权限设置」统一管理访问路径权限、通知权限（后台下载进度）与后台运行电池优化\n"
                + "· 资源库右上角「应用缓存：关/开」开关控制是否显示 Android/data、应用商城与 cache 目录下的缓存图片/视频，默认隐藏避免图库杂乱\n"
                + "· 加载本地大文件夹或网络目录时，顶栏路径旁与窗格标题旁会显示转圈加载指示";
    }

    // ==================== 权限/根路径 ====================

    private boolean ensureWritableLocal(File dir) {
        if (dir == null) return false;
        if (!dir.exists()) {
            Ui.toast(this, "目录不存在: " + dir.getAbsolutePath());
            return false;
        }
        return true;
    }

    // ==================== 打开 / 进入 ====================

    @Override
    protected void onPause() {
        super.onPause();
        // 离开界面前把两个窗格的滚动位置落盘，系统回收进程后再回来也能停在原位置
        try {
            if (left != null) left.saveScroll();
            if (right != null) right.saveScroll();
        } catch (Throwable ignored) {
        }
    }

    public void openItem(final Pane p, final FileItem it) {
        try { if (p != null) p.saveScroll(); } catch (Throwable ignored) {}
        // FTP / FTPS / WebDAV 等网络文件：先下载到应用缓存，再交给内置查看器或系统应用打开
        if (it.netProto > 0 && !it.isDir && !it.isServerNode && !it.isShareNode) {
            openNetFile(p, it);
            return;
        }
        if (!it.isSmb && !it.isDir && !it.isServerNode && !it.isShareNode
                && needsRootRead(it.path)
                && (RootShell.isGranted() || ShizukuShell.isGranted())) {
            // 受限目录里的文件普通 API 读不到：用 Root / Shizuku 会话复制一份到应用缓存，再交给内置查看器/播放器
            openRootFile(it);
            return;
        }
        if (it.isSmb && !it.isDir && FileItem.isSupportedArchive(it.name)) {
            // 局域网压缩包：不下载整包，直接在当前窗格内远程随机读取 zip 并在线解压
            p.openArchive(it);
            return;
        }
        if (!it.isSmb && FileItem.isArchiveName(it.name)) {
            if (FileItem.isSupportedArchive(it.name)) {
                // 点开压缩包 = 在当前窗格内进入压缩包预览（双栏时只占该窗格，不遮挡另一栏；九宫格模式用九宫格展示）
                p.openArchive(it);
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(it.name)
                    .setItems(new String[]{"解压…", "用其他应用打开"}, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            if (which == 0) extractDialog(p, it, null);
                            else openLocalFile(new File(it.path));
                        }
                    })
                    .show();
            return;
        }
        if (!it.isDir && !it.isServerNode && !it.isShareNode && (it.kind == FileItem.KIND_IMAGE || Pane.isImageName(it.name))) {
            // 图片：用应用内图片查看器打开，可左右滑动 / 点左右箭头切换同文件夹的其他图片
            openImageViewer(p, it);
            return;
        }
        if (!it.isDir && !it.isServerNode && !it.isShareNode && (it.kind == FileItem.KIND_VIDEO || isSmbVideoName(it.name))) {
            // 视频：统一用内置播放器，带同文件夹播放列表（本地直接播放，SMB 走本机 Range 代理边下边播）
            openVideoPlayer(p, it);
            return;
        }
        if (!it.isDir && !it.isServerNode && !it.isShareNode && (it.kind == FileItem.KIND_AUDIO || isAudioName(it.name))) {
            // 音频：内置音频播放器，带同文件夹播放列表（SMB 同样走本机 HTTP 代理边下边播）
            openAudioPlayer(p, it);
            return;
        }
        if (!it.isDir && !it.isServerNode && !it.isShareNode && !it.isSmb) {
            // 内置文档/网页/PDF 查看器优先；不支持的类型再交给系统「用其他应用打开」
            File localFile = new File(it.path);
            if (openBuiltInFile(localFile, it.name)) return;
            openLocalFile(localFile);
            return;
        }
        if (it.isSmb) {
            final FileItem item = it;
            if (isBuiltInPreviewName(item.name)) {
                taskResultFile = null;
                runTask("正在加载预览 " + it.name, true, "预览已就绪", new Task() {
                    @Override
                    public String run(ZipUtil.Progress prog) {
                        taskResultFile = downloadRemoteFile(item, prog);
                        return taskResultFile == null ? "加载失败，请检查网络连接" : null;
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        if (taskResultFile != null) {
                            if (!openBuiltInFile(taskResultFile, item.name)) openLocalFile(taskResultFile);
                        }
                    }
                });
            } else {
                // APK、Office 文档等无法内置预览的格式：保存到公共「下载」目录，随后触发安装/打开，系统文件管理器可见
                downloadAndOpenPublic(item);
            }
        } else {
            if (it.kind == FileItem.KIND_APK || (it.name != null && it.name.toLowerCase(Locale.ROOT).endsWith(".apk"))) {
                DownloadUtil.installApk(this, new File(it.path));
            } else {
                openLocalFile(new File(it.path));
            }
        }
    }

    private boolean needsRootRead(String path) {
        if (path == null) return false;
        File f = new File(path);
        if (!f.exists() || !f.canRead()) return true;
        // Android/data、Android/obb 在分区存储下即使 exists/canRead 偶尔返回成功，也仍需特权身份读取
        String p = path;
        return p.startsWith("/storage/emulated/0/Android/data")
                || p.startsWith("/storage/emulated/0/Android/obb")
                || p.startsWith("/data/")
                || p.startsWith("/system/");
    }

    /** 通过 Root 或 Shizuku 会话读取受限文件到缓存并打开 */
    private void openRootFile(final FileItem it) {
        final boolean useRoot = RootShell.isGranted();
        Ui.toast(this, (useRoot ? "正在通过 Root 读取 " : "正在通过 Shizuku 读取 ") + it.name + " …");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                File cacheDir = new File(getCacheDir(), "rootview");
                if (!cacheDir.exists()) cacheDir.mkdirs();
                String safe = it.name == null ? "root_file" : it.name.replace('/', '_').replace('\0', '_');
                final File dest = new File(cacheDir, safe);
                final boolean ok = useRoot ? RootShell.copyFileTo(it.path, dest) : ShizukuShell.copyFileTo(it.path, dest);
                final String displayName = it.name;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!ok || !dest.exists()) {
                            Ui.toast(MainActivity.this, (useRoot ? "Root 读取失败，请确认临时 Root 仍已授权" : "Shizuku 读取失败，请确认 Shizuku 服务运行且已授权"));
                            return;
                        }
                        openRootCachedFile(dest, displayName);
                    }
                });
            }
        });
    }

    /** 打开通过 Root 复制出来的缓存文件（单个文件，不带受限目录的同目录播放列表） */
    private void openRootCachedFile(File f, String name) {
        if (f == null || !f.exists()) return;
        String displayName = (name == null || name.isEmpty()) ? f.getName() : name;
        int kind = FileItem.kindForName(displayName);
        try {
            ArrayList<String> urls = new ArrayList<>();
            ArrayList<String> titles = new ArrayList<>();
            urls.add(f.getAbsolutePath());
            titles.add(displayName);
            if (kind == FileItem.KIND_IMAGE || Pane.isImageName(displayName)) {
                Intent vi = new Intent(this, ImageViewerActivity.class);
                vi.putStringArrayListExtra("urls", urls);
                vi.putStringArrayListExtra("titles", titles);
                vi.putExtra("index", 0);
                startActivity(vi);
                return;
            }
            if (kind == FileItem.KIND_VIDEO || isSmbVideoName(displayName)) {
                Intent vi = new Intent(this, VideoPlayerActivity.class);
                vi.putStringArrayListExtra("urls", urls);
                vi.putStringArrayListExtra("titles", titles);
                vi.putExtra("index", 0);
                vi.putExtra("url", urls.get(0));
                vi.putExtra("title", displayName);
                startActivity(vi);
                return;
            }
            if (kind == FileItem.KIND_AUDIO || isAudioName(displayName)) {
                Intent ai = new Intent(this, AudioPlayerActivity.class);
                ai.putStringArrayListExtra("urls", urls);
                ai.putStringArrayListExtra("titles", titles);
                ai.putExtra("index", 0);
                ai.putExtra("url", urls.get(0));
                ai.putExtra("title", displayName);
                startActivity(ai);
                return;
            }
        } catch (Throwable t) {
            Ui.toast(this, "无法打开 Root 文件: " + t.getMessage());
            return;
        }
        if (openBuiltInFile(f, displayName)) return;
        openLocalFile(f);
    }

    /** 按后缀打开内置查看器：PDF / HTML·SVG / 文本·代码·Word；返回 true 表示已处理 */
    private boolean openBuiltInFile(final File f, String displayName) {
        if (f == null || !f.exists() || f.isDirectory()) return false;
        String name = displayName == null || displayName.isEmpty() ? f.getName() : displayName;
        String low = name.toLowerCase(Locale.ROOT);
        try {
            if (low.endsWith(".pdf")) {
                Intent i = new Intent(this, PdfViewerActivity.class);
                i.putExtra("path", f.getAbsolutePath());
                i.putExtra("title", name);
                startActivity(i);
                return true;
            }
            if (isWebName(low)) {
                Intent i = new Intent(this, WebViewActivity.class);
                i.putExtra("path", f.getAbsolutePath());
                i.putExtra("title", name);
                startActivity(i);
                return true;
            }
            if (low.endsWith(".docx") || Pane.isTextName(low)) {
                Intent i = new Intent(this, TextViewerActivity.class);
                i.putExtra("path", f.getAbsolutePath());
                i.putExtra("title", name);
                startActivity(i);
                return true;
            }
        } catch (Throwable t) {
            Ui.toast(this, "无法打开查看器: " + t.getMessage());
            return true;
        }
        return false;
    }

    static boolean isWebName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".xhtml") || n.endsWith(".svg");
    }

    static boolean isAudioName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".flac") || n.endsWith(".ogg")
                || n.endsWith(".oga") || n.endsWith(".opus") || n.endsWith(".aac") || n.endsWith(".m4a")
                || n.endsWith(".m4b") || n.endsWith(".wma") || n.endsWith(".ape") || n.endsWith(".amr")
                || n.endsWith(".mid") || n.endsWith(".midi");
    }

    /** 收集当前窗格里和 it 同类型（视频/图片）的条目，组成同文件夹播放列表 */
    private void collectMediaList(Pane p, FileItem it, int kind, ArrayList<String> urls, ArrayList<String> titles) {
        urls.clear();
        titles.clear();
        List<FileItem> items = searchMediaScope != null ? searchMediaScope
                : ((p != null && p.adapter != null) ? p.adapter.items : null);
        boolean smb = it.isSmb;
        boolean net = it.netProto > 0;
        if (items != null) {
            for (FileItem f : items) {
                if (f == null || f.isDir || f.isServerNode || f.isShareNode) continue;
                if (smb) {
                    if (!f.isSmb) continue;
                } else if (net) {
                    if (f.isSmb || f.netProto != it.netProto || f.serverId == null || !f.serverId.equals(it.serverId)) continue;
                } else {
                    if (f.isNet()) continue;
                }
                boolean match;
                if (kind == FileItem.KIND_IMAGE) {
                    match = f.kind == FileItem.KIND_IMAGE || Pane.isImageName(f.name);
                } else if (kind == FileItem.KIND_AUDIO) {
                    match = f.kind == FileItem.KIND_AUDIO || isAudioName(f.name);
                } else {
                    match = f.kind == FileItem.KIND_VIDEO || isSmbVideoName(f.name);
                }
                if (!match) continue;
                String u = mediaUrlFor(f);
                if (u == null) continue;
                urls.add(u);
                titles.add(f.name);
            }
        }
        // 理论上点的那一项一定在列表里；万一不在（列表刚好刷新过）也至少把它自己加进去
        if (!urls.contains(mediaUrlFor(it))) {
            String u = mediaUrlFor(it);
            if (u != null) {
                urls.add(0, u);
                titles.add(0, it.name);
            }
        }
    }

    private String mediaUrlFor(FileItem it) {
        if (it == null) return null;
        if (it.isSmb) {
            if (it.serverId == null || it.share == null || it.path == null) return null;
            return SmbHttpProxy.urlFor(it.serverId, it.share, it.path, it.size);
        }
        if (it.netProto > 0) {
            if (it.serverId == null || it.path == null) return null;
            return NetHttpProxy.urlFor(it.serverId, it.path, it.size);
        }
        return it.path;
    }

    /** 是否能交给内置查看器预览（PDF / 网页 / Word / 文本） */
    static boolean isBuiltInPreviewName(String name) {
        String low = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return low.endsWith(".pdf") || isWebName(low) || low.endsWith(".docx") || Pane.isTextName(low);
    }

    private void openVideoPlayer(Pane p, FileItem it) {
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        collectMediaList(p, it, FileItem.KIND_VIDEO, urls, titles);
        String self = mediaUrlFor(it);
        int index = urls.indexOf(self);
        if (index < 0 || urls.isEmpty()) {
            if (self == null) {
                Ui.toast(this, "内置播放器启动失败");
                return;
            }
            urls.clear();
            titles.clear();
            urls.add(self);
            titles.add(it.name);
            index = 0;
        }
        try {
            Intent vi = new Intent(this, VideoPlayerActivity.class);
            vi.putStringArrayListExtra("urls", urls);
            vi.putStringArrayListExtra("titles", titles);
            vi.putExtra("index", index);
            vi.putExtra("url", urls.get(index));
            vi.putExtra("title", titles.get(index));
            if (searchMediaScope != null) vi.putExtra("listLabel", "搜索结果");
            startActivity(vi);
        } catch (Throwable t) {
            Ui.toast(this, "无法打开播放器: " + t.getMessage());
        }
    }

    private void openAudioPlayer(Pane p, FileItem it) {
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        collectMediaList(p, it, FileItem.KIND_AUDIO, urls, titles);
        String self = mediaUrlFor(it);
        int index = urls.indexOf(self);
        if (index < 0 || urls.isEmpty()) {
            if (self == null) {
                Ui.toast(this, "内置音频播放器启动失败");
                return;
            }
            urls.clear();
            titles.clear();
            urls.add(self);
            titles.add(it.name);
            index = 0;
        }
        try {
            Intent ai = new Intent(this, AudioPlayerActivity.class);
            ai.putStringArrayListExtra("urls", urls);
            ai.putStringArrayListExtra("titles", titles);
            ai.putExtra("index", index);
            ai.putExtra("url", urls.get(index));
            ai.putExtra("title", titles.get(index));
            startActivity(ai);
        } catch (Throwable t) {
            Ui.toast(this, "无法打开音频播放器: " + t.getMessage());
        }
    }

    private void openImageViewer(Pane p, FileItem it) {
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        collectMediaList(p, it, FileItem.KIND_IMAGE, urls, titles);
        String self = mediaUrlFor(it);
        int index = urls.indexOf(self);
        if (index < 0 || urls.isEmpty()) {
            if (self == null) {
                Ui.toast(this, "无法打开图片");
                return;
            }
            urls.clear();
            titles.clear();
            urls.add(self);
            titles.add(it.name);
            index = 0;
        }
        try {
            Intent vi = new Intent(this, ImageViewerActivity.class);
            vi.putStringArrayListExtra("urls", urls);
            vi.putStringArrayListExtra("titles", titles);
            vi.putExtra("index", index);
            startActivity(vi);
        } catch (Throwable t) {
            Ui.toast(this, "无法打开图片: " + t.getMessage());
        }
    }

    static boolean isSmbVideoName(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".m4v") || n.endsWith(".mkv") || n.endsWith(".webm")
                || n.endsWith(".mov") || n.endsWith(".3gp") || n.endsWith(".ts") || n.endsWith(".avi")
                || n.endsWith(".flv") || n.endsWith(".wmv") || n.endsWith(".mpg") || n.endsWith(".mpeg")
                || n.endsWith(".rmvb") || n.endsWith(".rm");
    }

    /** 点击文档/未知文件以及「用其他应用打开」：明确弹出系统应用选择器，不再静默没反应 */
    private void openLocalFile(final File f) {
        if (f == null || !f.exists()) {
            Ui.toast(this, "文件不存在");
            return;
        }
        if (f.isDirectory()) {
            Ui.toast(this, "这是一个文件夹");
            return;
        }
        try {
            Uri uri = MiniProvider.uriFor(f);
            String mime = getContentResolver().getType(uri);
            if (mime == null || mime.isEmpty()) mime = "*/*";
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            List<ResolveInfo> handlers = getPackageManager().queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY);
            if (handlers == null || handlers.isEmpty()) {
                if (!"*/*".equals(mime)) {
                    view.setDataAndType(uri, "*/*");
                    handlers = getPackageManager().queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY);
                }
            }
            if (handlers == null || handlers.isEmpty()) {
                new AlertDialog.Builder(this)
                        .setTitle("无法打开此文件")
                        .setMessage("没有找到可以打开「" + f.getName() + "」的应用。\n可以安装支持该格式的应用后再试。")
                        .setPositiveButton("知道了", null)
                        .show();
                return;
            }
            Intent chooser = Intent.createChooser(view, "用其他应用打开「" + f.getName() + "」");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, "没有可打开此类型文件的应用");
        } catch (Throwable t) {
            Ui.toast(this, "打开失败: " + t.getMessage());
        }
    }

    // ==================== 新建 / 排序 / 搜索 ====================

    private void newMenu(View anchor) {
        final List<String> labels = new ArrayList<>();
        labels.add("新建文件夹");
        labels.add("新建文件");
        Ui.showMenu(this, anchor, labels, -1, new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                if (which == 0) {
                    inputDialog("新建文件夹", "", new OnInput() {
                        @Override
                        public void onInput(String name) {
                            createNew(name, false, "");
                        }
                    });
                } else {
                    showNewFileDialog();
                }
            }
        });
    }

    /** 中间弹出新建文件窗口：文件名 + 格式选择 + 内容编辑 / 模板 */
    private void showNewFileDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        box.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));

        // 标题行
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("新建文件");
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.COLOR_TEXT);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView closeX = new TextView(this);
        closeX.setText("×");
        closeX.setTextSize(18f);
        closeX.setTextColor(Ui.COLOR_SUB);
        closeX.setGravity(Gravity.CENTER);
        closeX.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        closeX.setClickable(true);
        closeX.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        titleRow.addView(closeX);
        box.addView(titleRow);
        box.addView(new TextView(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6)));

        // 文件名
        box.addView(makeDialogLabel("文件名"));
        final EditText nameEt = new EditText(this);
        nameEt.setSingleLine(true);
        nameEt.setTextSize(13f);
        nameEt.setTextColor(Ui.COLOR_TEXT);
        nameEt.setHintTextColor(Ui.COLOR_SUB);
        nameEt.setHint("输入文件名（可省略扩展名）");
        nameEt.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        nameEt.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        box.addView(nameEt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 文件格式
        TextView fmtLabel = makeDialogLabel("文件格式");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(this, 10);
        box.addView(fmtLabel, flp);
        final String[] fmtNames = {"TXT 文本", "Markdown", "JSON", "HTML", "XML", "CSV 表格", "Python", "Java", "JavaScript", "CSS", "Shell", "空白文件"};
        final String[] fmtExts = {".txt", ".md", ".json", ".html", ".xml", ".csv", ".py", ".java", ".js", ".css", ".sh", ""};
        final String[] fmtHints = {"可输入文本内容", "可输入 Markdown 内容", "例如：{\n  \"key\": \"value\"\n}", "可输入 HTML 代码", "可输入 XML 内容", "例如：列1,列2,列3", "可输入 Python 代码", "可输入 Java 代码", "可输入 JavaScript 代码", "可输入 CSS 样式", "可输入 Shell 脚本", "创建一个空文件"};
        final String[] fmtTemplates = {
                "",
                "# 标题\n\n",
                "{\n  \"name\": \"示例\"\n}\n",
                "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n  <meta charset=\"UTF-8\">\n  <title>新建页面</title>\n</head>\n<body>\n\n</body>\n</html>\n",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<root>\n\n</root>\n",
                "列1,列2,列3\n",
                "# -*- coding: utf-8 -*-\n\n",
                "public class Main {\n    public static void main(String[] args) {\n        \n    }\n}\n",
                "// JavaScript\n",
                "/* CSS */\n",
                "#!/bin/sh\n\n",
                ""
        };
        final TextView[] chipViews = new TextView[fmtNames.length];
        final int[] picked = {0};
        LinearLayout fmtWrap = new LinearLayout(this);
        fmtWrap.setOrientation(LinearLayout.VERTICAL);
        for (int row = 0; row < 4; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                final int idx = row * 3 + col;
                if (idx >= fmtNames.length) break;
                TextView chip = new TextView(this);
                chip.setText(fmtNames[idx]);
                chip.setTextSize(11.5f);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setClickable(true);
                chip.setPadding(Ui.dp(this, 4), Ui.dp(this, 7), Ui.dp(this, 4), Ui.dp(this, 7));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = Ui.dp(this, 2);
                clp.rightMargin = Ui.dp(this, 2);
                clp.topMargin = Ui.dp(this, 2);
                clp.bottomMargin = Ui.dp(this, 2);
                chip.setLayoutParams(clp);
                chipViews[idx] = chip;
                line.addView(chip);
            }
            fmtWrap.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        box.addView(fmtWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 文件内容
        LinearLayout contentHead = new LinearLayout(this);
        contentHead.setOrientation(LinearLayout.HORIZONTAL);
        contentHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.topMargin = Ui.dp(this, 8);
        TextView contentLabel = makeDialogLabel("文件内容（可留空）");
        contentHead.addView(contentLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView templateBtn = new TextView(this);
        templateBtn.setText("填入模板");
        templateBtn.setTextSize(11.5f);
        templateBtn.setTextColor(Ui.COLOR_PRIMARY);
        templateBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 2), Ui.dp(this, 3));
        templateBtn.setClickable(true);
        contentHead.addView(templateBtn);
        box.addView(contentHead, chlp);

        final EditText contentEt = new EditText(this);
        contentEt.setTextSize(12.5f);
        contentEt.setTextColor(Ui.COLOR_TEXT);
        contentEt.setHintTextColor(Ui.COLOR_SUB);
        contentEt.setGravity(Gravity.TOP | Gravity.START);
        contentEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        contentEt.setMinLines(4);
        contentEt.setMaxLines(6);
        contentEt.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        contentEt.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        box.addView(contentEt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable refreshChips = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < chipViews.length; i++) {
                    boolean sel = i == picked[0];
                    chipViews[i].setTextColor(sel ? Ui.COLOR_PRIMARY : Ui.COLOR_TEXT);
                    chipViews[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    chipViews[i].setBackground(Ui.roundBg(sel ? Ui.COLOR_SELECT : Ui.COLOR_BG,
                            sel ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, MainActivity.this));
                }
                contentEt.setHint(fmtHints[picked[0]]);
            }
        };
        for (int i = 0; i < chipViews.length; i++) {
            final int idx = i;
            chipViews[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    picked[0] = idx;
                    refreshChips.run();
                }
            });
        }
        refreshChips.run();
        templateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String tpl = fmtTemplates[picked[0]];
                if (tpl == null || tpl.isEmpty()) {
                    Ui.toast(MainActivity.this, "该格式没有预设模板，可直接在下方输入内容");
                    return;
                }
                contentEt.setText(tpl);
                contentEt.setSelection(contentEt.getText().length());
            }
        });

        // 底部按钮
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = Ui.dp(this, 12);
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(13f);
        cancel.setTextColor(Ui.COLOR_TEXT);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        cancel.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        cancel.setClickable(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp2.rightMargin = Ui.dp(this, 4);
        btnRow.addView(cancel, clp2);
        TextView create = new TextView(this);
        create.setText("创建");
        create.setTextSize(13f);
        create.setTypeface(Typeface.DEFAULT_BOLD);
        create.setTextColor(0xFFFFFFFF);
        create.setGravity(Gravity.CENTER);
        create.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        create.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, Ui.COLOR_PRIMARY, 0, this));
        create.setClickable(true);
        create.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String name = nameEt.getText().toString().trim();
                if (name.isEmpty()) {
                    Ui.toast(MainActivity.this, "请输入文件名");
                    return;
                }
                String ext = fmtExts[picked[0]];
                if (!ext.isEmpty()) {
                    int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
                    String base = slash >= 0 ? name.substring(slash + 1) : name;
                    if (base.lastIndexOf('.') < 0) name = name + ext;
                }
                dlg.dismiss();
                createNew(name, true, contentEt.getText().toString());
            }
        });
        LinearLayout.LayoutParams clp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp3.leftMargin = Ui.dp(this, 4);
        btnRow.addView(create, clp3);
        box.addView(btnRow, brlp);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        try {
            Window win = dlg.getWindow();
            if (win != null) {
                win.setBackgroundDrawable(new ColorDrawable(0x00000000));
                win.setGravity(Gravity.CENTER);
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
                int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.92f);
                win.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Throwable ignored) {
        }
    }

    private TextView makeDialogLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(Ui.COLOR_SUB);
        tv.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
        return tv;
    }

    private void createNew(final String name, final boolean isFile, final String content) {
        if (name == null || name.trim().isEmpty()) return;
        if (name.contains("/") || name.contains("\\")) {
            Ui.toast(this, "名称不能包含 / 或 \\");
            return;
        }
        final String n = name.trim();
        final Location loc = active.loc;
        if (loc.type == Location.LOCAL) {
            runTask("新建", false, "已创建 " + n, new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    try {
                        File f = new File(loc.path, n);
                        File dir = new File(loc.path);
                        boolean directWritable = dir.exists() && dir.isDirectory() && dir.canWrite();
                        if ((!directWritable || needsRootRead(loc.path)) && ShizukuShell.isGranted()) {
                            if (isFile) {
                                byte[] bytes = content == null ? new byte[0] : content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                return ShizukuShell.writeFile(f.getAbsolutePath(), bytes);
                            }
                            return ShizukuShell.mkdir(f.getAbsolutePath());
                        }
                        if (f.exists()) return "已存在同名文件/文件夹";
                        if (isFile) {
                            FileOutputStream fo = new FileOutputStream(f);
                            try {
                                if (content != null && !content.isEmpty()) fo.write(content.getBytes("UTF-8"));
                            } finally {
                                try { fo.close(); } catch (Throwable ignored) {}
                            }
                            return null;
                        }
                        boolean ok = f.mkdir();
                        return ok ? null : "创建失败";
                    } catch (Exception e) {
                        if (ShizukuShell.isGranted()) {
                            File f = new File(loc.path, n);
                            if (isFile) {
                                byte[] bytes = content == null ? new byte[0] : content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                return ShizukuShell.writeFile(f.getAbsolutePath(), bytes);
                            }
                            return ShizukuShell.mkdir(f.getAbsolutePath());
                        }
                        return "创建失败: " + e.getMessage();
                    }
                }
            }, new Runnable() {
                @Override
                public void run() {
                    reloadPanes();
                }
            });
        } else if (loc.type == Location.SMB_SHARE && loc.netProto > 0) {
            final NetManager.Server s = NetManager.find(loc.serverId);
            if (s == null) return;
            runTask("新建", false, "已创建 " + n, new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    try {
                        String rel = Location.norm(loc.path) + n + (isFile ? "" : "/");
                        if (isFile) {
                            File tmp = new File(getCacheDir(), "newfile.tmp");
                            if (tmp.exists()) tmp.delete();
                            tmp.getParentFile().mkdirs();
                            FileOutputStream fo = new FileOutputStream(tmp);
                            try {
                                if (content != null && !content.isEmpty()) fo.write(content.getBytes("UTF-8"));
                            } finally {
                                try { fo.close(); } catch (Throwable ignored) {}
                            }
                            try {
                                NetManager.uploadFile(s, tmp, rel, null);
                            } finally {
                                try { tmp.delete(); } catch (Throwable ignored) {}
                            }
                        } else {
                            NetManager.mkdir(s, rel);
                        }
                        return null;
                    } catch (Exception e) {
                        return "创建失败: " + e.getMessage();
                    }
                }
            }, new Runnable() {
                @Override
                public void run() {
                    reloadPanes();
                }
            });
        } else if (loc.type == Location.SMB_SHARE) {
            final SmbManager.Server s = SmbManager.find(loc.serverId);
            if (s == null) return;
            runTask("新建", false, "已创建 " + n, new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    try {
                        String rel = Location.norm(loc.path) + n;
                        if (isFile) {
                            SmbFile f = SmbManager.file(s, loc.share, rel);
                            if (f.exists()) return "已存在同名文件";
                            OutputStream os = f.getOutputStream();
                            try {
                                if (content != null && !content.isEmpty()) os.write(content.getBytes("UTF-8"));
                            } finally {
                                try { os.close(); } catch (Throwable ignored) {}
                            }
                        } else {
                            SmbFile d = SmbManager.dir(s, loc.share, rel + "/");
                            if (d.exists()) return "已存在同名文件夹";
                            d.mkdir();
                        }
                        return null;
                    } catch (Exception e) {
                        return "创建失败: " + e.getMessage();
                    }
                }
            }, new Runnable() {
                @Override
                public void run() {
                    reloadPanes();
                }
            });
        } else {
            Ui.toast(this, "请先进入一个本地或 SMB 共享文件夹");
        }
    }

    /** 排序：右侧二级面板 */
    private void sortDialog(View anchor) {
        openSortSub();
    }

    private void openSortSub() {
        openRightSub(SUB_SORT, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillSortPanel(panel);
            }
        });
    }

    private void fillSortPanel(final LinearLayout panel) {
        String where = (active != null && active.loc != null) ? active.loc.title() : "";
        addSubHeader(panel, "排序", "当前窗格：" + where, new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 18));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "排序方式");
        final String[] labels = {"名称 升序", "名称 降序", "大小 升序", "大小 降序", "时间 升序", "时间 降序", "类型 升序", "类型 降序"};
        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            addDrawerItemAngular(content, labels[i], active != null && active.sortMode == i, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (active == null) return;
                    active.sortMode = which;
                    active.sort(active.adapter.items, which);
                    active.adapter.notifyDataSetChanged();
                    active.refreshBigCard();
                    hideAllPanels();
                }
            });
        }
    }

    /** 搜索：点击右上角放大镜，弹出居中直角搜索弹窗（AI 智能查询 + 自定义过滤） */
    private void searchDialog() {
        openSearchModal();
    }

    private void openSearchSub() {
        openRightSub(SUB_SEARCH, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillSearchPanel(panel);
            }
        });
    }

    private void fillSearchPanel(final LinearLayout panel) {
        String where = (active != null && active.loc != null) ? active.loc.title() : "";
        addSubHeader(panel, "搜索当前目录", where, new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 22));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final EditText input = new EditText(this);
        input.setHint("输入文件名关键词");
        input.setText(lastSearchQuery == null ? "" : lastSearchQuery);
        if (lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
            // 预填上次关键词并全选：直接打字即覆盖，不用手动删掉旧词
            input.setSelection(0, lastSearchQuery.length());
        }
        input.setSingleLine(true);
        input.setTextSize(13f);
        input.setTextColor(Ui.COLOR_TEXT);
        input.setHintTextColor(Ui.COLOR_SUB);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        input.setBackground(Ui.roundBg(Ui.dark ? 0xFF121418 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 6);
        content.addView(input, ilp);
        searchInput = input;

        addDrawerSection(content, "搜索范围（按文件类型过滤）");
        final LinearLayout filterBox = new LinearLayout(this);
        filterBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(filterBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView[] chips = new TextView[SEARCH_FILTER_LABELS.length];
        final Runnable refreshFilter = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < chips.length; i++) {
                    TextView c = chips[i];
                    if (c == null) continue;
                    boolean sel = i == searchFilter;
                    c.setTextColor(sel ? Ui.COLOR_PRIMARY : Ui.COLOR_TEXT);
                    c.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    c.setBackground(Ui.roundBg(sel ? Ui.COLOR_SELECT : Ui.COLOR_BG,
                            sel ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, MainActivity.this));
                }
            }
        };
        LinearLayout filterRow = null;
        for (int i = 0; i < SEARCH_FILTER_LABELS.length; i++) {
            if (i % 4 == 0) {
                filterRow = new LinearLayout(this);
                filterRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Ui.dp(this, 4);
                filterBox.addView(filterRow, rlp);
            }
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(SEARCH_FILTER_LABELS[i]);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    searchFilter = idx;
                    refreshFilter.run();
                    // 输入框已有关键词时，切类型立即按新类型重搜（避免结果区还停留旧类型 / 旧关键词的结果）
                    String kw = input.getText() == null ? "" : input.getText().toString().trim();
                    if (!kw.isEmpty()) {
                        lastSearchQuery = kw;
                        doSearch(kw);
                    }
                }
            });
            filterRow.addView(chip, clp);
            chips[i] = chip;
            if (i == SEARCH_FILTER_LABELS.length - 1 && (i % 4) != 3) {
                // 末行不足 4 个：补占位保持与上一行等宽
                for (int k = (i % 4) + 1; k < 4; k++) {
                    View gap = new View(this);
                    LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0, 1, 1f);
                    glp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
                    filterRow.addView(gap, glp);
                }
            }
        }
        refreshFilter.run();

        addPanelButton(content, "开始搜索", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String kw = input.getText().toString().trim();
                if (kw.isEmpty()) {
                    Ui.toast(MainActivity.this, "请输入要搜索的关键词");
                    return;
                }
                lastSearchQuery = kw;
                doSearch(kw);
            }
        });

        addDrawerSection(content, "搜索结果");
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        results.addView(subNote("输入关键词后点「开始搜索」，结果会直接列在这里"));
        content.addView(results, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        searchResultsBox = results;

        input.post(new Runnable() {
            @Override
            public void run() {
                try {
                    input.requestFocus();
                    // requestFocus 会把光标挪到末尾，这里在获得焦点后再全选上次关键词，直接打字即可覆盖
                    if (lastSearchQuery != null && !lastSearchQuery.isEmpty()
                            && input.getText() != null && input.getText().length() == lastSearchQuery.length()) {
                        input.setSelection(0, input.getText().length());
                    }
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void doSearch(final String kw) {
        final Location loc = active == null ? null : active.loc;
        final LinearLayout results = searchResultsBox;
        if (results == null || loc == null) return;
        results.removeAllViews();
        final int filter = searchFilter;
        final String filterLabel = SEARCH_FILTER_LABELS[(filter >= 0 && filter < SEARCH_FILTER_LABELS.length) ? filter : 0];
        results.addView(subNote("正在搜索 \"" + kw + "\"" + (filter == 0 ? "" : "（仅「" + filterLabel + "」）") + " …"));

        final String lower = kw.toLowerCase(Locale.ROOT);
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final List<FileItem> found = new ArrayList<>();
                String err = null;
                try {
                    if (loc.type == Location.LOCAL) {
                        searchLocal(new File(loc.path), lower, filter, found, 0);
                    } else if (loc.type == Location.SMB_SHARE && loc.netProto > 0) {
                        NetManager.Server s = NetManager.find(loc.serverId);
                        if (s != null) searchNet(s, loc.path, lower, filter, found, 0);
                    } else if (loc.type == Location.SMB_SHARE) {
                        SmbManager.Server s = SmbManager.find(loc.serverId);
                        if (s != null) searchSmb(s, loc.share, loc.path, lower, filter, found, 0);
                    } else {
                        err = "请进入具体文件夹后再搜索";
                    }
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                }
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (!rightSubOpen || !SUB_SEARCH.equals(rightSubKind) || searchResultsBox != results) return;
                        results.removeAllViews();
                        searchFoundRef = new ArrayList<>();
                        if (ferr != null) {
                            results.addView(subNote(ferr));
                            return;
                        }
                        if (found.isEmpty()) {
                            results.addView(subNote(filter == 0 ? "没有找到匹配项"
                                    : "没有找到「" + filterLabel + "」类型的匹配项，可切到「全部」再试"));
                            return;
                        }
                        searchFoundRef = new ArrayList<>(found);
                        String scopeTip = filter == 0 ? "" : "仅「" + filterLabel + "」· ";
                        results.addView(subNote("找到 " + found.size() + " 项（" + scopeTip + "最多 300 项）· 点击直接打开，长按定位到所在目录"));
                        for (int i = 0; i < found.size(); i++) {
                            results.addView(buildSearchResultRow(found.get(i)));
                        }
                    }
                });
            }
        });
    }

    /** 搜索结果一行：直角缩略图 / emoji + 文件名 + 类型与所在目录；点开文件、长按定位 */
    private View buildSearchResultRow(final FileItem f) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 7), Ui.dp(this, 8), Ui.dp(this, 7));

        FrameLayout thumbBox = new FrameLayout(this);
        int bs = Ui.dp(this, 46);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(bs, bs);
        tlp.rightMargin = Ui.dp(this, 10);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView emoji = new TextView(this);
        emoji.setTextSize(21f);
        emoji.setGravity(Gravity.CENTER);
        emoji.setText(f.emoji());
        thumbBox.addView(emoji, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(thumbBox, tlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(prettyName(f.name));
        name.setTextSize(13f);
        name.setTextColor(Ui.COLOR_TEXT);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        TextView sub = new TextView(this);
        sub.setText(searchResultSub(f));
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.COLOR_SUB);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(name);
        col.addView(sub);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!f.isDir && f.hasThumbnail()) loadSearchRowThumb(f, iv, emoji);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchOpenResult(f);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                searchLocateResult(f);
                return true;
            }
        });
        wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(Ui.COLOR_DIVIDER);
        wrap.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f))));
        return wrap;
    }

    private void loadSearchRowThumb(final FileItem f, final ImageView iv, final TextView emoji) {
        final String key = ThumbLoader.keyOf(f);
        Bitmap cached = ThumbLoader.cached(f);
        if (cached != null) {
            iv.setTag(key);
            iv.setImageBitmap(cached);
            iv.setVisibility(View.VISIBLE);
            emoji.setVisibility(View.GONE);
            return;
        }
        iv.setTag(key);
        iv.setImageDrawable(null);
        iv.setVisibility(View.INVISIBLE);
        emoji.setVisibility(View.VISIBLE);
        ThumbLoader.request(f, new ThumbLoader.Callback() {
            @Override
            public void onThumb(String k, Bitmap bmp) {
                if (bmp != null && k != null && k.equals(iv.getTag())) {
                    iv.setImageBitmap(bmp);
                    iv.setVisibility(View.VISIBLE);
                    emoji.setVisibility(View.GONE);
                }
            }
        });
    }

    private String searchResultSub(FileItem f) {
        String kind;
        if (f.isDir) kind = "文件夹";
        else if (f.kind == FileItem.KIND_IMAGE) kind = "图片";
        else if (f.kind == FileItem.KIND_VIDEO) kind = "视频";
        else if (f.kind == FileItem.KIND_AUDIO) kind = "音频";
        else if (f.kind == FileItem.KIND_ARCHIVE) kind = "压缩包";
        else if (f.kind == FileItem.KIND_APK) kind = "安装包";
        else if (f.kind == FileItem.KIND_TEXT) kind = "文本";
        else kind = "文件";
        if (!f.isDir && f.size > 0) kind = kind + " · " + Ui.fmtSize(f.size);
        return kind + "  ·  " + prettyName(parentOf(f));
    }

    /** 搜索结果点击：文件夹进目录，图片进查看器，视频 / 音频直接播放，文档交给内置查看器或系统应用 */
    private void searchOpenResult(FileItem f) {
        if (active == null || f == null) return;
        if (f.isDir) {
            hideAllPanels();
            if (f.netProto > 0) {
                active.setLocation(Location.netShare(f.netProto, f.serverId, f.share, f.path));
            } else if (f.isSmb) {
                active.setLocation(Location.smbShare(f.serverId, f.share, f.path));
            } else {
                active.setLocation(Location.local(f.path));
            }
            return;
        }
        hideAllPanels();
        boolean media = f.kind == FileItem.KIND_IMAGE || f.kind == FileItem.KIND_VIDEO || f.kind == FileItem.KIND_AUDIO;
        if (media) {
            // 从搜索结果打开的图片 / 视频 / 音频：查看器左右切换、播放器「上一条 / 下一条」和播放列表，都用这次搜索匹配到的同类型结果
            searchMediaScope = new ArrayList<>(searchFoundRef);
            try {
                openItem(active, f);
            } finally {
                searchMediaScope = null;
            }
        } else {
            openItem(active, f);
        }
    }

    /** 搜索结果长按：跳到文件所在目录、滚到它并高亮选中 */
    private void searchLocateResult(FileItem f) {
        if (active == null || f == null) return;
        hideAllPanels();
        String parent = parentOf(f);
        if (f.netProto > 0) {
            active.revealInLocation(Location.netShare(f.netProto, f.serverId, f.share, parent), f);
        } else if (f.isSmb) {
            active.revealInLocation(Location.smbShare(f.serverId, f.share, parent), f);
        } else {
            active.revealInLocation(Location.local(parent), f);
        }
    }

    /** 网络文件名 / 路径里可能残留 %E4%B8%AD 这类转义，显示前解码，避免搜索结果看成乱码 */
    private static String prettyName(String s) {
        if (s == null || s.isEmpty() || s.indexOf('%') < 0) return s == null ? "" : s;
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Throwable t) {
            return s;
        }
    }

    /** 搜索类型过滤：文件夹只在「全部」里出现；类型按扩展名判定（与资源库分类一致） */
    private static boolean searchKindMatches(FileItem f, int filter) {
        if (filter == 0) return true;
        if (f == null || f.isDir || f.isServerNode || f.isShareNode) return false;
        String name = f.name == null ? "" : f.name;
        switch (filter) {
            case 1: return f.kind == FileItem.KIND_IMAGE || Pane.isImageName(name);
            case 2: return f.kind == FileItem.KIND_VIDEO || isSmbVideoName(name);
            case 3: return f.kind == FileItem.KIND_AUDIO || isAudioName(name);
            case 4: return FileItem.isDocName(name);
            case 5: return f.kind == FileItem.KIND_ARCHIVE || FileItem.isArchiveName(name);
            case 6: {
                String n = name.toLowerCase(Locale.ROOT);
                return f.kind == FileItem.KIND_APK || n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk");
            }
            default: return true;
        }
    }

    private void searchLocal(File dir, String lower, int filter, List<FileItem> out, int depth) {
        if (depth > 12 || out.size() >= 300) return;
        File[] arr = dir.listFiles();
        if (arr == null) return;
        for (File f : arr) {
            if (out.size() >= 300) return;
            boolean hidden = f.getName().startsWith(".");
            if (hidden && !Ui.showHiddenFiles) continue;
            if (f.getName().toLowerCase(Locale.ROOT).contains(lower)) {
                FileItem it = FileItem.local(f);
                if (searchKindMatches(it, filter)) out.add(it);
            }
            if (f.isDirectory()) searchLocal(f, lower, filter, out, depth + 1);
        }
    }

    private void searchSmb(SmbManager.Server s, String share, String rel, String lower, int filter, List<FileItem> out, int depth) throws Exception {
        if (depth > 4 || out.size() >= 300) return;
        List<FileItem> children = SmbManager.list(s, share, rel);
        for (FileItem f : children) {
            if (out.size() >= 300) return;
            if (!Ui.showHiddenFiles && f.name != null && f.name.startsWith(".")) continue;
            if (f.name.toLowerCase(Locale.ROOT).contains(lower) && searchKindMatches(f, filter)) out.add(f);
            if (f.isDir) searchSmb(s, share, f.path, lower, filter, out, depth + 1);
        }
    }

    private void searchNet(NetManager.Server s, String rel, String lower, int filter, List<FileItem> out, int depth) throws Exception {
        if (depth > 5 || out.size() >= 300) return;
        List<FileItem> children = NetManager.list(s, rel);
        for (FileItem f : children) {
            if (out.size() >= 300) return;
            if (!Ui.showHiddenFiles && f.name != null && f.name.startsWith(".")) continue;
            if (f.name.toLowerCase(Locale.ROOT).contains(lower) && searchKindMatches(f, filter)) out.add(f);
            if (f.isDir) searchNet(s, f.path, lower, filter, out, depth + 1);
        }
    }

    private String parentOf(FileItem f) {
        if (f.isNet()) {
            String p = f.path;
            if (!f.isDir && p.endsWith("/")) p = p.substring(0, p.length() - 1);
            if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
            int i = p.lastIndexOf('/');
            return i <= 0 ? "/" : p.substring(0, i + 1);
        }
        File parent = new File(f.path).getParentFile();
        return parent == null ? "/" : parent.getAbsolutePath();
    }

    private void gotoParentOf(FileItem f) {
        String parent = parentOf(f);
        if (f.netProto > 0) {
            active.setLocation(Location.netShare(f.netProto, f.serverId, f.share, parent));
        } else if (f.isSmb) {
            active.setLocation(Location.smbShare(f.serverId, f.share, parent));
        } else {
            active.setLocation(Location.local(parent));
        }
    }

    // ==================== 复制 / 移动 / 粘贴 ====================

    private void doCopyOrMove(boolean cut) {
        final List<FileItem> sel = active.adapter.selectedItems();
        if (sel.isEmpty()) {
            Ui.toast(this, "请先选择要操作的项目");
            return;
        }
        clipboard = new ArrayList<>(sel);
        clipCut = cut;
        active.adapter.clearSelection();
        Ui.toast(this, "已" + (cut ? "剪切" : "复制") + " " + sel.size() + " 项，切到目标窗格目录后点「粘贴」");
        refreshBottomBar();
    }

    private void doPaste() {
        if (clipboard == null || clipboard.isEmpty()) return;
        final List<FileItem> items = new ArrayList<>(clipboard);
        final boolean cut = clipCut;
        final Location dst = active.loc;
        if (dst.type == Location.LOCAL) {
            final File destDir = new File(dst.path);
            if (!destDir.isDirectory()) {
                Ui.toast(this, "目标不是文件夹");
                return;
            }
            runTask("正在粘贴", false, "已粘贴 " + items.size() + " 项", new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    for (FileItem it : items) {
                        if (taskCancelled) return "已取消";
                        String err = copyToLocal(it, destDir, p);
                        if (err != null) return err;
                        if (cut) {
                            String e2 = deleteItem(it, p);
                            if (e2 != null) return "已复制但删除源失败: " + e2;
                        }
                    }
                    return null;
                }
            }, new Runnable() {
                @Override
                public void run() {
                    clipboard = null;
                    clipCut = false;
                    reloadPanes();
                }
            });
        } else if (dst.type == Location.SMB_SHARE && dst.netProto > 0) {
            final NetManager.Server ds = NetManager.find(dst.serverId);
            if (ds == null) {
                Ui.toast(this, "找不到目标服务器配置");
                return;
            }
            runTask("正在粘贴", false, "已粘贴 " + items.size() + " 项", new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    for (FileItem it : items) {
                        if (taskCancelled) return "已取消";
                        String err;
                        if (!it.isNet()) {
                            err = copyLocalToNet(new File(it.path), ds, dst.path, p);
                        } else {
                            err = "暂不支持把网络文件直接粘贴到 FTP/WebDAV，请先复制到本地再上传";
                        }
                        if (err != null) return err;
                        if (cut) {
                            String e2 = deleteItem(it, p);
                            if (e2 != null) return "已复制但删除源失败: " + e2;
                        }
                    }
                    return null;
                }
            }, new Runnable() {
                @Override
                public void run() {
                    clipboard = null;
                    clipCut = false;
                    reloadPanes();
                }
            });
        } else if (dst.type == Location.SMB_SHARE) {
            final SmbManager.Server ds = SmbManager.find(dst.serverId);
            if (ds == null) return;
            runTask("正在粘贴", false, "已粘贴 " + items.size() + " 项", new Task() {
                @Override
                public String run(ZipUtil.Progress p) {
                    for (FileItem it : items) {
                        if (taskCancelled) return "已取消";
                        String err = copyToSmb(it, ds, dst.share, dst.path, p);
                        if (err != null) return err;
                        if (cut) {
                            String e2 = deleteItem(it, p);
                            if (e2 != null) return "已复制但删除源失败: " + e2;
                        }
                    }
                    return null;
                }
            }, new Runnable() {
                @Override
                public void run() {
                    clipboard = null;
                    clipCut = false;
                    reloadPanes();
                }
            });
        } else {
            Ui.toast(this, "请进入本地文件夹或 SMB 共享文件夹后再粘贴");
        }
    }

    private boolean canMoveToTrash(FileItem it) {
        if (it == null) return false;
        if (it.isSmb || it.netProto > 0 || it.archiveSource != null || it.isServerNode || it.isShareNode) return false;
        if (it.path == null || it.path.isEmpty()) return false;
        if (needsRootRead(it.path)) return false;
        File f = new File(it.path);
        if (!f.exists()) return false;
        File trash = TrashBin.rootDir();
        if (TrashBin.isSameOrChild(trash, f) || TrashBin.isSameOrChild(f, trash)) return false;
        return true;
    }

    private void confirmDelete() {
        final List<FileItem> sel = active.adapter.selectedItems();
        if (sel.isEmpty()) return;
        for (FileItem it : sel) {
            if (it != null && it.isShareNode) {
                Ui.toast(this, "共享根目录不能整体删除；请进入共享后选择具体文件，或在「☰ → 网络位置 → 删除服务器」移除连接");
                return;
            }
        }
        int toTrash = 0, permanent = 0, serverCfg = 0;
        for (FileItem it : sel) {
            if (it != null && it.isServerNode) serverCfg++;
            if (canMoveToTrash(it)) toTrash++;
            else permanent++;
        }
        final int fTrash = toTrash;
        final int fPerm = permanent;
        final int fServer = serverCfg;
        String title;
        String msg;
        String positive;
        if (fPerm == 0) {
            title = "移入回收站";
            msg = "确定将选中的 " + sel.size() + " 项移入回收站吗？\n可在左上角「☰ → 回收站」中恢复；超过保留天数（"
                    + TrashBin.getKeepDays(this) + " 天）后自动永久删除。";
            positive = "移入回收站";
        } else if (fTrash == 0) {
            title = "永久删除确认";
            msg = "确定永久删除选中的 " + sel.size() + " 项吗？\n删除后无法恢复。";
            positive = "永久删除";
        } else {
            title = "删除确认";
            msg = "选中的 " + sel.size() + " 项中：\n• " + fTrash + " 项将移入回收站，可在左上角「☰ → 回收站」恢复\n• "
                    + fPerm + " 项（网络位置或受限目录）会被永久删除，无法恢复\n确定继续吗？";
            positive = "继续";
        }
        if (fServer > 0) {
            msg += "\n其中 " + fServer + " 项是已保存的服务器连接：确认后只会移除本机保存的地址、账号和密码，不会删除服务器上的文件。";
        }
        final String doneMsg = fPerm == 0 ? ("已移入回收站 " + fTrash + " 项")
                : (fTrash == 0 ? ("已删除 " + fPerm + " 项") : ("已移入回收站 " + fTrash + " 项，永久删除 " + fPerm + " 项"));
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(positive, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runTask("正在删除", false, doneMsg, new Task() {
                            @Override
                            public String run(ZipUtil.Progress p) {
                                for (FileItem it : sel) {
                                    String e;
                                    if (canMoveToTrash(it)) {
                                        e = TrashBin.moveToTrash(getApplicationContext(), new File(it.path));
                                    } else {
                                        e = deleteItem(it, p);
                                    }
                                    if (e != null) return e;
                                }
                                return null;
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                reloadPanes();
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ==================== 回收站（左上角「☰」进入） ====================

    private void fillTrashPanel(final LinearLayout panel) {
        if (panel == null) return;
        panel.removeAllViews();
        final List<TrashBin.Item> items = TrashBin.load(this);
        final int days = TrashBin.getKeepDays(this);
        addSubHeader(panel, "回收站", "保留 " + days + " 天 · 共 " + items.size() + " 项", new Runnable() {
            @Override
            public void run() {
                populateDrawer();
                hideLeftSub();
            }
        });

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 18));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "回收站设置");
        addDrawerItemAngular(content, "保留天数：" + days + " 天  › 点击修改", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTrashDaysDialog(panel);
            }
        });
        addDrawerItemAngular(content, "清理已过期项目（超过 " + days + " 天）", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runTask("清空过期项目", false, "已清理过期项目", new Task() {
                    @Override
                    public String run(ZipUtil.Progress p) {
                        TrashBin.purgeExpired(getApplicationContext());
                        return null;
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) fillTrashPanel(leftSubPanel);
                    }
                });
            }
        });
        addDrawerItemAngular(content, "永久清空回收站（" + items.size() + " 项）", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmEmptyTrash(panel, items);
            }
        });

        addDrawerSection(content, "回收站项目（" + items.size() + "）");
        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("回收站为空\n删除本地文件后会先移到这里，超过保留天数自动清理。");
            empty.setTextSize(12f);
            empty.setTextColor(Ui.COLOR_SUB);
            empty.setLineSpacing(Ui.dp(this, 3), 1f);
            empty.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            content.addView(empty);
        } else {
            for (final TrashBin.Item item : items) {
                addTrashCard(content, item, panel);
            }
        }
    }

    private void showTrashDaysDialog(final LinearLayout panel) {
        final int cur = TrashBin.getKeepDays(this);
        inputDialog("回收站保留天数（1–" + TrashBin.MAX_KEEP_DAYS + "）", String.valueOf(cur), new OnInput() {
            @Override
            public void onInput(String text) {
                int d;
                try {
                    d = Integer.parseInt(text == null ? "" : text.trim());
                } catch (Exception e) {
                    Ui.toast(MainActivity.this, "请输入 1–" + TrashBin.MAX_KEEP_DAYS + " 的整数天数");
                    return;
                }
                if (d < TrashBin.MIN_KEEP_DAYS || d > TrashBin.MAX_KEEP_DAYS) {
                    Ui.toast(MainActivity.this, "请输入 1–" + TrashBin.MAX_KEEP_DAYS + " 的整数天数");
                    return;
                }
                TrashBin.setKeepDays(MainActivity.this, d);
                Ui.toast(MainActivity.this, "已设置回收站保留 " + d + " 天");
                bg.execute(new Runnable() {
                    @Override
                    public void run() {
                        final int removed = TrashBin.purgeExpired(getApplicationContext());
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) fillTrashPanel(leftSubPanel);
                                if (removed > 0) Ui.toast(MainActivity.this, "已清理 " + removed + " 项过期项目");
                            }
                        });
                    }
                });
            }
        });
    }

    private void addTrashCard(LinearLayout parent, final TrashBin.Item item, final LinearLayout panel) {
        final int days = TrashBin.getKeepDays(MainActivity.this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        card.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTrashItemDialog(item, panel);
            }
        });

        TextView name = new TextView(this);
        name.setText(item.name == null ? "—" : item.name);
        name.setTextSize(13.5f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.COLOR_TEXT);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        card.addView(name);

        TextView path = new TextView(this);
        path.setText("原路径：" + (item.originalPath == null ? "—" : item.originalPath));
        path.setTextSize(10.5f);
        path.setTextColor(Ui.COLOR_SUB);
        path.setMaxLines(2);
        path.setEllipsize(TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 5);
        card.addView(path, plp);

        TextView meta = new TextView(this);
        meta.setText((item.isDir ? "文件夹" : "文件") + " · " + Ui.fmtSize(Math.max(0, item.size))
                + " · 删除于 " + fullTime(item.deletedAt) + " · " + TrashBin.formatDaysLeft(item, days));
        meta.setTextSize(10.5f);
        meta.setTextColor(Ui.COLOR_SUB);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 4);
        card.addView(meta, mlp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        parent.addView(card, lp);
    }

    private void showTrashItemDialog(final TrashBin.Item item, final LinearLayout panel) {
        final int days = TrashBin.getKeepDays(this);
        String sizeText = item.isDir ? Ui.fmtSize(Math.max(0, item.size)) + "（文件夹）"
                : Ui.fmtSize(Math.max(0, item.size)) + "（" + item.size + " 字节）";
        String msg = "原路径：" + item.originalPath
                + "\n删除时间：" + fullTime(item.deletedAt)
                + "\n大小：" + sizeText
                + "\n保留设置：" + days + " 天（" + TrashBin.formatDaysLeft(item, days) + "）";
        new AlertDialog.Builder(this)
                .setTitle(item.name)
                .setMessage(msg)
                .setPositiveButton("恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        restoreTrashItem(item, panel);
                    }
                })
                .setNeutralButton("永久删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        confirmDeleteForever(item, panel);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void restoreTrashItem(final TrashBin.Item item, final LinearLayout panel) {
        runTask("正在恢复", false, "已恢复到原位置", new Task() {
            @Override
            public String run(ZipUtil.Progress p) {
                return TrashBin.restore(getApplicationContext(), item);
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) fillTrashPanel(leftSubPanel);
                reloadPanes();
            }
        });
    }

    private void confirmDeleteForever(final TrashBin.Item item, final LinearLayout panel) {
        new AlertDialog.Builder(this)
                .setTitle("永久删除确认")
                .setMessage("确定永久删除「" + item.name + "」吗？\n此操作不可恢复。")
                .setPositiveButton("永久删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runTask("正在永久删除", false, "已永久删除", new Task() {
                            @Override
                            public String run(ZipUtil.Progress p) {
                                return TrashBin.deleteForever(getApplicationContext(), item);
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) fillTrashPanel(leftSubPanel);
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmEmptyTrash(final LinearLayout panel, final List<TrashBin.Item> items) {
        if (items == null || items.isEmpty()) {
            Ui.toast(this, "回收站为空");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("永久清空回收站")
                .setMessage("确定永久删除回收站中的 " + items.size() + " 项吗？\n此操作不可恢复。")
                .setPositiveButton("永久删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runTask("正在清空回收站", false, "回收站已清空", new Task() {
                            @Override
                            public String run(ZipUtil.Progress p) {
                                return TrashBin.emptyAll(getApplicationContext());
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                if (leftSubOpen && SUB_TRASH.equals(leftSubKind)) fillTrashPanel(leftSubPanel);
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void renameDialog(final FileItem it) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));

        TextView label = new TextView(this);
        label.setText("新名称（含扩展名）");
        label.setTextSize(12f);
        label.setTextColor(Ui.COLOR_SUB);
        label.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 8));
        box.addView(label);

        final EditText nameEt = new EditText(this);
        nameEt.setSingleLine(true);
        nameEt.setTextSize(16f);
        nameEt.setTextColor(Ui.COLOR_TEXT);
        nameEt.setHintTextColor(Ui.COLOR_SUB);
        nameEt.setHint("输入新的文件名");
        nameEt.setText(it.name);
        nameEt.setSelectAllOnFocus(true);
        nameEt.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        nameEt.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        box.addView(nameEt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = modalButtonRow(
                modalButton("取消", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeModalInput();
                    }
                }),
                modalButton("确定", true, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String nn = nameEt.getText().toString().trim();
                        if (nn.isEmpty() || nn.equals(it.name)) return;
                        if (nn.contains("/") || nn.contains("\\")) {
                            Ui.toast(MainActivity.this, "名称不能包含 / 或 \\");
                            return;
                        }
                        closeModalInput();
                        runTask("重命名", false, "已重命名为 " + nn, new Task() {
                            @Override
                            public String run(ZipUtil.Progress p) {
                                return renameItem(it, nn);
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                active.adapter.clearSelection();
                                reloadPanes();
                            }
                        });
                    }
                }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 12);
        box.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, "重命名", box, 0.90f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
        nameEt.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    nameEt.requestFocus();
                    nameEt.selectAll();
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(nameEt, InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        }, 120);
    }

    // ==================== 批量重命名 / 属性 ====================

    private EditText batchEditText(String hint) {
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setTextSize(13f);
        et.setTextColor(Ui.COLOR_TEXT);
        et.setHintTextColor(Ui.COLOR_SUB);
        et.setHint(hint);
        et.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        et.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        return et;
    }

    private EditText addBatchEdit(LinearLayout box, String label, String hint) {
        TextView tv = makeDialogLabel(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        box.addView(tv, lp);
        EditText et = batchEditText(hint);
        box.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private static class BatchPlan {
        final List<FileItem> items = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        String error;
    }

    private static final String PREF_CLEAN_KEYWORDS = "rename_clean_keywords";
    private static final String DEFAULT_CLEAN_KEYWORDS = "删掉, 干扰";

    private String loadCleanKeywords() {
        return getSharedPreferences(Ui.PREF, 0).getString(PREF_CLEAN_KEYWORDS, DEFAULT_CLEAN_KEYWORDS);
    }

    private void saveCleanKeywords(String kw) {
        getSharedPreferences(Ui.PREF, 0).edit().putString(PREF_CLEAN_KEYWORDS, kw == null ? "" : kw.trim()).apply();
    }

    /** 在完整文件名（含扩展名）中查找并删除指定的干扰词；多个词用逗号/顿号/空格分隔，不区分大小写 */
    private static String cleanNameByKeywords(String name, String keywords) {
        if (name == null || name.isEmpty() || keywords == null) return name;
        String out = name;
        String[] parts = keywords.split("[,，、;；|\\s]+");
        for (String k : parts) {
            String kw = k == null ? "" : k.trim();
            if (kw.isEmpty()) continue;
            String lowKw = kw.toLowerCase(Locale.ROOT);
            int guard = 0;
            while (guard++ < 64) {
                int idx = out.toLowerCase(Locale.ROOT).indexOf(lowKw);
                if (idx < 0) break;
                String next = out.substring(0, idx) + out.substring(idx + kw.length());
                if (next.isEmpty()) break;
                out = next;
            }
        }
        // 清理多删词后残留的连续点（如 .7z..001），保留开头的点
        while (out.contains("..")) out = out.replace("..", ".");
        if (out.startsWith(".") && out.length() > 1) out = "." + out.replaceFirst("^\\.+", "");
        return out;
    }

    /** 对单个条目应用批量改名规则：干扰词和查找/替换作用于完整文件名（含扩展名） */
    private String batchNewName(FileItem it, String find, String repl, String prefix, String suffix, String newExt, String cleanKeywords) {
        String name = it.name == null ? "" : it.name;
        if (!it.isDir && cleanKeywords != null && !cleanKeywords.trim().isEmpty()) {
            name = cleanNameByKeywords(name, cleanKeywords);
        }
        if (find != null && !find.isEmpty()) {
            name = name.replace(find, repl == null ? "" : repl);
        }
        if (prefix != null && !prefix.isEmpty()) name = prefix + name;
        if (suffix != null && !suffix.isEmpty()) {
            if (it.isDir) {
                name = name + suffix;
            } else {
                int dot = name.lastIndexOf('.');
                if (dot > 0) name = name.substring(0, dot) + suffix + name.substring(dot);
                else name = name + suffix;
            }
        }
        if (!it.isDir && newExt != null) {
            String ne = newExt.trim();
            if (!ne.isEmpty()) {
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                if ("-".equals(ne)) {
                    name = base;
                } else {
                    while (ne.startsWith(".")) ne = ne.substring(1);
                    name = ne.isEmpty() ? base : base + "." + ne;
                }
            }
        }
        return name;
    }

    private String batchNameError(String n) {
        if (n == null || n.trim().isEmpty()) return "新名称为空";
        if (".".equals(n) || "..".equals(n)) return "名称不能为 . 或 ..";
        if (n.indexOf('/') >= 0 || n.indexOf('\\') >= 0 || n.indexOf('\0') >= 0) return "名称不能包含 / 或 \\";
        return null;
    }

    private BatchPlan buildBatchPlan(List<FileItem> sel, String find, String repl, String prefix, String suffix, String newExt, String cleanKeywords) {
        BatchPlan plan = new BatchPlan();
        if (sel == null || sel.isEmpty()) {
            plan.error = "没有可改名的项目";
            return plan;
        }
        Map<String, FileItem> finalNames = new HashMap<>();
        List<FileItem> usable = new ArrayList<>();
        for (FileItem it : sel) {
            if (it == null || it.isServerNode || it.isShareNode || it.archiveSource != null) continue;
            usable.add(it);
            String nn = batchNewName(it, find, repl, prefix, suffix, newExt, cleanKeywords);
            String err = batchNameError(nn);
            if (err != null) {
                plan.error = "「" + it.name + "」" + err;
                return plan;
            }
            FileItem prev = finalNames.get(nn);
            if (prev != null) {
                plan.error = "新名称冲突：「" + prev.name + "」和「" + it.name + "」都会变成「" + nn + "」";
                return plan;
            }
            finalNames.put(nn, it);
        }
        if (usable.isEmpty()) {
            plan.error = "勾选的条目不支持改名";
            return plan;
        }
        for (FileItem it : usable) {
            String nn = batchNewName(it, find, repl, prefix, suffix, newExt, cleanKeywords);
            if (!nn.equals(it.name)) {
                plan.items.add(it);
                plan.names.add(nn);
            }
        }
        if (plan.items.isEmpty()) plan.error = "当前规则没有改变任何名称";
        return plan;
    }

    private boolean localRenameTargetExists(String srcPath, String dstPath) {
        if (needsRootRead(srcPath) || needsRootRead(dstPath)) {
            if (ShizukuShell.isGranted()) return ShizukuShell.exists(dstPath);
            return false; // 交给 Root/Shizuku renamePath 再检查
        }
        return new File(dstPath).exists();
    }

    private void executeBatchRename(final List<FileItem> items, final List<String> names) {
        if (items == null || items.isEmpty()) return;
        final Pane pane = active;
        runTask("批量重命名", false, "已重命名 " + items.size() + " 项", new Task() {
            @Override
            public String run(ZipUtil.Progress p) {
                // 先整体预检本地目标名，尽量保证不会只改一半
                for (int i = 0; i < items.size(); i++) {
                    FileItem it = items.get(i);
                    String nn = names.get(i);
                    if (it.isSmb || it.netProto > 0 || it.archiveSource != null) continue;
                    File src = new File(it.path);
                    File parent = src.getParentFile();
                    if (parent == null) continue;
                    File dst = new File(parent, nn);
                    if (localRenameTargetExists(it.path, dst.getAbsolutePath())) {
                        return "目标位置已存在同名项目：" + nn + "（未执行任何改名）";
                    }
                }
                int done = 0;
                for (int i = 0; i < items.size(); i++) {
                    if (taskCancelled) return "已改名 " + done + " 项，其余已取消";
                    FileItem it = items.get(i);
                    String e = renameItem(it, names.get(i));
                    if (e != null) {
                        if (done > 0) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        if (pane != null) pane.adapter.clearSelection();
                                        reloadPanes();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            });
                        }
                        return "第 " + (i + 1) + " 项「" + it.name + "」失败：" + e
                                + (done > 0 ? "（前面已完成 " + done + " 项，列表已刷新）" : "（未执行任何改名）");
                    }
                    done++;
                }
                return null;
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (pane != null) pane.adapter.clearSelection();
                reloadPanes();
            }
        });
    }

    private void batchRenameDialog(final List<FileItem> sel) {
        final List<FileItem> items = new ArrayList<>();
        if (sel != null) {
            for (FileItem it : sel) {
                if (it != null && !it.isServerNode && !it.isShareNode && it.archiveSource == null) items.add(it);
            }
        }
        if (items.isEmpty()) {
            Ui.toast(this, "没有可重命名的项目");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), Ui.dp(this, 6));
        TextView tip = new TextView(this);
        tip.setText("已勾选 " + items.size() + " 项，将执行批量重命名；留空表示不修改。");
        tip.setTextSize(12f);
        tip.setTextColor(Ui.COLOR_SUB);
        tip.setLineSpacing(Ui.dp(this, 2), 1f);
        tip.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 2));
        box.addView(tip);

        TextView advTitle = new TextView(this);
        advTitle.setText("高级选项");
        advTitle.setTextSize(15f);
        advTitle.setTypeface(Typeface.DEFAULT_BOLD);
        advTitle.setTextColor(Ui.COLOR_TEXT);
        advTitle.setPadding(Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 2));
        box.addView(advTitle);
        TextView advTip = new TextView(this);
        advTip.setText("查找替换 · 前后缀 · 更改扩展名 · 删除干扰词（都作用于完整文件名，含扩展名）");
        advTip.setTextSize(11f);
        advTip.setTextColor(Ui.COLOR_SUB);
        advTip.setLineSpacing(Ui.dp(this, 2), 1f);
        advTip.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), Ui.dp(this, 2));
        box.addView(advTip);

        final EditText cleanEt = addBatchEdit(box, "删除干扰词（匹配完整文件名，含扩展名）", "多个词用逗号或空格分隔，例如：删掉, 干扰");
        cleanEt.setText(loadCleanKeywords());

        final EditText findEt = addBatchEdit(box, "查找（完整文件名，含扩展名）", "要查找的文字，留空不替换");
        final EditText replEt = addBatchEdit(box, "替换为", "留空表示删除查找到的文字");
        final EditText prefixEt = addBatchEdit(box, "添加前缀", "例如：备份_");
        final EditText suffixEt = addBatchEdit(box, "添加后缀（扩展名前）", "例如：_副本");
        final EditText extEt = addBatchEdit(box, "新扩展名", "留空不改；例如 jpg；输入 - 删除扩展名");

        final TextView preview = new TextView(this);
        preview.setTextSize(12f);
        preview.setTextColor(Ui.COLOR_TEXT);
        preview.setLineSpacing(Ui.dp(this, 2), 1f);
        preview.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        preview.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 12);
        box.addView(preview, plp);

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                String find = findEt.getText().toString();
                String repl = replEt.getText().toString();
                String prefix = prefixEt.getText().toString();
                String suffix = suffixEt.getText().toString();
                String newExt = extEt.getText().toString();
                String cleanKw = cleanEt.getText().toString();
                int changed = 0;
                int shown = 0;
                StringBuilder sb = new StringBuilder();
                for (FileItem it : items) {
                    String nn = batchNewName(it, find, repl, prefix, suffix, newExt, cleanKw);
                    if (!nn.equals(it.name)) {
                        changed++;
                        if (shown < 8) {
                            if (sb.length() > 0) sb.append("\n");
                            sb.append(it.name).append(" → ").append(nn);
                            shown++;
                        }
                    }
                }
                if (changed == 0) {
                    preview.setText("预览：当前规则不会改变名称");
                } else {
                    String head = "预览（将修改 " + changed + " 项）\n";
                    String tail = changed > shown ? "\n…另有 " + (changed - shown) + " 项" : "";
                    preview.setText(head + sb + tail);
                }
            }
        };
        TextWatcher tw = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refresh.run();
            }
        };
        cleanEt.addTextChangedListener(tw);
        findEt.addTextChangedListener(tw);
        replEt.addTextChangedListener(tw);
        prefixEt.addTextChangedListener(tw);
        suffixEt.addTextChangedListener(tw);
        extEt.addTextChangedListener(tw);
        refresh.run();

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("批量重命名")
                .setView(sv)
                .setPositiveButton("应用", null)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
        setDialogWidth(dlg, 0.95f);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCleanKeywords(cleanEt.getText().toString());
                BatchPlan plan = buildBatchPlan(items,
                        findEt.getText().toString(), replEt.getText().toString(),
                        prefixEt.getText().toString(), suffixEt.getText().toString(),
                        extEt.getText().toString(), cleanEt.getText().toString());
                if (plan.error != null) {
                    Ui.toast(MainActivity.this, plan.error);
                    return;
                }
                dlg.dismiss();
                executeBatchRename(plan.items, plan.names);
            }
        });
    }

    private void batchExtensionDialog(final List<FileItem> files) {
        final List<FileItem> items = new ArrayList<>();
        if (files != null) {
            for (FileItem it : files) {
                if (it != null && !it.isDir && !it.isServerNode && !it.isShareNode && it.archiveSource == null) items.add(it);
            }
        }
        if (items.isEmpty()) {
            Ui.toast(this, "请勾选至少一个文件（文件夹没有扩展名）");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), Ui.dp(this, 6));
        TextView tip = new TextView(this);
        tip.setText("将修改勾选的 " + items.size() + " 个文件的扩展名；输入扩展名如 jpg（点可省略），输入 - 删除扩展名。需要还原分卷扩展名时，可在下方删除干扰词后把新扩展名留空。");
        tip.setTextSize(12f);
        tip.setTextColor(Ui.COLOR_SUB);
        tip.setLineSpacing(Ui.dp(this, 2), 1f);
        tip.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 2));
        box.addView(tip);
        final EditText cleanEt = addBatchEdit(box, "删除干扰词（匹配完整文件名，含扩展名）", "多个词用逗号或空格分隔，例如：删掉, 干扰");
        cleanEt.setText(loadCleanKeywords());
        final EditText extEt = addBatchEdit(box, "新扩展名", "例如 jpg、png、txt；输入 - 删除扩展名；留空只清理干扰词");

        final TextView preview = new TextView(this);
        preview.setTextSize(12f);
        preview.setTextColor(Ui.COLOR_TEXT);
        preview.setLineSpacing(Ui.dp(this, 2), 1f);
        preview.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        preview.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 12);
        box.addView(preview, plp);

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                String newExt = extEt.getText().toString();
                String cleanKw = cleanEt.getText().toString();
                int changed = 0;
                int shown = 0;
                StringBuilder sb = new StringBuilder();
                for (FileItem it : items) {
                    String nn = batchNewName(it, "", "", "", "", newExt, cleanKw);
                    if (!nn.equals(it.name)) {
                        changed++;
                        if (shown < 8) {
                            if (sb.length() > 0) sb.append("\n");
                            sb.append(it.name).append(" → ").append(nn);
                            shown++;
                        }
                    }
                }
                if (changed == 0) {
                    preview.setText("预览：设置新扩展名或干扰词后在这里显示结果");
                } else {
                    String head = "预览（将修改 " + changed + " 项）\n";
                    String tail = changed > shown ? "\n…另有 " + (changed - shown) + " 项" : "";
                    preview.setText(head + sb + tail);
                }
            }
        };
        extEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refresh.run();
            }
        });
        cleanEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refresh.run();
            }
        });
        refresh.run();

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("更改扩展名")
                .setView(sv)
                .setPositiveButton("应用", null)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
        setDialogWidth(dlg, 0.92f);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String newExt = extEt.getText().toString().trim();
                String cleanKw = cleanEt.getText().toString();
                if (newExt.isEmpty() && cleanKw.trim().isEmpty()) {
                    Ui.toast(MainActivity.this, "请输入新扩展名，删除扩展名请输入 -，或填写要删除的干扰词");
                    return;
                }
                saveCleanKeywords(cleanKw);
                BatchPlan plan = buildBatchPlan(items, "", "", "", "", newExt, cleanKw);
                if (plan.error != null) {
                    Ui.toast(MainActivity.this, plan.error);
                    return;
                }
                dlg.dismiss();
                executeBatchRename(plan.items, plan.names);
            }
        });
    }

    private void setDialogWidth(AlertDialog dlg, float ratio) {
        try {
            Window win = dlg.getWindow();
            if (win != null) {
                win.setLayout((int) (getResources().getDisplayMetrics().widthPixels * ratio), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Throwable ignored) {
        }
    }

    private String propertySourceLabel(FileItem it) {
        if (it.archiveSource != null) return "压缩包内";
        if (it.netProto > 0) return NetManager.protoName(it.netProto) + " 网络存储";
        if (it.isSmb) return "SMB 局域网";
        return "本地存储";
    }

    private String propertyKindLabel(FileItem it) {
        if (it.isServerNode) {
            if (it.netProto > 0) return "网络服务器（" + NetManager.protoName(it.netProto) + "）";
            return "网络服务器（SMB）";
        }
        if (it.isShareNode) return "共享文件夹（SMB）";
        if (it.isDir) return it.archiveSource != null ? "文件夹（压缩包内）" : "文件夹";
        String base;
        switch (it.kind) {
            case FileItem.KIND_ARCHIVE: base = "压缩包"; break;
            case FileItem.KIND_IMAGE: base = "图片"; break;
            case FileItem.KIND_VIDEO: base = "视频"; break;
            case FileItem.KIND_AUDIO: base = "音频"; break;
            case FileItem.KIND_APK: base = "安卓安装包"; break;
            case FileItem.KIND_TEXT: base = "文本文档"; break;
            default: base = "文件"; break;
        }
        String name = it.name == null ? "" : it.name;
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) base += "（." + name.substring(dot + 1) + "）";
        if (it.archiveSource != null) base += " · 压缩包内条目";
        return base;
    }

    private String propertyPath(FileItem it) {
        if (it.archiveSource != null) {
            return it.archiveSource + "\n包内路径：" + (it.archiveEntry == null ? (it.path == null ? "" : it.path) : it.archiveEntry);
        }
        if (it.isServerNode) {
            if (it.netProto > 0) {
                NetManager.Server s = NetManager.find(it.serverId);
                return s != null ? NetManager.displayUrl(s) : (it.path == null ? "—" : it.path);
            }
            SmbManager.Server s = SmbManager.find(it.serverId);
            return s != null ? "smb://" + s.host : (it.path == null ? "—" : it.path);
        }
        if (it.isShareNode) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            return "smb://" + (s != null ? s.host : "") + "/" + (it.share == null ? "" : it.share);
        }
        if (it.netProto > 0) {
            NetManager.Server s = NetManager.find(it.serverId);
            if (s != null) {
                String rel = it.path == null ? "" : it.path;
                if (!rel.startsWith("/")) rel = "/" + rel;
                return NetManager.displayUrl(s) + rel;
            }
            return it.path == null ? "—" : it.path;
        }
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            String rel = it.path == null ? "" : it.path;
            if (!rel.startsWith("/")) rel = "/" + rel;
            return "smb://" + (s != null ? s.host : "") + "/" + (it.share == null ? "" : it.share) + rel;
        }
        return it.path == null ? "—" : it.path;
    }

    private static String fullTime(long t) {
        if (t <= 0) return "";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(t));
    }

    /** 当前打开的「属性」直角面板覆盖层（同一时刻只允许一个） */
    private View propsOverlay = null;
    /** 属性面板请求令牌：关闭或重新请求时作废旧的后台解析回调，避免异步结果更改面板高度导致跳动 */
    private int propsToken = 0;

    public void showProperties(final FileItem it) {
        if (it == null) return;
        closeProperties();
        final int token = ++propsToken;
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"文件名", it.name == null ? "—" : it.name});
        rows.add(new String[]{"路径", propertyPath(it)});
        rows.add(new String[]{"类型", propertyKindLabel(it)});
        if (!it.isDir && !it.isServerNode && !it.isShareNode) {
            rows.add(new String[]{"大小", it.size >= 0 ? (Ui.fmtSize(it.size) + "（" + it.size + " 字节）") : "未知"});
        } else {
            rows.add(new String[]{"大小", "—（文件夹）"});
        }
        rows.add(new String[]{"修改时间", it.mtime > 0 ? fullTime(it.mtime) : "未知"});
        rows.add(new String[]{"来源", propertySourceLabel(it)});

        File localFile = null;
        boolean local = !it.isSmb && it.netProto <= 0 && it.archiveSource == null && !it.isServerNode && !it.isShareNode;
        if (local && it.path != null) {
            localFile = new File(it.path);
            if (!needsRootRead(it.path) || localFile.exists()) {
                long created = 0;
                try {
                    if (localFile.exists()) {
                        created = java.nio.file.Files.readAttributes(localFile.toPath(),
                                java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();
                    }
                } catch (Throwable ignored) {
                }
                if (created > 0) rows.add(new String[]{"创建时间", fullTime(created)});
                if (localFile.isDirectory()) {
                    String count = "—";
                    try {
                        File[] cs = localFile.listFiles();
                        if (cs != null) count = cs.length + " 项";
                        else if (needsRootRead(it.path)) count = "受权限限制（可授权 Shizuku 查看）";
                    } catch (Throwable ignored) {
                    }
                    rows.add(new String[]{"子项数量", count});
                }
                String perm;
                if (!localFile.exists()) {
                    perm = "无直接访问权限（受限目录）";
                } else {
                    boolean r = localFile.canRead();
                    boolean w = localFile.canWrite();
                    if (r && w) perm = "可读、可写";
                    else if (r) perm = "只读";
                    else perm = "不可读";
                }
                rows.add(new String[]{"读/写权限", perm});
            } else {
                rows.add(new String[]{"读/写权限", ShizukuShell.isGranted() ? "受限目录（通过 Shizuku 访问）" : "受限目录（需 Root 或 Shizuku 授权）"});
            }
        } else if (it.archiveSource != null) {
            rows.add(new String[]{"读/写权限", "只读（压缩包内条目）"});
        } else {
            rows.add(new String[]{"读/写权限", "由远端服务器控制"});
        }
        String nm = it.name == null ? "" : it.name;
        rows.add(new String[]{"隐藏属性", nm.startsWith(".") ? "是（以 . 开头）" : "否"});

        final String lowName = it.name == null ? "" : it.name.toLowerCase(Locale.ROOT);
        final boolean wantsDetail = !it.isDir && !it.isServerNode && !it.isShareNode
                && (it.kind == FileItem.KIND_VIDEO || it.kind == FileItem.KIND_AUDIO
                || it.kind == FileItem.KIND_IMAGE || it.kind == FileItem.KIND_APK
                || it.kind == FileItem.KIND_TEXT || lowName.endsWith(".pdf"));
        final List<String[]> rowsFinal = rows;
        if (!wantsDetail) {
            showPropertiesPanel(it, rowsFinal, null);
            return;
        }
        // 先解析完格式/编码信息再一次性居中显示，避免面板显示后高度变化造成「先靠下、再被顶上去」的跳动
        MediaProbe.probeAsync(this, it, new MediaProbe.Callback() {
            @Override
            public void onResult(List<String[]> detail) {
                if (token != propsToken || isFinishing() || isDestroyed()) return;
                showPropertiesPanel(it, rowsFinal, detail);
            }
        });
    }

    private void showPropertiesPanel(final FileItem it, List<String[]> rows, List<String[]> detail) {
        if (it == null) return;
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (imm != null && focus != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
                focus.clearFocus();
            }
        } catch (Throwable ignored) {
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        if (rows != null) {
            for (String[] row : rows) Ui.addPropertyRow(box, row[0], row[1], this);
        }
        final String lowName = it.name == null ? "" : it.name.toLowerCase(Locale.ROOT);
        final boolean wantsDetail = !it.isDir && !it.isServerNode && !it.isShareNode
                && (it.kind == FileItem.KIND_VIDEO || it.kind == FileItem.KIND_AUDIO
                || it.kind == FileItem.KIND_IMAGE || it.kind == FileItem.KIND_APK
                || it.kind == FileItem.KIND_TEXT || lowName.endsWith(".pdf"));
        if (wantsDetail) {
            if (detail == null || detail.isEmpty()) {
                TextView none = new TextView(this);
                none.setText("没有解析到更多格式信息（部分封装/远端文件系统解码器不支持）");
                none.setTextSize(10.5f);
                none.setTextColor(Ui.COLOR_SUB);
                none.setPadding(Ui.dp(this, 1), Ui.dp(this, 9), Ui.dp(this, 1), Ui.dp(this, 2));
                box.addView(none);
            } else {
                Ui.addSectionTitle(box, detailSectionName(it), this);
                for (String[] row : detail) Ui.addPropertyRow(box, row[0], row[1], this);
            }
        }
        final FrameLayout overlay = Ui.angularDialog(this, "属性", box, 0.92f, new Runnable() {
            @Override
            public void run() {
                closeProperties();
            }
        });
        propsOverlay = overlay;
        addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private String detailSectionName(FileItem it) {
        switch (it.kind) {
            case FileItem.KIND_VIDEO: return "视频 / 音频编码";
            case FileItem.KIND_AUDIO: return "音频编码";
            case FileItem.KIND_IMAGE: return "图像信息";
            case FileItem.KIND_APK: return "安装包信息";
            default: return it.name != null && it.name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? "文档信息" : "文本信息";
        }
    }

    private void closeProperties() {
        propsToken++;
        if (propsOverlay == null) return;
        try {
            ViewGroup parent = (ViewGroup) propsOverlay.getParent();
            if (parent != null) parent.removeView(propsOverlay);
        } catch (Throwable ignored) {
        }
        propsOverlay = null;
    }

    // ==================== 压缩 / 解压 ====================

    private void compressDialog() {
        final List<FileItem> sel = active.adapter.selectedItems();
        if (sel.isEmpty()) {
            Ui.toast(this, "请先选择要压缩的文件/文件夹");
            return;
        }
        File destDir = null;
        Pane dp = other(active);
        if (dp.loc.type == Location.LOCAL) destDir = new File(dp.loc.path);
        else if (active.loc.type == Location.LOCAL) destDir = new File(active.loc.path);
        if (destDir == null || !destDir.isDirectory()) {
            Ui.toast(this, "需要至少一个窗格位于本地文件夹，压缩包才能保存到本地");
            return;
        }
        String defBase;
        if (sel.size() == 1) {
            String n = sel.get(0).name;
            int dot = n.lastIndexOf('.');
            if (dot > 0 && !sel.get(0).isDir) n = n.substring(0, dot);
            defBase = n;
        } else {
            defBase = "压缩包_" + System.currentTimeMillis() % 100000;
        }
        final File fDestDir = destDir;
        final String[] fmtNames = {"zip", "7z", "tar", "tar.gz"};
        final String[] fmtLabels = {".zip", ".7z", ".tar", ".tar.gz"};
        final String[] splitLabels = {"不分卷", "2 包", "3 包", "4 包", "5 包"};
        final int[] splitPreset = {1, 2, 3, 4, 5};
        final int[] fmtIdx = {0};
        final int[] splitIdx = {0};
        // splitParts：1 = 不分卷；customParts：自定义包数（0 表示沿用上方预设）
        final int[] splitParts = {1};
        final int[] customParts = {0};
        long totalSrcTmp = 0;
        for (FileItem it : sel) {
            try {
                if (it.isDir) totalSrcTmp += ZipUtil.walkSize(new File(it.path));
                else totalSrcTmp += Math.max(0, it.size);
            } catch (Throwable ignored) {
            }
        }
        final long srcTotal = totalSrcTmp;

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));

        final EditText nameEt = addBatchEdit(body, "文件名（不含后缀）", "输入压缩包名称");
        nameEt.setText(defBase);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        body.addView(makeDialogLabel("压缩格式 / 后缀"), lp);
        LinearLayout fmtRow = new LinearLayout(this);
        fmtRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] fmtBtns = new TextView[fmtLabels.length];
        for (int i = 0; i < fmtLabels.length; i++) {
            final int which = i;
            TextView btn = new TextView(this);
            btn.setText(fmtLabels[i]);
            btn.setTextSize(12f);
            btn.setGravity(Gravity.CENTER);
            btn.setSingleLine(true);
            btn.setPadding(Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3), Ui.dp(this, 9));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fmtIdx[0] = which;
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) blp.leftMargin = Ui.dp(this, 4);
            fmtRow.addView(btn, blp);
            fmtBtns[i] = btn;
        }
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(this, 4);
        body.addView(fmtRow, flp);

        final EditText pwdEt = addBatchEdit(body, "压缩密码（可选）", "留空不加密；ZIP / 7Z 使用 AES-256 加密");
        pwdEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 10);
        body.addView(makeDialogLabel("分卷数量（包数，按总大小自动均分）"), slp);
        LinearLayout splitRow = new LinearLayout(this);
        splitRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] splitBtns = new TextView[splitLabels.length];
        for (int i = 0; i < splitLabels.length; i++) {
            final int which = i;
            TextView btn = new TextView(this);
            btn.setText(splitLabels[i]);
            btn.setTextSize(11.5f);
            btn.setGravity(Gravity.CENTER);
            btn.setSingleLine(true);
            btn.setPadding(Ui.dp(this, 1), Ui.dp(this, 9), Ui.dp(this, 1), Ui.dp(this, 9));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    splitIdx[0] = which;
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) blp.leftMargin = Ui.dp(this, 3);
            splitRow.addView(btn, blp);
            splitBtns[i] = btn;
        }
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = Ui.dp(this, 4);
        body.addView(splitRow, srlp);

        final EditText customEt = addBatchEdit(body, "自定义包数（可选，2–99）", "留空用上方选择；不分卷填 1");
        customEt.setInputType(InputType.TYPE_CLASS_NUMBER);

        final TextView preview = subNote("");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 10);
        body.addView(preview, plp);

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < fmtBtns.length; i++) styleCompressOption(fmtBtns[i], i == fmtIdx[0]);
                int effParts = customParts[0] > 0 ? customParts[0] : splitParts[0];
                for (int i = 0; i < splitBtns.length; i++) styleCompressOption(splitBtns[i], customParts[0] == 0 && i == splitIdx[0]);
                boolean canEncrypt = fmtIdx[0] == 0 || fmtIdx[0] == 1;
                pwdEt.setEnabled(canEncrypt);
                pwdEt.setAlpha(canEncrypt ? 1f : 0.45f);
                pwdEt.setHint(canEncrypt ? "留空不加密；ZIP / 7Z 使用 AES-256 加密" : "TAR / TAR.GZ 不支持密码，请选择 ZIP 或 7Z");
                String base = nameEt.getText() == null ? "" : nameEt.getText().toString().trim();
                if (base.isEmpty()) {
                    preview.setText("将创建：请输入文件名");
                } else {
                    String outName = base + fmtLabels[fmtIdx[0]];
                    if (effParts > 1) {
                        String est = "";
                        if (srcTotal > 0) {
                            long per = (srcTotal + effParts - 1) / effParts;
                            est = "，按源大小估算每包约 " + Ui.fmtSize(per);
                        }
                        preview.setText("将创建：" + outName + ".001 ～ ." + String.format(Locale.ROOT, "%03d", effParts) + "（共 " + effParts + " 包，自动均分容量" + est + "）");
                    } else {
                        preview.setText("将创建：" + outName);
                    }
                    if (canEncrypt && pwdEt.getText() != null && pwdEt.getText().length() > 0) {
                        preview.setText(preview.getText() + "\n已设置密码：" + (fmtIdx[0] == 0 ? "ZIP" : "7Z") + " AES-256 加密");
                    } else if (!canEncrypt) {
                        preview.setText(preview.getText() + "\n当前格式不支持密码");
                    }
                }
            }
        };
        nameEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        });
        pwdEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        });
        customEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String t = s == null ? "" : s.toString().trim();
                if (t.isEmpty()) {
                    customParts[0] = 0;
                } else {
                    int v = 0;
                    try { v = Integer.parseInt(t); } catch (Throwable ignored) {}
                    customParts[0] = (v >= 1 && v <= 99) ? v : 0;
                }
                refresh.run();
            }
        });
        for (final TextView btn : fmtBtns) {
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int i = 0; i < fmtBtns.length; i++) {
                        if (fmtBtns[i] == v) {
                            fmtIdx[0] = i;
                            break;
                        }
                    }
                    refresh.run();
                }
            });
        }
        for (final TextView btn : splitBtns) {
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int i = 0; i < splitBtns.length; i++) {
                        if (splitBtns[i] == v) {
                            splitIdx[0] = i;
                            splitParts[0] = splitPreset[i];
                            break;
                        }
                    }
                    if (customEt.getText() != null && customEt.getText().length() > 0) customEt.setText("");
                    refresh.run();
                }
            });
        }
        refresh.run();

        LinearLayout row = modalButtonRow(
                modalButton("取消", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeModalInput();
                    }
                }),
                modalButton("开始压缩", true, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String base = nameEt.getText() == null ? "" : nameEt.getText().toString().trim();
                        if (base.isEmpty()) {
                            Ui.toast(MainActivity.this, "请输入压缩包名称");
                            return;
                        }
                        if (base.contains("/") || base.contains("\\")) {
                            Ui.toast(MainActivity.this, "文件名不能包含 / 或 \\");
                            return;
                        }
                        String low = base.toLowerCase(Locale.ROOT);
                        for (String ex : fmtLabels) {
                            if (low.endsWith(ex)) {
                                base = base.substring(0, base.length() - ex.length());
                                low = base.toLowerCase(Locale.ROOT);
                                break;
                            }
                        }
                        if (base.isEmpty()) {
                            Ui.toast(MainActivity.this, "请输入压缩包名称");
                            return;
                        }
                        final int fi = fmtIdx[0];
                        final String fmt = fmtNames[fi];
                        final String pwd = pwdEt.getText() == null ? "" : pwdEt.getText().toString();
                        if (!pwd.isEmpty() && ("tar".equals(fmt) || "tar.gz".equals(fmt))) {
                            Ui.toast(MainActivity.this, "TAR / TAR.GZ 不支持密码，请选择 ZIP 或 7Z");
                            return;
                        }
                        final File out = new File(fDestDir, base + fmtLabels[fi]);
                        if (compressTargetExists(out)) {
                            Ui.toast(MainActivity.this, "已存在同名压缩包或分卷，请换一个名称");
                            return;
                        }
                        final int fSplitParts;
                        String customTxt = customEt.getText() == null ? "" : customEt.getText().toString().trim();
                        if (!customTxt.isEmpty()) {
                            int cpv = 0;
                            try { cpv = Integer.parseInt(customTxt); } catch (Throwable ignored) {}
                            if (cpv < 1 || cpv > 99) {
                                Ui.toast(MainActivity.this, "分卷包数需为 2–99（不分卷请填 1 或留空）");
                                return;
                            }
                            fSplitParts = cpv;
                        } else {
                            fSplitParts = splitParts[0];
                        }
                        closeModalInput();
                        final String doneMsg = fSplitParts > 1
                                ? "已创建分卷压缩包（共 " + fSplitParts + " 包）: " + out.getAbsolutePath() + ".001 等"
                                : "已创建压缩包: " + out.getAbsolutePath();
                        runTask("正在压缩", true, doneMsg, new Task() {
                            @Override
                            public String run(ZipUtil.Progress p) {
                                try {
                                    boolean hasSmb = false;
                                    for (FileItem it : sel) if (it.isNet()) hasSmb = true;
                                    List<File> sources = new ArrayList<>();
                                    if (hasSmb) {
                                        File tmp = new File(getCacheDir(), "zip_tmp_" + System.currentTimeMillis());
                                        tmp.mkdirs();
                                        for (FileItem it : sel) {
                                            String e = copyToLocal(it, tmp, p);
                                            if (e != null) return e;
                                            sources.add(new File(tmp, it.name));
                                        }
                                    } else {
                                        for (FileItem it : sel) sources.add(new File(it.path));
                                    }
                                    return ZipUtil.compress(sources, out, fmt, pwd, fSplitParts, p);
                                } catch (Throwable t) {
                                    String m = t.getMessage();
                                    return "压缩失败: " + (m == null ? t.getClass().getSimpleName() : m);
                                }
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                active.adapter.clearSelection();
                                reloadPanes();
                            }
                        });
                    }
                }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        body.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, "压缩到 " + destDir.getAbsolutePath(), body, 0.94f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
    }

    private void styleCompressOption(TextView v, boolean selected) {
        if (v == null) return;
        v.setTextColor(selected ? 0xFFFFFFFF : Ui.COLOR_TEXT);
        v.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (selected) {
            v.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, Ui.COLOR_PRIMARY_DARK, 0, this));
        } else {
            v.setBackground(Ui.roundBg(Ui.COLOR_BG, Ui.COLOR_DIVIDER, 0, this));
        }
    }

    private boolean compressTargetExists(File base) {
        if (base == null) return false;
        if (base.exists()) return true;
        File parent = base.getParentFile();
        if (parent == null) return false;
        String prefix = base.getName() + ".";
        File[] fs = parent.listFiles();
        if (fs == null) return false;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(prefix) && allDigitsStr(n.substring(prefix.length()))) return true;
        }
        return false;
    }

    private static boolean allDigitsStr(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        return true;
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        String low = name.toLowerCase(Locale.ROOT);
        // 分卷：xxx.7z.001 / xxx.zip.001 / xxx.rar.001 → xxx
        int dot = low.lastIndexOf('.');
        if (dot > 0 && allDigitsStr(low.substring(dot + 1))) {
            String base = name.substring(0, dot);
            String bl = base.toLowerCase(Locale.ROOT);
            if (bl.endsWith(".7z") || bl.endsWith(".zip") || bl.endsWith(".rar")) return base;
        }
        // 经典 ZIP 分卷 xxx.z01 → xxx
        int zi = low.lastIndexOf(".z");
        if (zi > 0 && low.substring(zi + 2).length() >= 2 && allDigitsStr(low.substring(zi + 2))) {
            return name.substring(0, zi);
        }
        // RAR 分卷 xxx.part01.rar → xxx
        if (low.endsWith(".rar")) {
            int pi = low.lastIndexOf(".part");
            if (pi > 0 && allDigitsStr(low.substring(pi + 5, low.length() - 4))) return name.substring(0, pi);
        }
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    /** 压缩包预览页内解压：支持加密压缩包输入密码重试 */
    private void extractPaneArchiveWithPassword(final Pane p, final File arc, final File dest, final LinkedHashSet<String> only, final String password) {
        runTask("正在解压", true, "已解压到 " + dest.getAbsolutePath(), new Task() {
            @Override
            public String run(ZipUtil.Progress prog) {
                try {
                    if (only == null) return ZipUtil.extract(arc, dest, prog, password);
                    return ZipUtil.extractSelected(arc, dest, only, prog, password);
                } catch (Throwable t) {
                    String m = t.getMessage();
                    return "解压失败: " + (m == null ? t.getClass().getSimpleName() : m);
                }
            }
        }, new Runnable() {
            @Override
            public void run() {
                commitPendingPasswordBook(arc);
                reloadPanes();
            }
        }, new TaskErrorHandler() {
            @Override
            public void onError(final String err) {
                if (ZipUtil.isPasswordError(err)) {
                    askArchivePassword(arc, password == null ? "压缩包已加密，请输入解压密码" : "密码不正确，请重新输入", new OnInput() {
                        @Override
                        public void onInput(String pwd) {
                            if (pwd == null || pwd.isEmpty()) return;
                            extractPaneArchiveWithPassword(p, arc, dest, only, pwd);
                        }
                    });
                } else {
                    showAngularMessage("解压失败", err);
                }
            }
        });
    }

    /** 解压单个文件/压缩包；遇到加密压缩包时弹窗输入密码并自动重试 */
    private void extractItemWithPassword(final Pane p, final FileItem it, final File dest, final String password) {
        final boolean fromSmb = it.isNet();
        runTask("正在解压", true, "已解压到 " + dest.getAbsolutePath(), new Task() {
            @Override
            public String run(ZipUtil.Progress prog) {
                try {
                    File archive;
                    if (fromSmb) {
                        if (it.netProto > 0) archive = downloadNetFileOrThrow(it, prog);
                        else archive = downloadRemoteFile(it, prog);
                        if (archive == null) return "下载压缩包失败";
                        if (password != null && !password.isEmpty()) ZipUtil.rememberPassword(archive, password);
                    } else {
                        archive = new File(it.path);
                    }
                    if (!dest.exists()) dest.mkdirs();
                    String err = ZipUtil.extract(archive, dest, prog, password);
                    if (err == null && fromSmb && archive != null) archive.delete();
                    return err;
                } catch (Throwable t) {
                    return "解压失败: " + t.getMessage();
                }
            }
        }, new Runnable() {
            @Override
            public void run() {
                commitPendingPasswordBook(fromSmb ? null : new File(it.path));
                p.adapter.clearSelection();
                reloadPanes();
            }
        }, new TaskErrorHandler() {
            @Override
            public void onError(final String err) {
                if (ZipUtil.isPasswordError(err)) {
                    File keyArc = fromSmb ? null : new File(it.path);
                    askArchivePassword(keyArc, password == null ? "压缩包已加密，请输入解压密码" : "密码不正确，请重新输入", new OnInput() {
                        @Override
                        public void onInput(String pwd) {
                            if (pwd == null || pwd.isEmpty()) return;
                            extractItemWithPassword(p, it, dest, pwd);
                        }
                    });
                } else {
                    showAngularMessage("解压失败", err);
                }
            }
        });
    }

    /** 压缩包预览时遇到加密文件，提示输入密码后重试（由 Pane 调用） */
    public void promptArchivePassword(final File archive, final String hint, final Runnable retry) {
        askArchivePassword(archive, hint, new OnInput() {
            @Override
            public void onInput(String pwd) {
                if (pwd == null || pwd.isEmpty()) return;
                // 只放入本次会话缓存用于重试，验证成功后才会由 commitPendingPasswordBook 写入密码本
                ZipUtil.rememberPassword(archive, pwd);
                if (retry != null) retry.run();
            }
        });
    }

    private void extractDialog(final Pane p, final FileItem it, final View anchor) {
        final Pane otherP = other(p);
        final List<String> labels = new ArrayList<>();
        final List<File> dests = new ArrayList<>();
        final String base = stripExt(it.name);
        if (otherP.loc.type == Location.LOCAL) {
            File od = new File(otherP.loc.path);
            labels.add("解压到" + (otherP == left ? "左" : "右") + "窗格 " + base + "/（新建）");
            dests.add(new File(od, base));
            labels.add("解压到" + (otherP == left ? "左" : "右") + "窗格当前目录");
            dests.add(od);
        }
        if (p.loc.type == Location.LOCAL) {
            File ad = new File(p.loc.path);
            labels.add("解压到当前窗格 " + base + "/（新建）");
            dests.add(new File(ad, base));
            labels.add("解压到当前窗格当前目录");
            dests.add(ad);
        }
        if (labels.isEmpty()) {
            Ui.toast(this, "请把一个窗格切到本地文件夹，作为解压目标");
            return;
        }
        if (!FileItem.isSupportedArchive(it.name)) {
            Ui.toast(this, "暂不支持该格式解压（支持 zip / 7z / rar / tar / tar.gz / tgz / gz 及分卷压缩包）");
            return;
        }
        Ui.MenuPick pick = new Ui.MenuPick() {
            @Override
            public void onPick(int which) {
                final File dest = dests.get(which);
                extractItemWithPassword(p, it, dest, null);
            }
        };
        if (anchor != null) {
            Ui.showMenu(this, anchor, labels, -1, pick);
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("解压 " + it.name)
                    .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            pick.onPick(which);
                        }
                    })
                    .show();
        }
    }

    // ==================== 书签与开屏路径 ====================

    private Location activeLocation() {
        Pane p = active != null ? active : left;
        return p == null ? null : p.loc;
    }

    private boolean isStartupLocationUsable(Location l) {
        if (l == null) return false;
        try {
            if (l.type == Location.LOCAL) {
                return l.path != null && new File(l.path).exists();
            }
            if (l.type == Location.SMB_ROOT) return true;
            if (l.type == Location.SMB_SERVER) return SmbManager.find(l.serverId) != null;
            if (l.type == Location.SMB_SHARE) {
                if (l.netProto > 0) return NetManager.find(l.serverId) != null;
                return SmbManager.find(l.serverId) != null;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private String bookmarkNameFor(Location l) {
        if (l == null) return "当前位置";
        try {
            if (l.type == Location.SMB_ROOT) return "网络位置";
            if (l.type == Location.SMB_SERVER) {
                SmbManager.Server s = SmbManager.find(l.serverId);
                if (s != null && s.name != null && !s.name.isEmpty()) return s.name;
                return s != null ? "SMB " + s.host : "SMB 服务器";
            }
            if (l.type == Location.SMB_SHARE) {
                String base;
                if (l.netProto > 0) {
                    NetManager.Server s = NetManager.find(l.serverId);
                    if (s != null && s.name != null && !s.name.isEmpty()) base = s.name;
                    else if (s != null) base = s.host;
                    else base = "网络位置";
                } else {
                    SmbManager.Server s = SmbManager.find(l.serverId);
                    if (s != null && s.name != null && !s.name.isEmpty()) base = s.name;
                    else if (s != null) base = s.host;
                    else base = l.share == null || l.share.isEmpty() ? "SMB 服务器" : l.share;
                    if (l.share != null && !l.share.isEmpty() && s != null && s.name != null && !s.name.isEmpty()) {
                        base = s.name + " / " + l.share;
                    }
                }
                String p = Location.norm(l.path);
                if (!"/".equals(p)) {
                    String trimmed = p.endsWith("/") && p.length() > 1 ? p.substring(0, p.length() - 1) : p;
                    int idx = trimmed.lastIndexOf('/');
                    String last = idx >= 0 ? trimmed.substring(idx + 1) : trimmed;
                    if (!last.isEmpty()) base = base + " / " + last;
                }
                return base;
            }
            String p = l.path == null ? "/" : l.path;
            if ("/".equals(p)) return "根目录";
            String basePath = Environment.getExternalStorageDirectory().getAbsolutePath();
            if (basePath != null && basePath.equals(p)) return "内部存储";
            String trimmed = p.endsWith("/") && p.length() > 1 ? p.substring(0, p.length() - 1) : p;
            int idx = trimmed.lastIndexOf('/');
            String last = idx >= 0 ? trimmed.substring(idx + 1) : trimmed;
            return last.isEmpty() ? p : last;
        } catch (Throwable t) {
            return "当前位置";
        }
    }

    private void addCurrentBookmark() {
        Location l = activeLocation();
        if (l == null) {
            Ui.toast(this, "当前没有可记录的位置");
            return;
        }
        List<BookmarkStore.Item> list = BookmarkStore.loadBookmarks(this);
        for (BookmarkStore.Item it : list) {
            if (BookmarkStore.sameLocation(it.location, l)) {
                Ui.toast(this, "该路径已在书签中：" + it.name);
                if (moreOpen) populateMorePanel();
                return;
            }
        }
        BookmarkStore.Item it = new BookmarkStore.Item();
        it.name = bookmarkNameFor(l);
        it.location = BookmarkStore.copy(l);
        list.add(it);
        BookmarkStore.saveBookmarks(this, list);
        Ui.toast(this, "已添加书签：" + it.name);
        if (moreOpen) populateMorePanel();
    }

    private void recordCurrentAsStartup() {
        Location l = activeLocation();
        if (l == null) {
            Ui.toast(this, "当前没有可记录的位置");
            return;
        }
        BookmarkStore.saveStartup(this, BookmarkStore.copy(l));
        Ui.toast(this, "已将当前路径设为开屏路径");
        if (moreOpen) populateMorePanel();
    }

    private void clearStartupPath() {
        BookmarkStore.clearStartup(this);
        Ui.toast(this, "已恢复默认开屏路径");
    }

    private void openBookmarkSub() {
        openRightSub(SUB_BOOKMARK, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillBookmarkPanel(panel);
            }
        });
    }

    private void fillBookmarkPanel(final LinearLayout panel) {
        panel.removeAllViews();
        addSubHeader(panel, "书签文件夹", "点击书签在当前窗格打开", new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 24));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "书签列表");
        List<BookmarkStore.Item> list = BookmarkStore.loadBookmarks(this);
        if (list.isEmpty()) {
            content.addView(subNote("还没有书签。进入想要的文件夹后，在右上角「更多选项」点击「将当前路径新增为书签」，就会出现在这里。"));
        } else {
            for (int i = 0; i < list.size(); i++) {
                final int idx = i;
                final BookmarkStore.Item it = list.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Ui.roundBg(Ui.dark ? 0xFF1E2126 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
                row.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
                LinearLayout textBox = new LinearLayout(this);
                textBox.setOrientation(LinearLayout.VERTICAL);
                TextView nameTv = new TextView(this);
                nameTv.setText(it.name);
                nameTv.setTextSize(13f);
                nameTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                nameTv.setTextColor(Ui.COLOR_TEXT);
                nameTv.setSingleLine(true);
                nameTv.setEllipsize(TextUtils.TruncateAt.END);
                textBox.addView(nameTv);
                TextView pathTv = new TextView(this);
                pathTv.setText(it.location == null ? "" : it.location.title());
                pathTv.setTextSize(10.5f);
                pathTv.setTextColor(Ui.COLOR_SUB);
                pathTv.setSingleLine(true);
                pathTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textBox.addView(pathTv);
                row.addView(textBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView del = new TextView(this);
                del.setText("删除");
                del.setTextSize(11.5f);
                del.setTextColor(Ui.COLOR_PRIMARY);
                del.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
                del.setClickable(true);
                del.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        List<BookmarkStore.Item> curList = BookmarkStore.loadBookmarks(MainActivity.this);
                        if (idx >= 0 && idx < curList.size()) {
                            BookmarkStore.Item removed = curList.remove(idx);
                            BookmarkStore.saveBookmarks(MainActivity.this, curList);
                            Ui.toast(MainActivity.this, "已删除书签：" + removed.name);
                        }
                        fillBookmarkPanel(panel);
                    }
                });
                row.addView(del, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeAllPanelsNow();
                        if (active == null) active = left;
                        exitLibrary();
                        if (active != null && it.location != null) active.setLocation(BookmarkStore.copy(it.location));
                    }
                });
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Ui.dp(this, 5);
                content.addView(row, rlp);
            }
        }
        content.addView(subNote("书签只记录位置，不会移动或复制文件；点击书签会在当前活动窗格打开。"));
    }

    // ==================== 网络位置（SMB / FTP / FTPS / WebDAV）二级面板 ====================

    private void networkMenu(View anchor) {
        openNetworkSub();
    }

    private void openNetworkSub() {
        openRightSub(SUB_NETWORK, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillNetworkSub(panel);
            }
        });
    }

    private void showNetworkSubContent(final LinearLayout panel) {
        addSubHeader(panel, "网络位置", "SMB / FTP / FTPS / WebDAV", new Runnable() {
            @Override
            public void run() {
                hideRightSub();
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 20));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addDrawerSection(content, "SMB 局域网");
        addDrawerItemAngular(content, "扫描局域网设备（SMB 445）", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startLanScanInPanel();
            }
        });
        addDrawerItemAngular(content, "添加 SMB 服务器", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSmbServerForm(null, null);
            }
        });

        addDrawerSection(content, "FTP / FTPS");
        addDrawerItemAngular(content, "添加 FTP 服务器", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNetServerForm(NetManager.PROTO_FTP, null);
            }
        });
        addDrawerItemAngular(content, "添加 FTPS (TLS) 服务器", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNetServerForm(NetManager.PROTO_FTPS, null);
            }
        });

        addDrawerSection(content, "WebDAV");
        addDrawerItemAngular(content, "添加 WebDAV 服务器 (HTTP)", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNetServerForm(NetManager.PROTO_WEBDAV, null);
            }
        });
        addDrawerItemAngular(content, "添加 WebDAV 服务器 (HTTPS)", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNetServerForm(NetManager.PROTO_WEBDAVS, null);
            }
        });

        addDrawerSection(content, "管理");
        addDrawerItemAngular(content, "管理已保存的服务器", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openServerManageSub();
            }
        });
        addDrawerItemAngular(content, "打开网络根目录", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeAllPanelsNow();
                exitLibrary();
                if (active != null) active.setLocation(Location.smbRoot());
            }
        });
        content.addView(subNote("SMB 支持 SMB2/SMB3 局域网扫描；FTP 支持匿名或账号密码；FTPS 为显式 TLS；WebDAV 支持 HTTP 与 HTTPS。"));
    }

    private void fillNetworkSub(final LinearLayout panel) {
        showNetworkSubContent(panel);
    }

    private void manageServers() {
        openServerManageSub();
    }

    private void openServerManageSub() {
        replaceRightSub(SUB_NET_MANAGE, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillServerManageSub(panel);
            }
        });
    }

    private void fillServerManageSub(final LinearLayout panel) {
        panel.removeAllViews();
        addSubHeader(panel, "已保存的服务器", "点击打开；删除用下方入口", new Runnable() {
            @Override
            public void run() {
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 20));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final List<Object> refs = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (SmbManager.Server s : SmbManager.servers()) {
            refs.add(s);
            labels.add(s.label() + "  ·  SMB  ·  " + s.host);
        }
        for (NetManager.Server s : NetManager.servers()) {
            refs.add(s);
            labels.add(s.label() + "  ·  " + NetManager.protoName(s.proto) + "  ·  " + NetManager.hostPort(s));
        }
        if (labels.isEmpty()) {
            content.addView(subNote("还没有保存的网络服务器。返回上一级选择「添加 SMB / FTP / FTPS / WebDAV 服务器」即可添加。"));
            return;
        }
        addDrawerSection(content, "打开服务器");
        for (int i = 0; i < refs.size(); i++) {
            final Object o = refs.get(i);
            addDrawerItemAngular(content, labels.get(i), false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeAllPanelsNow();
                    if (active == null) active = left;
                    if (active == null) return;
                    if (o instanceof SmbManager.Server) {
                        exitLibrary();
                        active.setLocation(Location.smbServer(((SmbManager.Server) o).id));
                    } else {
                        NetManager.Server s = (NetManager.Server) o;
                        exitLibrary();
                        active.setLocation(Location.netShare(s.proto, s.id, "", "/"));
                    }
                }
            });
        }
        addDrawerSection(content, "删除服务器");
        for (int i = 0; i < refs.size(); i++) {
            final Object o = refs.get(i);
            addDrawerItemAngular(content, "删除 · " + labels.get(i), false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (o instanceof SmbManager.Server) SmbManager.remove(MainActivity.this, ((SmbManager.Server) o).id);
                    else NetManager.remove(MainActivity.this, ((NetManager.Server) o).id);
                    Ui.toast(MainActivity.this, "已删除");
                    if (active != null && active.loc != null && active.loc.type >= Location.SMB_ROOT) active.load();
                    replaceRightSub(SUB_NET_MANAGE, new PanelFill() {
                        @Override
                        public void fill(LinearLayout p) {
                            fillServerManageSub(p);
                        }
                    });
                }
            });
        }
    }

    private void addNetServerDialog(final int proto, final String editId) {
        openNetServerForm(proto, editId);
    }

    private void openNetServerForm(final int proto, final String editId) {
        replaceRightSub(SUB_NET_FORM, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillNetServerForm(panel, proto, editId);
            }
        });
    }

    private void fillNetServerForm(final LinearLayout panel, final int proto, final String editId) {
        panel.removeAllViews();
        final NetManager.Server editing = editId == null ? null : NetManager.find(editId);
        addSubHeader(panel, (editing == null ? "添加 " : "编辑 ") + NetManager.protoLongName(proto) + " 服务器",
                "保存后可在「打开网络根目录」中看到", new Runnable() {
                    @Override
                    public void run() {
                        replaceRightSub(SUB_NETWORK, new PanelFill() {
                            @Override
                            public void fill(LinearLayout p) {
                                fillNetworkSub(p);
                            }
                        });
                    }
                });
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 22));
        sv.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final EditText etName = addEdit(box, "名称（可选，如：家里的 NAS）", editing == null ? "" : editing.name, InputType.TYPE_CLASS_TEXT);
        final EditText etHost = addEdit(box, "主机 / IP（如 192.168.1.100）", editing == null ? "" : editing.host, InputType.TYPE_CLASS_TEXT);
        final EditText etPort = addEdit(box, "端口（留空默认 " + NetManager.defaultPort(proto) + "）", editing != null && editing.port > 0 ? String.valueOf(editing.port) : "", InputType.TYPE_CLASS_NUMBER);
        final EditText etPath = addEdit(box, (proto == NetManager.PROTO_WEBDAV || proto == NetManager.PROTO_WEBDAVS)
                ? "起始路径（如 /dav 或 /，可留空）" : "起始目录（如 /public 或 /，可留空）", editing == null ? "" : editing.path, InputType.TYPE_CLASS_TEXT);
        final EditText etUser = addEdit(box, "用户名（可留空=匿名/无认证）", editing == null ? "" : editing.user, InputType.TYPE_CLASS_TEXT);
        final EditText etPass = addEdit(box, "密码 / 应用密码", editing == null ? "" : editing.pass, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (proto == NetManager.PROTO_FTPS) {
            box.addView(subNote("FTPS 使用显式 TLS（AUTH TLS，常见端口 21）；WebDAV HTTPS 使用 TLS 加密。"));
        }

        addPanelButton(box, "保存", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String raw = etHost.getText().toString().trim();
                if (raw.isEmpty()) {
                    Ui.toast(MainActivity.this, "主机/IP 不能为空");
                    return;
                }
                String lower = raw.toLowerCase(Locale.ROOT);
                int schemeIdx = lower.indexOf("://");
                if (schemeIdx >= 0) raw = raw.substring(schemeIdx + 3);
                int slash = raw.indexOf('/');
                if (slash >= 0) raw = raw.substring(0, slash);
                int port = 0;
                String portStr = etPort.getText().toString().trim();
                if (!portStr.isEmpty()) {
                    try {
                        port = Integer.parseInt(portStr);
                    } catch (Exception e) {
                        Ui.toast(MainActivity.this, "端口格式不正确");
                        return;
                    }
                    if (port < 1 || port > 65535) {
                        Ui.toast(MainActivity.this, "端口范围应为 1-65535");
                        return;
                    }
                }
                String host = raw;
                int firstColon = raw.indexOf(':');
                int lastColon = raw.lastIndexOf(':');
                if (firstColon > 0 && firstColon == lastColon) {
                    String h = raw.substring(0, firstColon);
                    String p = raw.substring(firstColon + 1);
                    try {
                        int pv = Integer.parseInt(p);
                        if (pv > 0 && pv <= 65535) {
                            host = h;
                            if (port == 0) port = pv;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                host = host.trim();
                if (host.isEmpty()) {
                    Ui.toast(MainActivity.this, "主机/IP 不能为空");
                    return;
                }
                String path = etPath.getText().toString().trim();
                if (path.isEmpty()) path = "/";
                if (!path.startsWith("/")) path = "/" + path;
                path = Location.norm(path);

                NetManager.Server s = new NetManager.Server();
                s.id = editing == null ? null : editing.id;
                s.name = etName.getText().toString().trim();
                s.proto = proto;
                s.host = host;
                s.port = port;
                s.path = path;
                s.user = etUser.getText().toString().trim();
                s.pass = etPass.getText().toString();
                NetManager.put(MainActivity.this, s);
                Ui.toast(MainActivity.this, "已保存，可在「网络位置」中打开");
                if (active != null && active.loc != null && active.loc.type >= Location.SMB_ROOT) active.load();
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        if (editing != null) {
            addPanelButton(box, "删除该服务器", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    NetManager.remove(MainActivity.this, editing.id);
                    Ui.toast(MainActivity.this, "已删除");
                    if (active != null && active.loc != null && active.loc.type >= Location.SMB_ROOT) active.load();
                    replaceRightSub(SUB_NETWORK, new PanelFill() {
                        @Override
                        public void fill(LinearLayout p) {
                            fillNetworkSub(p);
                        }
                    });
                }
            });
        }
    }

    private void addServerDialog(final String prefillHost, final String editId) {
        openSmbServerForm(prefillHost, editId);
    }

    private void openSmbServerForm(final String prefillHost, final String editId) {
        replaceRightSub(SUB_SMB_FORM, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillSmbServerForm(panel, prefillHost, editId);
            }
        });
    }

    private void fillSmbServerForm(final LinearLayout panel, final String prefillHost, final String editId) {
        panel.removeAllViews();
        final SmbManager.Server editing = editId == null ? null : SmbManager.find(editId);
        addSubHeader(panel, editing == null ? "添加 SMB 服务器" : "编辑 SMB 服务器", "局域网 SMB2 / SMB3 共享", new Runnable() {
            @Override
            public void run() {
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 22));
        sv.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final EditText etName = addEdit(box, "名称（可选，如：书房电脑）", editing == null ? "" : editing.name, InputType.TYPE_CLASS_TEXT);
        final EditText etHost = addEdit(box, "主机 / IP（如 192.168.1.100）", prefillHost != null ? prefillHost : (editing == null ? "" : editing.host), InputType.TYPE_CLASS_TEXT);
        final EditText etShare = addEdit(box, "共享名（可留空，进入后再选共享）", editing == null ? "" : editing.share, InputType.TYPE_CLASS_TEXT);
        final EditText etUser = addEdit(box, "用户名（留空 = 匿名/访客）", editing == null ? "" : editing.user, InputType.TYPE_CLASS_TEXT);
        final EditText etPass = addEdit(box, "密码", editing == null ? "" : editing.pass, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText etDomain = addEdit(box, "域（可选，一般留空）", editing == null ? "" : editing.domain, InputType.TYPE_CLASS_TEXT);

        addPanelButton(box, "保存", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String host = etHost.getText().toString().trim();
                if (host.isEmpty()) {
                    Ui.toast(MainActivity.this, "主机/IP 不能为空");
                    return;
                }
                if (host.startsWith("smb://")) host = host.substring(6);
                while (host.endsWith("/")) host = host.substring(0, host.length() - 1);
                SmbManager.Server s = new SmbManager.Server();
                s.id = editing == null ? null : editing.id;
                s.name = etName.getText().toString().trim();
                s.host = host;
                s.share = etShare.getText().toString().trim();
                s.user = etUser.getText().toString().trim();
                s.pass = etPass.getText().toString();
                s.domain = etDomain.getText().toString().trim();
                SmbManager.put(MainActivity.this, s);
                Ui.toast(MainActivity.this, "已保存，可在「网络根目录」中打开");
                if (active != null && active.loc != null && active.loc.type >= Location.SMB_ROOT) active.load();
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        if (editing != null) {
            addPanelButton(box, "删除该服务器", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    SmbManager.remove(MainActivity.this, editing.id);
                    Ui.toast(MainActivity.this, "已删除");
                    if (active != null && active.loc != null && active.loc.type >= Location.SMB_ROOT) active.load();
                    replaceRightSub(SUB_NETWORK, new PanelFill() {
                        @Override
                        public void fill(LinearLayout p) {
                            fillNetworkSub(p);
                        }
                    });
                }
            });
        }
    }

    private EditText addEdit(LinearLayout box, String hint, String value, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setSingleLine(true);
        et.setTextSize(12.5f);
        et.setTextColor(Ui.COLOR_TEXT);
        et.setHintTextColor(Ui.COLOR_SUB);
        et.setInputType(inputType);
        et.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        et.setBackground(Ui.roundBg(Ui.dark ? 0xFF121418 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        box.addView(et, lp);
        return et;
    }

    private String localIp() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            String fallback = null;
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        String name = ni.getName().toLowerCase(Locale.ROOT);
                        if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en")) return a.getHostAddress();
                        if (fallback == null) fallback = a.getHostAddress();
                    }
                }
            }
            return fallback;
        } catch (Throwable t) {
            return null;
        }
    }

    private void scanLan() {
        startLanScanInPanel();
    }

    /** 局域网扫描：在右侧二级面板内显示进度与结果，不弹居中窗口 */
    private void startLanScanInPanel() {
        final String ip = localIp();
        if (ip == null) {
            Ui.toast(this, "未检测到局域网连接，请先连接 WiFi");
            return;
        }
        final String prefix = ip.substring(0, ip.lastIndexOf('.'));
        final int selfLast = Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1));
        replaceRightSub(SUB_SCAN, new PanelFill() {
            @Override
            public void fill(LinearLayout panel) {
                fillScanProgress(panel, prefix);
            }
        });

        bg.execute(new Runnable() {
            @Override
            public void run() {
                final List<String> open = Collections.synchronizedList(new ArrayList<String>());
                ExecutorService ex = Executors.newFixedThreadPool(32);
                final CountDownLatch latch = new CountDownLatch(254);
                for (int i = 1; i <= 254; i++) {
                    final int last = i;
                    if (last == selfLast) {
                        latch.countDown();
                        continue;
                    }
                    ex.execute(new Runnable() {
                        @Override
                        public void run() {
                            Socket so = null;
                            try {
                                so = new Socket();
                                so.connect(new InetSocketAddress(prefix + "." + last, 445), 350);
                                open.add(prefix + "." + last);
                            } catch (Throwable ignored) {
                            } finally {
                                if (so != null) try {
                                    so.close();
                                } catch (Throwable ignored) {
                                }
                                latch.countDown();
                            }
                        }
                    });
                }
                try {
                    latch.await(30, TimeUnit.SECONDS);
                } catch (Throwable ignored) {
                }
                ex.shutdownNow();
                final List<String> found = new ArrayList<>();
                synchronized (open) {
                    found.addAll(open);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (!rightSubOpen || !SUB_SCAN.equals(rightSubKind) || rightSubPanel == null) return;
                        fillScanResults(rightSubPanel, found);
                    }
                });
            }
        });
    }

    private void fillScanProgress(LinearLayout panel, String prefix) {
        panel.removeAllViews();
        addSubHeader(panel, "扫描局域网", "SMB 445 端口", new Runnable() {
            @Override
            public void run() {
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(Ui.dp(this, 18), Ui.dp(this, 36), Ui.dp(this, 18), Ui.dp(this, 18));
        ProgressBar spin = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        spin.setIndeterminate(true);
        try {
            spin.setIndeterminateTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY));
        } catch (Throwable ignored) {
        }
        content.addView(spin, new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)));
        TextView tv = subNote("正在扫描 " + prefix + ".1 ~ 254 的 445 端口…\n请保持 WiFi 连接，扫描完成后结果会列在这里");
        tv.setGravity(Gravity.CENTER);
        content.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void fillScanResults(final LinearLayout panel, final List<String> found) {
        panel.removeAllViews();
        addSubHeader(panel, "扫描结果", "发现 " + found.size() + " 台设备", new Runnable() {
            @Override
            public void run() {
                replaceRightSub(SUB_NETWORK, new PanelFill() {
                    @Override
                    public void fill(LinearLayout p) {
                        fillNetworkSub(p);
                    }
                });
            }
        });
        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 20));
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (found.isEmpty()) {
            content.addView(subNote("未发现开启 SMB(445) 的设备：确认电脑已开启文件共享、与手机处于同一 WiFi、防火墙放行 445 端口。"));
        } else {
            addDrawerSection(content, "发现 " + found.size() + " 台设备（点击添加）");
            for (int i = 0; i < found.size(); i++) {
                final String host = found.get(i);
                addDrawerItemAngular(content, host + "   (445 开放)", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSmbServerForm(host, null);
                    }
                });
            }
        }
        addPanelButton(content, "重新扫描", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startLanScanInPanel();
            }
        });
    }

    // ==================== 通用输入弹窗 / 任务进度 ====================

    private interface OnInput {
        void onInput(String text);
    }

    private TextView modalButton(String label, boolean primary, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(label);
        v.setTextSize(13f);
        v.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        if (primary) {
            v.setTextColor(0xFFFFFFFF);
            v.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, Ui.COLOR_PRIMARY_DARK, 0, this));
        } else {
            v.setTextColor(Ui.COLOR_TEXT);
            v.setBackground(Ui.roundBg(Ui.COLOR_PANEL_BG, Ui.COLOR_PANEL_STROKE, 0, this));
        }
        v.setOnClickListener(l);
        return v;
    }

    private LinearLayout modalButtonRow(View... buttons) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        for (int i = 0; i < buttons.length; i++) {
            View b = buttons[i];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Ui.dp(this, 8);
            row.addView(b, lp);
        }
        return row;
    }

    /** 统一的无圆角居中弹窗（只能点按钮或按返回键关闭，点外部不会消失） */
    private void showModalOverlay(FrameLayout overlay) {
        if (modalInputOverlay != null) {
            try {
                ViewGroup parent = (ViewGroup) modalInputOverlay.getParent();
                if (parent != null) parent.removeView(modalInputOverlay);
            } catch (Throwable ignored) {
            }
        }
        modalInputOverlay = overlay;
        addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.bringToFront();
    }

    private void closeModalInput() {
        if (modalInputOverlay == null) return;
        try {
            ViewGroup parent = (ViewGroup) modalInputOverlay.getParent();
            if (parent != null) parent.removeView(modalInputOverlay);
        } catch (Throwable ignored) {
        }
        modalInputOverlay = null;
    }

    private void inputDialog(String title, String defValue, final OnInput cb) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        final EditText et = batchEditText("");
        et.setText(defValue == null ? "" : defValue);
        et.setSingleLine(true);
        et.setSelectAllOnFocus(true);
        body.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row = modalButtonRow(
                modalButton("取消", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeModalInput();
                    }
                }),
                modalButton("确定", true, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String val = et.getText().toString();
                        closeModalInput();
                        cb.onInput(val);
                    }
                }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        body.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, title, body, 0.90f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
        et.post(new Runnable() {
            @Override
            public void run() {
                try {
                    et.requestFocus();
                    et.setSelection(et.getText().length());
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 直角提示弹窗 */
    private void showAngularMessage(String title, String message) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        TextView tv = new TextView(this);
        tv.setText(message == null ? "" : message);
        tv.setTextSize(13f);
        tv.setTextColor(Ui.COLOR_TEXT);
        tv.setLineSpacing(Ui.dp(this, 3), 1.05f);
        tv.setTextIsSelectable(true);
        body.addView(tv);
        boolean canCopy = message != null
                && (message.contains("技术详情") || message.length() >= 120);
        List<View> dialogButtons = new ArrayList<>();
        if (canCopy) {
            dialogButtons.add(modalButton("复制详情", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("AG管理器错误信息", message));
                        Ui.toast(MainActivity.this, "错误详情已复制，不含密码");
                    } catch (Throwable t) {
                        Ui.toast(MainActivity.this, "复制失败，可长按文本选择复制");
                    }
                }
            }));
        }
        dialogButtons.add(modalButton("好", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeModalInput();
            }
        }));
        LinearLayout row = modalButtonRow(dialogButtons.toArray(new View[0]));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        body.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, title, body, 0.90f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
    }

    // ==================== 压缩包密码本 ====================

    private static class PwdEntry {
        String name;
        String password;
    }

    private List<PwdEntry> loadPasswordBook() {
        List<PwdEntry> list = new ArrayList<>();
        try {
            String raw = getSharedPreferences(Ui.PREF, 0).getString("archive_password_book", "[]");
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String pw = o.optString("pwd", "");
                if (pw == null || pw.isEmpty()) continue;
                PwdEntry e = new PwdEntry();
                e.name = o.optString("name", "未命名");
                e.password = pw;
                list.add(e);
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    private void savePasswordBook(List<PwdEntry> list) {
        List<PwdEntry> before = loadPasswordBook();
        List<String> afterPwds = new ArrayList<>();
        if (list != null) {
            for (PwdEntry e : list) {
                if (e != null && e.password != null && !e.password.isEmpty()) afterPwds.add(e.password);
            }
        }
        // 被删除或改掉的旧密码立即失效，清理当前会话里为该密码建立的自动解压缓存
        for (PwdEntry old : before) {
            if (old != null && old.password != null && !old.password.isEmpty() && !afterPwds.contains(old.password)) {
                ZipUtil.forgetPassword(old.password);
            }
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            if (list != null) {
                for (PwdEntry e : list) {
                    if (e == null || e.password == null || e.password.isEmpty()) continue;
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("name", e.name == null || e.name.isEmpty() ? "未命名" : e.name);
                    o.put("pwd", e.password);
                    arr.put(o);
                }
            }
            getSharedPreferences(Ui.PREF, 0).edit().putString("archive_password_book", arr.toString()).apply();
        } catch (Throwable ignored) {
        }
        syncPasswordBookToZipUtil();
    }

    private void syncPasswordBookToZipUtil() {
        List<String> pws = new ArrayList<>();
        for (PwdEntry e : loadPasswordBook()) pws.add(e.password);
        ZipUtil.setSavedPasswords(pws);
    }

    private void addPasswordBookEntry(String name, String pwd) {
        if (pwd == null || pwd.isEmpty()) return;
        List<PwdEntry> list = loadPasswordBook();
        String nm = name == null ? "" : name.trim();
        if (nm.isEmpty()) nm = "未命名";
        boolean updated = false;
        for (PwdEntry e : list) {
            if (nm.equals(e.name) || pwd.equals(e.password)) {
                e.name = nm;
                e.password = pwd;
                updated = true;
                break;
            }
        }
        if (!updated) {
            PwdEntry e = new PwdEntry();
            e.name = nm;
            e.password = pwd;
            list.add(0, e);
        }
        savePasswordBook(list);
    }

    private String pendingBookArchive;
    private String pendingBookName;
    private String pendingBookPwd;

    /** 只有密码真正验证成功后，才把弹窗里勾选保存的密码写入密码本 */
    public void commitPendingPasswordBook(File archive) {
        if (pendingBookPwd == null || pendingBookPwd.isEmpty()) return;
        String cur = archive == null ? null : archive.getAbsolutePath();
        if (pendingBookArchive != null && cur != null && !pendingBookArchive.equals(cur)) return;
        String nm = pendingBookName, pw = pendingBookPwd;
        pendingBookArchive = null;
        pendingBookName = null;
        pendingBookPwd = null;
        addPasswordBookEntry(nm, pw);
    }

    private void clearPendingPasswordBook(File archive) {
        String cur = archive == null ? null : archive.getAbsolutePath();
        if (pendingBookArchive == null || cur == null || pendingBookArchive.equals(cur)) {
            pendingBookArchive = null;
            pendingBookName = null;
            pendingBookPwd = null;
        }
    }

    /** 加密压缩包密码输入弹窗：直角、点外部不关闭、可从密码本快速选择并保存新密码 */
    private void askArchivePassword(final File archive, final String hint, final OnInput cb) {
        final String arcName = archive != null ? archive.getName() : "压缩包";
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        TextView tip = new TextView(this);
        tip.setText("文件：" + arcName);
        tip.setTextSize(11.5f);
        tip.setTextColor(Ui.COLOR_SUB);
        tip.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(tip);
        if (hint != null && !hint.isEmpty()) {
            TextView h = new TextView(this);
            h.setText(hint);
            h.setTextSize(12f);
            h.setTextColor(Ui.isDark(this) ? 0xFFFFB74D : 0xFFB45309);
            h.setPadding(0, Ui.dp(this, 4), 0, 0);
            body.addView(h);
        }
        final EditText pwdEt = batchEditText("输入解压密码");
        pwdEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwdEt.setTextSize(13.5f);
        pwdEt.setPadding(Ui.dp(this, 11), Ui.dp(this, 10), Ui.dp(this, 11), Ui.dp(this, 10));
        final TextView arrow = new TextView(this);
        arrow.setText("▼");
        arrow.setTextSize(15f);
        arrow.setTextColor(Ui.COLOR_PRIMARY);
        arrow.setGravity(Gravity.CENTER);
        arrow.setContentDescription("展开密码本");
        arrow.setBackground(Ui.roundBg(Ui.isDark(this) ? 0xFF1A1C20 : 0xFFF3F5F7, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout pwdRow = new LinearLayout(this);
        pwdRow.setOrientation(LinearLayout.HORIZONTAL);
        pwdRow.setGravity(Gravity.CENTER_VERTICAL);
        pwdRow.addView(pwdEt, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
        al.leftMargin = Ui.dp(this, 6);
        pwdRow.addView(arrow, al);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dp(this, 8);
        body.addView(pwdRow, elp);

        final LinearLayout dropdown = new LinearLayout(this);
        dropdown.setOrientation(LinearLayout.VERTICAL);
        dropdown.setVisibility(View.GONE);
        dropdown.setBackground(Ui.roundBg(Ui.isDark(this) ? 0xFF15171A : 0xFFF7F9FB, Ui.COLOR_DIVIDER, 0, this));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 5);
        final List<PwdEntry> entries = loadPasswordBook();

        final EditText noteEt = addBatchEdit(body, "密码本名称（保存时使用）", "例如：某游戏资源包");
        noteEt.setText(arcName);

        final CheckBox saveCb = new CheckBox(this);
        saveCb.setText("保存到密码本（下次自动尝试）");
        saveCb.setTextSize(12f);
        saveCb.setTextColor(Ui.COLOR_TEXT);
        saveCb.setChecked(hint == null || !hint.contains("密码错误"));
        try { saveCb.setButtonTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY)); } catch (Throwable ignored) {}
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(this, 8);
        body.addView(saveCb, clp);

        if (entries.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("密码本为空，可在「更多 → 文件工具 → 密码管理」添加");
            none.setTextSize(11.5f);
            none.setTextColor(Ui.COLOR_SUB);
            none.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
            dropdown.addView(none);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                final PwdEntry pe = entries.get(i);
                TextView row = new TextView(this);
                row.setText(pe.name + "   ·   " + pe.password);
                row.setTextSize(12.5f);
                row.setTextColor(Ui.COLOR_TEXT);
                row.setSingleLine(true);
                row.setEllipsize(TextUtils.TruncateAt.END);
                row.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pwdEt.setText(pe.password);
                        noteEt.setText(pe.name);
                        saveCb.setChecked(false);
                        pwdEt.setSelection(pwdEt.getText().length());
                        dropdown.setVisibility(View.GONE);
                        arrow.setText("▼");
                    }
                });
                dropdown.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (i < entries.size() - 1) {
                    View div = new View(this);
                    div.setBackgroundColor(Ui.COLOR_DIVIDER);
                    dropdown.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f))));
                }
            }
        }
        arrow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = dropdown.getVisibility() != View.VISIBLE;
                dropdown.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▲" : "▼");
            }
        });
        // 下拉列表紧贴密码框下方、名称输入框上方
        int pwdRowIndex = body.indexOfChild(pwdRow);
        body.addView(dropdown, pwdRowIndex + 1, dlp);

        LinearLayout row = modalButtonRow(
                modalButton("取消", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        clearPendingPasswordBook(archive);
                        closeModalInput();
                    }
                }),
                modalButton("确定", true, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String pwd = pwdEt.getText().toString();
                        if (pwd.isEmpty()) {
                            Ui.toast(MainActivity.this, "请输入解压密码");
                            return;
                        }
                        if (saveCb.isChecked()) {
                            pendingBookArchive = archive == null ? null : archive.getAbsolutePath();
                            pendingBookName = noteEt.getText().toString();
                            pendingBookPwd = pwd;
                        } else {
                            clearPendingPasswordBook(archive);
                        }
                        closeModalInput();
                        cb.onInput(pwd);
                    }
                }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        body.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, "压缩包密码", body, 0.94f, new Runnable() {
            @Override
            public void run() {
                clearPendingPasswordBook(archive);
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
        pwdEt.post(new Runnable() {
            @Override
            public void run() {
                try {
                    pwdEt.requestFocus();
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(pwdEt, InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void showPasswordBookDialog() {
        closeModalInput();
        final List<PwdEntry> entries = loadPasswordBook();
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        TextView tip = new TextView(this);
        tip.setText("保存的密码仅存放在本机；输入解压密码时点输入框右侧 ▼ 可直接选择。");
        tip.setTextSize(11.5f);
        tip.setTextColor(Ui.COLOR_SUB);
        tip.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(tip);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView count = new TextView(this);
        count.setText(entries.isEmpty() ? "暂无保存的密码" : "已保存 " + entries.size() + " 条密码");
        count.setTextSize(12f);
        count.setTextColor(Ui.COLOR_SUB);
        topRow.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(modalButton("添加", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeModalInput();
                passwordEntryDialog(-1, "", "");
            }
        }));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 10);
        body.addView(topRow, tlp);

        if (entries.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("还没有保存的密码，点击上方「添加」新建。");
            none.setTextSize(12f);
            none.setTextColor(Ui.COLOR_SUB);
            none.setPadding(0, Ui.dp(this, 14), 0, 0);
            body.addView(none);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                final int idx = i;
                final PwdEntry pe = entries.get(i);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
                card.setBackground(Ui.roundBg(Ui.COLOR_CARD_SOFT, Ui.COLOR_DIVIDER, 0, this));
                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView nm = new TextView(this);
                nm.setText(pe.name);
                nm.setTextSize(13f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setTextColor(Ui.COLOR_TEXT);
                nm.setSingleLine(true);
                nm.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(nm);
                TextView pw = new TextView(this);
                pw.setText(pe.password);
                pw.setTextSize(12f);
                pw.setTextColor(Ui.COLOR_SUB);
                pw.setSingleLine(true);
                pw.setEllipsize(TextUtils.TruncateAt.END);
                pw.setPadding(0, Ui.dp(this, 3), 0, 0);
                info.addView(pw);
                card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dl.leftMargin = Ui.dp(this, 8);
                card.addView(modalButton("删除", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        List<PwdEntry> latest = loadPasswordBook();
                        if (idx >= 0 && idx < latest.size()) latest.remove(idx);
                        savePasswordBook(latest);
                        Ui.toast(MainActivity.this, "已删除密码");
                        showPasswordBookDialog();
                    }
                }), dl);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = Ui.dp(this, 8);
                body.addView(card, clp);
            }
        }
        FrameLayout overlay = Ui.angularDialog(this, "密码管理", body, 0.94f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
    }

    /** 下载列表：历史记录、实时速率、下载时间；已完成但本地文件被删时明确提示 */
    private void showDownloadHistoryDialog() {
        closeModalInput();
        DownloadHistory.init(this);
        final boolean dark = Ui.isDark(this);
        final int warnColor = dark ? 0xFFFFB74D : 0xFFB45309;
        final int failColor = dark ? 0xFFF87171 : 0xFFDC2626;

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));

        final TextView count = new TextView(this);
        count.setTextSize(12f);
        count.setTextColor(Ui.COLOR_SUB);

        final DownloadListAdapter adapter = new DownloadListAdapter(warnColor, failColor);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(modalButton("清空记录", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int n = DownloadHistory.clearFinished(MainActivity.this);
                Ui.toast(MainActivity.this, n > 0 ? "已清空 " + n + " 条记录（不会删除本地文件）" : "没有可清空的已结束记录");
                adapter.reload();
                updateCount(count);
            }
        }));
        body.addView(topRow);

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int listH = (int) (getResources().getDisplayMetrics().heightPixels * 0.52f);
        android.widget.ListView lv = new android.widget.ListView(this);
        lv.setDivider(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setDividerHeight(Ui.dp(this, 8));
        lv.setCacheColorHint(0);
        lv.setAdapter(adapter);
        box.addView(lv, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final TextView empty = new TextView(this);
        empty.setText("暂无下载记录\n下载文件后会在这里显示速率、时间和历史；本地文件被删除后记录仍会保留");
        empty.setTextSize(12f);
        empty.setTextColor(Ui.COLOR_SUB);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(Ui.dp(this, 3), 1f);
        empty.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        android.widget.FrameLayout.LayoutParams elp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        box.addView(empty, elp);
        lv.setEmptyView(empty);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH);
        boxLp.topMargin = Ui.dp(this, 8);
        body.addView(box, boxLp);

        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                adapter.reload();
                updateCount(count);
                if (adapter.hasRunning()) handler.postDelayed(this, 1000L);
            }
        };
        handler.post(tick);

        FrameLayout overlay = Ui.angularDialog(this, "下载列表", body, 0.94f, new Runnable() {
            @Override
            public void run() {
                handler.removeCallbacks(tick);
                closeModalInput();
            }
        }, false);
        showModalOverlay(overlay);
    }

    private void updateCount(TextView count) {
        List<DownloadHistory.Rec> all = DownloadHistory.all(MainActivity.this);
        int running = 0;
        for (DownloadHistory.Rec r : all) if (r.status == DownloadHistory.RUNNING) running++;
        count.setText(all.isEmpty() ? "暂无下载记录"
                : ("共 " + all.size() + " 条" + (running > 0 ? " · 下载中 " + running : "")));
    }

    private class DownloadListAdapter extends android.widget.BaseAdapter {
        private final int warnColor;
        private final int failColor;
        private List<DownloadHistory.Rec> data = new ArrayList<>();

        DownloadListAdapter(int warnColor, int failColor) {
            this.warnColor = warnColor;
            this.failColor = failColor;
            reload();
        }

        void reload() {
            data = DownloadHistory.all(MainActivity.this);
            notifyDataSetChanged();
        }

        boolean hasRunning() {
            for (DownloadHistory.Rec r : data) if (r.status == DownloadHistory.RUNNING) return true;
            return false;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return data.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final DownloadHistory.Rec r = data.get(position);
            Holder h;
            if (convertView == null) {
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 8),
                        Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 8));
                card.setBackground(Ui.roundBg(Ui.COLOR_CARD_SOFT, Ui.COLOR_DIVIDER, 0, MainActivity.this));

                LinearLayout info = new LinearLayout(MainActivity.this);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView name = new TextView(MainActivity.this);
                name.setTextSize(13f);
                name.setTypeface(Typeface.DEFAULT_BOLD);
                name.setTextColor(Ui.COLOR_TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(name);

                TextView line1 = new TextView(MainActivity.this);
                line1.setTextSize(12f);
                line1.setLineSpacing(Ui.dp(MainActivity.this, 2), 1f);
                LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                l1.topMargin = Ui.dp(MainActivity.this, 3);
                info.addView(line1, l1);

                TextView line2 = new TextView(MainActivity.this);
                line2.setTextSize(10.5f);
                line2.setTextColor(Ui.COLOR_SUB);
                line2.setSingleLine(true);
                line2.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                l2.topMargin = Ui.dp(MainActivity.this, 2);
                info.addView(line2, l2);

                card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView del = modalButton("删除记录", false, null);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = Ui.dp(MainActivity.this, 8);
                card.addView(del, dlp);

                h = new Holder();
                h.card = card;
                h.name = name;
                h.line1 = line1;
                h.line2 = line2;
                h.del = del;
                h.normalBtnColor = del.getCurrentTextColor();
                card.setTag(h);
            } else {
                h = (Holder) convertView.getTag();
            }

            h.name.setText(r.name);
            bindStatus(r, h.line1);
            bindTimePath(r, h.line2);

            if (r.status == DownloadHistory.RUNNING) {
                h.del.setVisibility(View.VISIBLE);
                h.del.setText("取消下载");
                h.del.setTextColor(failColor);
                h.del.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("取消下载？")
                                .setMessage("将停止当前正在下载的文件，并清空等待中的下载队列；未完成的临时文件会被清理，已下载完成的文件不受影响。")
                                .setNegativeButton("继续下载", null)
                                .setPositiveButton("取消下载", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                        requestCancelBackgroundDownload();
                                    }
                                })
                                .show();
                    }
                });
            } else {
                h.del.setVisibility(View.VISIBLE);
                h.del.setText("删除记录");
                h.del.setTextColor(h.normalBtnColor);
                h.del.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        DownloadHistory.remove(MainActivity.this, r.id);
                        Ui.toast(MainActivity.this, "已删除该记录（本地文件不受影响）");
                        reload();
                    }
                });
            }

            h.card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (r.status == DownloadHistory.COMPLETED && !DownloadHistory.isLocalDeleted(r)) {
                        closeModalInput();
                        DownloadUtil.openSavedFile(MainActivity.this, new File(r.path));
                    } else if (DownloadHistory.isLocalDeleted(r)) {
                        Ui.toast(MainActivity.this, "该文件已从本地删除");
                    } else if (r.status == DownloadHistory.FAILED && r.error != null && !r.error.isEmpty()) {
                        Ui.toast(MainActivity.this, r.error);
                    }
                }
            });

            h.card.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return h.card;
        }

        private void bindStatus(DownloadHistory.Rec r, TextView tv) {
            String speed = DownloadHistory.fmtSpeed(r.speed);
            String avg = DownloadHistory.fmtSpeed(r.avgSpeed);
            if (r.status == DownloadHistory.RUNNING) {
                int pct = r.total > 0 ? (int) Math.min(100, r.done * 100 / r.total) : -1;
                StringBuilder sb = new StringBuilder("下载中 ");
                if (pct >= 0) sb.append(pct).append("% · ");
                if (!speed.isEmpty()) sb.append(speed).append(" · ");
                sb.append(Ui.fmtSize(r.done));
                if (r.total > 0) sb.append(" / ").append(Ui.fmtSize(r.total));
                tv.setText(sb.toString());
                tv.setTextColor(Ui.COLOR_PRIMARY);
                tv.setMaxLines(2);
            } else if (r.status == DownloadHistory.COMPLETED) {
                boolean deleted = DownloadHistory.isLocalDeleted(r);
                StringBuilder sb = new StringBuilder();
                if (deleted) sb.append("本地文件已被删除");
                else sb.append("已完成");
                if (r.total > 0) sb.append(" · ").append(Ui.fmtSize(r.total));
                if (!avg.isEmpty()) sb.append(" · 均速 ").append(avg);
                tv.setText(sb.toString());
                tv.setTextColor(deleted ? warnColor : Ui.COLOR_TEXT);
                tv.setMaxLines(2);
            } else if (r.status == DownloadHistory.FAILED) {
                String e = r.error == null || r.error.isEmpty() ? "下载失败" : r.error;
                tv.setText("下载失败：" + e);
                tv.setTextColor(failColor);
                tv.setMaxLines(3);
            } else {
                String extra = r.done > 0 ? "（已下载 " + Ui.fmtSize(r.done) + "）" : "";
                tv.setText("已取消" + extra);
                tv.setTextColor(Ui.COLOR_SUB);
                tv.setMaxLines(2);
            }
        }

        private void bindTimePath(DownloadHistory.Rec r, TextView tv) {
            long ts = r.end > 0 ? r.end : r.start;
            String time = Ui.fmtTime(ts);
            String prefix;
            if (r.status == DownloadHistory.RUNNING) prefix = "开始 ";
            else if (r.status == DownloadHistory.COMPLETED) prefix = "完成于 ";
            else if (r.status == DownloadHistory.CANCELED) prefix = "取消于 ";
            else prefix = "结束于 ";
            String text = prefix + time;
            if (r.source != null && !r.source.isEmpty()) text += " · " + r.source;
            if (r.path != null && !r.path.isEmpty()) text += "    " + r.path;
            tv.setText(text);
        }

        class Holder {
            LinearLayout card;
            TextView name;
            TextView line1;
            TextView line2;
            TextView del;
            int normalBtnColor;
        }
    }

    private void passwordEntryDialog(final int editIndex, String defName, String defPwd) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 4));
        final EditText nameEt = addBatchEdit(body, "密码名称", "例如：游戏资源包");
        nameEt.setText(defName == null ? "" : defName);
        final EditText pwdEt = addBatchEdit(body, "密码内容", "输入要保存的密码");
        pwdEt.setText(defPwd == null ? "" : defPwd);
        LinearLayout row = modalButtonRow(
                modalButton("取消", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeModalInput();
                        showPasswordBookDialog();
                    }
                }),
                modalButton("保存", true, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String pwd = pwdEt.getText().toString();
                        String nm = nameEt.getText().toString().trim();
                        if (pwd.isEmpty()) {
                            Ui.toast(MainActivity.this, "密码不能为空");
                            return;
                        }
                        if (nm.isEmpty()) nm = "未命名";
                        List<PwdEntry> list = loadPasswordBook();
                        if (editIndex >= 0 && editIndex < list.size()) {
                            list.get(editIndex).name = nm;
                            list.get(editIndex).password = pwd;
                        } else {
                            PwdEntry e = new PwdEntry();
                            e.name = nm;
                            e.password = pwd;
                            list.add(0, e);
                        }
                        savePasswordBook(list);
                        closeModalInput();
                        showPasswordBookDialog();
                    }
                }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        body.addView(row, rlp);
        FrameLayout overlay = Ui.angularDialog(this, editIndex >= 0 ? "编辑密码" : "新增密码", body, 0.90f, new Runnable() {
            @Override
            public void run() {
                closeModalInput();
                showPasswordBookDialog();
            }
        }, false);
        showModalOverlay(overlay);
    }

    private interface Task {
        String run(ZipUtil.Progress prog);
    }

    private interface TaskErrorHandler {
        void onError(String err);
    }

    private void runTask(String title, boolean determinate, final String doneMsg, final Task task, final Runnable onSuccess) {
        runTask(title, determinate, doneMsg, task, onSuccess, null);
    }

    private void removeTaskOverlay() {
        if (taskOverlay == null) return;
        try {
            ViewGroup parent = (ViewGroup) taskOverlay.getParent();
            if (parent != null) parent.removeView(taskOverlay);
        } catch (Throwable ignored) {
        }
        taskOverlay = null;
    }

    private void runTask(String title, boolean determinate, final String doneMsg, final Task task, final Runnable onSuccess, final TaskErrorHandler errHandler) {
        removeTaskOverlay();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 4));
        final TextView msg = new TextView(this);
        msg.setText("准备中…");
        msg.setTextSize(13f);
        msg.setTextColor(Ui.COLOR_TEXT);
        box.addView(msg);
        final TextView percent = new TextView(this);
        percent.setText(determinate ? "0%" : "");
        percent.setTextSize(12f);
        percent.setTextColor(Ui.COLOR_PRIMARY);
        percent.setGravity(Gravity.END);
        percent.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 8);
        box.addView(percent, plp);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(!determinate);
        if (determinate) bar.setProgress(0);
        try { bar.setProgressTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY)); } catch (Throwable ignored) {}
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 10));
        blp.topMargin = Ui.dp(this, 4);
        box.addView(bar, blp);

        taskCancelled = false;
        final Runnable cancelAction = new Runnable() {
            @Override
            public void run() {
                taskCancelled = true;
                msg.setText("正在取消…");
            }
        };
        LinearLayout btnRow = modalButtonRow(modalButton("取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelAction.run();
            }
        }));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 14);
        box.addView(btnRow, rlp);
        FrameLayout overlay = Ui.angularDialog(this, title, box, 0.90f, new Runnable() {
            @Override
            public void run() {
                cancelAction.run();
            }
        }, false);
        taskOverlay = overlay;
        addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.bringToFront();

        final boolean[] cancelledShown = {false};
        final Runnable cancelWatch = new Runnable() {
            @Override
            public void run() {
                if (taskCancelled && !cancelledShown[0] && !isFinishing()) {
                    cancelledShown[0] = true;
                    msg.setText("正在取消…");
                }
                ui.postDelayed(this, 250);
            }
        };
        ui.postDelayed(cancelWatch, 250);
        final long[] lastPost = {0};
        final long[] lastSpeedTime = {0};
        final long[] lastSpeedDone = {-1};
        final float[] speedEma = {0f};
        final ZipUtil.Progress prog = new ZipUtil.Progress() {
            @Override
            public void onProgress(final String message, final long done, final long total) {
                // 协作式取消：传输循环每次回调进度时若已点取消，直接中断后台任务
                if (taskCancelled) throw new java.util.concurrent.CancellationException("已取消");
                long now = System.currentTimeMillis();
                if (done >= 0 && lastSpeedTime[0] > 0 && now > lastSpeedTime[0] && done >= lastSpeedDone[0]) {
                    double inst = (done - lastSpeedDone[0]) * 1000.0 / (now - lastSpeedTime[0]);
                    if (inst >= 0 && inst < 200L * 1024 * 1024) {
                        speedEma[0] = speedEma[0] <= 0f ? (float) inst
                                : (float) (speedEma[0] * 0.7 + inst * 0.3);
                    }
                }
                if (done >= 0) {
                    lastSpeedDone[0] = done;
                    lastSpeedTime[0] = now;
                }
                boolean force = done <= 0 || total <= 0 || done >= total;
                if (!force && now - lastPost[0] < 60) return;
                lastPost[0] = now;
                final int pct = total > 0 ? (int) Math.max(0, Math.min(1000, done * 1000 / total)) : -1;
                final String speedText = DownloadHistory.fmtSpeed(speedEma[0]);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        // 已点取消/关闭：不再用进度文本覆盖「正在取消…」，等后台线程退出后关闭弹窗
                        if (taskCancelled) return;
                        if (message != null && !message.isEmpty()) msg.setText(message);
                        if (pct >= 0) {
                            bar.setIndeterminate(false);
                            bar.setProgress(pct);
                        }
                        StringBuilder sb = new StringBuilder();
                        if (pct >= 0) sb.append(pct / 10).append("%");
                        if (!speedText.isEmpty()) {
                            if (sb.length() > 0) sb.append("   ·   ");
                            sb.append(speedText);
                        }
                        if (sb.length() > 0) percent.setText(sb.toString());
                    }
                });
            }
        };
        bg.execute(new Runnable() {
            @Override
            public void run() {
                String res;
                try {
                    res = task.run(prog);
                } catch (Throwable t) {
                    res = "出错: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                }
                final String fres = res;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        ui.removeCallbacks(cancelWatch);
                        removeTaskOverlay();
                        if (taskCancelled || "已取消".equals(fres)) {
                            Ui.toast(MainActivity.this, "已取消");
                            refreshBottomBar();
                            // 刷新窗格，让已复制完成的部分文件立即显示（未完成的半成品已在复制方法里删除）
                            reloadPanes();
                            return;
                        }
                        if (fres != null) {
                            if (errHandler != null) {
                                try {
                                    errHandler.onError(fres);
                                } catch (Throwable ignored) {
                                    showAngularMessage("操作失败", fres);
                                }
                            } else {
                                showAngularMessage("操作失败", fres);
                            }
                        } else {
                            if (doneMsg != null) Ui.toast(MainActivity.this, doneMsg);
                            if (onSuccess != null) {
                                try {
                                    onSuccess.run();
                                } catch (Throwable ignored) {
                                }
                            }
                            refreshBottomBar();
                        }
                    }
                });
            }
        });
    }

    private void reloadPanes() {
        if (left != null) left.load();
        if (right != null) right.load();
    }

    /** 后台重建某个 SMB 服务器的连接上下文（连接卡死或加载超时后调用，下次访问使用全新连接） */
    public void resetSmbContextLater(final String serverId) {
        if (serverId == null) return;
        try {
            bg.execute(new Runnable() {
                @Override
                public void run() {
                    try { SmbManager.resetContext(serverId); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ==================== 文件操作实现（后台线程调用） ====================

    private static File ensureDir(File d) {
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 打开 FTP / FTPS / WebDAV 文件：媒体走本地 HTTP 代理在线预览；文档用内置查看器；APK 等保存到公共下载目录再安装/打开 */
    private void openNetFile(final Pane p, final FileItem it) {
        if (it == null || it.isDir) return;
        if (it.kind == FileItem.KIND_IMAGE || Pane.isImageName(it.name)) {
            openImageViewer(p, it);
            return;
        }
        if (it.kind == FileItem.KIND_VIDEO || isSmbVideoName(it.name)) {
            openVideoPlayer(p, it);
            return;
        }
        if (it.kind == FileItem.KIND_AUDIO || isAudioName(it.name)) {
            openAudioPlayer(p, it);
            return;
        }
        if (isBuiltInPreviewName(it.name)) {
            taskResultFile = null;
            runTask("正在加载预览 " + it.name, true, "预览已就绪", new Task() {
                @Override
                public String run(ZipUtil.Progress prog) {
                    try {
                        taskResultFile = downloadNetFileOrThrow(it, prog);
                        return null;
                    } catch (Throwable t) {
                        taskResultFile = null;
                        String m = t.getMessage();
                        if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
                        return "加载失败：" + m;
                    }
                }
            }, new Runnable() {
                @Override
                public void run() {
                    if (taskResultFile == null) return;
                    if (openBuiltInFile(taskResultFile, it.name)) return;
                    openLocalFile(taskResultFile);
                }
            });
            return;
        }
        downloadAndOpenPublic(it);
    }

    private InputStream openRemoteStream(FileItem it, long offset) throws Exception {
        if (it.netProto > 0) {
            NetManager.Server s = NetManager.find(it.serverId);
            if (s == null) throw new IOException("找不到服务器配置，请重新添加");
            return NetManager.openStream(s, it.path, offset);
        }
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            if (s == null) throw new IOException("找不到 SMB 服务器配置");
            if (offset <= 0) return SmbManager.file(s, it.share, it.path).getInputStream();
            SmbRandomAccessFile raf = new SmbRandomAccessFile(SmbManager.file(s, it.share, it.path), "r");
            raf.seek(offset);
            final SmbRandomAccessFile finalRaf = raf;
            return new InputStream() {
                @Override
                public int read() throws IOException {
                    try { return finalRaf.read(); } catch (Throwable t) { throw new IOException(t.getMessage()); }
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    try { return finalRaf.read(b, off, len); } catch (Throwable t) { throw new IOException(t.getMessage()); }
                }

                @Override
                public void close() {
                    try { finalRaf.close(); } catch (Throwable ignored) {}
                }
            };
        }
        throw new IOException("不是网络文件");
    }

    /** 把网络文件下载到系统「下载/AG管理器」，返回最终文件；失败抛异常，取消时抛「已取消」 */
    private File downloadPublicFileOrThrow(final FileItem it, ZipUtil.Progress p) throws Exception {
        if (it == null) throw new IOException("文件为空");
        if (it.isDir) throw new IOException("只能下载文件");
        File dir = DownloadUtil.downloadDir(this);
        if (!dir.exists()) dir.mkdirs();
        if (!dir.canWrite()) throw new IOException("无法写入下载目录：" + dir.getAbsolutePath());
        File out = DownloadUtil.uniqueFile(dir, it.name);
        File tmp = new File(dir, out.getName() + ".part");
        long total = it.size;
        try {
            boolean webdav = it.netProto == NetManager.PROTO_WEBDAV || it.netProto == NetManager.PROTO_WEBDAVS;
            if (webdav && total > 0) {
                downloadWebDavChunked(it, tmp, total, p);
            } else {
                long done = 0, last = 0;
                try (InputStream in = openRemoteStream(it, 0); OutputStream os = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        if (taskCancelled) throw new IOException("已取消");
                        os.write(buf, 0, r);
                        done += r;
                        if (p != null && System.currentTimeMillis() - last > 100) {
                            last = System.currentTimeMillis();
                            p.onProgress("正在下载 " + it.name + "  " + Ui.fmtSize(done) + (total > 0 ? " / " + Ui.fmtSize(total) : ""), done, total);
                        }
                    }
                    os.flush();
                }
                if (total > 0 && done != total) {
                    throw new IOException("下载数据不完整（" + done + " / " + total + " 字节），请重试");
                }
            }
        } catch (Throwable t) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            if (taskCancelled) throw new IOException("已取消");
            if (t instanceof Exception) throw (Exception) t;
            String m = t.getMessage();
            throw new IOException(m == null || m.isEmpty() ? t.getClass().getSimpleName() : m);
        }
        if (taskCancelled) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            throw new IOException("已取消");
        }
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) {
            try (InputStream in = new FileInputStream(tmp); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            } finally {
                try { tmp.delete(); } catch (Throwable ignored) {}
            }
        }
        if (out.length() != total && total > 0) {
            try { out.delete(); } catch (Throwable ignored) {}
            throw new IOException("保存后文件大小不一致，已删除，请重试");
        }
        DownloadUtil.scanFile(this, out);
        return out;
    }

    /** WebDAV 大文件分块校验下载：每块 1MB，长度不足自动重试，避免单条长连接中途丢字节导致 APK 损坏 */
    private void downloadWebDavChunked(final FileItem it, File tmp, long total, ZipUtil.Progress p) throws Exception {
        NetManager.Server s = NetManager.find(it.serverId);
        if (s == null) throw new IOException("找不到服务器配置，请重新添加");
        final int CHUNK = 1024 * 1024;
        byte[] chunk = new byte[CHUNK];
        long offset = 0, last = 0;
        try (OutputStream os = new FileOutputStream(tmp)) {
            while (offset < total) {
                if (taskCancelled) throw new IOException("已取消");
                int need = (int) Math.min(CHUNK, total - offset);
                boolean ok = false;
                Exception lastErr = null;
                for (int attempt = 0; attempt < 6 && !ok; attempt++) {
                    if (taskCancelled) throw new IOException("已取消");
                    try (InputStream in = NetManager.openStream(s, it.path, offset, offset + need - 1)) {
                        int got = 0;
                        while (got < need) {
                            int r = in.read(chunk, got, need - got);
                            if (r < 0) break;
                            got += r;
                            if (taskCancelled) throw new IOException("已取消");
                            if (p != null && System.currentTimeMillis() - last > 100) {
                                last = System.currentTimeMillis();
                                p.onProgress("正在下载 " + it.name + "  " + Ui.fmtSize(offset + got) + " / " + Ui.fmtSize(total), offset + got, total);
                            }
                        }
                        if (got == need) {
                            os.write(chunk, 0, need);
                            offset += need;
                            ok = true;
                        } else {
                            lastErr = new IOException("分块数据不完整（" + got + " / " + need + " 字节）");
                        }
                    } catch (Throwable t) {
                        if (taskCancelled) throw new IOException("已取消");
                        if (t instanceof IOException) lastErr = (IOException) t;
                        else lastErr = new IOException(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    }
                }
                if (!ok) {
                    throw new IOException("下载数据校验失败，已重试 6 次" + (lastErr == null ? "" : "：" + lastErr.getMessage()));
                }
            }
            os.flush();
        }
        if (offset != total) throw new IOException("下载数据不完整（" + offset + " / " + total + " 字节）");
    }

    /** 点击网络 APK/无法预览的文件：下载到公共下载目录，完成后直接拉起安装器或打开方式选择 */
    private void downloadAndOpenPublic(final FileItem it) {
        final FileItem item = it;
        taskResultFile = null;
        runTask("正在下载 " + item.name, true, "已下载到 Download/AG管理器", new Task() {
            @Override
            public String run(ZipUtil.Progress prog) {
                long startMs = System.currentTimeMillis();
                try {
                    taskResultFile = downloadPublicFileOrThrow(item, prog);
                    if (taskResultFile != null) {
                        long len = taskResultFile.length();
                        long ms = System.currentTimeMillis() - startMs;
                        float avg = ms > 0 ? len * 1000f / ms : 0f;
                        DownloadHistory.recordFinished(MainActivity.this, item.name,
                                taskResultFile.getAbsolutePath(), len,
                                DownloadHistory.COMPLETED, null, startMs, avg);
                    }
                    return null;
                } catch (Throwable t) {
                    taskResultFile = null;
                    String m = t.getMessage();
                    if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
                    boolean canceled = taskCancelled || "已取消".equals(m);
                    DownloadHistory.recordFinished(MainActivity.this, item.name, "", 0,
                            canceled ? DownloadHistory.CANCELED : DownloadHistory.FAILED,
                            canceled ? null : m, startMs, 0f);
                    return "下载失败：" + m;
                }
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (taskResultFile != null) DownloadUtil.openSavedFile(MainActivity.this, taskResultFile);
            }
        });
    }

    /** 勾选文件后右下角 ⋮ → 下载：转入前台服务后台队列下载，通知栏显示进度 */
    private void downloadSelectedToPublic(final List<FileItem> files) {
        if (files == null || files.isEmpty()) return;
        final List<FileItem> list = new ArrayList<>(files);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingBgDownload = new ArrayList<>(list);
            new AlertDialog.Builder(this)
                    .setTitle("允许发送通知")
                    .setMessage("后台下载大文件时会在通知栏显示实时进度、取消按钮和完成提示。\n\n允许「AG管理器」发送通知；即使不授权仍可后台下载，但通知栏不会显示进度。")
                    .setPositiveButton("授权并开始下载", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 4);
                        }
                    })
                    .setNegativeButton("不授权，直接下载", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            pendingBgDownload = null;
                            startBackgroundDownload(list);
                        }
                    })
                    .setOnCancelListener(new DialogInterface.OnCancelListener() {
                        @Override
                        public void onCancel(DialogInterface d) {
                            pendingBgDownload = null;
                        }
                    })
                    .show();
            return;
        }
        startBackgroundDownload(list);
    }

    private void startBackgroundDownload(final List<FileItem> list) {
        if (list == null || list.isEmpty()) return;
        try {
            DownloadService.enqueue(this, list);
            Ui.toast(this, "已转入后台下载（" + list.size() + " 个文件），可在通知栏查看进度");
        } catch (Throwable t) {
            String m = t.getMessage();
            Ui.toast(this, "无法启动后台下载" + (m == null || m.isEmpty() ? "" : "：" + m));
        }
    }

    /** 下载列表中取消：通知后台下载服务停止当前任务并清空队列，临时文件由服务清理 */
    private void requestCancelBackgroundDownload() {
        try {
            Intent ci = new Intent(this, DownloadService.class);
            ci.setAction(DownloadService.ACTION_CANCEL);
            startService(ci);
            Ui.toast(this, "正在取消后台下载…");
        } catch (Throwable t) {
            String m = t.getMessage();
            Ui.toast(this, "无法停止下载服务" + (m == null || m.isEmpty() ? "" : "：" + m));
        }
    }

    private void showDownloadFinishedDialog(File dir, List<File> saved) {
        if (saved == null || saved.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        sb.append("已保存 ").append(saved.size()).append(" 个文件到：\n").append(dir.getAbsolutePath()).append("\n\n");
        int maxShow = Math.min(saved.size(), 12);
        for (int i = 0; i < maxShow; i++) {
            sb.append(saved.get(i).getName()).append('\n');
        }
        if (saved.size() > maxShow) sb.append("…还有 ").append(saved.size() - maxShow).append(" 个文件\n");
        sb.append("\n在系统「文件管理 → 下载 → AG管理器」里也能看到。");
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("下载完成")
                .setMessage(sb.toString())
                .setNegativeButton("好", null);
        if (saved.size() == 1 && saved.get(0).getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
            final File apk = saved.get(0);
            b.setPositiveButton("安装", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    DownloadUtil.installApk(MainActivity.this, apk);
                }
            });
        }
        b.show();
    }

    private File downloadNetFileOrThrow(final FileItem it, ZipUtil.Progress p) throws Exception {
        NetManager.Server s = NetManager.find(it.serverId);
        if (s == null) throw new IOException("找不到服务器配置，请重新添加");
        File dir = ensureDir(new File(getCacheDir(), "netview/" + s.id));
        String safe = it.name == null ? "net_file" : it.name.replace('/', '_').replace('\\', '_').replace('\0', '_');
        File out = new File(dir, safe);
        try {
            NetManager.download(s, it.path, out, p);
            return out;
        } catch (Exception e) {
            try { out.delete(); } catch (Throwable ignored) {}
            throw e;
        }
    }

    private File downloadRemoteFile(FileItem it, ZipUtil.Progress p) {
        SmbManager.Server s = SmbManager.find(it.serverId);
        if (s == null) return null;
        File dir = ensureDir(new File(getCacheDir(), "remote"));
        String name = it.name.replace('/', '_').replace('\\', '_');
        File out = new File(dir, name);
        long total = it.size;
        long done = 0;
        long last = 0;
        try (InputStream in = SmbManager.file(s, it.share, it.path).getInputStream();
             OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                if (taskCancelled) {
                    os.close();
                    out.delete();
                    return null;
                }
                os.write(buf, 0, r);
                done += r;
                if (p != null && System.currentTimeMillis() - last > 100) {
                    last = System.currentTimeMillis();
                    p.onProgress("下载 " + it.name + "  " + Ui.fmtSize(done) + " / " + Ui.fmtSize(total), done, total);
                }
            }
            return out;
        } catch (Throwable t) {
            out.delete();
            return null;
        }
    }

    /** 复制一个条目到本地目录，返回 null 成功 */
    private String copyToLocal(final FileItem it, File destDir, ZipUtil.Progress p) {
        if (it.netProto > 0) {
            NetManager.Server s = NetManager.find(it.serverId);
            if (s == null) return "找不到服务器配置";
            File out = new File(destDir, it.name);
            if (it.isDir) {
                if (!out.exists() && !out.mkdirs()) return "无法创建目录: " + out;
                try {
                    List<FileItem> children = NetManager.list(s, it.path);
                    for (FileItem c : children) {
                        if (taskCancelled) return "已取消";
                        String e = copyToLocal(c, out, p);
                        if (e != null) return e;
                    }
                } catch (Exception e) {
                    return "读取远程目录失败: " + it.name + " - " + e.getMessage();
                }
                return null;
            }
            try {
                NetManager.download(s, it.path, out, p);
                return null;
            } catch (Exception e) {
                out.delete();
                return "复制失败: " + it.name + " - " + e.getMessage();
            }
        }
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            if (s == null) return "找不到 SMB 服务器配置";
            File out = new File(destDir, it.name);
            if (it.isDir) {
                if (!out.exists() && !out.mkdirs()) return "无法创建目录: " + out;
                try {
                    List<FileItem> children = SmbManager.list(s, it.share, it.path);
                    for (FileItem c : children) {
                        if (taskCancelled) return "已取消";
                        String e = copyToLocal(c, out, p);
                        if (e != null) return e;
                    }
                } catch (Exception e) {
                    return "读取远程目录失败: " + it.name + " - " + e.getMessage();
                }
                return null;
            }
            long last = 0;
            long done = 0;
            try (InputStream in = SmbManager.file(s, it.share, it.path).getInputStream();
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) {
                    if (taskCancelled) throw new IOException("已取消");
                    os.write(buf, 0, r);
                    done += r;
                    if (p != null && System.currentTimeMillis() - last > 100) {
                        last = System.currentTimeMillis();
                        p.onProgress("正在复制 " + it.name + "  " + Ui.fmtSize(done), done, it.size);
                    }
                }
                if (taskCancelled) throw new IOException("已取消");
                return null;
            } catch (Exception e) {
                out.delete();
                if (taskCancelled || "已取消".equals(e.getMessage())) return "已取消";
                return "复制失败: " + it.name + " - " + e.getMessage();
            }
        } else {
            return copyLocalToLocal(new File(it.path), new File(destDir, it.name), p);
        }
    }

    private String copyLocalToLocal(File src, File dst, ZipUtil.Progress p) {
        try {
            String sp = src.getCanonicalPath();
            String dp = dst.getCanonicalPath();
            if (sp.equals(dp)) return "源和目标是同一位置: " + src.getName();
            if (src.isDirectory() && dp.startsWith(sp + File.separator)) {
                return "不能把文件夹复制/移动进它自己的子目录: " + src.getName();
            }
        } catch (IOException ignored) {
        }
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) return "无法创建目录: " + dst;
            File[] cs = src.listFiles();
            if (cs != null) {
                for (File c : cs) {
                    if (taskCancelled) return "已取消";
                    String e = copyLocalToLocal(c, new File(dst, c.getName()), p);
                    if (e != null) return e;
                }
            }
            return null;
        }
        try {
            if (src.getCanonicalPath().equals(dst.getCanonicalPath())) return "源文件和目标文件相同: " + src.getName();
        } catch (IOException ignored) {
        }
        if (dst.exists()) dst.delete();
        File parent = dst.getParentFile();
        if (parent != null) parent.mkdirs();
        long last = 0;
        long done = 0;
        try (InputStream in = new FileInputStream(src); OutputStream os = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                if (taskCancelled) throw new IOException("已取消");
                os.write(buf, 0, r);
                done += r;
                if (p != null && System.currentTimeMillis() - last > 120) {
                    last = System.currentTimeMillis();
                    p.onProgress("正在复制 " + src.getName(), done, src.length());
                }
            }
            if (taskCancelled) throw new IOException("已取消");
            dst.setLastModified(src.lastModified());
            return null;
        } catch (Exception e) {
            if (taskCancelled || "已取消".equals(e.getMessage())) {
                try { dst.delete(); } catch (Throwable ignored) {}
                return "已取消";
            }
            return "复制失败: " + src.getName() + " - " + e.getMessage();
        }
    }

    /** 复制一个条目到 SMB 目录；destRelDir 以 / 开头结尾 */
    private String copyToSmb(final FileItem it, SmbManager.Server ds, String dshare, String destRelDir, ZipUtil.Progress p) {
        if (it.netProto > 0) return "暂不支持把 FTP/WebDAV 文件直接复制到 SMB，请先复制到本地";
        String dir = Location.norm(destRelDir);
        String targetRelEarly = dir + it.name + (it.isDir ? "/" : "");
        if (it.path != null && it.path.equals(targetRelEarly)) {
            return "源和目标是同一位置: " + it.name;
        }
        if (it.isSmb && it.isDir && targetRelEarly.startsWith(Location.norm(it.path))) {
            return "不能把文件夹复制/移动进它自己的子目录: " + it.name;
        }
        if (it.isSmb) {
            SmbManager.Server ss = SmbManager.find(it.serverId);
            if (ss == null) return "找不到源 SMB 服务器配置";
            String targetRel = dir + it.name + (it.isDir ? "/" : "");
            try {
                if (it.isDir) {
                    SmbFile d = SmbManager.dir(ds, dshare, targetRel);
                    if (!d.exists()) d.mkdirs();
                    for (FileItem c : SmbManager.list(ss, it.share, it.path)) {
                        if (taskCancelled) return "已取消";
                        String e = copyToSmb(c, ds, dshare, targetRel, p);
                        if (e != null) return e;
                    }
                    return null;
                }
                return streamToSmb(SmbManager.file(ss, it.share, it.path).getInputStream(), SmbManager.file(ds, dshare, targetRel), it.name, it.size, p);
            } catch (Exception e) {
                return "复制失败: " + it.name + " - " + e.getMessage();
            }
        } else {
            return copyLocalToSmb(new File(it.path), ds, dshare, dir, p);
        }
    }

    /** 把本地文件/文件夹上传到 FTP / FTPS / WebDAV 目标目录 */
    private String copyLocalToNet(File src, NetManager.Server ds, String destDirRel, ZipUtil.Progress p) {
        try {
            NetManager.uploadTree(ds, src, destDirRel, p);
            return null;
        } catch (Exception e) {
            return "上传失败: " + src.getName() + " - " + e.getMessage();
        }
    }

    private String copyLocalToSmb(File src, SmbManager.Server ds, String dshare, String destDirRel, ZipUtil.Progress p) {
        String targetRel = destDirRel + src.getName() + (src.isDirectory() ? "/" : "");
        try {
            if (src.isDirectory()) {
                SmbFile d = SmbManager.dir(ds, dshare, targetRel);
                if (!d.exists()) d.mkdirs();
                File[] cs = src.listFiles();
                if (cs != null) {
                    for (File c : cs) {
                        if (taskCancelled) return "已取消";
                        String e = copyLocalToSmb(c, ds, dshare, targetRel, p);
                        if (e != null) return e;
                    }
                }
                return null;
            }
            return streamToSmb(new FileInputStream(src), SmbManager.file(ds, dshare, targetRel), src.getName(), src.length(), p);
        } catch (Exception e) {
            return "复制失败: " + src.getName() + " - " + e.getMessage();
        }
    }

    private String streamToSmb(InputStream in, SmbFile dst, String name, long total, ZipUtil.Progress p) {
        long last = 0, done = 0;
        OutputStream os = null;
        boolean cancelled = false;
        try {
            os = dst.getOutputStream();
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                if (taskCancelled) throw new IOException("已取消");
                os.write(buf, 0, r);
                done += r;
                if (p != null && System.currentTimeMillis() - last > 100) {
                    last = System.currentTimeMillis();
                    p.onProgress("正在复制 " + name + "  " + Ui.fmtSize(done), done, total);
                }
            }
            if (taskCancelled) throw new IOException("已取消");
            os.flush();
            return null;
        } catch (Exception e) {
            if (taskCancelled || "已取消".equals(e.getMessage()) || e instanceof java.util.concurrent.CancellationException) {
                cancelled = true;
                return "已取消";
            }
            return "写入远程失败: " + name + " - " + e.getMessage();
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (os != null) os.close();
            } catch (Throwable ignored) {
            }
            // 取消时删除没复制完的目标文件，避免在 SMB 目录留下损坏的半成品
            if (cancelled) {
                try {
                    dst.delete();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private String deleteItem(FileItem it, ZipUtil.Progress p) {
        if (it != null && it.isServerNode) {
            // 已保存的服务器根节点：只移除本机连接配置和连接缓存，不联网、不删除服务器上的任何文件
            if (it.netProto > 0) {
                NetManager.remove(getApplicationContext(), it.serverId);
                return null;
            }
            SmbManager.remove(getApplicationContext(), it.serverId);
            return null;
        }
        if (it != null && it.isShareNode) {
            return "共享「" + (it.share == null ? "" : it.share)
                    + "」是服务器上的共享入口，不能整体删除。请进入共享后选择具体文件，"
                    + "或在左上角「☰ → 网络位置 → 删除服务器」移除本机保存的连接。";
        }
        if (it.netProto > 0) {
            NetManager.Server s = NetManager.find(it.serverId);
            if (s == null) return "找不到服务器配置（该连接可能已被移除）";
            try {
                NetManager.delete(s, it.path, it.isDir);
                return null;
            } catch (Exception e) {
                return NetErrorText.forDelete(it, NetManager.hostPort(s), s.user,
                        NetManager.protoLongName(s.proto), e, appVersionName());
            }
        }
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            if (s == null) return "找不到 SMB 服务器配置（该连接可能已被移除）";
            try {
                if (it.isDir) {
                    for (FileItem c : SmbManager.list(s, it.share, it.path)) {
                        String e = deleteItem(c, p);
                        if (e != null) return e;
                    }
                    SmbManager.dir(s, it.share, it.path).delete();
                } else {
                    SmbManager.file(s, it.share, it.path).delete();
                }
                return null;
            } catch (Exception e) {
                return NetErrorText.forDelete(it, s.host, s.user, "SMB", e, appVersionName());
            }
        } else {
            File f = new File(it.path);
            if (RootShell.isGranted() && (!f.exists() || !f.canRead())) {
                String re = RootShell.deletePath(it.path);
                if (re == null) return null;
                String le = deleteLocal(f);
                return le == null ? null : re;
            }
            String e = deleteLocal(f);
            if (e != null && RootShell.isGranted()) {
                String re = RootShell.deletePath(it.path);
                if (re == null) return null;
            }
            if ((e != null || needsRootRead(it.path)) && ShizukuShell.isGranted()) {
                String se = ShizukuShell.deletePath(it.path);
                if (se == null) return null;
                return e == null ? se : e;
            }
            return e;
        }
    }

    private String deleteLocal(File f) {
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) {
                for (File c : cs) {
                    String e = deleteLocal(c);
                    if (e != null) return e;
                }
            }
        }
        if (!f.delete()) return "删除失败: " + f.getName();
        return null;
    }

    private String renameItem(FileItem it, String newName) {
        if (it.netProto > 0) {
            NetManager.Server s = NetManager.find(it.serverId);
            if (s == null) return "找不到服务器配置";
            try {
                String parent;
                if (it.isDir) {
                    String p = it.path.substring(0, it.path.length() - 1);
                    int i = p.lastIndexOf('/');
                    parent = i <= 0 ? "/" : p.substring(0, i + 1);
                } else {
                    int i = it.path.lastIndexOf('/');
                    parent = i <= 0 ? "/" : it.path.substring(0, i + 1);
                }
                try {
                    for (FileItem x : NetManager.list(s, parent)) {
                        if (x.name != null && x.name.equals(newName)) return "已存在同名项目";
                    }
                } catch (Throwable ignored) {
                }
                String dst = parent + newName + (it.isDir ? "/" : "");
                NetManager.rename(s, it.path, dst, it.isDir);
                return null;
            } catch (Exception e) {
                return "重命名失败: " + e.getMessage();
            }
        }
        if (it.isSmb) {
            SmbManager.Server s = SmbManager.find(it.serverId);
            if (s == null) return "找不到 SMB 服务器配置";
            try {
                String parent;
                if (it.isDir) {
                    String p = it.path.substring(0, it.path.length() - 1);
                    int i = p.lastIndexOf('/');
                    parent = i <= 0 ? "/" : p.substring(0, i + 1);
                    SmbFile src = SmbManager.dir(s, it.share, it.path);
                    SmbFile dst = SmbManager.dir(s, it.share, parent + newName + "/");
                    if (dst.exists()) return "已存在同名项目";
                    src.renameTo(dst);
                } else {
                    int i = it.path.lastIndexOf('/');
                    parent = i <= 0 ? "/" : it.path.substring(0, i + 1);
                    SmbFile src = SmbManager.file(s, it.share, it.path);
                    SmbFile dst = SmbManager.file(s, it.share, parent + newName);
                    if (dst.exists()) return "已存在同名项目";
                    src.renameTo(dst);
                }
                return null;
            } catch (Exception e) {
                return "重命名失败: " + e.getMessage();
            }
        } else {
            File src = new File(it.path);
            File dst = new File(src.getParentFile(), newName);
            if (RootShell.isGranted() && (!src.exists() || !src.canRead() || !src.getParentFile().canRead())) {
                return RootShell.renamePath(it.path, dst.getAbsolutePath());
            }
            if (ShizukuShell.isGranted() && (needsRootRead(it.path) || !src.getParentFile().canWrite())) {
                return ShizukuShell.renamePath(it.path, dst.getAbsolutePath());
            }
            if (dst.exists()) return "已存在同名项目";
            if (!src.renameTo(dst)) {
                if (RootShell.isGranted()) return RootShell.renamePath(it.path, dst.getAbsolutePath());
                if (ShizukuShell.isGranted()) return ShizukuShell.renamePath(it.path, dst.getAbsolutePath());
                return "重命名失败";
            }
            return null;
        }
    }

    // ==================== 居中直角搜索弹窗 + AI 本地查询 + 搜索结果窗格 ====================

    private static class SearchForm {
        EditText ai, kw, exts, exclude, minMb, maxMb, dateFrom, dateTo;
        TextView aiHint;
        CheckBox recursive, hidden;
        TextView[] typeChips;
        int typeMask = TYPE_ALL;
        Runnable refreshTypes;
    }

    private EditText makeSearchEdit(String hint, String value, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setSingleLine(true);
        e.setTextSize(12.5f);
        e.setTextColor(Ui.COLOR_TEXT);
        e.setHintTextColor(Ui.COLOR_SUB);
        e.setInputType(inputType);
        e.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        e.setBackground(Ui.roundBg(Ui.dark ? 0xFF121418 : 0xFFFFFFFF, Ui.COLOR_DIVIDER, 0, this));
        return e;
    }

    private TextView makeSearchChip(String label, View.OnClickListener click) {
        TextView c = new TextView(this);
        c.setText(label);
        c.setTextSize(11.5f);
        c.setGravity(Gravity.CENTER);
        c.setSingleLine(true);
        c.setPadding(Ui.dp(this, 4), Ui.dp(this, 7), Ui.dp(this, 4), Ui.dp(this, 7));
        c.setOnClickListener(click);
        styleSearchChip(c, false);
        return c;
    }

    private void styleSearchChip(TextView c, boolean sel) {
        if (c == null) return;
        c.setTextColor(sel ? Ui.COLOR_PRIMARY : Ui.COLOR_TEXT);
        c.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        c.setBackground(Ui.roundBg(sel ? Ui.COLOR_SELECT : Ui.COLOR_PANEL_BG,
                sel ? Ui.COLOR_PRIMARY : Ui.COLOR_DIVIDER, 0, this));
    }

    private TextView makeSearchBtn(String label, boolean primary, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(12.5f);
        b.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        if (primary) {
            b.setTextColor(0xFFFFFFFF);
            b.setBackground(Ui.roundBg(Ui.COLOR_PRIMARY, Ui.COLOR_PRIMARY, 0, this));
        } else {
            b.setTextColor(Ui.COLOR_TEXT);
            b.setBackground(Ui.roundBg(Ui.COLOR_PANEL_BG, Ui.COLOR_PANEL_STROKE, 0, this));
        }
        b.setOnClickListener(click);
        return b;
    }

    private TextView makeSearchLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.COLOR_SUB);
        t.setPadding(Ui.dp(this, 1), Ui.dp(this, 5), Ui.dp(this, 1), Ui.dp(this, 1));
        return t;
    }

    private void addSearchEdgeLabel(LinearLayout parent, String text) {
        Ui.addSectionTitle(parent, text, this);
    }

    /** 点击右上角放大镜：简洁居中直角弹窗（关键词 + 类型单选 + 递归/隐藏文件） */
    private void openSearchModal() {
        final Pane pane = active;
        if (pane == null || pane.loc == null) return;
        if (pane.inArchive()) {
            Ui.toast(this, "请先退出压缩包预览再搜索");
            return;
        }
        if (pane.loc.type == Location.SMB_ROOT) {
            Ui.toast(this, "请先进入具体文件夹或网络共享后再搜索");
            return;
        }
        if (searchModalOverlay != null) return;
        if (propsOverlay != null) closeProperties();
        hideAllPanels();
        final Location root = copyLocation(pane.loc);
        final SearchSpec prev = lastSearchSpec;
        final SearchForm form = new SearchForm();
        form.typeMask = prev != null ? prev.typeMask : TYPE_ALL;

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, Ui.dp(this, 4));

        View topStripe = new View(this);
        topStripe.setBackgroundColor(Ui.COLOR_PRIMARY);
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3));
        tslp.bottomMargin = Ui.dp(this, 6);
        body.addView(topStripe, tslp);

        TextView scope = new TextView(this);
        scope.setText("搜索范围：" + root.title() + (root.type == Location.LOCAL ? "（当前窗格目录）" : "（当前共享）"));
        scope.setTextSize(10.5f);
        scope.setTextColor(Ui.COLOR_SUB);
        scope.setSingleLine(true);
        scope.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        body.addView(scope);

        addSearchEdgeLabel(body, "搜索关键词（文件名包含，可留空按类型搜索）");
        form.kw = makeSearchEdit("输入文件名关键词", prev != null ? prev.keyword : lastSearchQuery, InputType.TYPE_CLASS_TEXT);
        body.addView(form.kw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addSearchEdgeLabel(body, "文件类型（单选）");
        final String[] typeLabels = {"全部", "图片", "视频", "音频", "文档", "压缩包", "安装包", "文件夹"};
        final int[] typeBits = {0, TYPE_IMAGE, TYPE_VIDEO, TYPE_AUDIO, TYPE_DOC, TYPE_ARCHIVE, TYPE_APK, TYPE_FOLDER};
        form.typeChips = new TextView[typeLabels.length];
        form.refreshTypes = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < form.typeChips.length; i++) {
                    boolean sel = (i == 0) ? form.typeMask == TYPE_ALL : form.typeMask == typeBits[i];
                    styleSearchChip(form.typeChips[i], sel);
                }
            }
        };
        LinearLayout typeRow = null;
        for (int i = 0; i < typeLabels.length; i++) {
            if (i % 4 == 0) {
                typeRow = new LinearLayout(this);
                typeRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                trlp.topMargin = Ui.dp(this, 4);
                body.addView(typeRow, trlp);
            }
            final int idx = i;
            TextView chip = makeSearchChip(typeLabels[i], new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    form.typeMask = idx == 0 ? TYPE_ALL : typeBits[idx];
                    form.refreshTypes.run();
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            typeRow.addView(chip, clp);
            form.typeChips[i] = chip;
        }
        boolean prevValid = form.typeMask == TYPE_ALL;
        for (int b : typeBits) if (b != 0 && form.typeMask == b) prevValid = true;
        if (!prevValid) form.typeMask = TYPE_ALL;
        form.refreshTypes.run();

        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.HORIZONTAL);
        opts.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(this, 10);
        form.recursive = new CheckBox(this);
        form.recursive.setText("递归搜索子文件夹");
        form.recursive.setTextSize(11.5f);
        form.recursive.setTextColor(Ui.COLOR_TEXT);
        form.recursive.setChecked(prev == null || prev.recursive);
        try { form.recursive.setButtonTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY)); } catch (Throwable ignored) {}
        opts.addView(form.recursive, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        form.hidden = new CheckBox(this);
        form.hidden.setText("包含隐藏文件");
        form.hidden.setTextSize(11.5f);
        form.hidden.setTextColor(Ui.COLOR_TEXT);
        form.hidden.setChecked(prev != null ? prev.includeHidden : Ui.showHiddenFiles);
        try { form.hidden.setButtonTintList(ColorStateList.valueOf(Ui.COLOR_PRIMARY)); } catch (Throwable ignored) {}
        opts.addView(form.hidden, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(opts, olp);

        // 高级搜索（默认收起，点击底部按钮展开：后缀 / 排除 / 大小 / 时间）
        final LinearLayout advBox = new LinearLayout(this);
        advBox.setOrientation(LinearLayout.VERTICAL);
        advBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advLp.topMargin = Ui.dp(this, 6);

        advBox.addView(makeSearchLabel("自定义后缀（逗号分隔，如 psd,ai,log；填了以后只搜这些后缀）"));
        form.exts = makeSearchEdit("例如：psd,ai,log（留空不限）", prev != null ? prev.customExts : "", InputType.TYPE_CLASS_TEXT);
        advBox.addView(form.exts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        advBox.addView(makeSearchLabel("排除关键词或后缀（逗号分隔，如 cache,tmp,.log）"));
        form.exclude = makeSearchEdit("例如：cache,tmp,.log", prev != null ? prev.exclude : "", InputType.TYPE_CLASS_TEXT);
        advBox.addView(form.exclude, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        advBox.addView(makeSearchLabel("文件大小（MB，可只填一个；留空不限）"));
        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        form.minMb = makeSearchEdit("最小 MB", prev != null && prev.minSize >= 0 ? trimNum(prev.minSize / 1048576.0) : "", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.maxMb = makeSearchEdit("最大 MB", prev != null && prev.maxSize >= 0 ? trimNum(prev.maxSize / 1048576.0) : "", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sl.rightMargin = Ui.dp(this, 4);
        sizeRow.addView(form.minMb, sl);
        LinearLayout.LayoutParams sr = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sr.leftMargin = Ui.dp(this, 4);
        sizeRow.addView(form.maxMb, sr);
        advBox.addView(sizeRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout sizeQuick = new LinearLayout(this);
        sizeQuick.setOrientation(LinearLayout.HORIZONTAL);
        final String[][] sizePresets = {{"不限", "", ""}, {"小于 10M", "", "10"}, {"10–100M", "10", "100"}, {"大于 100M", "100", ""}};
        for (final String[] sp : sizePresets) {
            TextView chip = makeSearchChip(sp[0], new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    form.minMb.setText(sp[1]);
                    form.maxMb.setText(sp[2]);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), 0);
            sizeQuick.addView(chip, clp);
        }
        advBox.addView(sizeQuick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        advBox.addView(makeSearchLabel("修改时间范围（格式 yyyy-MM-dd；留空不限）"));
        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setOrientation(LinearLayout.HORIZONTAL);
        form.dateFrom = makeSearchEdit("起始，如 2025-01-01", prev != null && prev.minTime > 0 ? Ui.fmtDate(prev.minTime) : "", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        form.dateTo = makeSearchEdit("结束，如 2025-12-31", prev != null && prev.maxTime > 0 ? Ui.fmtDate(prev.maxTime) : "", InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dl.rightMargin = Ui.dp(this, 4);
        dateRow.addView(form.dateFrom, dl);
        LinearLayout.LayoutParams dr = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dr.leftMargin = Ui.dp(this, 4);
        dateRow.addView(form.dateTo, dr);
        advBox.addView(dateRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout dateQuick = new LinearLayout(this);
        dateQuick.setOrientation(LinearLayout.HORIZONTAL);
        final String[] datePresets = {"不限", "今天", "近7天", "近30天", "今年"};
        for (final String dp : datePresets) {
            TextView chip = makeSearchChip(dp, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LocalDate today = LocalDate.now();
                    if ("不限".equals(dp)) {
                        form.dateFrom.setText("");
                        form.dateTo.setText("");
                    } else if ("今天".equals(dp)) {
                        form.dateFrom.setText(today.toString());
                        form.dateTo.setText(today.toString());
                    } else if ("近7天".equals(dp)) {
                        form.dateFrom.setText(today.minusDays(6).toString());
                        form.dateTo.setText(today.toString());
                    } else if ("近30天".equals(dp)) {
                        form.dateFrom.setText(today.minusDays(29).toString());
                        form.dateTo.setText(today.toString());
                    } else if ("今年".equals(dp)) {
                        form.dateFrom.setText(LocalDate.of(today.getYear(), 1, 1).toString());
                        form.dateTo.setText(today.toString());
                    }
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(Ui.dp(this, 1), Ui.dp(this, 4), Ui.dp(this, 1), 0);
            dateQuick.addView(chip, clp);
        }
        advBox.addView(dateQuick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final String advClosedText = "高级搜索（大小 / 后缀 / 排除 / 时间）";
        final TextView advToggle = makeSearchBtn(advClosedText, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = advBox.getVisibility() != View.VISIBLE;
                advBox.setVisibility(show ? View.VISIBLE : View.GONE);
                ((TextView) v).setText(show ? "收起高级搜索" : advClosedText);
            }
        });
        LinearLayout.LayoutParams advToggleLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advToggleLp.topMargin = Ui.dp(this, 8);
        body.addView(advToggle, advToggleLp);
        body.addView(advBox, advLp);
        boolean prevAdv = prev != null && ((prev.customExts != null && !prev.customExts.trim().isEmpty())
                || (prev.exclude != null && !prev.exclude.trim().isEmpty())
                || prev.minSize >= 0 || prev.maxSize >= 0 || prev.minTime > 0 || prev.maxTime > 0);
        if (prevAdv) {
            advBox.setVisibility(View.VISIBLE);
            advToggle.setText("收起高级搜索");
        }

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = Ui.dp(this, 10);
        TextView resetBtn = makeSearchBtn("重置", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                form.kw.setText("");
                form.typeMask = TYPE_ALL;
                form.refreshTypes.run();
                form.recursive.setChecked(true);
                form.hidden.setChecked(Ui.showHiddenFiles);
                if (form.exts != null) form.exts.setText("");
                if (form.exclude != null) form.exclude.setText("");
                if (form.minMb != null) form.minMb.setText("");
                if (form.maxMb != null) form.maxMb.setText("");
                if (form.dateFrom != null) form.dateFrom.setText("");
                if (form.dateTo != null) form.dateTo.setText("");
                advBox.setVisibility(View.GONE);
                advToggle.setText(advClosedText);
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.rightMargin = Ui.dp(this, 5);
        btnRow.addView(resetBtn, rlp);
        TextView okBtn = makeSearchBtn("确定搜索", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SearchSpec spec = collectSpecFromForm(form, root);
                if (spec == null) return;
                lastSearchSpec = spec;
                lastSearchQuery = spec.keyword;
                closeSearchModal();
                startPaneSearch(pane, spec);
            }
        });
        LinearLayout.LayoutParams olp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f);
        olp2.leftMargin = Ui.dp(this, 5);
        btnRow.addView(okBtn, olp2);
        body.addView(btnRow, brlp);

        searchModalOverlay = Ui.angularDialog(this, "搜索", body, 0.92f, new Runnable() {
            @Override
            public void run() {
                closeSearchModal();
            }
        });
        addContentView(searchModalOverlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void closeSearchModal() {
        if (searchModalOverlay == null) return;
        try {
            ViewGroup parent = (ViewGroup) searchModalOverlay.getParent();
            if (parent != null) parent.removeView(searchModalOverlay);
        } catch (Throwable ignored) {
        }
        searchModalOverlay = null;
        searchAiHintView = null;
    }

    private SearchSpec collectSpecFromForm(SearchForm form, Location root) {
        SearchSpec spec = new SearchSpec();
        spec.rootLoc = copyLocation(root);
        spec.keyword = form.kw.getText() == null ? "" : form.kw.getText().toString().trim();
        spec.typeMask = form.typeMask == 0 ? TYPE_ALL : form.typeMask;
        spec.recursive = form.recursive.isChecked();
        spec.includeHidden = form.hidden.isChecked();
        spec.customExts = form.exts.getText() == null ? "" : form.exts.getText().toString().trim();
        spec.exclude = form.exclude.getText() == null ? "" : form.exclude.getText().toString().trim();
        String s;
        s = form.minMb.getText() == null ? "" : form.minMb.getText().toString().trim();
        if (!s.isEmpty()) {
            try {
                double d = Double.parseDouble(s);
                if (d < 0) throw new NumberFormatException();
                spec.minSize = Math.round(d * 1048576.0);
            } catch (Throwable t) {
                Ui.toast(this, "最小大小格式不正确，请填数字（单位 MB）");
                return null;
            }
        }
        s = form.maxMb.getText() == null ? "" : form.maxMb.getText().toString().trim();
        if (!s.isEmpty()) {
            try {
                double d = Double.parseDouble(s);
                if (d < 0) throw new NumberFormatException();
                spec.maxSize = Math.round(d * 1048576.0);
            } catch (Throwable t) {
                Ui.toast(this, "最大大小格式不正确，请填数字（单位 MB）");
                return null;
            }
        }
        if (spec.minSize >= 0 && spec.maxSize >= 0 && spec.minSize > spec.maxSize) {
            Ui.toast(this, "最小大小不能大于最大大小");
            return null;
        }
        s = form.dateFrom.getText() == null ? "" : form.dateFrom.getText().toString().trim();
        if (!s.isEmpty()) {
            try {
                spec.minTime = parseSearchDateBound(s, false);
            } catch (Throwable t) {
                Ui.toast(this, "起始日期格式应为 yyyy-MM-dd");
                return null;
            }
        }
        s = form.dateTo.getText() == null ? "" : form.dateTo.getText().toString().trim();
        if (!s.isEmpty()) {
            try {
                spec.maxTime = parseSearchDateBound(s, true);
            } catch (Throwable t) {
                Ui.toast(this, "结束日期格式应为 yyyy-MM-dd");
                return null;
            }
        }
        if (spec.minTime > 0 && spec.maxTime > 0 && spec.minTime > spec.maxTime) {
            Ui.toast(this, "起始日期不能晚于结束日期");
            return null;
        }
        boolean hasFilter = !spec.keyword.isEmpty()
                || spec.typeMask != TYPE_ALL
                || !spec.customExts.isEmpty()
                || !spec.exclude.isEmpty()
                || spec.minSize >= 0 || spec.maxSize >= 0
                || spec.minTime > 0 || spec.maxTime > 0;
        if (!hasFilter) {
            Ui.toast(this, "请输入关键词、选择文件类型，或展开高级搜索设置条件");
            return null;
        }
        return spec;
    }

    private static String trimNum(double v) {
        long l = Math.round(v);
        if (Math.abs(v - l) < 1e-6) return String.valueOf(l);
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** 把 AI 解析结果填入弹窗表单（关键词、类型、后缀、大小、时间等） */
    private void applyAiToForm(SearchForm form, String text) {
        String raw = text == null ? "" : text.trim();
        if (raw.isEmpty()) {
            Ui.toast(this, "请先输入一句话描述，或点上面的示例");
            return;
        }
        SearchSpec parsed = new SearchSpec();
        boolean ok = parseAiQuery(raw, parsed);
        if (!ok) {
            form.aiHint.setText("AI 没识别出可用条件。可以试试：「近7天的图片」「大于100M的视频」「名字带备份的压缩包」「今年的文档」。");
            form.aiHint.setTextColor(0xFFE0A128);
            return;
        }
        form.kw.setText(parsed.keyword);
        form.typeMask = parsed.typeMask;
        form.exts.setText(parsed.customExts);
        form.minMb.setText(parsed.minSize >= 0 ? trimNum(parsed.minSize / 1048576.0) : "");
        form.maxMb.setText(parsed.maxSize >= 0 ? trimNum(parsed.maxSize / 1048576.0) : "");
        form.dateFrom.setText(parsed.minTime > 0 ? Ui.fmtDate(parsed.minTime) : "");
        form.dateTo.setText(parsed.maxTime > 0 ? Ui.fmtDate(parsed.maxTime) : "");
        if (parsed.includeHidden) form.hidden.setChecked(true);
        form.refreshTypes.run();
        form.aiHint.setTextColor(Ui.COLOR_SUB);
        form.aiHint.setText("AI 已解析并填入：" + parsed.shortFilterSummary() + "（可继续手动调整，再点「确定搜索」）");
    }

    private static String aiCut(String text, Matcher m) {
        return text.substring(0, m.start()) + " " + text.substring(m.end());
    }

    private static long dayStartMillis(LocalDate d) {
        return d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static long dayEndMillis(LocalDate d) {
        return d.atTime(23, 59, 59, 999_000_000).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static long parseSearchDateBound(String raw, boolean end) {
        String t = raw == null ? "" : raw.trim().replace('/', '-').replace('.', '-');
        LocalDate d;
        if (t.matches("\\d{4}")) {
            int y = Integer.parseInt(t);
            d = end ? LocalDate.of(y, 12, 31) : LocalDate.of(y, 1, 1);
        } else if (t.matches("\\d{4}-\\d{1,2}")) {
            String[] p = t.split("-");
            YearMonth ym = YearMonth.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
            d = end ? ym.atEndOfMonth() : ym.atDay(1);
        } else {
            String[] p = t.split("-");
            if (p.length != 3) throw new IllegalArgumentException("bad date");
            d = LocalDate.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
        }
        return end ? dayEndMillis(d) : dayStartMillis(d);
    }

    /** 把数值+单位换算成字节（默认 MB） */
    private static long aiSizeBytes(String num, String unit) {
        double v = Double.parseDouble(num);
        String u = unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
        double mul;
        if (u.startsWith("t")) mul = 1024.0 * 1024 * 1024 * 1024;
        else if (u.startsWith("g")) mul = 1024.0 * 1024 * 1024;
        else if (u.startsWith("k")) mul = 1024.0;
        else if (u.equals("b")) mul = 1.0;
        else mul = 1024.0 * 1024;   // MB 或无单位
        return Math.round(v * mul);
    }

    /** 本地离线「AI 查询」：把一句中文描述解析成关键词 / 类型 / 后缀 / 大小 / 时间等搜索条件 */
    private static boolean parseAiQuery(String raw, SearchSpec s) {
        String t = raw == null ? "" : raw.trim();
        if (t.isEmpty()) return false;
        s.typeMask = TYPE_ALL;

        // 1) 具体后缀（如 mp4 / pdf / zip）
        Pattern extPat = Pattern.compile("(?i)(?<![a-z0-9])(psd|pdf|docx?|xlsx?|pptx?|txt|md|json|csv|log|zip|rar|7z|tar|gz|apk|mp4|mkv|mov|avi|jpg|jpeg|png|gif|webp|mp3|flac|wav|aac)(?![a-z0-9])");
        Matcher em = extPat.matcher(t);
        LinkedHashSet<String> exts = new LinkedHashSet<String>();
        while (em.find()) exts.add(em.group(1).toLowerCase(Locale.ROOT));
        if (!exts.isEmpty()) {
            StringBuilder eb = new StringBuilder();
            for (String e : exts) {
                if (eb.length() > 0) eb.append(",");
                eb.append(e);
            }
            s.customExts = eb.toString();
            t = em.replaceAll(" ");
        }

        // 2) 大小（大于 / 超过 / 以上 … 小于 / 不到 / 以下 …）
        Pattern pMin = Pattern.compile("(?i)(?:大于|超过|不小于|至少|>=|>)\\s*(\\d+(?:\\.\\d+)?)\\s*(tb|gb|mb|kb|b|t|g|m|k)?");
        Matcher m = pMin.matcher(t);
        if (m.find()) {
            s.minSize = aiSizeBytes(m.group(1), m.group(2));
            t = aiCut(t, m);
        }
        Pattern pMin2 = Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(tb|gb|mb|kb|b|t|g|m|k)\\s*(?:以上|及以上|起)");
        m = pMin2.matcher(t);
        if (m.find()) {
            s.minSize = Math.max(s.minSize, aiSizeBytes(m.group(1), m.group(2)));
            t = aiCut(t, m);
        }
        Pattern pMax = Pattern.compile("(?i)(?:小于|不到|不超过|至多|<=|<)\\s*(\\d+(?:\\.\\d+)?)\\s*(tb|gb|mb|kb|b|t|g|m|k)?");
        m = pMax.matcher(t);
        if (m.find()) {
            s.maxSize = aiSizeBytes(m.group(1), m.group(2));
            t = aiCut(t, m);
        }
        Pattern pMax2 = Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(tb|gb|mb|kb|b|t|g|m|k)\\s*(?:以下|以内|及以下)");
        m = pMax2.matcher(t);
        if (m.find()) {
            s.maxSize = aiSizeBytes(m.group(1), m.group(2));
            t = aiCut(t, m);
        }

        // 3) 时间（基于修改时间）
        LocalDate today = LocalDate.now();
        LocalDate ds = null, de = null;
        if ((m = Pattern.compile("前天").matcher(t)).find()) {
            ds = today.minusDays(2); de = ds; t = aiCut(t, m);
        } else if ((m = Pattern.compile("昨天|昨日").matcher(t)).find()) {
            ds = today.minusDays(1); de = ds; t = aiCut(t, m);
        } else if ((m = Pattern.compile("今天|今日").matcher(t)).find()) {
            ds = today; de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("(?:最近|近)\\s*(\\d+)\\s*天|(\\d+)\\s*天内").matcher(t)).find()) {
            int n = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
            if (n < 1) n = 1;
            ds = today.minusDays(n - 1); de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("最近\\s*一周|近\\s*一周|最近一周|近一周|一周内").matcher(t)).find()) {
            ds = today.minusDays(6); de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("最近\\s*一个月|近\\s*一个月|最近一月|近一月|一个月内").matcher(t)).find()) {
            ds = today.minusDays(29); de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("去年").matcher(t)).find()) {
            int y = today.getYear() - 1; ds = LocalDate.of(y, 1, 1); de = LocalDate.of(y, 12, 31); t = aiCut(t, m);
        } else if ((m = Pattern.compile("今年|本年").matcher(t)).find()) {
            ds = LocalDate.of(today.getYear(), 1, 1); de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("(20\\d{2})\\s*年").matcher(t)).find()) {
            int y = Integer.parseInt(m.group(1)); ds = LocalDate.of(y, 1, 1); de = LocalDate.of(y, 12, 31); t = aiCut(t, m);
        } else if ((m = Pattern.compile("上个月|上月").matcher(t)).find()) {
            YearMonth ym = YearMonth.from(today).minusMonths(1); ds = ym.atDay(1); de = ym.atEndOfMonth(); t = aiCut(t, m);
        } else if ((m = Pattern.compile("这个月|本月").matcher(t)).find()) {
            ds = today.withDayOfMonth(1); de = today; t = aiCut(t, m);
        } else if ((m = Pattern.compile("上周|上星期").matcher(t)).find()) {
            LocalDate mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
            ds = mon; de = mon.plusDays(6); t = aiCut(t, m);
        } else if ((m = Pattern.compile("本周|这周|这个星期|本星期").matcher(t)).find()) {
            ds = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); de = today; t = aiCut(t, m);
        }
        if (ds != null && de != null) {
            s.minTime = dayStartMillis(ds);
            s.maxTime = dayEndMillis(de);
        }

        // 4) 类型
        int mask = 0;
        String[][] typePatterns = {
                {"图片|照片|相片|截图|图像|壁纸", String.valueOf(TYPE_IMAGE)},
                {"视频|影片|电影|录像", String.valueOf(TYPE_VIDEO)},
                {"音频|音乐|歌曲|录音", String.valueOf(TYPE_AUDIO)},
                {"文档|表格|演示文稿|幻灯片|文本文件", String.valueOf(TYPE_DOC)},
                {"压缩包|压缩文件|归档包|解压包", String.valueOf(TYPE_ARCHIVE)},
                {"安装包", String.valueOf(TYPE_APK)},
                {"文件夹|目录", String.valueOf(TYPE_FOLDER)}
        };
        for (String[] tp : typePatterns) {
            Matcher tm = Pattern.compile(tp[0]).matcher(t);
            if (tm.find()) {
                mask |= Integer.parseInt(tp[1]);
                t = tm.replaceAll(" ");
            }
        }
        if (mask != 0) s.typeMask = mask;

        // 5) 隐藏文件
        if ((m = Pattern.compile("隐藏文件|隐藏").matcher(t)).find()) {
            s.includeHidden = true;
            t = aiCut(t, m);
        }

        // 6) 剩余文字作为关键词（去掉口语填充词）
        t = t.replaceAll("[，,。.！!？?、；;：:\"“”'‘’（）()\\[\\]【】]", " ");
        String[] fills = {"帮我找一下", "帮我查找", "帮我搜索", "帮我找", "帮我", "我想找", "想要", "我要", "想找", "找一下", "查找一下", "搜索一下", "查找", "搜索", "名字里面带", "名字里带", "名字带", "名字包含", "名字含有", "文件名包含", "文件名带", "文件名叫", "包含", "含有", "关于", "相关的", "相关", "所有", "全部", "那些", "一些", "这些", "最近的", "最近", "最新", "文件", "里面", "拍的", "一下", "那个", "这个", "我的", "请", "把", "的", "和", "与", "我", "是", "吗", "吧", "呢", "了"};
        for (String f : fills) {
            if (f.length() >= 2 || t.length() > f.length()) t = t.replace(f, " ");
        }
        t = t.replaceAll("\\s+", " ").trim();
        if (!t.isEmpty()) {
            String[] toks = t.split(" ");
            boolean allAscii = true;
            StringBuilder joined = new StringBuilder();
            for (String tok : toks) {
                if (tok.isEmpty()) continue;
                for (int i = 0; i < tok.length(); i++) if (tok.charAt(i) > 127) allAscii = false;
                if (joined.length() > 0 && allAscii) joined.append(" ");
                joined.append(tok);
            }
            if (!allAscii) {
                // 中文多个词直接拼接（如 "季度 报告" → "季度报告"）
                joined.setLength(0);
                for (String tok : toks) if (!tok.isEmpty()) joined.append(tok);
            }
            s.keyword = joined.toString();
        } else {
            s.keyword = "";
        }
        if (s.keyword.length() > 40) s.keyword = s.keyword.substring(0, 40);
        if (s.minSize >= 0 && s.maxSize >= 0 && s.minSize > s.maxSize) {
            long tmp = s.minSize; s.minSize = s.maxSize; s.maxSize = tmp;
        }
        return !s.keyword.isEmpty() || s.typeMask != TYPE_ALL || !s.customExts.isEmpty()
                || s.minSize >= 0 || s.maxSize >= 0 || s.minTime > 0 || s.maxTime > 0 || s.includeHidden;
    }

    private static Location copyLocation(Location src) {
        Location l = new Location();
        if (src == null) return l;
        l.type = src.type;
        l.path = src.path;
        l.serverId = src.serverId;
        l.share = src.share;
        l.netProto = src.netProto;
        return l;
    }

    private void startPaneSearch(final Pane pane, final SearchSpec spec) {
        if (pane == null || spec == null) return;
        searchFoundRef = new ArrayList<FileItem>();
        pane.showSearchLoading(spec);
        runSearchForPane(pane, spec, null);
    }

    /** 后台执行搜索，完成后把结果塞进对应窗格（九宫格 / 单列表 / 双列表都直接用 PaneAdapter 显示） */
    public void runSearchForPane(final Pane pane, final SearchSpec spec, final Runnable onDone) {
        if (pane == null || spec == null) {
            if (onDone != null) {
                try { onDone.run(); } catch (Throwable ignored) {}
            }
            return;
        }
        spec.prepareForRun();
        final Location root = copyLocation(spec.rootLoc);
        try {
            bg.execute(new Runnable() {
                @Override
                public void run() {
                    final List<FileItem> found = new ArrayList<FileItem>();
                    String err = null;
                    try {
                        if (root.type == Location.LOCAL) {
                            File dir = new File(root.path);
                            if (!dir.exists()) err = "目录不存在";
                            else if (!dir.canRead() && !dir.isDirectory()) err = "无法读取该目录";
                            else searchLocalSpec(dir, spec, found, 0, new int[]{0});
                        } else if (root.type == Location.SMB_SHARE && root.netProto > 0) {
                            NetManager.Server srv = NetManager.find(root.serverId);
                            if (srv == null) err = "服务器配置已删除";
                            else searchNetSpec(srv, root.path, spec, found, 0);
                        } else if (root.type == Location.SMB_SHARE) {
                            SmbManager.Server srv = SmbManager.find(root.serverId);
                            if (srv == null) err = "服务器配置已删除";
                            else searchSmbSpec(srv, root.share, root.path, spec, found, 0);
                        } else {
                            err = "请进入具体文件夹后再搜索";
                        }
                    } catch (Throwable t) {
                        err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    }
                    final String ferr = err;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            pane.applySearchResults(spec, found, ferr, onDone);
                            if (pane == active) searchFoundRef = new ArrayList<FileItem>(found);
                        }
                    });
                }
            });
        } catch (Throwable t) {
            pane.applySearchResults(spec, foundEmpty(), "启动搜索失败：" + t.getMessage(), onDone);
        }
    }

    private static List<FileItem> foundEmpty() {
        return new ArrayList<FileItem>();
    }

    private static long createdTimeMillis(File f) {
        try {
            return java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();
        } catch (Throwable ignored) {
            return f.lastModified();
        }
    }

    private static String extOfName(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean aiExcluded(String nameLower, SearchSpec s) {
        if (s.excludeList == null) return false;
        for (String tok : s.excludeList) {
            if (tok == null || tok.isEmpty()) continue;
            if (tok.startsWith(".")) {
                if (nameLower.endsWith(tok)) return true;
            } else if (nameLower.contains(tok) || nameLower.endsWith("." + tok)) {
                return true;
            }
        }
        return false;
    }

    private static boolean aiSpecMatches(String rawName, long size, boolean isDir, long mtime, SearchSpec s) {
        String name = prettyName(rawName).toLowerCase(Locale.ROOT);
        if (s.keywordLower != null && !s.keywordLower.isEmpty() && !name.contains(s.keywordLower)) return false;
        if (s.minTime > 0 && mtime < s.minTime) return false;
        if (s.maxTime > 0 && mtime > s.maxTime) return false;
        if (s.minSize >= 0 || s.maxSize >= 0) {
            if (isDir) return false;
            if (s.minSize >= 0 && size < s.minSize) return false;
            if (s.maxSize >= 0 && size > s.maxSize) return false;
        }
        if (s.extList != null && !s.extList.isEmpty()) {
            if (isDir) return false;
            String ext = extOfName(name);
            return s.extList.contains(ext);
        }
        if (s.typeMask == TYPE_ALL) return true;
        if (isDir) return (s.typeMask & TYPE_FOLDER) != 0;
        String ext = extOfName(name);
        int bit = 0;
        if (ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png") || ext.equals("gif") || ext.equals("webp")
                || ext.equals("bmp") || ext.equals("heic") || ext.equals("heif") || ext.equals("tif") || ext.equals("tiff")) bit = TYPE_IMAGE;
        else if (isSmbVideoName(name)) bit = TYPE_VIDEO;
        else if (isAudioName(name)) bit = TYPE_AUDIO;
        else if (FileItem.isDocName(name)) bit = TYPE_DOC;
        else if (FileItem.isArchiveName(name) || ext.equals("iso") || ext.equals("jar")) bit = TYPE_ARCHIVE;
        else if (ext.equals("apk") || ext.equals("apks") || ext.equals("xapk")) bit = TYPE_APK;
        return bit != 0 && (s.typeMask & bit) != 0;
    }

    private void searchLocalSpec(File dir, SearchSpec spec, List<FileItem> out, int depth, int[] visited) {
        if (depth > 24 || out.size() >= MAX_SEARCH_RESULTS || visited[0] >= 250000) return;
        File[] arr;
        try { arr = dir.listFiles(); } catch (Throwable t) { arr = null; }
        if (arr == null) return;
        for (File f : arr) {
            if (out.size() >= MAX_SEARCH_RESULTS || visited[0] >= 250000) return;
            visited[0]++;
            String nm = f.getName();
            if (nm == null) continue;
            if (nm.startsWith(".") && !spec.includeHidden) continue;
            String nl = nm.toLowerCase(Locale.ROOT);
            if (aiExcluded(nl, spec)) continue;
            boolean isDir = f.isDirectory();
            long mtime = f.lastModified();
            if (aiSpecMatches(nm, isDir ? 0 : f.length(), isDir, mtime, spec)) {
                FileItem it = FileItem.local(f);
                it.ctime = createdTimeMillis(f);
                out.add(it);
            }
            if (isDir && spec.recursive) searchLocalSpec(f, spec, out, depth + 1, visited);
        }
    }

    private void searchSmbSpec(SmbManager.Server s, String share, String rel, SearchSpec spec, List<FileItem> out, int depth) throws Exception {
        if (depth > 6 || out.size() >= MAX_SEARCH_RESULTS) return;
        List<FileItem> children = SmbManager.list(s, share, rel);
        if (children == null) return;
        for (FileItem f : children) {
            if (out.size() >= MAX_SEARCH_RESULTS) return;
            if (f == null || f.name == null) continue;
            if (f.name.startsWith(".") && !spec.includeHidden) continue;
            String nl = f.name.toLowerCase(Locale.ROOT);
            if (aiExcluded(nl, spec)) continue;
            if (aiSpecMatches(f.name, f.size, f.isDir, f.mtime, spec)) {
                f.ctime = f.mtime;
                out.add(f);
            }
            if (f.isDir && spec.recursive) searchSmbSpec(s, share, f.path, spec, out, depth + 1);
        }
    }

    private void searchNetSpec(NetManager.Server s, String rel, SearchSpec spec, List<FileItem> out, int depth) throws Exception {
        if (depth > 6 || out.size() >= MAX_SEARCH_RESULTS) return;
        List<FileItem> children = NetManager.list(s, rel);
        if (children == null) return;
        for (FileItem f : children) {
            if (out.size() >= MAX_SEARCH_RESULTS) return;
            if (f == null || f.name == null) continue;
            if (f.name.startsWith(".") && !spec.includeHidden) continue;
            String nl = f.name.toLowerCase(Locale.ROOT);
            if (aiExcluded(nl, spec)) continue;
            if (aiSpecMatches(f.name, f.size, f.isDir, f.mtime, spec)) {
                f.ctime = f.mtime;
                out.add(f);
            }
            if (f.isDir && spec.recursive) searchNetSpec(s, f.path, spec, out, depth + 1);
        }
    }

    /** 从搜索结果打开文件：媒体查看器/播放器使用本次搜索结果作为左右切换 / 播放列表 */
    public void openItemFromSearch(Pane p, FileItem it) {
        if (p == null || it == null) return;
        List<FileItem> scope = p.adapter == null ? null : p.adapter.items;
        searchMediaScope = scope == null ? new ArrayList<FileItem>() : new ArrayList<FileItem>(scope);
        try {
            openItem(p, it);
        } finally {
            searchMediaScope = null;
        }
    }

    /** 搜索结果勾选后点「所在位置」：退出搜索，跳回文件所在目录并高亮选中 */
    private void locateSelectedSearchResult(final Pane p, final FileItem f) {
        if (p == null || f == null) return;
        String parent = parentOf(f);
        if (f.netProto > 0) {
            p.revealInLocation(Location.netShare(f.netProto, f.serverId, f.share, parent), f);
        } else if (f.isSmb) {
            p.revealInLocation(Location.smbShare(f.serverId, f.share, parent), f);
        } else {
            p.revealInLocation(Location.local(parent), f);
        }
    }

    // ==================== 返回键 / 销毁 ====================

    @Override
    public void onBackPressed() {
        if (modalInputOverlay != null) {
            closeModalInput();
            return;
        }
        if (searchModalOverlay != null) {
            closeSearchModal();
            return;
        }
        if (propsOverlay != null) {
            closeProperties();
            return;
        }
        if (leftSubOpen) {
            hideLeftSub();
            return;
        }
        if (rightSubOpen) {
            hideRightSub();
            return;
        }
        if (drawerOpen) {
            hideDrawer();
            return;
        }
        if (moreOpen) {
            hideMorePanel();
            return;
        }
        if (libraryOpen && library != null) {
            if (library.handleBack()) return;
            exitLibrary();
            return;
        }
        if (active != null && active.closePreviewOverlay()) return;
        if (active != null && active.adapter.selecting) {
            active.adapter.clearSelection();
            return;
        }
        if (active != null && active.goUp()) return;
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        unregisterShizukuListeners();
        super.onDestroy();
        if (isFinishing() && !isChangingConfigurations()) {
            // 临时 Root：退出应用即释放持久 su 会话
            try { RootShell.release(); } catch (Throwable ignored) {}
        }
        try {
            bg.shutdownNow();
        } catch (Throwable ignored) {
        }
    }
}