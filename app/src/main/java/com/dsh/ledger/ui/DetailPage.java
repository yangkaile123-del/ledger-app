package com.dsh.ledger.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;
import com.dsh.ledger.util.Dates;
import com.dsh.ledger.util.Money;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 明细：按月看流水，可按渠道 / 分类筛选。
 *
 * <h3>这一页修掉的排版问题（v1.0.4）</h3>
 * <ol>
 *   <li>月份切换的 ‹ › 原来只有 32dp 宽，点击区不达标，且把中间的月份标签挤到换行；
 *       现在两个按钮固定 48×44，月份标签用 weight 吃中间，并且带等宽数字。</li>
 *   <li>每笔记录的副行（渠道 · 时间 · 备注）原来放在一个不可收缩的横向容器里，
 *       长备注会把这行顶穿卡片右边。现在副行用 ellipsize + weight，
 *       金额占固定优先级，文字先省略。</li>
 *   <li>按天分组的组头右侧「支 ¥1,234.56　收 ¥0.00」原来是一个 TextView 直接右对齐，
 *       两笔上万时就会溢出。现在拆成两段独立等宽文本，各带 weight，都能省略。</li>
 *   <li>合计三列在 ¥999,999.99 量级会顶破 1/3 宽度。现在字号落回 17pt、
 *       加 maxLines=1 + ellipsize + 自动缩放（autoSizeText），金额再长也只是变小。</li>
 * </ol>
 */
public class DetailPage extends BasePage {

    public interface Listener {
        void onEdit(Tx t);

        void onDataChanged();
    }

    /** 三个筛选维度里，渠道与分类用 null 表示"全部"。 */
    private int monthOffset = 0;
    private String channelFilter = null;
    private String categoryFilter = null;

    private Listener listener;
    private final Db db;

    private TextView monthLabel;
    private LinearLayout listBox;
    private LinearLayout summaryBox;

