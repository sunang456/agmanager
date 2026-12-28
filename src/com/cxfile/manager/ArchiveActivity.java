package com.cxfile.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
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

/**
 * 压缩包预览界面（类似 MT 管理器进入压缩包浏览）：
 *  - 文件夹可逐层进入
 *  - 每个条目右侧常驻勾选框，勾选后底部「解压选中」只解压勾选项（含勾选目录的全部内容）
 *  - 顶部「解压全部」解压整个压缩包
 *  - 浅色/深色随系统自动适配
 */
public class ArchiveActivity extends Activity {

    private File archive;
    private String otherDir;
    private String currentDir = ""; // "" 表示压缩包根目录，否则形如 "测试目录/"
    private final List<ZipUtil.EntryInfo> entries = new ArrayList<>();
    private List<Row> rows = new ArrayList<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();

    private LinearLayout root;
    private FrameLayout outer;
    private View overlay;
    private LinearLayout bottomButtons;
    private TextView titleView;
    private TextView pathHint;
    private TextView emptyView;
    private ListView listView;
    private RowAdapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean loaded = false;
    private String loadError;

    // 压缩包内图片预览（可缩放 / 左右切换）
    private int previewToken = 0;
    private FrameLayout previewContent;
    private ZoomableImageView previewImageView;
    private TextView previewLoadingView;
    private TextView previewTitleView;
    private ChevronView previewArrowL, previewArrowR;
    private final List<Row> previewRows = new ArrayList<>();
    private int previewIdx = 0;

    static class Row {
        String path;   // 不带结尾 /
        String name;
        boolean isDir;
        long size;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        setTheme(Ui.dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        String p = getIntent() == null ? null : getIntent().getStringExtra("path");
        otherDir = getIntent() == null ? null : getIntent().getStringExtra("otherDir");
        if (p == null || p.isEmpty() || !new File(p).isFile()) {
            Ui.toast(this, "压缩包不存在");
            finish();
            return;
        }
        archive = new File(p);
        buildUi();
        loadEntries();
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.COLOR_BG);

