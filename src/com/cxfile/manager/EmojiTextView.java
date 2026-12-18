package com.cxfile.manager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;

/** 彩色 emoji 专用 TextView：渲染后提高饱和度与对比度，避免浅色主题下发灰发淡 */
public class EmojiTextView extends TextView {
    private static final int CACHE_MAX = 96;
    private static final LinkedHashMap<String, Bitmap> CACHE =
            new LinkedHashMap<String, Bitmap>(CACHE_MAX, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    if (size() > CACHE_MAX) {
                        Bitmap b = eldest.getValue();
                        if (b != null && !b.isRecycled()) b.recycle();
                        return true;
                    }
                    return false;
                }
            };

    private final Paint drawPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();

    public EmojiTextView(Context c) {
        super(c);
        setIncludeFontPadding(false);
        setPadding(0, 0, 0, 0);
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(1.08f);
        ColorMatrix contrast = new ColorMatrix(new float[]{
                1.01f, 0f, 0f, 0f, -1f,
                0f, 1.01f, 0f, 0f, -1f,
                0f, 0f, 1.01f, 0f, -1f,
                0f, 0f, 0f, 1f, 0f
        });
        sat.postConcat(contrast);
        drawPaint.setColorFilter(new ColorMatrixColorFilter(sat));
    }

    private Bitmap emojiBitmap(String text, int sizePx) {
        String key = sizePx + "|" + text;
        synchronized (CACHE) {
            Bitmap hit = CACHE.get(key);
            if (hit != null && !hit.isRecycled()) return hit;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(sizePx);
        Paint.FontMetrics fm = p.getFontMetrics();
        int pad = Math.max(2, sizePx / 10);
        int w = Math.max(1, (int) Math.ceil(p.measureText(text)) + pad * 2);
        int h = Math.max(1, (int) Math.ceil(fm.descent - fm.ascent) + pad * 2);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        p.setColor(Color.BLACK);
        c.drawText(text, pad, pad - fm.ascent, p);
        synchronized (CACHE) {
            CACHE.put(key, bmp);
        }
        return bmp;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        CharSequence cs = getText();
        if (cs == null || cs.length() == 0) {
            super.onDraw(canvas);
            return;
        }
        String text = cs.toString();
        int sizePx = Math.max(1, Math.round(getTextSize()));
        Bitmap bmp = emojiBitmap(text, sizePx);
        if (bmp == null || bmp.isRecycled()) {
            super.onDraw(canvas);
            return;
        }
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        float availH = getHeight() - getPaddingTop() - getPaddingBottom();
        if (availW <= 0 || availH <= 0) return;
        float scale = Math.min(1f, Math.min(availW / bmp.getWidth(), availH / bmp.getHeight()));
        // 小尺寸下保留充足视觉占比，避免被灰底衬托得更小
        float dw = bmp.getWidth() * scale;
        float dh = bmp.getHeight() * scale;
        float left = getPaddingLeft() + (availW - dw) / 2f;
        float top = getPaddingTop() + (availH - dh) / 2f;
        srcRect.set(0, 0, bmp.getWidth(), bmp.getHeight());
        dstRect.set(left, top, left + dw, top + dh);
        canvas.drawBitmap(bmp, srcRect, dstRect, drawPaint);
    }
}
