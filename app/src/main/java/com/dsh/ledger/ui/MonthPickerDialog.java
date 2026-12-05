package com.dsh.ledger.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;

/**
 * 选择年月。明细页 / 统计页点导航栏中间的月份数字时弹出。
 *
 * <p>为什么点数字而不是另加一个按钮：导航栏右侧的位置已经被「‹ 26年12月 ›」占满
 * （168dp），再塞一个入口就得压缩箭头或者月份，正是上一版右箭头被裁的原因。
 * 数字本身就是这一屏"当前看的是哪个月"的表态，点它改它，是最省一层的交互。
 *
 * <p>为什么不用 {@link android.app.DatePickerDialog}：那是选"某一天"的控件，
 * 12 个月的日历里月份是被日期夹带的，选月要点到一个具体的日才算数；
 * 这里只需要年 + 月两维，网格更直接，也不会让人误以为要选日。
 *
 * <p>选中后立即生效并关闭，不设「确定」——多按一次没有换到任何信息。
 */
public final class MonthPickerDialog {

    public interface OnPick {
        /** @param month 1~12 */
        void onPick(int year, int month);
    }

    private static final int COLS = 3;
    private static final float CELL_H_DP = 48;

    private MonthPickerDialog() {
    }

    /**
     * 把「相对本月的偏移」换算成年 + 月。明细页 / 统计页内部用 monthOffset 记月份，
     * 界面要显示成 2026 年 12 月，两边必须能互转。
     */
    public static int[] ymOf(int monthOffset) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MONTH, monthOffset);
        return new int[]{c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1};
    }

    /** 年 + 月 → 相对本月的偏移（负数表示往前）。 */
    public static int offsetOf(int year, int month) {
        Calendar now = Calendar.getInstance();
        int ny = now.get(Calendar.YEAR);
        int nm = now.get(Calendar.MONTH) + 1;
        return (year - ny) * 12 + (month - nm);
    }

    public static void show(final Activity act, int year, int month, final OnPick cb) {
        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = Ui.col(act);
        panel.setBackground(Ui.round(Ui.CARD, act, 16));
        Ui.padding(panel, 18, 18, 18, 16, act);

        // ---------- 标题 ----------
        LinearLayout head = Ui.row(act);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.bold(act, "选择年月", 17, Ui.TEXT);
        head.addView(title, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        panel.addView(head, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        panel.addView(Ui.spacer(act, 8));

        // ---------- 年份行：‹ 2026 › ----------
        final int[] state = new int[]{year, month};

        final LinearLayout yearRow = Ui.row(act);
        yearRow.setGravity(Gravity.CENTER_VERTICAL);
        // 上下各一条发丝线，把年份行读成一个独立的步进器
        yearRow.setBackground(Ui.round(Ui.BG, act, 12));
        Ui.padding(yearRow, 2, 2, 2, 2, act);

        final TextView yearTv = Ui.bold(act, String.valueOf(state[0]), 20, Ui.TEXT);
        yearTv.setGravity(Gravity.CENTER);
        Ui.mono(yearTv);

        View.OnClickListener yearStep = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int delta = (Integer) v.getTag();
                state[0] += delta;
                yearTv.setText(String.valueOf(state[0]));
            }
        };

        TextView yPrev = arrow(act, "\u2039", yearStep, -1);
        TextView yNext = arrow(act, "\u203A", yearStep, 1);
        yearRow.addView(yPrev, Ui.lp(act, 48, 48));
        yearRow.addView(yearTv, Ui.lpW(act, 0, 48, 1));
        yearRow.addView(yNext, Ui.lp(act, 48, 48));
        panel.addView(yearRow, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT, 52));

        panel.addView(Ui.spacer(act, 12));

        // ---------- 月份网格 3 × 4 ----------
        LinearLayout grid = Ui.col(act);
        final TextView[][] cells = new TextView[4][COLS];
        for (int row = 0; row < 4; row++) {
            LinearLayout line = Ui.row(act);
            for (int col = 0; col < COLS; col++) {
                final int m = row * COLS + col + 1;
                TextView cell = Ui.bold(act, m + "月", 17, Ui.TEXT);
                cell.setGravity(Gravity.CENTER);
                Ui.mono(cell);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        cb.onPick(state[0], m);
                        dlg.dismiss();
                    }
                });
                Ui.pressable(cell);
                LinearLayout.LayoutParams clp = Ui.lpW(act, 0, Ui.dp(act, CELL_H_DP), 1);
                clp.leftMargin = Ui.dp(act, col == 0 ? 0 : 4);
                clp.rightMargin = Ui.dp(act, col == COLS - 1 ? 0 : 4);
                clp.topMargin = Ui.dp(act, row == 0 ? 0 : 8);
                line.addView(cell, clp);
                cells[row][col] = cell;
            }
            grid.addView(line, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        panel.addView(grid);

        paint(cells, state[1]);

        panel.addView(Ui.spacer(act, 16));

        // ---------- 取消 ----------
        TextView cancel = Ui.tv(act, "取消", 17, Ui.SUB);
        cancel.setGravity(Gravity.CENTER);
        cancel.setBackground(Ui.round(Ui.BG, act, 12));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        Ui.pressable(cancel);
        panel.addView(cancel, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT, 48));

        dlg.setContentView(panel);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 64),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        // show() 之后窗口才有真实尺寸，宽度要在这一步再压一次，否则会被主题的默认宽度覆盖
        if (w != null) {
            w.setLayout(act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 64),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /**
     * 选中态不只用颜色标：换底色的同时加粗、并在文字前加「✓」，
     * 灰度屏或色觉差异下依然分辨得出选的是哪一个。
     */
    private static void paint(TextView[][] cells, int month) {
        for (int row = 0; row < cells.length; row++) {
            for (int col = 0; col < cells[row].length; col++) {
                int m = row * COLS + col + 1;
                TextView cell = cells[row][col];
                if (m == month) {
                    cell.setText("\u2713 " + m + "月");
                    cell.setTextColor(Ui.CARD);
                    cell.setBackground(Ui.round(Ui.TINT, cell.getContext(), 12));
                } else {
                    cell.setText(m + "月");
                    cell.setTextColor(Ui.TEXT);
                    cell.setBackground(Ui.round(Ui.FILL, cell.getContext(), 12));
                }
            }
        }
    }

    private static TextView arrow(Activity act, String glyph, View.OnClickListener l, int tag) {
        TextView t = Ui.tv(act, glyph, 22, Ui.TINT);
        t.setGravity(Gravity.CENTER);
        Ui.mono(t);
        t.setIncludeFontPadding(false);
        t.setMinWidth(Ui.dp(act, 48));
        t.setMinimumWidth(Ui.dp(act, 48));
        t.setTag(tag);
        t.setOnClickListener(l);
        Ui.selectable(t);
        return t;
    }
}