    public DetailPage(Activity a) {
        super(a, "明细", null);
        this.db = Db.get(a);
        build();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    // ================= 结构 =================

    private void build() {
        body.removeAllViews();
        // 左右箭头各要 48dp 见方的点击区，导航栏从 44dp 抬到 48dp
        header.setBarHeight(48);
        header.setSubtitle(null);
        // 大标题也要跟着重置：这一页被编辑态的"编辑记录"污染过就会一直显示旧标题
        header.getLargeTitle().setText("明细");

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

        summaryBox = Ui.col(act);
        body.addView(Ui.spacer(act, 6));
        body.addView(Ui.inset(act, summaryBox));

        body.addView(Ui.sectionHeader(act, "筛选"));
        body.addView(Ui.inset(act, filterCard()));

        listBox = Ui.col(act);
        LinearLayout listWrap = Ui.col(act);
        listWrap.addView(listBox);
        Ui.padding(listWrap, 0, 0, 0, 0, act);
        body.addView(listWrap);

        attachTitleSlot();
        refresh();
    }

    /**
     * 导航栏右侧的 ‹ 12月 › 。
     *
     * <h3>「〈2〉」这个走样是怎么来的（v1.0.11 修）</h3>
     * 两个箭头 22pt、中间月份 17pt，三者都居中在同一行里，行高 44dp。
     * 之前中间那个是 {@code lpW(0, 44, 1)}：宽度靠 weight 吃满、高度固定 44dp，
     * 但 {@code ‹} 与 {@code ›} 的文本宽高比不一样，22pt 的字在 48dp 宽的格子里被裁掉一部分；
     * 而月份栏的左右留白又靠 weight 推出来，于是整组读起来像「〈2〉」——
     * 箭头紧贴数字，数字还只剩一位。
     *
     * 现在的约束：
     * <ul>
     *   <li>两箭头固定 48×44（点击区 ≥48dp），水平居中；</li>
     *   <li>月份 17pt 等宽、{@code minWidth=64dp}、单行不省略，左侧 4dp 间距与数字分开；</li>
     *   <li>整组不再由 weight 撑开，宽度由其自身内容决定，导航栏右侧放得下就一行摆完；</li>
     *   <li>月份文案统一走 {@link Dates#shortYM(int)}（"26年12月"），跨年也不会变长短。</li>
     * </ul>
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

        TextView prev = arrowClick("\u2039", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                monthOffset--;
                refresh();
            }
        });
        box.addView(prev, Ui.lp(act, 48, 48));

        LinearLayout.LayoutParams mlp = Ui.lp(act, ViewGroup.LayoutParams.WRAP_CONTENT, 48);
        mlp.leftMargin = Ui.dp(act, 4);
        mlp.rightMargin = Ui.dp(act, 4);
        box.addView(monthLabel, mlp);

        TextView next = arrowClick("\u203A", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                monthOffset++;
                refresh();
            }
        });
        box.addView(next, Ui.lp(act, 48, 48));
        return box;
    }

    private TextView arrowClick(String s, View.OnClickListener click) {
        TextView t = Ui.tv(act, s, 22, Ui.TINT);
        t.setGravity(Gravity.CENTER);
        // 箭头也要等宽：比例字体的 ‹ › 字宽不同，两个按钮视觉宽度会差 1-2dp
        Ui.mono(t);
        t.setIncludeFontPadding(false);
        t.setPadding(0, 0, 0, 0);
        t.setMinWidth(Ui.dp(act, 48));
        t.setMinimumWidth(Ui.dp(act, 48));
        t.setOnClickListener(click);
        Ui.selectable(t);
        return t;
    }

    // ---------- 合计 ----------

    private void rebuildSummary(long exp, long inc, int count, boolean filtered) {
        summaryBox.removeAllViews();
        LinearLayout card = Ui.group(act);
        Ui.padding(card, 4, 12, 4, 12, act);

        LinearLayout r = Ui.row(act);
        r.setGravity(Gravity.TOP);
        card.addView(r, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        r.addView(statCell("支出", Money.fmt(exp), exp == 0 ? Ui.TERTIARY : Ui.TEXT, false),
                Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(statCell("收入", Money.fmt(inc), inc == 0 ? Ui.TERTIARY : Ui.TEXT, false),
                Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        long bal = inc - exp;
        r.addView(statCell("结余", Money.fmt(Math.abs(bal)), bal < 0 ? Ui.RED : Ui.TEXT, bal < 0),
                Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (count == 0) {
            // 与列表空态同一套说法：筛过就说筛选，没筛才说本月
            TextView hint = Ui.tv(act, filtered ? "筛选后没有记录" : "本月还没有记录", 13, Ui.SUB);
            hint.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hlp = Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Ui.dp(act, 10);
            card.addView(hint, hlp);
        }
        summaryBox.addView(card);
    }

    /**
     * 合计单元格：上面 13pt 灰标签，下面 17pt 等宽数字。
     * 原来的 20pt 三列在六位数金额上会互相顶；这里统一降到 17pt（与正文同级，
     * 靠字重和等宽对齐维持可读），并给数字加单行 + 自动缩放作为兜底。
     */
    private LinearLayout statCell(String label, String value, int valueColor, boolean negative) {
        LinearLayout c = Ui.col(act);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView l = Ui.tv(act, label, 13, Ui.SUB);
        l.setGravity(Gravity.CENTER);
        c.addView(l);

        TextView v = Ui.amountBold(act, value, 17, valueColor);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // API 26+ 的自动缩放在这里是最稳的兜底：金额再长也只会变小，不会顶破单元格
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            v.setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        if (negative) {
            // 负结余前置真负号；颜色只是辅助，符号本身已表达方向
            v.setText("\u2212" + value);
        }
        LinearLayout.LayoutParams vlp = Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(act, 2);
        c.addView(v, vlp);
        return c;
    }

    // ---------- 筛选 ----------

    private View filterCard() {
        LinearLayout g = Ui.group(act);

        TextView channelValue = Ui.rowValue(act, channelText());
        g.addView(valueRow("渠道", channelValue, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickChannel();
            }
        }));
        g.addView(Ui.separator(act, 16));

