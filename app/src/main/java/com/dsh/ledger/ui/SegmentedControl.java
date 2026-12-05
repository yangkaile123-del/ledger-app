package com.dsh.ledger.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * iOS 分段控件（UISegmentedControl）。
 *
 * 结构照抄系统实现：一条 0.5dp 外描边、比容器略深的底、一个白色滑块。
 * 滑块挂在容器上而不是轨道里，这样它不参与均分布局；
 * 切换时只移动 translationX，不重建视图，连点也不会闪。
 *
 * 选中态只有"滑块 + 字重变粗"两件事，不给文字换色——
 * iOS 的 segment 选中与否字号字重即可读，颜色留给真正的强调动作。
 */
public class SegmentedControl extends FrameLayout {

    public interface OnChange {
        void onChange(int index);
    }

    private final Activity act;
    private final LinearLayout track;
    private final View thumb;
    private final TextView[] labels;
    private OnChange listener;
    private int selected = 0;

    public SegmentedControl(Activity a, String[] titles) {
        super(a);
        this.act = a;

        setBackground(Ui.segmentedBg(act));
        int pad = Ui.dp(act, 2);
        setPadding(pad, pad, pad, pad);

        // 滑块先加，保证它在文字下面
        thumb = new View(act);
        thumb.setBackground(Ui.round(0xFFFFFFFF, act, 7));
        thumb.setElevation(Ui.dp(act, 1));
        LayoutParams thumbLp = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT);
        thumbLp.leftMargin = pad;
        thumbLp.rightMargin = pad;
        thumbLp.topMargin = pad;
        thumbLp.bottomMargin = pad;
        addView(thumb, thumbLp);

        track = Ui.row(act);
        LayoutParams trackLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        trackLp.leftMargin = pad;
        trackLp.rightMargin = pad;
        trackLp.topMargin = pad;
        trackLp.bottomMargin = pad;
        addView(track, trackLp);

        labels = new TextView[titles.length];
        for (int i = 0; i < titles.length; i++) {
            final int idx = i;
            TextView t = Ui.tv(act, titles[i], 13, Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    select(idx, true);
                }
            });
            Ui.pressable(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            lp.weight = 1;
            track.addView(t, lp);
            labels[i] = t;
        }
        applySelection(false);
    }

    public void setOnChange(OnChange l) {
        this.listener = l;
    }

    public int getSelected() {
        return selected;
    }

    /** 外部同步状态（例如编辑态载入已有记录），不触发回调。 */
    public void setSelected(int index) {
        select(index, false);
    }

    private void select(int index, boolean notify) {
        if (index < 0 || index >= labels.length) return;
        boolean changed = index != selected;
        selected = index;
        applySelection(true);
        if (changed && notify && listener != null) listener.onChange(index);
    }

    private void applySelection(boolean animate) {
        for (int i = 0; i < labels.length; i++) {
            boolean on = i == selected;
            labels[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            labels[i].setTextColor(Ui.TEXT);
        }
        if (getWidth() == 0) return;
        int inner = getWidth() - getPaddingLeft() - getPaddingRight();
        int segW = inner / Math.max(1, labels.length);
        ViewGroup.LayoutParams lp = thumb.getLayoutParams();
        if (lp.width != segW) {
            lp.width = segW;
            thumb.setLayoutParams(lp);
        }
        int target = segW * selected;
        Ui.moveTo(thumb, target, animate);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // 宽度确定后重算滑块尺寸；这里必须走无动画路径，否则首帧会看到滑块从左边滑出来
        int inner = getWidth() - getPaddingLeft() - getPaddingRight();
        int segW = inner / Math.max(1, labels.length);
        ViewGroup.LayoutParams lp = thumb.getLayoutParams();
        if (lp.width != segW) {
            lp.width = segW;
            thumb.setLayoutParams(lp);
            thumb.setTranslationX(segW * selected);
        }
    }
}
