package com.cxfile.manager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 圆形底 + 居中折线箭头按钮。
 * 箭头用 Canvas 几何绘制，包围盒中心与圆心严格重合，不依赖字体基线，避免 ‹ / › 字形上下偏移。
 */
public class ChevronView extends View {
    private final boolean left;
    private final Paint circleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chevron = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density;

    public ChevronView(Context context, boolean left) {
        super(context);
        this.left = left;
        density = context.getResources().getDisplayMetrics().density;
        circleFill.setStyle(Paint.Style.FILL);
        circleFill.setColor(0x66000000);
        circleStroke.setStyle(Paint.Style.STROKE);
        circleStroke.setStrokeWidth(Math.max(1f, dp(1)));
        circleStroke.setColor(0x55FFFFFF);
        chevron.setStyle(Paint.Style.STROKE);
        chevron.setStrokeWidth(dp(2.8f));
        chevron.setColor(0xFFFFFFFF);
        chevron.setStrokeCap(Paint.Cap.ROUND);
        chevron.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
        setFocusable(true);
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(1f);
        canvas.drawCircle(cx, cy, r, circleFill);
        canvas.drawCircle(cx, cy, r, circleStroke);

        float arm = dp(7.5f);      // 上下对称的半高
        float depth = dp(4.6f);    // 箭头尖端相对两端的水平偏移
        path.reset();
        if (left) {
            path.moveTo(cx + depth, cy - arm);
            path.lineTo(cx - depth, cy);
            path.lineTo(cx + depth, cy + arm);
        } else {
            path.moveTo(cx - depth, cy - arm);
            path.lineTo(cx + depth, cy);
            path.lineTo(cx - depth, cy + arm);
        }
        canvas.drawPath(path, chevron);
    }
}