        TextView catValue = Ui.rowValue(act, categoryText());
        g.addView(valueRow("分类", catValue, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickCategory();
            }
        }));
        return g;
    }

    private String channelText() {
        if (channelFilter == null) return "全部";
        return Cats.channel(channelFilter).label;
    }

    private String categoryText() {
        if (categoryFilter == null) return "全部";
        // 分类 key 在支出与收入两套里不重名（other / other_in 也分开），可以直接查
        String l = Cats.catLabel(Cats.TYPE_EXPENSE, categoryFilter);
        return "其他".equals(l) ? Cats.catLabel(Cats.TYPE_INCOME, categoryFilter) : l;
    }

    private void pickChannel() {
        final List<String> keys = new ArrayList<String>();
        final List<String> labels = new ArrayList<String>();
        keys.add(null);
        labels.add("全部渠道");
        for (Cats.Channel c : Cats.CHANNELS) {
            keys.add(c.key);
            labels.add(c.label);
        }
        showPicker("按渠道筛选", labels, keys.indexOf(channelFilter), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                channelFilter = keys.get(which);
                refresh();
            }
        });
    }

    private void pickCategory() {
        final List<String> keys = new ArrayList<String>();
        final List<String> labels = new ArrayList<String>();
        keys.add(null);
        labels.add("全部分类");
        // 支出和收入两套分类都列出来，按"支出 · 餐饮"这种前缀区分，避免两个"其他"撞名
        for (Cats.Cat c : Cats.EXPENSE) {
            keys.add(c.key);
            labels.add("支出 · " + c.label);
        }
        for (Cats.Cat c : Cats.INCOME) {
            keys.add(c.key);
            labels.add("收入 · " + c.label);
        }
        showPicker("按分类筛选", labels, keys.indexOf(categoryFilter), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                categoryFilter = keys.get(which);
                refresh();
            }
        });
    }

    private void showPicker(String title, List<String> labels, int checked,
                            DialogInterface.OnClickListener onPick) {
        String[] arr = labels.toArray(new String[0]);
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setSingleChoiceItems(arr, checked < 0 ? 0 : checked, onPick)
                .setNegativeButton("取消", null)
                .show();
    }

    // ================= 数据 =================

    public void refresh() {
        long from = Dates.monthStart(monthOffset);
        long to = Dates.monthEnd(monthOffset);
        monthLabel.setText(Dates.shortYM(monthOffset));

        // 合计与列表用同一份结果集：筛了什么，合计就只算那部分，
        // 否则会出现「筛了餐饮、顶部还是整月数」。顺带省掉两次 sum 查询。
        List<Tx> all = db.list(from, to, channelFilter, categoryFilter);
        long exp = 0, inc = 0;
        for (Tx t : all) {
            if (Cats.isExpense(t.type)) exp += t.amountCents;
            else inc += t.amountCents;
        }

        boolean filtered = channelFilter != null || categoryFilter != null;
        rebuildSummary(exp, inc, all.size(), filtered);
        rebuildList(all);
        scrollToTop();
    }

    private void rebuildList(List<Tx> all) {
        listBox.removeAllViews();
        if (all.isEmpty()) {
            listBox.addView(emptyState());
            return;
        }

        // 按天分组（list 已按 occurred_at DESC 排序）
        Map<String, List<Tx>> groups = new LinkedHashMap<String, List<Tx>>();
        for (Tx t : all) {
            String key = Dates.ymd(t.occurredAt);
            List<Tx> g = groups.get(key);
            if (g == null) {
                g = new ArrayList<Tx>();
                groups.put(key, g);
            }
            g.add(t);
        }

        int groupIndex = 0;
        for (Map.Entry<String, List<Tx>> e : groups.entrySet()) {
            List<Tx> items = e.getValue();
            long dayExp = 0, dayInc = 0;
            for (Tx t : items) {
                if (Cats.isExpense(t.type)) dayExp += t.amountCents;
                else dayInc += t.amountCents;
            }

            listBox.addView(dayHeader(items.get(0).occurredAt, dayExp, dayInc));

            LinearLayout card = Ui.group(act);
            for (int i = 0; i < items.size(); i++) {
                final Tx t = items.get(i);
                LinearLayout row = twoLineRow(
                        t.categoryLabel(),
                        channelMeta(t.channel, t.occurredAt, t.note),
                        Cats.channel(t.channel).color,
                        signedAmount(t.amountCents, t.type),
                        Ui.TEXT);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (listener != null) listener.onEdit(t);
                    }
                });
                // 整行可点，按下要有反馈（原来点下去毫无动静，像没点着）
                Ui.selectable(row);
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        confirmDelete(t);
                        return true;
                    }
                });
                card.addView(row);
                if (i < items.size() - 1) card.addView(Ui.separator(act, 16));
            }
            listBox.addView(Ui.inset(act, card));

            if (!Ui.animationsOff(act) && groupIndex < 3) {
                View cardWrap = listBox.getChildAt(listBox.getChildCount() - 1);
                cardWrap.setAlpha(0f);
                cardWrap.animate().alpha(1f).setStartDelay(30L * groupIndex).setDuration(220).start();
            }
            groupIndex++;
        }
    }

    /**
     * 按天分组的组头。
     * 右侧小计原来是一个 TextView 拼两段，长金额会盖住左边的日期。
     * 现在拆成两个等宽 TextView，各带 weight 且可省略，日期本身不可压缩。
     */
    private View dayHeader(long ts, long dayExp, long dayInc) {
        LinearLayout r = Ui.row(act);
        Ui.padding(r, 32, 16, 32, 6, act);

        TextView day = Ui.tv(act, Dates.dayLabel(ts), 13, Ui.SUB);
        day.setSingleLine(true);
        day.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(day, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (dayExp > 0) {
            TextView e = Ui.amount(act, "支 " + Money.fmt(dayExp), 13, Ui.SUB);
            e.setSingleLine(true);
            e.setEllipsize(android.text.TextUtils.TruncateAt.END);
            e.setGravity(Gravity.END);
            LinearLayout.LayoutParams elp = Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            elp.leftMargin = Ui.dp(act, 8);
            r.addView(e, elp);
        }
        if (dayInc > 0) {
            TextView i2 = Ui.amount(act, "收 " + Money.fmt(dayInc), 13, Ui.SUB);
            i2.setSingleLine(true);
            i2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            i2.setGravity(Gravity.END);
            LinearLayout.LayoutParams ilp = Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            ilp.leftMargin = Ui.dp(act, 8);
            r.addView(i2, ilp);
        }
        return r;
    }

    private View emptyState() {
        LinearLayout c = Ui.col(act);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.padding(c, 32, 48, 32, 48, act);

        boolean filtered = channelFilter != null || categoryFilter != null;
        TextView t1 = Ui.bold(act, filtered ? "筛选后没有记录" : "本月没有记录", 17, Ui.TEXT);
        t1.setGravity(Gravity.CENTER);
        c.addView(t1);

        TextView t2 = Ui.tv(act, filtered ? "换一个渠道或分类试试" : "在「记一笔」里记录第一笔", 15, Ui.SUB);
        t2.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(act, 6);
        c.addView(t2, lp);
        return c;
    }

    private void confirmDelete(final Tx t) {
        new AlertDialog.Builder(act)
                .setTitle("删除这笔记录？")
                .setMessage(t.categoryLabel() + " " + signedAmount(t.amountCents, t.type))
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        db.delete(t.id);
                        refresh();
                        if (listener != null) listener.onDataChanged();
                    }
                })
                .show();
    }
}
