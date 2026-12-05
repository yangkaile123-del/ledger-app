package com.dsh.ledger.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 导航栏 + large title。
 *
 * iOS 的做法：页头是内容的一部分，随内容一起滚走；滚出去之前，
 * 顶部导航栏从"只有一条发丝线"过渡到"白底 + 居中 17pt 标题"。
 *
 * 这里没有做实时模糊（framework 层做 blur 代价大且不稳），
 * 但保留了层级真正靠的两件事：标题位置的迁移，和分隔线在内容压上来之后才出现。
 *
 * <b>关键结构</b>：header 的高度是 96dp，但真正渲染的只有 44dp。
 * 大标题区被裁在 44dp 带下方那 52dp 里，不越界参与滚动容器的绘制，也不吃触摸。
 *
 * <h3>导航栏的三段式为什么从 LinearLayout 改成 FrameLayout（v1.0.15）</h3>
 * 老实现是 {@code LinearLayout(HORIZONTAL)} + 三个 weight 子项：
 * <pre>
 *   barLeft  width=0 weight=1                     ← 左占位
 *   holder   width=0 weight=2  （内含标题）        ← 中
 *   barRight width=0 weight=1  （内含 trailing）    ← 右
 * </pre>
 * 问题出在 <b>barRight 只有整条的 1/4</b>。明细页 / 统计页的月份切换是
 * 「‹ 48dp + 4dp + 月份 min64dp + 4dp + › 48dp = 168dp」，
 * 而 barRight 在 360~442dp 的屏幕上只有 88~109dp：<b>缺口 60~80dp</b>。
 * {@code ViewGroup.clipChildren} 默认是 true，于是 barRight 把它们裁在自己的边界内——
 * 中间的月份文字在容器边缘被切掉（看起来像「〈2」），
 * 而 {@code ›} 整個排在 120~168dp 区间、完全落在容器外，<b>一点都画不出来</b>。
 * 这也解释了两点：为什么上一版只调 {@code Ui.mono} / {@code includeFontPadding} /
 * {@code setMinWidth} 没有用（那些都只影响控件自己的度量，父容器的宽度预算没变），
 * 以及为什么左边「‹」和数字的一部分仍然看得见（它们排在容器内的前 96dp 里）。
 *
 * 现在的结构：左右两个动作区 {@code WRAP_CONTENT} 贴边，标题居中，
 * 标题的最大宽度由 {@code Bar.onMeasure} 按「整条宽度 - 2×较宽的一侧」算出来——
 * 也就是"谁需要多宽就给多宽，标题让位"，而不是让动作区去挤一个固定份额。
 * 由于月份切换的自然宽度只由它自己的子项决定，它永远不会被裁。
 */
public class LargeTitleHeader extends FrameLayout {

    /** 完整高度：44dp 导航栏 + 52dp 大标题区。 */
    public static final int HEIGHT_DP = 96;
    /** 折叠后保留的高度：只剩导航栏。 */
    public static final int BAR_DP = 44;
    /** 大标题区高度：96 - 44。 */
    public static final int TITLE_DP = HEIGHT_DP - BAR_DP;
    /** 大标题存在的滚动区间：52dp；滚动超过它就完全交给导航栏标题。 */
    private static final int COLLAPSE_DP = TITLE_DP;
    /** 导航栏左右内边距：动作区不贴屏幕边缘。 */
    private static final int BAR_PAD_H_DP = 8;
    /** 收起态标题的最小可读宽度：小于这个值就收起，不显示"明…"。 */
    private static final int TITLE_MIN_W_DP = 34;
    /** 标题与两侧动作区之间至少留这么多，避免文字挨着按钮。 */
    private static final int TITLE_GAP_DP = 8;

    private final Activity act;
    /**
     * 导航栏高度。44dp 是 iOS 的规格，但 44 < 48 —— 月份切换的左/右箭头要 48dp 见方的点击区，
     * 就需要比 44dp 更高的栏。明细页 / 统计页用 setBarHeight(48) 把它抬起来，
     * 箭头于是能做成 48 x 48；其余页保持 44dp。
     */
    private int barDp = BAR_DP;
    /** 44dp 导航栏。类型是 FrameLayout：左右贴边、标题居中，宽度预算见类注释。 */
    private final FrameLayout bar;
    private final TextView barTitle;
    private final LinearLayout barRight;
    private final LinearLayout barLeft;
    private final View hairline;
    private final FrameLayout bigWrap;
    private final LinearLayout bigCol;
    private final TextView largeTitle;
    private final TextView subtitle;
    private View trailing;
    private View leading;

    public LargeTitleHeader(Activity a, String title) {
        this(a, title, null);
    }

