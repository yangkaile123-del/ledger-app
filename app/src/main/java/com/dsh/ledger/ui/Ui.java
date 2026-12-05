package com.dsh.ledger.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.ledger.data.Cats;

/**
 * Apple（iOS HIG）风格的 UI 基元。
 *
 * 这个 app 只用 framework 原生 View，没有 AndroidX、没有 Compose、没有资源图标，
 * 所以所有系统观感都靠这里的几件事撑起来：
 *
 * 1. 色板取 iOS 系统语义色。背景是 groupedBackground 浅灰，内容面是白色卡片，
 *    强调色全 app 只有一个 systemBlue。红绿只出现在金额上——颜色不单独承载信息，
 *    因为收支同时有 +/- 号、分类同时有文字。
 * 2. 层次靠字号与字重，不靠色块。34 大标题 / 17 正文 / 13 分区头 / 11 脚注，
 *    行内左边黑、右边灰，是 iOS 设置列表的固定读法。
 * 3. 分组用圆角连续面（12pt）+ 0.5dp 分隔线 + 16dp 外边距，是靠留白分组，
 *    不是靠边框；卡片只有一层极淡投影，压住"浮起来"的感觉就够了。
 * 4. 数字一律等宽（tnum）。金额会随输入、切换月份不断变化，比例字体会让整行左右抖。
 * 5. 动效只做三件事：按下 scale 0.97、进场 alpha + 6dp、数值变化时的交叉淡入。
 *    位移小、时长短、可被打断；系统关掉动画时全部跳过。
 */
public final class Ui {
    private Ui() {}

    // ---------- iOS 系统语义色 ----------

    /** systemGroupedBackground：分组列表背后的浅灰。 */
    public static final int BG = 0xFFF2F2F7;
    /** secondarySystemGroupedBackground：卡片/列表底色。 */
    public static final int CARD = 0xFFFFFFFF;
    /** label / secondaryLabel / tertiaryLabel / quaternaryLabel。 */
    public static final int TEXT = 0xFF000000;
    public static final int SUB = 0xFF8A8A8E;
    public static final int TERTIARY = 0xFFC7C7CC;
    /** opaqueSeparator：iOS 在分组头与脚注处的实心发丝线。 */
    public static final int SEPARATOR = 0xFFE3E3E8;
    /** separator：行与行之间那条半透明线。 */
    public static final int LINE = 0x1F3C3C43;
    /** systemBlue：全 app 唯一的强调色。 */
    public static final int TINT = 0xFF007AFF;
    /** systemRed / systemGreen：只用于金额的正负。 */
    public static final int RED = 0xFFFF3B30;
    public static final int GREEN = 0xFF34C759;
    /** quaternarySystemFill：次级按钮、行内背景。 */
    public static final int FILL = 0x0A000000;
    /** 滚动容器停止后的底色：白，跟导航栏连成一片。 */
    public static final int BAR = 0xFFFFFFFF;
    /** UIKit 默认列表行高。 */
    public static final float ROW_H = 44f;
    /** 可点区域的下限，触控无障碍的硬指标。 */
    public static final float MIN_TOUCH = 48f;

    /** 100a00ff 的 PathInterpolator 是苹果侧的减速曲线，framework 从 API 21 起就有。 */
    private static PathInterpolator ease() {
        return new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    }

