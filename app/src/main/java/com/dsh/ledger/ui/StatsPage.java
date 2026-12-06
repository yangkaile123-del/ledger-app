package com.dsh.ledger.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.util.Dates;
import com.dsh.ledger.util.Money;

import java.util.List;
import java.util.Map;

/**
 * 统计：先看总数，再看渠道，再看分类，最后看趋势。
 *
 * <p>顺序是有意的——这是"合上眼睛问一句'这个月花在哪了'时的回答顺序"，
 * 而不是把能算的都摆出来。
 *
 * <h3>这一页修掉的排版问题（v1.0.4）</h3>
 * <ol>
 *   <li>渠道段第二行「支出 ¥x　收入 ¥y」原来左边带 weight、右边不带，右边一旦变长，
 *       左边的数字就会被压到只剩省略号。现在两段各自 weight=1、都带 ellipsize，
 *       谁长谁先省略，不会出现"一半全空一半全满"。</li>
 *   <li>分类行的百分比原来是固定 44dp 宽：三位数百分比（100%）加上长金额会顶破右边。
 *       现在百分比改成不占位的 13pt 尾随文本，金额固定右对齐并单行省略。</li>
 *   <li>分类标题右侧的合计金额原来右边距 32dp 靠硬撑，标题一长就把金额挤出去。
 *       现在标题 weight=1、金额独立，标题先省略。</li>
 *   <li>比例条的轨道用 FrameLayout + trackFill（必须如此，否则 LayoutParams 类型不匹配
 *       会让填充宽度退化成 WRAP_CONTENT，条子全空）。</li>
 * </ol>
 */
public class StatsPage extends BasePage {

    private int monthOffset = 0;
    private final Db db;

    private TextView monthLabel;
    private LinearLayout content;

    public StatsPage(Activity a) {
        super(a, "统计", null);
        this.db = Db.get(a);
        build();
    }