        // 顶部工具条
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Ui.COLOR_BAR_BG);
        TextView back = Ui.barButton(this, "‹ 返回", Ui.COLOR_ON_BAR, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goUpOrFinish();
            }
        });
        back.setTextSize(12f);
        topBar.addView(back);
        titleView = new TextView(this);
        titleView.setTextSize(12f);
        titleView.setTextColor(Ui.COLOR_ON_BAR);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleView.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        topBar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView extractAll = Ui.barButton(this, "解压全部", Ui.COLOR_ON_BAR, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseDest(true, v);
            }
        });
        extractAll.setTextSize(12f);
        topBar.addView(extractAll);
        root.addView(topBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 38)));

        // 提示条
        pathHint = new TextView(this);
        pathHint.setTextSize(10f);
        pathHint.setTextColor(Ui.COLOR_SUB);
        pathHint.setSingleLine(true);
        pathHint.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        pathHint.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        pathHint.setBackgroundColor(Ui.COLOR_BG);
        root.addView(pathHint, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View line0 = new View(this);
        line0.setBackgroundColor(Ui.COLOR_DIVIDER);
        root.addView(line0, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));

        // 列表
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        root.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listView = new ListView(this);
        listView.setDivider(new ColorDrawable(Ui.COLOR_DIVIDER));
        listView.setDividerHeight(1);
        listView.setCacheColorHint(Ui.COLOR_BG);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        adapter = new RowAdapter();
        listView.setAdapter(adapter);
        box.addView(listView, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        emptyView = new TextView(this);
        emptyView.setTextSize(12f);
        emptyView.setTextColor(Ui.COLOR_SUB);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        box.addView(emptyView, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // 底部工具栏
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setBackgroundColor(Ui.COLOR_BOTTOM_BG);
        View line = new View(this);
        line.setBackgroundColor(Ui.COLOR_DIVIDER);
        bottomBar.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        bottomButtons = new LinearLayout(this);
        bottomButtons.setOrientation(LinearLayout.HORIZONTAL);
        bottomButtons.setGravity(Gravity.CENTER_VERTICAL);
        bottomButtons.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        hsv.addView(bottomButtons, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36)));
        bottomBar.addView(hsv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 36)));
        root.addView(bottomBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        outer = new FrameLayout(this);
        outer.addView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(outer);
        refreshBottomBar();
    }

    private void loadEntries() {
        titleView.setText(archive.getName());
        pathHint.setText("正在读取压缩包…");
        emptyView.setText("正在读取压缩包…");
        emptyView.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<ZipUtil.EntryInfo> list = new ArrayList<>();
                final String err = ZipUtil.listEntries(archive, list);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        loaded = true;
                        loadError = err;
                        entries.clear();
                        entries.addAll(list);
                        currentDir = "";
                        selected.clear();
                        rebuildRows();
                        refreshBottomBar();
                    }
                });
            }
        }, "archive-list").start();
    }

    private static String stripSlash(String n) {
        while (n.endsWith("/")) n = n.substring(0, n.length() - 1);
        return n;
    }

    private static String baseName(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    private void rebuildRows() {
        titleView.setText(archive.getName() + (currentDir.isEmpty() ? "" : " / " + stripSlash(currentDir)));
        if (!loaded) return;
        if (loadError != null) {
            rows = new ArrayList<>();
            adapter.notifyDataSetChanged();
            pathHint.setText("读取失败");
            emptyView.setText(loadError);
            emptyView.setVisibility(View.VISIBLE);
            return;
        }
        // 建立目录集合与当前层条目
        HashMap<String, Row> map = new LinkedHashMap<>();
        LinkedHashSet<String> dirs = new LinkedHashSet<>();
        for (ZipUtil.EntryInfo e : entries) {
            String key = stripSlash(ZipUtil.normEntryName(e.name));
            if (key.isEmpty()) continue;
            boolean isDir = e.isDir || e.name.endsWith("/");
            if (isDir) dirs.add(key);
            // 向上补全隐含目录
            int idx = key.lastIndexOf('/');
            while (idx > 0) {
                String anc = key.substring(0, idx);
                dirs.add(anc);
                idx = anc.lastIndexOf('/');
            }
        }
        for (ZipUtil.EntryInfo e : entries) {
            String key = stripSlash(ZipUtil.normEntryName(e.name));
            if (key.isEmpty()) continue;
            boolean isDir = e.isDir || e.name.endsWith("/");
            String parent = parentOf(key);
            if (parent.equals(currentDir)) {
                Row r = new Row();
                r.path = key;
                r.name = baseName(key);
                r.isDir = isDir;
                r.size = e.size;
                map.put(key, r);
            }
        }
        for (String d : dirs) {
            if (parentOf(d).equals(currentDir) && !map.containsKey(d)) {
                Row r = new Row();
                r.path = d;
                r.name = baseName(d);
                r.isDir = true;
                r.size = 0;
                map.put(d, r);
            }
        }
        rows = new ArrayList<>(map.values());
        Collections.sort(rows, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        adapter.notifyDataSetChanged();
        int dirCount = 0, fileCount = 0;
        for (Row r : rows) {
            if (r.isDir) dirCount++;
            else fileCount++;
        }
        pathHint.setText(currentDir.isEmpty()
                ? ("共 " + rows.size() + " 项（" + dirCount + " 个文件夹，" + fileCount + " 个文件）· 点文件夹进入，勾右侧方框选中后点底部「解压选中」")
                : ("当前位置：/" + currentDir + " · " + rows.size() + " 项 · 勾选后点底部「解压选中」"));
        if (rows.isEmpty()) {
            emptyView.setText("这个文件夹是空的");
            emptyView.setVisibility(View.VISIBLE);
        } else {
            emptyView.setVisibility(View.GONE);
        }
    }

    private static String parentOf(String key) {
        int i = key.lastIndexOf('/');
        return i < 0 ? "" : key.substring(0, i + 1);
    }

    private void goUpOrFinish() {
        if (currentDir.isEmpty()) {
            finish();
            return;
        }
        String p = stripSlash(currentDir);
        int i = p.lastIndexOf('/');
        currentDir = i < 0 ? "" : p.substring(0, i + 1);
        rebuildRows();
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) {
            closeOverlay();
            return;
        }
        goUpOrFinish();
    }

    private void refreshBottomBar() {
        bottomButtons.removeAllViews();
        addBtn("全选当前", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                for (Row r : rows) selected.add(r.path);
                adapter.notifyDataSetChanged();
                refreshBottomBar();
                Ui.toast(ArchiveActivity.this, "已勾选当前目录 " + rows.size() + " 项");
            }
        });
        addBtn("清空勾选", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selected.clear();
                adapter.notifyDataSetChanged();
                refreshBottomBar();
            }
        });
        addBtn("解压选中(" + selected.size() + ")", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selected.isEmpty()) {
                    Ui.toast(ArchiveActivity.this, "请先点条目右侧的方框勾选要解压的文件/文件夹");
                    return;
                }
                chooseDest(false, v);
            }
        });
        addBtn("解压全部", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseDest(true, v);
            }
        });
    }

    private void addBtn(String label, View.OnClickListener l) {
        TextView b = Ui.barButton(this, label, Ui.COLOR_BOTTOM_TEXT, l);
        b.setTextSize(12f);
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        bottomButtons.addView(b);
    }

    private static String stripExt(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    private void chooseDest(final boolean all, final View anchor) {
        if (!loaded) {
            Ui.toast(this, "还在读取压缩包，请稍候");
            return;
        }
        if (loadError != null) {
            Ui.toast(this, loadError);
            return;
        }
        final String base = stripExt(archive.getName());
        File parent = archive.getParentFile();
        if (parent == null) parent = new File("/sdcard");
        final List<String> labels = new ArrayList<>();
        final List<File> dests = new ArrayList<>();
        labels.add("解压到 " + base + "/（新建文件夹）");
        dests.add(new File(parent, base));
        labels.add("解压到压缩包当前目录");
        dests.add(parent);
        if (otherDir != null && !otherDir.isEmpty()) {
            File od = new File(otherDir);
            if (od.isDirectory()) {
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
                if (all) {
                    runExtract("正在解压", archive, dest, null);
                } else {
                    runExtract("正在解压选中的 " + selected.size() + " 项", archive, dest, new LinkedHashSet<>(selected));
                }
            }
        });
    }

    private void runExtract(String title, final File arc, final File dest, final LinkedHashSet<String> only) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 12));
        final TextView msg = new TextView(this);
        msg.setText("准备中…");
        msg.setTextSize(12f);
        msg.setTextColor(Ui.COLOR_TEXT);
        box.addView(msg);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 5));
        blp.topMargin = Ui.dp(this, 10);
        box.addView(bar, blp);
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .create();
        try {
            dlg.show();
        } catch (Throwable ignored) {
        }
        final long[] lastPost = {0};
        final ZipUtil.Progress prog = new ZipUtil.Progress() {
            @Override
            public void onProgress(String message, long done, long total) {
                long now = System.currentTimeMillis();
                boolean force = done < 0 || total <= 0 || (total > 0 && done >= total);
                if (!force && now - lastPost[0] < 80) return;
                lastPost[0] = now;
                final String fm = message;
                final long fd = done, ft = total;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        msg.setText(fm == null ? "" : fm);
                        if (fd > 0 && ft > 0) {
                            bar.setIndeterminate(false);
                            bar.setProgress((int) Math.min(1000, fd * 1000 / ft));
                        }
                    }
                });
            }
        };
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String err;
                if (only == null) err = ZipUtil.extract(arc, dest, prog);
                else err = ZipUtil.extractSelected(arc, dest, only, prog);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        try {
                            dlg.dismiss();
                        } catch (Throwable ignored) {
                        }
                        if (err == null) {
                            Ui.toast(ArchiveActivity.this, "已解压到 " + dest.getAbsolutePath());
                        } else {
                            new AlertDialog.Builder(ArchiveActivity.this)
                                    .setTitle("解压失败")
                                    .setMessage(err)
                                    .setPositiveButton("好", null)
                                    .show();
                        }
                    }
                });
            }
        }, "archive-extract").start();
    }

    // ==================== 列表适配器 ====================

    private static class Holder {
        LinearLayout row;
        FrameLayout iconBox;
        ImageView thumb;
        TextView icon;
        TextView name;
        TextView info;
        TextView check;
    }

    private class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(ArchiveActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(Ui.dp(ArchiveActivity.this, 42));
                row.setPadding(Ui.dp(ArchiveActivity.this, 8), Ui.dp(ArchiveActivity.this, 3), Ui.dp(ArchiveActivity.this, 6), Ui.dp(ArchiveActivity.this, 3));
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                FrameLayout iconBox = new FrameLayout(ArchiveActivity.this);
                LinearLayout.LayoutParams ibp = new LinearLayout.LayoutParams(Ui.dp(ArchiveActivity.this, 30), Ui.dp(ArchiveActivity.this, 30));
                iconBox.setLayoutParams(ibp);
                ImageView thumb = new ImageView(ArchiveActivity.this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iconBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                EmojiTextView icon = new EmojiTextView(ArchiveActivity.this);
                icon.setTextSize(15);
                Ui.styleEmoji(icon, true);
                iconBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                row.addView(iconBox);

                LinearLayout textBox = new LinearLayout(ArchiveActivity.this);
                textBox.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tbp.leftMargin = Ui.dp(ArchiveActivity.this, 4);
                textBox.setLayoutParams(tbp);
                TextView name = new TextView(ArchiveActivity.this);
                name.setTextSize(12.5f);
                name.setTextColor(Ui.COLOR_TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                TextView info = new TextView(ArchiveActivity.this);
                info.setTextSize(10f);
                info.setTextColor(Ui.COLOR_SUB);
                info.setSingleLine(true);
                info.setEllipsize(TextUtils.TruncateAt.END);
                textBox.addView(name);
                textBox.addView(info);
                row.addView(textBox);

                TextView check = new TextView(ArchiveActivity.this);
                check.setTextSize(11.5f);
                check.setTypeface(Typeface.DEFAULT_BOLD);
                check.setTextColor(0xFFFFFFFF);
                check.setGravity(Gravity.CENTER);
                int cb = Ui.dp(ArchiveActivity.this, 18);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cb, cb);
                cp.leftMargin = Ui.dp(ArchiveActivity.this, 4);
                cp.rightMargin = Ui.dp(ArchiveActivity.this, 2);
                check.setLayoutParams(cp);
                check.setClickable(true);
                row.addView(check);

                h.row = row;
                h.iconBox = iconBox;
                h.thumb = thumb;
                h.icon = icon;
                h.name = name;
                h.info = info;
                h.check = check;
                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            final Row r = rows.get(position);
            final int rowKind = r.isDir ? FileItem.KIND_FOLDER : FileItem.kindForName(r.name);
            final boolean media = rowKind == FileItem.KIND_IMAGE || rowKind == FileItem.KIND_VIDEO;
            h.icon.setText(r.isDir ? "📁" : emojiFor(r.name));
            if (Ui.showThumbnails && media && archive != null && !r.isDir) {
                final String arcPath = archive.getAbsolutePath();
                final String tkey = ThumbLoader.archiveKey(arcPath, r.path, rowKind);
                h.thumb.setTag(tkey);
                Bitmap cachedThumb = ThumbLoader.cachedArchive(tkey);
                if (cachedThumb != null) {
                    h.thumb.setImageBitmap(cachedThumb);
                    h.thumb.setVisibility(View.VISIBLE);
                    h.icon.setVisibility(View.GONE);
                } else {
                    h.thumb.setImageDrawable(null);
                    h.thumb.setVisibility(View.INVISIBLE);
                    h.icon.setVisibility(View.VISIBLE);
                    ThumbLoader.requestArchive(arcPath, r.path, rowKind, new ThumbLoader.Callback() {
                        @Override
                        public void onThumb(String k, Bitmap bmp) {
                            if (bmp != null && k.equals(h.thumb.getTag()) && Ui.showThumbnails) {
                                h.thumb.setImageBitmap(bmp);
                                h.thumb.setVisibility(View.VISIBLE);
                                h.icon.setVisibility(View.GONE);
                            }
                        }
                    });
                }
            } else {
                h.thumb.setTag(null);
                h.thumb.setImageDrawable(null);
                h.thumb.setVisibility(View.INVISIBLE);
                h.icon.setVisibility(View.VISIBLE);
            }
            h.name.setText(r.name);
            if (r.isDir) {
                h.info.setText("文件夹");
            } else if (r.size >= 0) {
                h.info.setText(Ui.fmtSize(r.size));
            } else {
                h.info.setText("");
            }
            final boolean sel = selected.contains(r.path);
            h.row.setBackgroundColor(sel ? Ui.COLOR_SELECT : (position % 2 == 0 ? Ui.COLOR_BG : Ui.COLOR_ROW_ALT));
            h.check.setText(sel ? "✓" : "");
            h.check.setBackground(Ui.checkBoxBg(ArchiveActivity.this, sel));
            h.check.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle(r);
                }
            });
            h.row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (r.isDir) {
                        currentDir = r.path + "/";
                        rebuildRows();
                    } else if (isImageName(r.name)) {
                        showPreview(r, true);
                    } else if (isTextName(r.name)) {
                        showPreview(r, false);
                    } else {
                        toggle(r);
                    }
                }
            });
            return h.row;
        }
    }

    private void toggle(Row r) {
        if (selected.contains(r.path)) selected.remove(r.path);
        else selected.add(r.path);
        adapter.notifyDataSetChanged();
        refreshBottomBar();
    }

    // ==================== 应用内预览（压缩包内的图片 / 文本文档） ====================

    private static boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif")
                || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    private static boolean isTextName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".json") || n.endsWith(".xml")
                || n.endsWith(".log") || n.endsWith(".csv") || n.endsWith(".ini") || n.endsWith(".conf")
                || n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".java") || n.endsWith(".py")
                || n.endsWith(".js") || n.endsWith(".css") || n.endsWith(".sh") || n.endsWith(".yaml") || n.endsWith(".yml");
    }

    private void closeOverlay() {
        previewToken++;
        if (overlay != null && outer != null) {
            outer.removeView(overlay);
        }
        overlay = null;
        previewContent = null;
        previewImageView = null;
        previewLoadingView = null;
        previewTitleView = null;
        previewArrowL = null;
        previewArrowR = null;
        previewRows.clear();
    }

    private void showPreview(final Row r, final boolean image) {
        closeOverlay();
        LinearLayout lay = new LinearLayout(this);
        lay.setOrientation(LinearLayout.VERTICAL);
        lay.setBackgroundColor(image ? 0xFF000000 : Ui.COLOR_BG);
        lay.setClickable(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(image ? 0xCC000000 : Ui.COLOR_BAR_BG);
        TextView close = Ui.barButton(this, "‹ 关闭", 0xFFFFFFFF, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeOverlay();
            }
        });
        close.setTextSize(12f);
        bar.addView(close);
        final TextView title = new TextView(this);
        title.setTextSize(12f);
        title.setTextColor(0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setText("预览：" + r.name + (r.size >= 0 ? "  (" + Ui.fmtSize(r.size) + ")" : ""));
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        lay.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 38)));

        final FrameLayout content = new FrameLayout(this);
        content.setBackgroundColor(image ? 0xFF000000 : Ui.COLOR_BG);
        lay.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        outer.addView(lay, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        overlay = lay;

        if (image) {
            setupArchiveImagePreview(content, title, r);
            return;
        }

        final TextView loading = new TextView(this);
        loading.setText("正在读取文档…");
        loading.setTextSize(12f);
        loading.setTextColor(Ui.COLOR_SUB);
        loading.setGravity(Gravity.CENTER);
        content.addView(loading, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final int maxBytes = 1024 * 1024;
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] data = null;
                String err = null;
                try {
                    data = ZipUtil.readEntryBytes(archive, r.path, maxBytes);
                } catch (Throwable t) {
                    err = t.getMessage();
                    if (err == null) err = t.getClass().getSimpleName();
                }
                final byte[] fdata = data;
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (lay != overlay || isFinishing()) return;
                        content.removeAllViews();
                        if (ferr != null || fdata == null) {
                            TextView tv = new TextView(ArchiveActivity.this);
                            tv.setTextSize(12.5f);
                            tv.setTextColor(Ui.COLOR_TEXT);
                            tv.setGravity(Gravity.CENTER);
                            tv.setPadding(Ui.dp(ArchiveActivity.this, 16), Ui.dp(ArchiveActivity.this, 16), Ui.dp(ArchiveActivity.this, 16), Ui.dp(ArchiveActivity.this, 16));
                            tv.setText("无法预览：" + (ferr == null ? "内容为空" : ferr));
                            content.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
                            return;
                        }
                        String txt = decodeText(fdata);
                        ScrollView sv = new ScrollView(ArchiveActivity.this);
                        sv.setBackgroundColor(Ui.COLOR_BG);
                        TextView tv = new TextView(ArchiveActivity.this);
                        tv.setTextSize(12.5f);
                        tv.setTextColor(Ui.COLOR_TEXT);
                        tv.setPadding(Ui.dp(ArchiveActivity.this, 10), Ui.dp(ArchiveActivity.this, 8), Ui.dp(ArchiveActivity.this, 10), Ui.dp(ArchiveActivity.this, 8));
                        tv.setTextIsSelectable(true);
                        tv.setText(txt);
                        sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        content.addView(sv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                    }
                });
            }
        }, "archive-preview-text").start();
    }

    // ==================== 压缩包内图片预览：缩放 + 左右切换 ====================

    private void setupArchiveImagePreview(final FrameLayout content, final TextView title, final Row clicked) {
        previewRows.clear();
        int start = -1;
        for (Row x : rows) {
            if (!x.isDir && isImageName(x.name)) {
                if (x.path.equals(clicked.path)) start = previewRows.size();
                previewRows.add(x);
            }
        }
        if (start < 0) {
            previewRows.clear();
            previewRows.add(clicked);
            start = 0;
        }
        previewIdx = start;
        previewContent = content;
        previewTitleView = title;

        previewImageView = new ZoomableImageView(this);
        previewImageView.setBackgroundColor(0xFF000000);
        previewImageView.setVisibility(View.INVISIBLE);
        previewImageView.setSwipeListener(new ZoomableImageView.SwipeListener() {
            @Override
            public void onSwipeMove(float dx) {
                if (previewImageView == null) return;
                boolean canGo = (dx < 0 && previewIdx < previewRows.size() - 1) || (dx > 0 && previewIdx > 0);
                float move = dx * 0.55f;
                if (!canGo) move *= 0.25f;
                previewImageView.setTranslationX(move);
            }

            @Override
            public void onSwipeEnd(float dx) {
                if (previewImageView == null) return;
                float threshold = Ui.dp(ArchiveActivity.this, 62);
                if (dx <= -threshold && previewIdx < previewRows.size() - 1) {
                    switchArchivePreview(1);
                    return;
                }
                if (dx >= threshold && previewIdx > 0) {
                    switchArchivePreview(-1);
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
            content.addView(ViewerBar.build(this, previewImageView), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }

        previewLoadingView = new TextView(this);
        previewLoadingView.setText("正在读取图片…");
        previewLoadingView.setTextSize(12f);
        previewLoadingView.setTextColor(0xFFDDDDDD);
        previewLoadingView.setGravity(Gravity.CENTER);
        content.addView(previewLoadingView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        previewArrowL = new ChevronView(this, true);
        previewArrowL.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchArchivePreview(-1);
            }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 54), Gravity.START | Gravity.CENTER_VERTICAL);
        alp.leftMargin = Ui.dp(this, 8);
        content.addView(previewArrowL, alp);

        previewArrowR = new ChevronView(this, false);
        previewArrowR.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchArchivePreview(1);
            }
        });
        FrameLayout.LayoutParams arlp = new FrameLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 54), Gravity.END | Gravity.CENTER_VERTICAL);
        arlp.rightMargin = Ui.dp(this, 8);
        content.addView(previewArrowR, arlp);

        updateArchivePreviewArrows();
        loadArchivePreview(previewIdx);
    }

    private void switchArchivePreview(int delta) {
        if (previewRows.isEmpty() || previewImageView == null) return;
        int target = previewIdx + delta;
        if (target < 0 || target >= previewRows.size()) {
            previewImageView.animate().translationX(0).setDuration(120).start();
            return;
        }
        loadArchivePreview(target);
    }

    private void updateArchivePreviewArrows() {
        if (previewArrowL == null || previewArrowR == null) return;
        int n = previewRows.size();
        boolean multi = n > 1;
        previewArrowL.setVisibility(multi ? View.VISIBLE : View.GONE);
        previewArrowR.setVisibility(multi ? View.VISIBLE : View.GONE);
        if (multi) {
            previewArrowL.setAlpha(previewIdx > 0 ? 0.9f : 0.22f);
            previewArrowR.setAlpha(previewIdx < n - 1 ? 0.9f : 0.22f);
        }
    }

    private void loadArchivePreview(final int idx) {
        if (previewImageView == null || idx < 0 || idx >= previewRows.size()) return;
        previewIdx = idx;
        final int token = ++previewToken;
        final Row row = previewRows.get(idx);
        previewImageView.animate().cancel();
        previewImageView.setTranslationX(0);
        previewImageView.setRotationDegrees(0f);
        previewImageView.setVisibility(View.INVISIBLE);
        previewLoadingView.setVisibility(View.VISIBLE);
        previewLoadingView.setText("正在读取图片…");
        updateArchivePreviewArrows();
        if (previewTitleView != null) {
            previewTitleView.setText("预览：" + row.name + (previewRows.size() > 1 ? "  (" + (idx + 1) + "/" + previewRows.size() + ")" : ""));
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] data = null;
                String err = null;
                try {
                    data = ZipUtil.readEntryBytes(archive, row.path, 48 * 1024 * 1024);
                } catch (Throwable t) {
                    err = t.getMessage();
                    if (err == null) err = t.getClass().getSimpleName();
                }
                final byte[] fdata = data;
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != previewToken || previewImageView == null || isFinishing()) return;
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
                            previewTitleView.setText("预览：" + row.name + "  (" + bmp.getWidth() + "×" + bmp.getHeight() + ")"
                                    + (previewRows.size() > 1 ? "  (" + (previewIdx + 1) + "/" + previewRows.size() + ")" : ""));
                        }
                    }
                });
            }
        }, "archive-preview-image").start();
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

    private static String emojiFor(String name) {
        int i = name.lastIndexOf('.');
        String ext = i >= 0 ? name.substring(i + 1).toLowerCase(Locale.ROOT) : "";
        if (ext.equals("mp4") || ext.equals("mkv") || ext.equals("avi") || ext.equals("mov") || ext.equals("webm") || ext.equals("flv") || ext.equals("3gp")) return "🎬";
        if (ext.equals("mp3") || ext.equals("wav") || ext.equals("flac") || ext.equals("aac") || ext.equals("ogg") || ext.equals("m4a")) return "🎵";
        if (ext.equals("png") || ext.equals("jpg") || ext.equals("jpeg") || ext.equals("gif") || ext.equals("webp") || ext.equals("bmp")) return "🖼";
        if (ext.equals("zip") || ext.equals("rar") || ext.equals("7z") || ext.equals("tar") || ext.equals("gz") || ext.equals("tgz")) return "📦";
        if (ext.equals("txt") || ext.equals("md") || ext.equals("json") || ext.equals("xml") || ext.equals("log") || ext.equals("csv")) return "📝";
        if (ext.equals("apk")) return "📱";
        return "📄";
    }
}