    private static PathInterpolator easeInOut() {
        return new PathInterpolator(0.32f, 0.72f, 0f, 1f);
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    // ---------- 绘制基元 ----------

    public static GradientDrawable round(int fill, Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(int fill, int strokeColor, Context c, float radiusDp, float strokeDp) {
        GradientDrawable g = round(fill, c, radiusDp);
        g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        return g;
    }

    public static GradientDrawable oval(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        return g;
    }

    /** 圆角矩形 drawable，四角单独指定（图表柱顶圆角用）。 */
    public static GradientDrawable radii(int fill, Context c, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadii(new float[]{dp(c, tl), dp(c, tl), dp(c, tr), dp(c, tr),
                dp(c, br), dp(c, br), dp(c, bl), dp(c, bl)});
        return g;
    }

    /**
     * 列表行的按下态：一行白底在手指下变成浅灰。
     * 这就是 UITableViewCell 的选中反馈，比 ripple 更贴近列表的语气。
     */
    public static void selectable(View v) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xFFE8E8ED));
        d.addState(new int[]{}, new ColorDrawable(0x00000000));
        v.setBackground(d);
    }

    /** 卡片容器：白色圆角连续面。 */
    public static LinearLayout group(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(CARD, c, 12));
        return l;
    }

    public static LinearLayout rowsCard(Context c) {
        return group(c);
    }

    /** 卡片内的一行：左右 16dp，最小 44dp，上下 10dp 收在内容里。 */
    public static LinearLayout listRow(Context c, float hDp) {
        LinearLayout r = row(c);
        Ui.padding(r, 16, 0, 16, 0, c);
        r.setMinimumHeight(dp(c, Math.max(hDp, MIN_TOUCH)));
        return r;
    }

    // ---------- 文本 ----------

    /**
     * 统一入口：关掉 includeFontPadding。
     * 字体自带上下留白会让 44dp 行里的文字看起来偏心，iOS 的行基线是严格居中的。
     */
    public static TextView tv(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static TextView bold(Context c, CharSequence s, float sp, int color) {
        TextView t = tv(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /**
     * 等宽数字。
     * monospace 在这里不是为了"看起来像代码"，而是让 ¥1,234.00 与 ¥9,876.00 位宽一致；
     * 否则切换月份、连续输入时整行金额会左右跳动，这是记账 app 里最刺眼的一种动画。
     */
    public static TextView mono(TextView t) {
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    public static TextView amount(Context c, CharSequence s, float sp, int color) {
        TextView t = tv(c, s, sp, color);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    public static TextView amountBold(Context c, CharSequence s, float sp, int color) {
        TextView t = tv(c, s, sp, color);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        return t;
    }

    /**
     * largeTitle：34pt Bold，tracking -0.02em。
     * 大标题不是装饰，它是"页面层级"的第一层：滚走之后由 17pt 居中导航栏标题接替。
     */
    public static TextView largeTitle(Context c, String s) {
        TextView t = bold(c, s, 34, TEXT);
        t.setLetterSpacing(-0.02f);
        return t;
    }

    /** 分组头：13pt、全大写式的小字灰色，离上一组 20dp、离本组 6dp。 */
    public static TextView sectionHeader(Context c, String s) {
        TextView t = tv(c, s, 13, SUB);
        Ui.padding(t, 32, 20, 32, 6, c);
        return t;
    }

    public static TextView sectionFooter(Context c, String s) {
        TextView t = tv(c, s, 13, SUB);
        Ui.padding(t, 32, 6, 32, 0, c);
        return t;
    }

    /** 行内主标签 17pt。 */
    public static TextView rowLabel(Context c, String s) {
        return tv(c, s, 17, TEXT);
    }

    /** 行内值 17pt 灰色，右对齐——iOS 设置页的右值列。 */
    public static TextView rowValue(Context c, String s) {
        return tv(c, s, 17, SUB);
    }

    // ---------- 布局 ----------

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static void padding(View v, float l, float t, float r, float b, Context c) {
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }

    public static LinearLayout.LayoutParams lp(Context c, float wDp, float hDp) {
        return new LinearLayout.LayoutParams(dim(c, wDp), dim(c, hDp));
    }

    public static LinearLayout.LayoutParams lpW(Context c, float wDp, float hDp, float weight) {
        LinearLayout.LayoutParams p = lp(c, 0, hDp);
        p.weight = weight;
        return p;
    }

    private static int dim(Context c, float v) {
        if (v == -1) return ViewGroup.LayoutParams.MATCH_PARENT;
        if (v == -2) return ViewGroup.LayoutParams.WRAP_CONTENT;
        return dp(c, v);
    }

    public static View spacer(Context c, float hDp) {
        View v = new View(c);
        v.setLayoutParams(lp(c, -1, hDp));
        return v;
    }

    /**
     * iOS 分隔线：0.5dp、半透明，从左侧 16dp 起（对齐文字起点，不穿过行首留白）。
     * @param insetLeftDp 左缩进；传 0 表示通栏
     */
    public static View separator(Context c, float insetLeftDp) {
        LinearLayout wrap = row(c);
        View gap = new View(c);
        gap.setLayoutParams(lp(c, insetLeftDp, 1));
        View line = new View(c);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(0, dp(c, 0.5f));
        lineLp.weight = 1;
        wrap.addView(gap);
        wrap.addView(line, lineLp);
        return wrap;
    }

    /** 分组卡片的水平外边距：iOS grouped 列表统一 16dp。 */
    public static View inset(Context c, View content) {
        LinearLayout wrap = col(c);
        Ui.padding(wrap, 16, 0, 16, 0, c);
        wrap.addView(content, lp(c, -1, -2));
        return wrap;
    }

    // ---------- 动效 ----------

    /** 系统动画关掉时，一切都换成"立刻到位"。 */
    public static boolean animationsOff(Context c) {
        if (Build.VERSION.SDK_INT < 26) return false;
        float s = android.provider.Settings.Global.getFloat(c.getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return s == 0f;
    }

    /**
     * 按下反馈：scale 1 → 0.97，140ms 下压 / 200ms 回弹，同一条减速曲线。
     * 只补"压下去有实体感"这一层，触控事件照样透传，不影响 click。
     */
    public static void pressable(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    scale(view, 0.97f, 140);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    scale(view, 1f, 200);
                }
                return false;
            }
        });
    }

    private static void scale(View v, float to, int ms) {
        if (animationsOff(v.getContext())) return;
        v.animate().scaleX(to).scaleY(to).setDuration(ms)
                .setInterpolator(ease()).start();
    }

    /**
     * 页面进场：alpha 0→1 + 6dp 上移，220ms。
     * 位移只有 6dp——再大就成了"幻灯片"，iOS 的页面切换读的是内容落位，不是位移本身。
     */
    public static void enter(View v) {
        if (animationsOff(v.getContext())) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 6));
        v.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(ease()).start();
    }

    /** 分段控件滑块的位移：只有位置变化，没有缩放、没有弹跳。 */
    public static void moveTo(View v, int x, boolean animate) {
        if (!animate || animationsOff(v.getContext())) {
            v.animate().cancel();
            v.setTranslationX(x);
            return;
        }
        v.animate().translationX(x).setDuration(220)
                .setInterpolator(easeInOut()).start();
    }

    /**
     * 比例条从 0 长到目标值。
     * 这个动效只在"页面刚进来"时跑一次，用来解释"这张条代表多长"；
     * 数值本身不做滚动，数字一变就变，滚动的数字只会让人读不准。
     */
    public static void growBar(View v, float ratio, int delayMs) {
        float r = Math.max(0f, Math.min(1f, ratio));
        // 轴心必须先钉在左边：动画关掉时走下面那个分支，漏掉 pivot 就会从中间往两边扩，
        // 左边空出半个条，和动画版本长得不一样。
        v.setPivotX(0f);
        if (animationsOff(v.getContext())) {
            v.setScaleX(r);
            return;
        }
        v.setScaleX(0f);
        v.animate().scaleX(r).setDuration(420).setStartDelay(delayMs)
                .setInterpolator(ease()).start();
    }

    // ---------- 小部件 ----------

    /** 对勾：14pt 粗、systemBlue。选中反馈只有勾，不给整行换色。 */
    public static TextView checkMark(Context c) {
        TextView t = new TextView(c);
        t.setText("\u2713");
        t.setTextSize(18);
        t.setTextColor(TINT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** 列表右侧的 chevron（›）：告诉用户"点进去还有一层"。 */
    public static TextView chevron(Context c) {
        TextView t = tv(c, "\u203A", 20, TERTIARY);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 圆点。 */
    public static View dot(Context c, int color, float sizeDp) {
        View v = new View(c);
        v.setBackground(oval(color));
        return v;
    }

    /** 比例条轨道：6dp 高、深灰底；填充由调用方叠一层 scaleX 的 View。 */
    public static FrameLayout track(Context c, float hDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(round(0xFFE8E8ED, c, hDp / 2f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, hDp));
        f.setLayoutParams(lp);
        return f;
    }

    public static View trackFill(Context c, int color, float hDp) {
        View v = new View(c);
        v.setBackground(round(color, c, hDp / 2f));
        v.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, hDp), Gravity.LEFT));
        return v;
    }

    /**
     * 分段控件底：iOS 是 0.5pt 描边 + 比容器略深的底。
     * 单独抽出来，EntryPage 之外的地方（例如筛选）也能复用同一套观感。
     */
    public static GradientDrawable segmentedBg(Context c) {
        GradientDrawable g = round(0x0F000000, c, 9);
        g.setStroke(Math.max(1, dp(c, 0.5f)), 0x14000000);
        return g;
    }

    /** 把任意 int 颜色调一个 alpha（0..1）。 */
    public static int withAlpha(int color, float a) {
        return Color.argb(Math.round(255 * Math.max(0f, Math.min(1f, a))),
                Color.red(color), Color.green(color), Color.blue(color));
    }
}