    private void build() {
        body.removeAllViews();
        // 左右箭头各要 48dp 见方的点击区，导航栏从 44dp 抬到 48dp
        header.setBarHeight(48);
        header.setSubtitle(null);
        header.getLargeTitle().setText("统计");

        monthLabel = Ui.tv(act, Dates.shortYM(monthOffset), 17, Ui.TINT);
        monthLabel.setGravity(Gravity.CENTER);
        monthLabel.setSingleLine(true);
        monthLabel.setMinWidth(Ui.dp(act, 64));
        monthLabel.setMinEms(4);
        Ui.mono(monthLabel);
        // 点月份数字直接跳年/月：导航栏右侧已被「‹ ›」占满（168dp），
        // 再塞一个独立入口就得压缩箭头或月份，正是上一版右箭头被裁的成因
        monthLabel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMonthPicker();
            }
        });
        Ui.selectable(monthLabel);
        Ui.pressable(monthLabel);
        header.setTrailing(monthSwitcher());

        content = Ui.col(act);
        body.addView(content);

        attachTitleSlot();
        refresh();
    }

    /**
     * 与明细页同一套月份切换（v1.0.11 统一）：
     * 箭头 48×44 各自居中、等宽；月份 17pt 等宽、最小 64dp、两侧各 4dp。
     * 两页共用同一种摆法，切页时按钮位置不会跳。
     */
    /** 打开年月选择：选中后把 monthOffset 挪到那一月，按新年月重新查询并刷新。 */
    private void openMonthPicker() {
        int[] ym = MonthPickerDialog.ymOf(monthOffset);
        MonthPickerDialog.show(act, ym[0], ym[1], new MonthPickerDialog.OnPick() {
            @Override
            public void onPick(int year, int month) {
                monthOffset = MonthPickerDialog.offsetOf(year, month);
                refresh();
            }
        });
    }

    private View monthSwitcher() {
        LinearLayout box = Ui.row(act);
        box.setGravity(Gravity.CENTER_VERTICAL);

        TextView prev = Ui.tv(act, "\u2039", 22, Ui.TINT);
        prev.setGravity(Gravity.CENTER);
        Ui.mono(prev);
        prev.setIncludeFontPadding(false);
        prev.setMinWidth(Ui.dp(act, 48));
        prev.setMinimumWidth(Ui.dp(act, 48));
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                monthOffset--;
                refresh();
            }
        });
        Ui.selectable(prev);
        box.addView(prev, Ui.lp(act, 48, 48));

        LinearLayout.LayoutParams mlp = Ui.lp(act, ViewGroup.LayoutParams.WRAP_CONTENT, 48);
        mlp.leftMargin = Ui.dp(act, 4);
        mlp.rightMargin = Ui.dp(act, 4);
        box.addView(monthLabel, mlp);

        TextView next = Ui.tv(act, "\u203A", 22, Ui.TINT);
        next.setGravity(Gravity.CENTER);
        Ui.mono(next);
        next.setIncludeFontPadding(false);
        next.setMinWidth(Ui.dp(act, 48));
        next.setMinimumWidth(Ui.dp(act, 48));
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                monthOffset++;
                refresh();
            }
        });
        Ui.selectable(next);
        box.addView(next, Ui.lp(act, 48, 48));
        return box;
    }

    // ================= 数据 =================

    public void refresh() {
        content.removeAllViews();
        long from = Dates.monthStart(monthOffset);
        long to = Dates.monthEnd(monthOffset);
        monthLabel.setText(Dates.shortYM(monthOffset));

        long exp = db.sum(from, to, null, Cats.TYPE_EXPENSE);
        long inc = db.sum(from, to, null, Cats.TYPE_INCOME);

        content.addView(Ui.spacer(act, 6));
        content.addView(overview(exp, inc));
        content.addView(byChannel(from, to));
        content.addView(byCategory(from, to, Cats.TYPE_EXPENSE, 100));
        content.addView(byCategory(from, to, Cats.TYPE_INCOME, 220));
        content.addView(trend());
        content.addView(Ui.spacer(act, 24));

        if (!Ui.animationsOff(act)) {
            for (int i = 0; i < content.getChildCount(); i++) {
                View v = content.getChildAt(i);
                v.setAlpha(0f);
                v.animate().alpha(1f).setStartDelay(40L * i).setDuration(220).start();
            }
        }
        scrollToTop();
    }

    // ---------- 总览 ----------

    private View overview(long exp, long inc) {
        LinearLayout card = Ui.group(act);
        Ui.padding(card, 4, 14, 4, 14, act);

        LinearLayout r = Ui.row(act);
        r.setGravity(Gravity.TOP);
        r.addView(cell("支出", Money.fmt(exp), Ui.TEXT), Ui.lpW(act, 0, -2, 1));
        r.addView(cell("收入", Money.fmt(inc), Ui.TEXT), Ui.lpW(act, 0, -2, 1));
        long bal = inc - exp;
        r.addView(cell("结余", (bal < 0 ? "\u2212" : "") + Money.fmt(Math.abs(bal)),
                bal < 0 ? Ui.RED : Ui.TEXT), Ui.lpW(act, 0, -2, 1));
        card.addView(r);

        LinearLayout wrap = Ui.col(act);
        wrap.addView(card);
        Ui.padding(wrap, 16, 0, 16, 0, act);
        return wrap;
    }

    private LinearLayout cell(String label, String value, int color) {
        LinearLayout c = Ui.col(act);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView l = Ui.tv(act, label, 13, Ui.SUB);
        l.setGravity(Gravity.CENTER);
        c.addView(l);

        TextView v = Ui.amountBold(act, value, 17, color);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            v.setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        LinearLayout.LayoutParams lp = Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT, -2);
        lp.topMargin = Ui.dp(act, 2);
        c.addView(v, lp);
        return c;
    }

    // ---------- 渠道对比 ----------

    private View byChannel(long from, long to) {
        LinearLayout sec = Ui.col(act);
        // 口径写进标题：百分比只按支出算，收入不参与分母（原来两者混算，占比没有意义）
        sec.addView(Ui.sectionHeader(act, "渠道 · 支出占比"));

        Map<String, long[]> map = db.sumByChannel(from, to);
        long total = 0;
        for (long[] v : map.values()) total += v[0];

        LinearLayout card = Ui.group(act);
        Ui.padding(card, 16, 14, 16, 16, act);

        int barIndex = 0;
        for (Cats.Channel ch : Cats.CHANNELS) {
            long[] pair = map.get(ch.key);
            if (pair == null) pair = new long[]{0, 0};
            if (barIndex > 0) card.addView(Ui.spacer(act, 16));

            LinearLayout head = Ui.row(act);
            View dot = Ui.dot(act, ch.color, 8);
            LinearLayout.LayoutParams dlp = Ui.lp(act, 8, 8);
            dlp.rightMargin = Ui.dp(act, 8);
            head.addView(dot, dlp);

            TextView name = Ui.tv(act, ch.label, 15, Ui.TEXT);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            head.addView(name, Ui.lpW(act, 0, -2, 1));

            int pct = total == 0 ? 0 : Math.round(pair[0] * 100f / total);
            TextView ratio = Ui.mono(Ui.tv(act, pct + "%", 15, Ui.SUB));
            ratio.setSingleLine(true);
            head.addView(ratio, Ui.lp(act, -2, -2));
            card.addView(head);

            // 两段金额各占一半权重：谁长谁先省略，不会一边吞掉另一边
            LinearLayout line2 = Ui.row(act);
            LinearLayout.LayoutParams l2lp = Ui.lp(act, -1, -2);
            l2lp.topMargin = Ui.dp(act, 6);
            TextView expTv = Ui.amount(act, "支出 ¥" + Money.fmt(pair[0]), 13, Ui.SUB);
            expTv.setSingleLine(true);
            expTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line2.addView(expTv, Ui.lpW(act, 0, -2, 1));

            TextView incTv = Ui.amount(act, "收入 ¥" + Money.fmt(pair[1]), 13, Ui.SUB);
            incTv.setSingleLine(true);
            incTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            incTv.setGravity(Gravity.END);
            line2.addView(incTv, Ui.lpW(act, 0, -2, 1));
            card.addView(line2, l2lp);

            float ratio01 = total == 0 ? 0f : pair[0] * 1f / total;
            FrameLayout track = Ui.track(act, 8);
            View fill = Ui.trackFill(act, ch.color, 8);
            track.addView(fill);
            LinearLayout.LayoutParams tlp = Ui.lp(act, -1, 8);
            tlp.topMargin = Ui.dp(act, 10);
            card.addView(track, tlp);
            if (!Ui.animationsOff(act)) Ui.growBar(fill, ratio01, 60 + 60 * barIndex);

            barIndex++;
        }

        sec.addView(Ui.inset(act, card));
        return sec;
    }

    // ---------- 分类排行（支出 / 收入各一份） ----------

    private View byCategory(long from, long to, String type, int delayBase) {
        LinearLayout sec = Ui.col(act);

        LinearLayout headRow = Ui.row(act);
        boolean expense = Cats.isExpense(type);
        headRow.addView(Ui.sectionHeader(act, expense ? "支出分类" : "收入来源"), Ui.lpW(act, 0, -2, 1));

        List<Db.CatSum> list = db.sumByCategory(from, to, type);
        long totalExp = 0;
        for (Db.CatSum cs : list) totalExp += cs.sum;

        TextView totalTv = Ui.amount(act, "¥" + Money.fmt(totalExp), 13, Ui.SUB);
        totalTv.setSingleLine(true);
        LinearLayout.LayoutParams ttlp = Ui.lp(act, -2, -2);
        ttlp.topMargin = Ui.dp(act, 20);
        ttlp.rightMargin = Ui.dp(act, 32);
        headRow.addView(totalTv, ttlp);
        sec.addView(headRow);

        LinearLayout card = Ui.group(act);
        if (list.isEmpty()) {
            Ui.padding(card, 16, 18, 16, 18, act);
            TextView empty = Ui.tv(act, expense ? "本月还没有支出记录" : "本月还没有收入记录", 15, Ui.SUB);
            empty.setGravity(Gravity.CENTER);
            card.addView(empty, Ui.lp(act, -1, -2));
        } else {
            Ui.padding(card, 16, 12, 16, 14, act);
            int n = Math.min(12, list.size());
            for (int i = 0; i < n; i++) {
                Db.CatSum cs = list.get(i);
                if (i > 0) card.addView(Ui.separator(act, 0));

                LinearLayout line = Ui.row(act);
                LinearLayout.LayoutParams lineLp = Ui.lp(act, -1, -2);
                if (i > 0) lineLp.topMargin = Ui.dp(act, 12);
                card.addView(line, lineLp);

                TextView name = Ui.rowLabel(act, Cats.catLabel(type, cs.key));
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                line.addView(name, Ui.lpW(act, 0, -2, 1));

                int pct = totalExp == 0 ? 0 : Math.round(cs.sum * 100f / totalExp);
                TextView ratio = Ui.mono(Ui.tv(act, pct + "%", 13, Ui.SUB));
                ratio.setSingleLine(true);
                LinearLayout.LayoutParams rlp = Ui.lp(act, -2, -2);
                rlp.leftMargin = Ui.dp(act, 8);
                line.addView(ratio, rlp);

                TextView money = Ui.amount(act, "¥" + Money.fmt(cs.sum), 15, Ui.TEXT);
                money.setSingleLine(true);
                money.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams mlp = Ui.lp(act, -2, -2);
                mlp.leftMargin = Ui.dp(act, 8);
                line.addView(money, mlp);

                float ratio01 = totalExp == 0 ? 0f : cs.sum * 1f / totalExp;
                FrameLayout track = Ui.track(act, 5);
                View fill = Ui.trackFill(act, expense ? Ui.TINT : Ui.GREEN, 5);
                track.addView(fill);
                LinearLayout.LayoutParams tlp = Ui.lp(act, -1, 5);
                tlp.topMargin = Ui.dp(act, 7);
                card.addView(track, tlp);
                if (!Ui.animationsOff(act)) Ui.growBar(fill, ratio01, delayBase + 35 * i);
            }
        }

        sec.addView(Ui.inset(act, card));
        return sec;
    }

    // ---------- 近 6 个月趋势 ----------

    private View trend() {
        LinearLayout sec = Ui.col(act);
        sec.addView(Ui.sectionHeader(act, "近 6 个月"));

        LinearLayout card = Ui.group(act);
        Ui.padding(card, 16, 14, 16, 12, act);

        LinearLayout legend = Ui.row(act);
        addLegend(legend, "支出", Ui.TINT);
        addLegend(legend, "收入", Ui.GREEN);
        card.addView(legend);

        // 以所选月份作为最后一根柱：跳到去年就显示去年那 6 个月。
        // 原来固定取「到今天为止的 6 个月」，选了历史月份时图表与标题互相打脸。
        long[] exp = new long[6];
        long[] inc = new long[6];
        String[] labels = new String[6];
        for (int i = 0; i < 6; i++) {
            int offset = monthOffset - 5 + i;
            long from = Dates.monthStart(offset);
            long to = Dates.monthEnd(offset);
            exp[i] = db.sum(from, to, null, Cats.TYPE_EXPENSE);
            inc[i] = db.sum(from, to, null, Cats.TYPE_INCOME);
            labels[i] = Dates.monthShort(offset);
        }

        MonthChartView chart = new MonthChartView(act);
        chart.setData(exp, inc, labels);
        LinearLayout.LayoutParams clp = Ui.lp(act, -1, 140);
        clp.topMargin = Ui.dp(act, 10);
        card.addView(chart, clp);

        sec.addView(Ui.inset(act, card));
        return sec;
    }

    private void addLegend(LinearLayout row, String text, int color) {
        View dot = Ui.dot(act, color, 8);
        LinearLayout.LayoutParams dlp = Ui.lp(act, 8, 8);
        dlp.rightMargin = Ui.dp(act, 5);
        row.addView(dot, dlp);

        TextView t = Ui.tv(act, text, 13, Ui.SUB);
        t.setSingleLine(true);
        row.addView(t);

        View gap = new View(act);
        row.addView(gap, Ui.lp(act, 16, 1));
    }
}
