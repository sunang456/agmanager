package com.cxfile.manager;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 图片查看器底部直角工具栏（压缩包内预览复用）：旋转 / 缩小 / 放大 / 适应 */
public class ViewerBar {
    public static LinearLayout build(final Activity act, final ZoomableImageView image) {
        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setBackgroundColor(0xCC000000);
        bar.setPadding(Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 4));

        bar.addView(makeBtn(act, "旋转", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.rotateBy(90f);
            }
        }));
        bar.addView(makeBtn(act, "－", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.zoomOut();
            }
        }));
        bar.addView(makeBtn(act, "＋", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.zoomIn();
            }
        }));
        bar.addView(makeBtn(act, "适应", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                image.fitToScreen();
            }
        }));
        return bar;
    }

    private static TextView makeBtn(Activity act, String label, View.OnClickListener l) {
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextSize(11.5f);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setClickable(true);
        t.setPadding(0, Ui.dp(act, 7), 0, Ui.dp(act, 7));
        t.setBackground(Ui.roundBg(0xFF171717, 0x44FFFFFF, 0, act));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(act, 2);
        lp.rightMargin = Ui.dp(act, 2);
        t.setLayoutParams(lp);
        return t;
    }
}