    public LargeTitleHeader(Activity a, String title, String sub) {
        super(a);
        this.act = a;
        setBackgroundColor(Ui.BG);

        // ---------- 顶部导航栏（收起态） ----------
        // 用 FrameLayout 而不是 LinearLayout(weight)：
        // weight 会把 barRight 锁成 1/4 宽，月份切换放不下就被裁掉右箭头。
        bar = new FrameLayout(act) {
            @Override
            protected void onMeasure(int wSpec, int hSpec) {
                int inner = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
                int side = Math.max(sideWidth(barLeft, inner), sideWidth(barRight, inner));
                // 标题最多占「整条 - 2×较宽的一侧 - 间隙」，两侧对称，标题永远居中
                int avail = Math.max(0, inner - 2 * side - Ui.dp(act, TITLE_GAP_DP));
                if (barTitle.getMaxWidth() != avail) barTitle.setMaxWidth(avail);
                // 窄屏 + 宽动作区（明细/统计的月份切换要 168dp）时，中间挤不出两个字的位置。
                // 与其显示成"明…"，不如收起——展开态的大标题和底部 tab 已经说明了这是哪一页。
                int show = avail >= Ui.dp(act, TITLE_MIN_W_DP) ? VISIBLE : GONE;
                if (barTitle.getVisibility() != show) barTitle.setVisibility(show);
                super.onMeasure(wSpec, hSpec);
            }
        };
        bar.setBackgroundColor(0x00FFFFFF);   // 初始透明，滚动时再上白底
        Ui.padding(bar, BAR_PAD_H_DP, 0, BAR_PAD_H_DP, 0, act);

        barLeft = new LinearLayout(act);
        barLeft.setOrientation(LinearLayout.HORIZONTAL);
        barLeft.setGravity(Gravity.CENTER_VERTICAL);

        barRight = new LinearLayout(act);
        barRight.setOrientation(LinearLayout.HORIZONTAL);
        barRight.setGravity(Gravity.CENTER_VERTICAL);

        barTitle = Ui.bold(act, title, 17, Ui.TEXT);
        barTitle.setGravity(Gravity.CENTER);
        barTitle.setAlpha(0f);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);

