package com.cxfile.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 播放器底栏图标：纯 Canvas 绘制三角形播放 / 两条竖线暂停 / 上一首 / 下一首，避免字体缺符号 */
public class PlaybackIconView extends View {
    public static final int ICON_PLAY = 0;
    public static final int ICON_PAUSE = 1;
    public static final int ICON_PREV = 2;
    public static final int ICON_NEXT = 3;

    private int icon = ICON_PLAY;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public PlaybackIconView(Context c) {
        super(c);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.FILL);
        setClickable(true);
        setFocusable(true);
    }

    public void setIcon(int icon) {
        if (this.icon == icon) return;
        this.icon = icon;
        invalidate();
    }

    public int getIcon() {
        return icon;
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
        float s = Math.min(w, h) * 0.52f;
        if (icon == ICON_PLAY) {
            Path p = new Path();
            float halfH = s * 0.58f;
            float left = cx - s * 0.38f;
            float right = cx + s * 0.48f;
            p.moveTo(left, cy - halfH);
            p.lineTo(right, cy);
            p.lineTo(left, cy + halfH);
            p.close();
            canvas.drawPath(p, paint);
        } else if (icon == ICON_PAUSE) {
            float barW = s * 0.24f;
            float gap = s * 0.20f;
            float top = cy - s * 0.56f;
            float bottom = cy + s * 0.56f;
            canvas.drawRect(cx - gap / 2f - barW, top, cx - gap / 2f, bottom, paint);
            canvas.drawRect(cx + gap / 2f, top, cx + gap / 2f + barW, bottom, paint);
        } else if (icon == ICON_PREV) {
            float half = s * 0.44f;
            float barW = s * 0.16f;
            float left = cx - s * 0.55f;
            float top = cy - half;
            float bottom = cy + half;
            canvas.drawRect(left, top, left + barW, bottom, paint);
            float tipX = left + barW + s * 0.09f;
            float baseX = cx + s * 0.46f;
            Path p = new Path();
            p.moveTo(baseX, cy - half * 1.08f);
            p.lineTo(tipX, cy);
            p.lineTo(baseX, cy + half * 1.08f);
            p.close();
            canvas.drawPath(p, paint);
        } else if (icon == ICON_NEXT) {
            float half = s * 0.44f;
            float barW = s * 0.16f;
            float right = cx + s * 0.55f;
            float top = cy - half;
            float bottom = cy + half;
            canvas.drawRect(right - barW, top, right, bottom, paint);
            float tipX = right - barW - s * 0.09f;
            float baseX = cx - s * 0.46f;
            Path p = new Path();
            p.moveTo(baseX, cy - half * 1.08f);
            p.lineTo(tipX, cy);
            p.lineTo(baseX, cy + half * 1.08f);
            p.close();
            canvas.drawPath(p, paint);
        }
    }
}
