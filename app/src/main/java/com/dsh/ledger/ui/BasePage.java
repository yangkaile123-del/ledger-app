package com.dsh.ledger.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.util.Money;

/**
 * 三页共用的页面骨架。
 *
 * <h3>结构</h3>
 * <pre>
 *  LinearLayout (页面, 垂直)
 *   ├── LargeTitleHeader  ← 压缩到 44dp 的"导航栏带"，永远在顶部
 *   │                       大标题区已经被 extractTitleArea() 拿走了，不在这层
 *   ├── ScrollView        ← weight=1，剩下的全部空间
 *   │     ├── 大标题区 52dp（随内容滚走，这是 iOS 的读法）
 *   │     └── body（各页自己的内容）
 *   └── 常驻页脚（可选）  ← 白底 + 发丝线，永远在屏幕底部，不需要"滑到底"
 * </pre>
 *
 * <h3>为什么不用一个 ScrollView 装下所有东西</h3>
 * 老结构里 header 与按钮都在同一个滚动体里：内容一长，按钮就滑到屏幕外；
 * 内容一短（或键盘弹起），整个页头又被压进可视区顶部。
 * 拆层之后，"哪一层该固定、哪一层该滚"变成了显式的结构，而不是靠边距凑。
 */
public abstract class BasePage extends LinearLayout {

    protected final Activity act;
    protected final LargeTitleHeader header;
    protected final ScrollView scroll;
    protected final LinearLayout body;
    protected final FrameLayout titleSlot;
    private LinearLayout footer;
    private LinearLayout footerWrap;

    public BasePage(Activity a, String title, String sub) {
        super(a);
        this.act = a;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.BG);

