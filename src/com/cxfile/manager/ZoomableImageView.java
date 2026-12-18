package com.cxfile.manager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/**
 * 可缩放 / 拖动的图片视图：
 *  - 双指捏合缩放（1x ~ 8x）
 *  - 双击在 1x 与 2.5x 之间切换，放大后单指拖动平移
 *  - 未放大时单指水平拖动交给 SwipeListener 做上一张/下一张切换
 * 缩放基于 Matrix，切换图片时自动复位到适配屏幕（FIT_CENTER）。
 */
public class ZoomableImageView extends ImageView {

    public interface SwipeListener {
        void onSwipeMove(float dx);
        void onSwipeEnd(float dx);
        void onSwipeCancel();
    }

    private static final float MAX_ZOOM = 8f;
    private static final float DOUBLE_TAP_ZOOM = 2.5f;

    private final Matrix matrix = new Matrix();
    private final float[] vals = new float[9];
    private final float[] pt = new float[2];
    private final float slop;
    private float baseScale = 1f;
    private float rotationDeg = 0f;

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private SwipeListener swipeListener;

    private boolean inputLocked = false;
    private boolean scaling = false;
    private boolean swiping = false;
    private float downRawX = -1f;
    private float downRawY = -1f;
    private float swipeDx = 0f;

