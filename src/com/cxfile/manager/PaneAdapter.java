package com.cxfile.manager;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class PaneAdapter extends BaseAdapter {
    public final MainActivity act;
    public final Pane pane;
    public List<FileItem> items = new ArrayList<>();
    public final Set<String> selected = new LinkedHashSet<>();
    public boolean selecting = false;
    public boolean grid = false;

    public PaneAdapter(MainActivity act, Pane pane) {
        this.act = act;
        this.pane = pane;
    }

    public void setItems(List<FileItem> list) {
        items = list == null ? new ArrayList<FileItem>() : list;
        selected.clear();
        selecting = false;
        notifyDataSetChanged();
    }

    public void setGrid(boolean g) {
        this.grid = g;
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

    public void toggleSelect(FileItem it) {
        if (selected.contains(it.key())) selected.remove(it.key());
        else selected.add(it.key());
        // 勾选全部取消后自动退出多选状态，避免底部还停留在勾选工具栏
        selecting = !selected.isEmpty();
        notifyDataSetChanged();
        pane.refreshBigCard();
        act.onSelectionChanged(pane);
    }

    /** 点卡片右侧勾选框：未进入多选时直接选中该项（不清空其它已选项），已多选时切换 */
    public void clickCheck(FileItem it) {
        if (!selecting) {
            selecting = true;
            selected.add(it.key());
            notifyDataSetChanged();
            pane.refreshBigCard();
            act.onSelectionChanged(pane);
        } else {
            toggleSelect(it);
        }
    }

    public void selectAll() {
        selecting = true;
        selected.clear();
        for (FileItem it : items) selected.add(it.key());
        notifyDataSetChanged();
        pane.refreshBigCard();
        act.onSelectionChanged(pane);
    }

    public void clearSelection() {
        selected.clear();
        selecting = false;
        notifyDataSetChanged();
        pane.refreshBigCard();
        act.onSelectionChanged(pane);
    }

    public List<FileItem> selectedItems() {
        List<FileItem> out = new ArrayList<>();
        for (FileItem it : items) if (selected.contains(it.key())) out.add(it);
        return out;
    }

    static class Holder {
        boolean isGrid;
        View root;
        LinearLayout row;
        FrameLayout thumbBox;
        ImageView thumb;
        TextView icon;
        TextView name;
        TextView info;
        TextView check;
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
        row.setMinimumHeight(Ui.dp(act, 42));
        row.setPadding(Ui.dp(act, 6), Ui.dp(act, 3), Ui.dp(act, 4), Ui.dp(act, 3));
        row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout iconBox = new FrameLayout(act);
        iconBox.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 34), Ui.dp(act, 34)));
        ImageView thumb = new ImageView(act);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iconBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        EmojiTextView icon = new EmojiTextView(act);
        icon.setTextSize(15);
        Ui.styleEmoji(icon, true);
        iconBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(iconBox);

        LinearLayout textBox = new LinearLayout(act);
        textBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tbp.leftMargin = Ui.dp(act, 6);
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
        info.setEllipsize(TextUtils.TruncateAt.END);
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
        row.addView(check);

        h.root = row;
        h.row = row;
        h.thumbBox = iconBox;
        h.thumb = thumb;
        h.icon = icon;
        h.name = name;
        h.info = info;
        h.check = check;
        bindCheckListener(h, check);
        return h;
    }

    private Holder buildGrid() {
        Holder h = new Holder();
        h.isGrid = true;
        FrameLayout root = new FrameLayout(act);
        root.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setPadding(Ui.dp(act, 3), Ui.dp(act, 5), Ui.dp(act, 3), Ui.dp(act, 5));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout thumbBox = new FrameLayout(act);
        int boxSize = Ui.dp(act, 58);
        thumbBox.setLayoutParams(new LinearLayout.LayoutParams(boxSize, boxSize));
        ImageView thumb = new ImageView(act);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        EmojiTextView icon = new EmojiTextView(act);
        icon.setTextSize(23);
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
        cp.topMargin = Ui.dp(act, 2);
        cp.rightMargin = Ui.dp(act, 2);
        root.addView(check, cp);
        check.setClickable(true);

        h.root = root;
        h.thumbBox = thumbBox;
        h.thumb = thumb;
        h.icon = icon;
        h.name = name;
        h.info = info;
        h.check = check;
        bindCheckListener(h, check);
        return h;
    }

    private void bindCheckListener(final Holder h, TextView check) {
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Object tag = v.getTag();
                if (!(tag instanceof FileItem)) return;
                act.onPaneActivated(pane);
                clickCheck((FileItem) tag);
            }
        });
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
        // 文件大小 / 日期第二行信息：单列表、双列表（grid=false）与九宫格（grid=true）按「显示文件大小」开关统一渲染
        boolean showSize = Ui.showFileSize;
        String time = it.mtime > 0 ? Ui.fmtTime(it.mtime) : "";
        String infoTxt;
        if (it.isDir) {
            infoTxt = time.isEmpty() ? "文件夹" : time;
        } else if (grid) {
            if (showSize) infoTxt = Ui.fmtSize(it.size);
            else infoTxt = time;
        } else {
            if (showSize) infoTxt = Ui.fmtSize(it.size) + (time.isEmpty() ? "" : "   " + time);
            else infoTxt = time;
        }
        h.info.setText(infoTxt);

        boolean isSel = selected.contains(it.key());
        int bg;
        if (isSel) bg = Ui.COLOR_SELECT;
        else if (grid) bg = Ui.COLOR_BG;   // 九宫格统一用背景色：网络节点/共享目录不再带主题色底块（否则深色下 emoji 下面是蓝色）
        else if (it.isServerNode || it.isShareNode) bg = Ui.COLOR_SERVER_ROW_BG;
        else bg = position % 2 == 0 ? Ui.COLOR_BG : Ui.COLOR_ROW_ALT;
        h.root.setBackgroundColor(bg);

        h.check.setVisibility(View.VISIBLE);
        h.check.setText(isSel ? "✓" : "");
        h.check.setBackground(Ui.checkBoxBg(act, isSel));
        h.check.setTag(it);

        bindThumb(h, it);
        return h.root;
    }

    private void bindThumb(final Holder h, final FileItem it) {
        final ImageView iv = h.thumb;
        final TextView ic = h.icon;
        ic.setText(it.emoji());
        ic.setTextSize(grid ? 23 : 15);

        // Android/data、Android/obb 等应用数据目录：优先显示该包名对应应用的图标
        final String pkg = AppIconLoader.packageOf(it);
        if (pkg != null) {
            final int pad = Ui.dp(act, grid ? 4 : 2);
            final Bitmap cached = AppIconLoader.cached(pkg);
            if (cached != null) {
                iv.setTag("app:" + pkg);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                iv.setPadding(pad, pad, pad, pad);
                iv.setImageBitmap(cached);
                iv.setVisibility(View.VISIBLE);
                ic.setVisibility(View.GONE);
                return;
            }
            // 未命中缓存时先显示文件夹图标占位，后台加载完成后原位替换；未安装应用保持文件夹图标
            iv.setImageDrawable(null);
            iv.setVisibility(View.INVISIBLE);
            ic.setVisibility(View.VISIBLE);
            if (!AppIconLoader.isMissing(pkg)) {
                iv.setTag("app:" + pkg);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                iv.setPadding(pad, pad, pad, pad);
                AppIconLoader.request(pkg, new AppIconLoader.Callback() {
                    @Override
                    public void onIcon(String p, Bitmap bmp) {
                        if (bmp != null && ("app:" + p).equals(iv.getTag())) {
                            iv.setImageBitmap(bmp);
                            iv.setVisibility(View.VISIBLE);
                            ic.setVisibility(View.GONE);
                        }
                    }
                });
            } else {
                iv.setTag(null);
            }
            return;
        }

        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setPadding(0, 0, 0, 0);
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

    public static ColorDrawable divider(int color) {
        return new ColorDrawable(color);
    }
}
