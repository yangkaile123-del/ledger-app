package com.dsh.ledger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/**
 * 近 N 个月的支出/收入柱状图（自绘，无第三方依赖）。
 *
 * 视觉约定照 iOS 的图表语言：
 * - 支出用 systemBlue、收入用 systemGreen，柱顶 3dp 圆角、柱底贴齐基线；
 * - 基线只有一条实线，其余水平参考线一律不发 —— 柱子本身已经说明了高度；
 * - 刻度标签 11pt 灰色、只在底部出现，不画数字轴，避免"数据表化"；
 * - 所有柱子用同一比例尺，比较的是真实倍数而不是"归一化后的感觉"。
 *
 * 这里不做入场动画的逐帧插值：柱高是功能性信息，
 * 让它在 2 帧内到位比让它长出来更符合"数字不表演"的约定。
 */
public class MonthChartView extends View {

    private long[] expense = new long[0];
    private long[] income = new long[0];
    private String[] labels = new String[0];

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float density = 1f;

    public MonthChartView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;

        textPaint.setColor(Ui.SUB);
        textPaint.setTextSize(11 * density);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.MONOSPACE);
        textPaint.setAntiAlias(true);

        basePaint.setColor(Ui.SEPARATOR);
        basePaint.setStrokeWidth(Math.max(1f, 0.5f * density));
        basePaint.setAntiAlias(true);
    }

    public void setData(long[] expense, long[] income, String[] labels) {
        this.expense = expense == null ? new long[0] : expense;
        this.income = income == null ? new long[0] : income;
        this.labels = labels == null ? new String[0] : labels;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = Math.min(expense.length, labels.length);
        if (n == 0) return;

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padTop = 10 * density;
        float labelH = 20 * density;
        float chartH = h - padTop - labelH;
        if (chartH <= 0) return;

        long max = 1;
        for (int i = 0; i < n; i++) {
            if (expense[i] > max) max = expense[i];
            if (i < income.length && income[i] > max) max = income[i];
        }

        float base = padTop + chartH;
        float groupW = (float) w / n;
        float barW = Math.min(14 * density, groupW * 0.20f);
        float gap = 3 * density;
        float radius = 3 * density;

        for (int i = 0; i < n; i++) {
            float cx = groupW * i + groupW / 2f;

            float eh = chartH * (float) expense[i] / max;
            if (eh > 0.5f) {
                barPaint.setColor(Ui.TINT);
                float left = cx - barW - gap / 2f;
                float top = base - eh;
                float right = cx - gap / 2f;
                // 顶角圆、底角方：柱子是"从基线长出来的"，底部不该有缝隙
                canvas.drawRoundRect(left, top, right, base, radius, radius, barPaint);
                canvas.drawRect(left, base - radius, right, base, barPaint);
            }

            long inc = i < income.length ? income[i] : 0;
            float ih = chartH * (float) inc / max;
            if (ih > 0.5f) {
                barPaint.setColor(Ui.GREEN);
                float left = cx + gap / 2f;
                float right = cx + barW + gap / 2f;
                float top = base - ih;
                canvas.drawRoundRect(left, top, right, base, radius, radius, barPaint);
                canvas.drawRect(left, base - radius, right, base, barPaint);
            }

            // 基线：只在整张图上画一次，但标签按组居中
            canvas.drawText(labels[i], cx, h - 4 * density, textPaint);
        }

        canvas.drawLine(0, base, w, base, basePaint);
    }
}