    public ZoomableImageView(Context context) {
        super(context);
        slop = 8f * context.getResources().getDisplayMetrics().density;
        setScaleType(ScaleType.MATRIX);
        setClickable(true);
        setImageMatrix(matrix);

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (inputLocked) return true;
                if (isZoomed()) {
                    resetZoom();
                } else {
                    zoomTo(DOUBLE_TAP_ZOOM, e.getX(), e.getY());
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (inputLocked) return true;
                if (scaling) return true;
                if (isZoomed()) {
                    panBy(-distanceX, -distanceY);
                    return true;
                }
                if (swipeListener == null || e2 == null || downRawX < 0) return true;
                float dx = e2.getRawX() - downRawX;
                float dy = e2.getRawY() - downRawY;
                if (!swiping) {
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                        swiping = true;
                    } else if (Math.abs(dy) > slop * 1.4f && Math.abs(dy) > Math.abs(dx)) {
                        return true; // 纵向滑动不处理
                    }
                }
                if (swiping) {
                    swipeDx = dx;
                    swipeListener.onSwipeMove(dx);
                }
                return true;
            }
        });
        gestureDetector.setIsLongpressEnabled(false);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                if (inputLocked) return false;
                cancelSwipe();
                scaling = true;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (inputLocked) return true;
                scaleBy(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                scaling = false;
                constrain();
            }
        });
    }

    public void setSwipeListener(SwipeListener l) {
        swipeListener = l;
    }

    public void setInputLocked(boolean locked) {
        inputLocked = locked;
        if (locked && swiping) {
            swiping = false;
        }
    }

    public void resetZoom() {
        matrix.reset();
        applyBaseMatrix();
    }

    public void setRotationDegrees(float deg) {
        float d = deg % 360f;
        if (d < 0f) d += 360f;
        rotationDeg = d;
        resetZoom();
    }

    public float getRotationDegrees() {
        return rotationDeg;
    }

    public void rotateBy(float deltaDeg) {
        setRotationDegrees(rotationDeg + deltaDeg);
    }

    public void zoomIn() {
        scaleBy(1.25f, getWidth() / 2f, getHeight() / 2f);
    }

    public void zoomOut() {
        scaleBy(0.8f, getWidth() / 2f, getHeight() / 2f);
    }

    public void fitToScreen() {
        resetZoom();
    }

    public boolean isZoomed() {
        if (baseScale <= 0f) return false;
        float s = currentAbsScale();
        return s > baseScale * 1.02f;
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        resetZoom();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyBaseMatrix();
    }

    private void applyBaseMatrix() {
        Drawable d = getDrawable();
        int vw = getWidth();
        int vh = getHeight();
        if (d == null || vw <= 0 || vh <= 0) {
            matrix.reset();
            setImageMatrix(matrix);
            baseScale = 1f;
            return;
        }
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) {
            matrix.reset();
            setImageMatrix(matrix);
            baseScale = 1f;
            return;
        }
        boolean swap = isQuarterTurn();
        float rw = swap ? dh : dw;
        float rh = swap ? dw : dh;
        float s = Math.min((float) vw / rw, (float) vh / rh);
        baseScale = s;
        matrix.reset();
        matrix.postTranslate(-dw / 2f, -dh / 2f);
        matrix.postRotate(rotationDeg);
        matrix.postScale(s, s);
        matrix.postTranslate(vw / 2f, vh / 2f);
        setImageMatrix(matrix);
    }

    private boolean isQuarterTurn() {
        int r = Math.round(rotationDeg / 90f) * 90;
        r %= 360;
        if (r < 0) r += 360;
        return r == 90 || r == 270;
    }

    private float currentAbsScale() {
        matrix.getValues(vals);
        return (float) Math.hypot(vals[0], vals[3]);
    }

    private void scaleBy(float factor, float fx, float fy) {
        if (baseScale <= 0f) return;
        float cur = currentAbsScale();
        if (cur <= 0f) return;
        float min = baseScale;
        float max = baseScale * MAX_ZOOM;
        float target = Math.max(min, Math.min(max, cur * factor));
        float f = target / cur;
        if (Math.abs(f - 1f) < 0.0001f) return;
        matrix.postScale(f, f, fx, fy);
        constrain();
    }

    private void zoomTo(float zoom, float fx, float fy) {
        if (baseScale <= 0f) return;
        float cur = currentAbsScale();
        if (cur <= 0f) return;
        float target = baseScale * Math.max(1f, Math.min(MAX_ZOOM, zoom));
        float f = target / cur;
        matrix.postScale(f, f, fx, fy);
        constrain();
    }

    private void panBy(float dx, float dy) {
        matrix.postTranslate(dx, dy);
        constrain();
    }

    /** 约束内容不超出边界；小于视图时自动居中。 */
    private void constrain() {
        Drawable d = getDrawable();
        int vw = getWidth();
        int vh = getHeight();
        if (d == null || vw <= 0 || vh <= 0) return;
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;
        float s = currentAbsScale();
        if (s <= 0f) return;
        boolean swap = isQuarterTurn();
        float bw = (swap ? dh : dw) * s;
        float bh = (swap ? dw : dh) * s;
        pt[0] = dw / 2f;
        pt[1] = dh / 2f;
        matrix.mapPoints(pt);
        float cx = pt[0], cy = pt[1];
        float targetCx;
        if (bw <= vw + 0.5f) {
            targetCx = vw / 2f;
        } else {
            float half = bw / 2f;
            targetCx = Math.max(vw - half, Math.min(half, cx));
        }
        float targetCy;
        if (bh <= vh + 0.5f) {
            targetCy = vh / 2f;
        } else {
            float half = bh / 2f;
            targetCy = Math.max(vh - half, Math.min(half, cy));
        }
        float dx = targetCx - cx;
        float dy = targetCy - cy;
        if (Math.abs(dx) > 0.01f || Math.abs(dy) > 0.01f) {
            matrix.postTranslate(dx, dy);
        }
        setImageMatrix(matrix);
    }

    private void cancelSwipe() {
        if (swiping) {
            swiping = false;
            if (swipeListener != null) swipeListener.onSwipeCancel();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downRawX = ev.getRawX();
            downRawY = ev.getRawY();
            swiping = false;
            swipeDx = 0f;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            cancelSwipe();
        }
        if (!inputLocked) {
            scaleDetector.onTouchEvent(ev);
            gestureDetector.onTouchEvent(ev);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (swiping) {
                swiping = false;
                if (swipeListener != null) {
                    if (action == MotionEvent.ACTION_UP && !inputLocked) {
                        swipeListener.onSwipeEnd(swipeDx);
                    } else {
                        swipeListener.onSwipeCancel();
                    }
                }
            }
            downRawX = -1f;
            downRawY = -1f;
            swipeDx = 0f;
        }
        return true;
    }
}