        bar.addView(barLeft, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, barPx(),
                Gravity.START | Gravity.CENTER_VERTICAL));
        bar.addView(barTitle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        bar.addView(barRight, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, barPx(),
                Gravity.END | Gravity.CENTER_VERTICAL));

        addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                barPx(), Gravity.TOP));

        hairline = new View(act);
        hairline.setBackgroundColor(Ui.LINE);
        hairline.setAlpha(0f);
        int hairH = Math.max(1, Ui.dp(act, 0.5f));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, hairH, Gravity.TOP);
        // -hairH：BasePage 会把 header 压到 44dp，线若画在 44dp 处就正好落在边界外被裁掉，
        // 滚到折叠态时那条线根本看不见。压进最后一像素。
        hlp.topMargin = barPx() - hairH;
        addView(hairline, hlp);

        // ---------- 大标题区（展开态，被裁在 44dp 带下方） ----------
        bigWrap = new FrameLayout(act);
        bigWrap.setBackgroundColor(Ui.BG);
        // 子 View 一律裁在 bigWrap 的边界内：字重或字号一大，文字不会顶到 44dp 线上、
        // 压住导航栏标题；超过部分直接不画。
        bigWrap.setClipChildren(true);
        bigWrap.setClipToPadding(true);

        bigCol = Ui.col(act);
        Ui.padding(bigCol, 16, 0, 16, 0, act);

        largeTitle = Ui.largeTitle(act, title);
        largeTitle.setSingleLine(true);
        largeTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // 34pt 字号下长标题会顶出屏幕，给个软上限再靠 MATCH_PARENT 吃满容器。
        // 用最大宽度而不是固定宽度：固定宽度在窄容器里仍然会溢出。
        largeTitle.setMaxWidth(Ui.dp(act, 210));
        bigCol.addView(largeTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subtitle = Ui.tv(act, sub == null ? "" : sub, 13, Ui.SUB);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (sub == null) subtitle.setVisibility(View.GONE);
        else Ui.padding(subtitle, 2, 2, 0, 0, act);
        bigCol.addView(subtitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        blp.topMargin = Ui.dp(act, 2);
        bigWrap.addView(bigCol, blp);

        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, TITLE_DP), Gravity.TOP);
        wrapLp.topMargin = barPx();
        addView(bigWrap, wrapLp);

        setClipChildren(true);
        setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(act, HEIGHT_DP)));
    }

    /** 当前导航栏高度（像素）。 */
    private int barPx() {
        return Ui.dp(act, barDp);
    }

    /**
     * 抬高导航栏，给 48dp 见方的动作区留出高度。
     * 会同步 bar / 发丝线 / 自己的 LayoutParams，调用后再 setTrailing 即可。
     */
    public void setBarHeight(int dp) {
        barDp = Math.max(BAR_DP, dp);
        int px = barPx();
        ViewGroup.LayoutParams blp = bar.getLayoutParams();
        if (blp != null) { blp.height = px; bar.setLayoutParams(blp); }
        ViewGroup.LayoutParams hlp0 = hairline.getLayoutParams();
        if (hlp0 instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) hlp0).topMargin =
                    px - Math.max(1, Ui.dp(act, 0.5f));
            hairline.setLayoutParams(hlp0);
        }
        ViewGroup.LayoutParams wlp = bigWrap.getLayoutParams();
        if (wlp instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) wlp).topMargin = px;
            bigWrap.setLayoutParams(wlp);
        }
        ViewGroup.LayoutParams self = getLayoutParams();
        if (self != null) { self.height = px; setLayoutParams(self); }
        requestLayout();
    }

    /** 量一下某一侧动作区的自然宽度；空容器或 GONE 记 0。 */
    private int sideWidth(View side, int maxW) {
        if (side == null || side.getVisibility() == View.GONE) return 0;
        if (side instanceof ViewGroup && ((ViewGroup) side).getChildCount() == 0) return 0;
        side.measure(MeasureSpec.makeMeasureSpec(Math.max(0, maxW), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(barPx(), MeasureSpec.EXACTLY));
        return side.getMeasuredWidth();
    }

    /**
     * 导航栏右侧放一个动作（例如月份切换）；只保留最后一个，避免重复添加。
     *
     * <p>{@code WRAP_CONTENT} 宽度是关键：动作区按自己的内容定宽，
     * 不会被父容器裁掉，也不会去抢标题的固定份额。
     */
    public void setTrailing(View v) {
        if (trailing != null) barRight.removeView(trailing);
        trailing = v;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, barPx());
        barRight.addView(v, lp);
        barRight.requestLayout();
    }

    /** 导航栏左侧（收起态才看得到，例如"返回"）。大标题区在展开态保留自己那一行。 */
    public void setLeading(View v) {
        if (leading != null) barLeft.removeView(leading);
        leading = v;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, barPx());
        barLeft.addView(v, lp);
        barLeft.requestLayout();
    }

    public TextView getLargeTitle() {
        return largeTitle;
    }

    /**
     * 把 52dp 的大标题区交给外部容器（BasePage 会把它放进滚动内容里）。
     * 调用后 bigWrap 脱离本 header，随内容滚动；本 header 只剩 44dp 导航栏这一层。
     */
    public View extractTitleArea() {
        if (bigWrap.getParent() == this) removeView(bigWrap);
        bigWrap.setClipChildren(true);
        bigWrap.setClipToPadding(true);
        return bigWrap;
    }

    /** 大标题文字宽度上限：窄屏或放了大字号时，宁可截断也不要顶出右边界。 */
    public void setLargeTitleMaxWidth(float dp) {
        largeTitle.setMaxWidth(Ui.dp(act, dp));
    }

    public void setSubtitle(String s) {
        subtitle.setText(s);
        subtitle.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /**
     * 滚动联动。
     *
     * 不是"到阈值再显示"：那会有一个明显的开关动作。
     * 这里把「header 被滚走的距离」映射成 0→1 的进度 t，标题做交叉淡入，
     * 白底与发丝线跟着 t 一起上，读起来是"内容把导航栏压出来了"。
     *
     * @param scrollY  滚动容器的 scrollY（仅用于兼容旧调用）
     * @param topInRoot header 顶边相对滚动容器内容顶部的偏移。
     */
    public void onScroll(int scrollY, int topInRoot) {
        onScroll(scrollY - topInRoot);
    }

    /** 兼容单参写法：把 scrollY 当作"已被滚走的距离"。 */
    public void onScroll(int scrolled) {
        float unit = Math.max(1, Ui.dp(act, COLLAPSE_DP));
        float t = Math.min(1f, Math.max(0f, scrolled / unit));
        barTitle.setAlpha(t);
        barTitle.setTranslationY(Ui.dp(act, 2) * (1f - t));
        largeTitle.setAlpha(1f - t);
        subtitle.setAlpha(1f - t);
        hairline.setAlpha(t);
        bar.setBackgroundColor(Ui.withAlpha(0xFFFFFFFF, t));
        bigWrap.setBackgroundColor(Ui.withAlpha(Ui.BG, 1f));
    }

    /** 供首帧调用：确保滚动量为 0 时是展开态。 */
    public void reset() {
        onScroll(0);
    }
}
