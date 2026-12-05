package com.dsh.ledger.ui;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 底部 Tab（UITabBar 的形态）。
 *
 * iOS 的 tab bar 是：
 * - 56dp 高，白底/半透明白底，顶部一条 0.5dp 发丝线（没有投影）；
 * - 图标在上、10pt 标签在下；选中态是 tint 色，未选中是次级灰；
 * - 高频点击，所以按下不缩放、不位移；只有颜色切换，切换即时生效。
 *
 * 这里没有图标资源（工程不引第三方库也不画 PNG），
 * 于是用自绘的极简符号代替：一枚硬币（记一笔）、三条横线（明细）、三根柱（统计）、一个人形（我的）。
 * 符号只承担"形状记忆"，意义由下面的 10pt 文字给出——颜色不单独承载信息。
 */
public class TabBar extends LinearLayout {

    public interface OnSelect {
        void onSelect(int index);
    }

    private static final int TAB_ENTRY = 0;
    private static final int TAB_DETAIL = 1;
    private static final int TAB_STATS = 2;
    private static final int TAB_MINE = 3;
    private static final int COUNT = 4;

    private final Activity act;
    private final TabItem[] items = new TabItem[COUNT];
    private OnSelect listener;
    private int current = 0;

    public TabBar(Activity a) {
        super(a);
        this.act = a;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(Ui.BAR);

        String[] labels = {"记一笔", "明细", "统计", "我的"};
        for (int i = 0; i < COUNT; i++) {
            final int idx = i;
            TabItem item = new TabItem(act, i, labels[i]);
            item.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (listener != null && idx != current) listener.onSelect(idx);
                }
            });
            addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            items[i] = item;
        }
        setSelected(0);
    }

    public void setOnSelect(OnSelect l) {
        this.listener = l;
    }

    public void setSelected(int index) {
        current = index;
        for (int i = 0; i < items.length; i++) {
            items[i].setOn(i == index);
        }
    }

    /** 选中态只有颜色变化：高频操作，不加缩放与位移。 */
    private static class TabItem extends LinearLayout {
        private final Glyph glyph;
        private final TextView label;

        TabItem(Activity a, int index, String text) {
            super(a);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);

            glyph = new Glyph(a, index);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22));
            addView(glyph, glp);

            label = Ui.tv(a, text, 10, Ui.SUB);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = Ui.dp(a, 3);
            addView(label, llp);
        }

        void setOn(boolean on) {
            int c = on ? Ui.TINT : Ui.SUB;
            glyph.setTint(c);
            label.setTextColor(c);
        }
    }

    /** 22dp 的自绘符号，只保留可辨识的轮廓。 */
    private static class Glyph extends View {
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int tint = Ui.SUB;

        Glyph(Activity a, int kind) {
            super(a);
            this.kind = kind;
            p.setStyle(Paint.Style.FILL);
            p.setColor(tint);
        }

        void setTint(int c) {
            tint = c;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            p.setColor(tint);

            if (kind == TAB_ENTRY) {
                // 一枚硬币：外圈 + 中竖线，指向"记一笔"
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.8f * getResources().getDisplayMetrics().density);
                float r = Math.min(w, h) * 0.32f;
                canvas.drawCircle(cx, cy, r, p);
                canvas.drawLine(cx, cy - r * 0.5f, cx, cy + r * 0.5f, p);
            } else if (kind == TAB_DETAIL) {
                // 三条不等长的横线：流水列表
                p.setStyle(Paint.Style.FILL);
                float d = getResources().getDisplayMetrics().density;
                float hh = 1.8f * d;
                float left = w * 0.22f, right = w * 0.78f;
                canvas.drawRoundRect(left, cy - 6 * d, right, cy - 6 * d + hh, hh, hh, p);
                canvas.drawRoundRect(left, cy - hh / 2f, right * 0.86f, cy - hh / 2f + hh, hh, hh, p);
                canvas.drawRoundRect(left, cy + 6 * d - hh, right * 0.66f, cy + 6 * d, hh, hh, p);
            } else if (kind == TAB_STATS) {
                // 三根柱子：统计
                p.setStyle(Paint.Style.FILL);
                float d = getResources().getDisplayMetrics().density;
                float bw = 3.4f * d;
                float base = cy + h * 0.26f;
                float[] heights = {10f * d, 15f * d, 7f * d};
                for (int i = 0; i < 3; i++) {
                    float left = cx + (i - 1) * 6f * d - bw / 2f;
                    canvas.drawRoundRect(left, base - heights[i], left + bw, base, bw / 2f, bw / 2f, p);
                }
            } else {
                // 一个人形：头 + 肩。用描边画，和"记一笔"的硬币圈同一笔画风格
                p.setStyle(Paint.Style.STROKE);
                float d = getResources().getDisplayMetrics().density;
                p.setStrokeWidth(1.8f * d);
                float m = Math.min(w, h);
                canvas.drawCircle(cx, cy - m * 0.17f, m * 0.155f, p);
                RectF rect = new RectF(cx - m * 0.30f, cy + m * 0.06f, cx + m * 0.30f, cy + m * 0.06f + m * 0.48f);
                canvas.drawArc(rect, 200f, 140f, false, p);
            }
        }
    }

    /**
     * 顶部分隔线：单独一个 0.5dp 的 View 贴在 tab bar 上方。
     * 用 elevation 也能画，但会带一圈阴影，iOS 的 tab bar 只有一根发丝线。
     */
    public static View topHairline(Activity a) {
        View v = new View(a);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(a, 0.5f))));
        return v;
    }
}
