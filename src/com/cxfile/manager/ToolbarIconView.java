package com.cxfile.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 顶部工具条图标：三条横杠（菜单）/ 三个方点（更多）/ 左右切换箭头（棱角硬朗，无圆角），纯 Canvas 绘制 */
public class ToolbarIconView extends View {
    public static final int ICON_MENU = 0;
    public static final int ICON_MORE = 1;
    public static final int ICON_BACK = 2;
    public static final int ICON_SWAP = 3;
    public static final int ICON_SEARCH = 4;

    private int icon = ICON_MENU;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public ToolbarIconView(Context c) {
        super(c);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        setClickable(true);
        setFocusable(true);
    }

    public void setIcon(int icon) {
        this.icon = icon;
        invalidate();
    }

    public void setIconColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float unit = Math.min(w, h);
        paint.setStyle(Paint.Style.FILL);
        if (icon == ICON_MENU) {
            // 三条直角横杠（矩形，无圆角）
            float barW = unit * 0.50f;
            float barH = Math.max(2.4f, unit * 0.085f);
            float gap = unit * 0.175f;
            float l = cx - barW / 2f;
            float r = cx + barW / 2f;
            canvas.drawRect(l, cy - gap - barH / 2f, r, cy - gap + barH / 2f, paint);
            canvas.drawRect(l, cy - barH / 2f, r, cy + barH / 2f, paint);
            canvas.drawRect(l, cy + gap - barH / 2f, r, cy + gap + barH / 2f, paint);
        } else if (icon == ICON_MORE) {
            // 三个方形点（直角，不再用圆点）
            float size = Math.max(3.2f, unit * 0.145f);
            float gap = unit * 0.195f;
            float hs = size / 2f;
            canvas.drawRect(cx - hs, cy - gap - hs, cx + hs, cy - gap + hs, paint);
            canvas.drawRect(cx - hs, cy - hs, cx + hs, cy + hs, paint);
            canvas.drawRect(cx - hs, cy + gap - hs, cx + hs, cy + gap + hs, paint);
        } else if (icon == ICON_BACK) {
            // 棱角返回箭头：斜接尖角、平头收尾
            float ax = unit * 0.16f;
            float ay = unit * 0.25f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2.4f, unit * 0.095f));
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStrokeJoin(Paint.Join.MITER);
            canvas.drawLine(cx + ax + unit * 0.03f, cy - ay, cx - ax, cy, paint);
            canvas.drawLine(cx - ax, cy, cx + ax + unit * 0.03f, cy + ay, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (icon == ICON_SWAP) {
            // 左右切换：两个棱角分明的实心箭头（上朝右、下朝左），平直边角
            float span = unit * 0.27f;
            float gap = unit * 0.135f;
            float shaft = Math.max(2.4f, unit * 0.085f);
            float headLen = unit * 0.16f;
            float headHalf = unit * 0.15f;

            float topY = cy - gap;
            Path p = new Path();
            p.moveTo(cx - span, topY - shaft / 2f);
            p.lineTo(cx + span - headLen, topY - shaft / 2f);
            p.lineTo(cx + span - headLen, topY - headHalf);
            p.lineTo(cx + span, topY);
            p.lineTo(cx + span - headLen, topY + headHalf);
            p.lineTo(cx + span - headLen, topY + shaft / 2f);
            p.lineTo(cx - span, topY + shaft / 2f);
            p.close();
            canvas.drawPath(p, paint);

            float botY = cy + gap;
            Path q = new Path();
            q.moveTo(cx + span, botY - shaft / 2f);
            q.lineTo(cx - span + headLen, botY - shaft / 2f);
            q.lineTo(cx - span + headLen, botY - headHalf);
            q.lineTo(cx - span, botY);
            q.lineTo(cx - span + headLen, botY + headHalf);
            q.lineTo(cx - span + headLen, botY + shaft / 2f);
            q.lineTo(cx + span, botY + shaft / 2f);
            q.close();
            canvas.drawPath(q, paint);
        } else if (icon == ICON_SEARCH) {
            // 棱角放大镜：方形镜框（直角描边）+ 斜向直柄，平头收尾
            float lensSize = unit * 0.30f;
            float l = cx - unit * 0.21f;
            float t = cy - unit * 0.23f;
            float sw = Math.max(2.4f, unit * 0.09f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(sw);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStrokeJoin(Paint.Join.MITER);
            canvas.drawRect(l, t, l + lensSize, t + lensSize, paint);
            float hx1 = l + lensSize - sw * 0.4f;
            float hy1 = t + lensSize - sw * 0.4f;
            float hx2 = cx + unit * 0.26f;
            float hy2 = cy + unit * 0.25f;
            paint.setStrokeWidth(sw * 1.25f);
            canvas.drawLine(hx1, hy1, hx2, hy2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