        header = new LargeTitleHeader(a, title, sub);
        // 大标题区挪进滚动内容；header 自己缩成 44dp 的导航栏
        View titleArea = header.extractTitleArea();
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, LargeTitleHeader.BAR_DP)));
        addView(header);

        titleSlot = new FrameLayout(a);
        titleSlot.addView(titleArea, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int sx, int sy, int oldx, int oldy) {
                // 大标题区是滚动内容的第一项，所以"被滚走的距离"就是 sy
                header.onScroll(sy);
            }
        });

        body = Ui.col(a);
        scroll.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        slp.weight = 1;
        addView(scroll, slp);
    }

    /** 在 body 最前面挂上 52dp 的大标题区。子类 build 完内容后调用一次。 */
    protected void attachTitleSlot() {
        if (titleSlot.getParent() != null) return;
        // 大标题区必须是内容首项，否则滚动位移与它自己的位置就对不上
        body.addView(titleSlot, 0, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, LargeTitleHeader.TITLE_DP)));
    }

    /**
     * 建页脚。第一次调用时创建并挂到底部；之后返回同一个容器，重复调用只追加内容。
     * 页脚一旦存在，滚动区（weight=1）就会自动让位，不需要手算 padding。
     */
    protected LinearLayout footer() {
        if (footer != null) return footerWrap;

        footer = Ui.col(act);
        footer.setBackgroundColor(Ui.CARD);
        footer.addView(TabBar.topHairline(act), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(act, 0.5f))));

        footerWrap = Ui.col(act);
        Ui.padding(footerWrap, 16, 10, 16, 10, act);
        footer.addView(footerWrap);

        // 页脚是垂直 LinearLayout 里的第三个孩子，ScrollView 用 weight=1 吃掉剩下的高度，
        // 所以"页脚变高 = 滚动区自动变矮"，不需要在这里手动算 padding。
        addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return footerWrap;
    }

    /** 清空页脚内容（重建页面时用），容器本身留在树上。 */
    protected void footerClear() {
        if (footerWrap != null) footerWrap.removeAllViews();
    }

    /** 往常驻页脚里加一个控件，宽度撑满。 */
    protected void footerAdd(View v, float heightDp) {
        footer().addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, heightDp)));
    }

    protected void footerSpace(float dp) {
        footer().addView(Ui.spacer(act, dp), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, dp)));
    }

    protected void scrollToTop() {
        scroll.scrollTo(0, 0);
        header.reset();
    }

    // ---------------- 共用小部件 ----------------

    /** 主按钮：50dp、12dp 圆角、systemBlue 底白字。页脚与内容区都用同一个。 */
    protected TextView primaryButton(String text) {
        final TextView b = Ui.bold(act, text, 17, 0xFFFFFFFF);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.round(Ui.TINT, act, 12));
        Ui.pressable(b);
        b.setMinimumHeight(Ui.dp(act, Ui.MIN_TOUCH));
        return b;
    }

    /** 次级按钮：白底灰字（危险动作用红色文字），同样 50dp。 */
    protected TextView secondaryButton(String text, int textColor) {
        TextView b = Ui.tv(act, text, 17, textColor);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.round(Ui.CARD, act, 12));
        Ui.pressable(b);
        b.setMinimumHeight(Ui.dp(act, Ui.MIN_TOUCH));
        return b;
    }

    /**
     * 一级信息行：左边 17pt 标签，右边 17pt 灰值 + 可选 chevron。
     * 值过长时按"值先截断、标签不截断"的顺序让步——标签是读这一行唯一的锚。
     */
    protected LinearLayout valueRow(String label, TextView value, boolean chevron,
                                    View.OnClickListener click) {
        LinearLayout r = Ui.listRow(act, 48);
        TextView l = Ui.rowLabel(act, label);
        l.setSingleLine(true);
        l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(l, Ui.lp(act, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        View gap = new View(act);
        r.addView(gap, Ui.lpW(act, 0, 1, 1));

        value.setSingleLine(true);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        value.setGravity(Gravity.END);
        // 值的权重比 spacer 大，剩余空间优先给值；值本身仍有上限，超出就省略号
        r.addView(value, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));

        if (chevron) {
            LinearLayout.LayoutParams clp = Ui.lp(act, 14, 24);
            clp.leftMargin = Ui.dp(act, 4);
            r.addView(Ui.chevron(act), clp);
        }
        if (click != null) {
            r.setOnClickListener(click);
            Ui.selectable(r);
        }
        return r;
    }

    /** 双行流水行：上行分类 17pt、下行渠道/时间/备注 13pt，右侧金额等宽右对齐。 */
    protected LinearLayout twoLineRow(String main, String sub, int dotColor, String amount,
                                      int amountColor) {
        LinearLayout item = Ui.listRow(act, 56);
        Ui.padding(item, 16, 9, 16, 9, act);

        LinearLayout left = Ui.col(act);
        TextView m = Ui.rowLabel(act, main);
        m.setSingleLine(true);
        m.setEllipsize(android.text.TextUtils.TruncateAt.END);
        left.addView(m);

        LinearLayout meta = Ui.row(act);
        if (dotColor != 0) {
            View dot = Ui.dot(act, dotColor, 6);
            LinearLayout.LayoutParams dlp = Ui.lp(act, 6, 6);
            dlp.rightMargin = Ui.dp(act, 4);
            meta.addView(dot, dlp);
        }
        TextView s = Ui.tv(act, sub, 13, Ui.SUB);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(s, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams mlp = Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(act, 2);
        left.addView(meta, mlp);

        item.addView(left, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView amt = Ui.amount(act, amount, 17, amountColor);
        amt.setSingleLine(true);
        LinearLayout.LayoutParams alp = Ui.lp(act, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(act, 10);
        item.addView(amt, alp);
        return item;
    }

    /** 带品牌色圆点的渠道文字（"微信支付 · 14:32"这类副行用）。 */
    protected String channelMeta(String channelKey, long occurredAt, String note) {
        Cats.Channel ch = Cats.channel(channelKey);
        StringBuilder sb = new StringBuilder(ch.label);
        sb.append(" · ").append(com.dsh.ledger.util.Dates.hm(occurredAt));
        if (note != null && !note.isEmpty()) sb.append(" · ").append(note);
        return sb.toString();
    }

    /** 金额文本：支出用真负号 U+2212，收入用 +，数字等宽。 */
    protected String signedAmount(long cents, String type) {
        return (Cats.isExpense(type) ? "\u2212" : "+") + Money.fmt(cents);
    }
}
