package com.dsh.ledger.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;
import com.dsh.ledger.util.Dates;
import com.dsh.ledger.util.Money;

import java.util.Calendar;
import java.util.List;

/**
 * 记一笔 / 编辑记录。
 *
 * <h3>布局（v1.0.4 改造）</h3>
 * 这一页原来的问题：分类有 12 行，保存按钮排在内容最末尾，
 * 用户必须滑到底才能看到"记这一笔"；而页头的大标题与按钮在同一个滚动体里，
 * 内容一长页头就被顶出去，收起态的导航栏标题又没及时接上，中间那一屏什么都没有。
 *
 * 现在的分层见 {@link BasePage}：
 * <pre>
 *   44dp 固定导航栏（白底、居中标题；右侧留空，导入入口在「我的」页）
 *   ── 可滚动区 ──
 *     52dp 大标题区（随内容滚走）
 *     收支分段 → 金额 → 支付渠道 → 分类 → 详情 → 页面留白
 *   ── 常驻页脚 ──
 *     「记这一笔」50dp + 编辑态第二行「删除这笔记录」
 * </pre>
 * 保存按钮因此<b>永远在屏幕底部、不需滚动即可见、可点</b>，点击区 50dp（≥48dp）。
 *
 * <h3>排版</h3>
 * 34pt 大标题 / 44pt 金额 / 17pt 行标签 / 13pt 分区头 / 11pt 脚注。
 * 金额与所有数字用等宽，连续录入时不会左右抖。
 *
 * <h3>动效</h3>
 * 只有按下 0.97、页面进场 6dp 位移、分段滑块位移。没有数字滚动。
 * 系统动画关掉时三者全部跳过（见 {@link Ui#animationsOff}）。
 */
public class EntryPage extends BasePage {

    public interface Listener {
        void onSaved(boolean edited);

        void onDeleted();

        void onCancelEdit();
    }

    private static final int MAX_NOTE = 40;

    private final Db db;
    private Listener listener;

    private long editingId = -1;
    private String type = Cats.TYPE_EXPENSE;
    private String channel = Cats.WECHAT.key;
    private String category = "food";
    private long occurredAt = Dates.now();
    private String note = "";
    /** 正在写库：防双击重复插入 / 重复删除。写库在 UI 线程同步完成，不需要更重的同步手段。 */
    private boolean busy = false;

    private EditText amountInput;
    private EditText noteInput;
    private TextView timeValue;
    private TextView headerTitle;
    private SegmentedControl segmented;
    private LinearLayout catCard;
    private LinearLayout channelCard;
    private TextView signLabel;
    private TextView submit;
    private TextView destructive;

    private static final InputFilter AMOUNT_FILTER = new InputFilter() {
        @Override
        public CharSequence filter(CharSequence source, int start, int end, Spanned dest, int dstart, int dend) {
            String next = dest.toString().substring(0, dstart) + source.subSequence(start, end)
                    + dest.toString().substring(dend);
            if (next.isEmpty()) return null;
            return next.matches("\\d{0,9}(\\.\\d{0,2})?") ? null : "";
        }
    };

    private static final InputFilter NOTE_FILTER = new InputFilter.LengthFilter(MAX_NOTE);

    /**
     * 备注过滤器：除了长度，还要把换行换成空格。
     * 备注是单行右对齐的输入框，粘进来一段带 \n 的文字会让行高突然跳一格，
     * 把下面的"时间"行挤下去——这也是"文字被挤出来"的一种。
     */
    private static final InputFilter NOTE_SANITIZE = new InputFilter() {
        @Override
        public CharSequence filter(CharSequence source, int start, int end, Spanned dest, int dstart, int dend) {
            if (source == null) return null;
            boolean dirty = false;
            StringBuilder sb = new StringBuilder(end - start);
            for (int i = start; i < end; i++) {
                char ch = source.charAt(i);
                if (ch == '\n' || ch == '\r' || ch == '\t') {
                    sb.append(' ');
                    dirty = true;
                } else {
                    sb.append(ch);
                }
            }
            return dirty ? sb.toString() : null;
        }
    };

    public EntryPage(Activity a) {
        super(a, "记一笔", null);
        this.db = Db.get(a);
        build();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean isEditing() {
        return editingId > 0;
    }

    /** 编辑一条已有记录。 */
    public void edit(Tx t) {
        editingId = t.id;
        type = t.type;
        channel = t.channel;
        category = t.category;
        occurredAt = t.occurredAt;
        note = t.note == null ? "" : t.note;
        build();
        String amt = centsToInput(t.amountCents);
        amountInput.setText(amt);
        amountInput.setSelection(amt.length());
        noteInput.setText(note);
        scrollToTop();
    }

    /** 回到空白新建态，并把草稿清掉。 */
    public void reset() {
        editingId = -1;
        type = Cats.TYPE_EXPENSE;
        channel = Cats.WECHAT.key;
        category = "food";
        occurredAt = Dates.now();
        note = "";
        build();
        scrollToTop();
    }

    /** 新建空白页（离开编辑态时用），保留上次的渠道与分类。 */
    public void resetKeepingPrefs() {
        String keepChannel = channel;
        String keepCategory = category;
        String keepType = type;
        reset();
        channel = keepChannel;
        category = keepCategory;
        type = keepType;
        build();
        scrollToTop();
    }

    private String centsToInput(long cents) {
        long yuan = cents / 100L;
        long frac = cents % 100L;
        return yuan + "." + (frac < 10 ? "0" + frac : String.valueOf(frac));
    }

    private void clearForNext() {
        editingId = -1;
        // 只清金额与备注：类型 / 渠道 / 分类 / 时间 保留，连续记账不再重复选一遍
        amountInput.setText("");
        noteInput.setText("");
        note = "";
        amountInput.requestFocus();
    }

    // ================= 结构 =================

    private void build() {
        busy = false;
        removeAllViewsInBody();
        header.setSubtitle(null);
        headerTitle = header.getLargeTitle();
        headerTitle.setText(editingId > 0 ? "编辑记录" : "记一笔");

        LinearLayout b = body;

        // ---------- 收支分段 ----------
        LinearLayout segWrap = Ui.col(act);
        Ui.padding(segWrap, 16, 4, 16, 0, act);
        segmented = new SegmentedControl(act, new String[]{"支出", "收入"});
        segmented.setSelected(Cats.TYPE_INCOME.equals(type) ? 1 : 0);
        segmented.setOnChange(new SegmentedControl.OnChange() {
            @Override
            public void onChange(int index) {
                switchType(index == 0 ? Cats.TYPE_EXPENSE : Cats.TYPE_INCOME);
            }
        });
        segWrap.addView(segmented, Ui.lp(act, ViewGroup.LayoutParams.MATCH_PARENT, 34));
        b.addView(segWrap);

        // ---------- 金额 ----------
        b.addView(amountBlock());
        b.addView(Ui.spacer(act, 4));

        // ---------- 渠道 ----------
        b.addView(Ui.sectionHeader(act, "支付渠道"));
        channelCard = Ui.group(act);
        rebuildChannels();
        b.addView(Ui.inset(act, channelCard));

        // ---------- 分类 ----------
        b.addView(Ui.sectionHeader(act, "分类"));
        catCard = Ui.group(act);
        rebuildCategories();
        b.addView(Ui.inset(act, catCard));

        // ---------- 详情 ----------
        b.addView(Ui.sectionHeader(act, "详情"));
        b.addView(Ui.inset(act, detailCard()));

        // 常驻页脚会盖住滚动区底部，这里留出视觉呼吸，不依赖"算准页脚高度"
        b.addView(Ui.spacer(act, 16));

        // ---------- 页脚：保存按钮常驻 ----------
        footerWrapBuild();

        attachTitleSlot();
        scrollToTop();
        header.reset();
        refreshTimeText();
        refreshSign();
    }

    /** 只清 body 而不重建 header（header 由 BasePage 持有，重复 build 时不能丢）。 */
    private void removeAllViewsInBody() {
        body.removeAllViews();
        // 标题占位由 attachTitleSlot() 在 build 末尾重新挂回第 0 位
        if (titleSlot.getParent() != null) ((ViewGroup) titleSlot.getParent()).removeView(titleSlot);
    }

    private void footerWrapBuild() {
        footerClear();
        submit = primaryButton(editingId > 0 ? "保存修改" : "记这一笔");
        submit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        footerAdd(submit, 50);

        if (editingId > 0) {
            footerSpace(8);
            destructive = secondaryButton("删除这笔记录", Ui.RED);
            destructive.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDelete();
                }
            });
            footerAdd(destructive, 50);
        }
    }


    // ---------- 金额 ----------

    private View amountBlock() {
        LinearLayout wrap = Ui.row(act);
        Ui.padding(wrap, 20, 10, 20, 6, act);
        wrap.setGravity(Gravity.CENTER_VERTICAL);

        signLabel = Ui.bold(act, "¥", 34, Ui.TERTIARY);
        LinearLayout.LayoutParams slp = Ui.lp(act, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.rightMargin = Ui.dp(act, 6);
        wrap.addView(signLabel, slp);

        amountInput = new EditText(act);
        amountInput.setBackground(null);
        amountInput.setHint("0.00");
        amountInput.setHintTextColor(Ui.TERTIARY);
        amountInput.setTextColor(Ui.TEXT);
        amountInput.setTextSize(40);
        amountInput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        amountInput.setLetterSpacing(-0.02f);
        amountInput.setSingleLine(true);
        amountInput.setIncludeFontPadding(false);
        amountInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amountInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        amountInput.setFilters(new InputFilter[]{AMOUNT_FILTER});
        amountInput.setPadding(0, 0, 0, Ui.dp(act, 2));
        // 金额是这一页唯一"会变长"的焦点元素，必须能缩、不能被挤出右边界
        wrap.addView(amountInput, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return wrap;
    }

    private void refreshSign() {
        if (signLabel == null) return;
        // 符号跟着收支方向走：支出用「¥」，收入用「+¥」。两者都不上色——
        // 这一页只需要一个强调色（主按钮），金额本身的颜色留给明细与统计。
        signLabel.setText(Cats.TYPE_INCOME.equals(type) ? "+¥" : "¥");
    }

    // ---------- 渠道 ----------

    private void rebuildChannels() {
        channelCard.removeAllViews();
        for (int i = 0; i < Cats.CHANNELS.length; i++) {
            final Cats.Channel ch = Cats.CHANNELS[i];
            channelCard.addView(checkRow(ch.label, ch.key.equals(channel), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    channel = ch.key;
                    rebuildChannels();
                }
            }));
            if (i < Cats.CHANNELS.length - 1) channelCard.addView(Ui.separator(act, 16));
        }
    }

    // ---------- 分类 ----------

    private void rebuildCategories() {
        catCard.removeAllViews();
        Cats.Cat[] cats = Cats.cats(type);
        for (int i = 0; i < cats.length; i++) {
            final Cats.Cat cat = cats[i];
            catCard.addView(checkRow(cat.label, cat.key.equals(category), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    category = cat.key;
                    rebuildCategories();
                }
            }));
            if (i < cats.length - 1) catCard.addView(Ui.separator(act, 16));
        }
    }

    /**
     * 带勾选的列表行。
     * 行高 48dp 保证点击区达标；勾在最右，未选中时留出同样的位置，
     * 否则选中一行会让整行文字左右跳一格。
     * 标签单行 + 尾部省略：分类名再长也不会把对勾挤出卡片。
     */
    private View checkRow(String label, boolean checked, View.OnClickListener click) {
        LinearLayout r = Ui.listRow(act, 48);
        TextView t = Ui.rowLabel(act, label);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(t, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView check = Ui.checkMark(act);
        check.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, Ui.lp(act, 24, 24));
        r.setOnClickListener(click);
        Ui.selectable(r);
        return r;
    }

    // ---------- 详情 ----------

    private View detailCard() {
        LinearLayout g = Ui.group(act);

        // 复制上笔：只在新建态出现。编辑一笔旧记录时再"复制上笔"只会把正在改的字段冲掉。
        if (editingId <= 0) {
            TextView lastValue = Ui.rowValue(act, lastSummary());
            g.addView(valueRow("复制上笔", lastValue, true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    copyLast();
                }
            }));
            g.addView(Ui.separator(act, 16));
        }

        // 时间行：右侧值 + chevron，表示点进去还有一层（日期 → 时间）
        timeValue = Ui.tv(act, "", 17, Ui.SUB);
        g.addView(valueRow("时间", timeValue, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickDateTime();
            }
        }));

        g.addView(Ui.separator(act, 16));

        // 备注行：标签固定宽，输入框右对齐；所有过滤器都在这里收口
        LinearLayout noteRow = Ui.listRow(act, 48);
        noteRow.addView(Ui.rowLabel(act, "备注"),
                Ui.lp(act, 56, ViewGroup.LayoutParams.WRAP_CONTENT));
        noteInput = new EditText(act);
        noteInput.setBackground(null);
        noteInput.setHint("可选");
        noteInput.setHintTextColor(Ui.TERTIARY);
        noteInput.setTextColor(Ui.TEXT);
        noteInput.setTextSize(17);
        noteInput.setSingleLine(true);
        noteInput.setGravity(Gravity.END);
        noteInput.setIncludeFontPadding(false);
        noteInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        noteInput.setPadding(0, 0, 0, 0);
        noteInput.setFilters(new InputFilter[]{NOTE_FILTER, NOTE_SANITIZE});
        noteRow.addView(noteInput, Ui.lpW(act, 0, 48, 1));
        g.addView(noteRow);

        return g;
    }

    // ================= 行为 =================

    /** 上一笔的摘要（右侧值），没有记录时给一句提示而不是空白。 */
    private String lastSummary() {
        List<Tx> all = db.list(null, null, null, null);
        if (all.isEmpty()) return "暂无记录";
        Tx t = all.get(0);
        return Cats.catLabel(t.type, t.category) + " · " + Cats.channel(t.channel).label
                + " · ¥" + Money.fmt(t.amountCents);
    }

    /**
     * 一键带入上一笔的类型 / 渠道 / 分类 / 金额。
     *
     * <p>时间与备注不动：复制的是"这笔长什么样"，不是"在上一笔的时刻再记一次"。
     * 金额可以再改，改完直接点「记这一笔」。
     */
    private void copyLast() {
        List<Tx> all = db.list(null, null, null, null);
        if (all.isEmpty()) {
            toast("还没有记录可以复制");
            return;
        }
        Tx t = all.get(0);
        type = t.type;
        channel = t.channel;
        category = t.category;
        segmented.setSelected(Cats.TYPE_INCOME.equals(type) ? 1 : 0);
        rebuildChannels();
        rebuildCategories();
        refreshSign();
        String amt = centsToInput(t.amountCents);
        amountInput.setText(amt);
        amountInput.setSelection(amt.length());
        toast("已带入上一笔：" + Cats.catLabel(type, category) + " · " + Cats.channel(channel).label);
    }

    private void switchType(String newType) {
        if (newType.equals(type)) return;
        type = newType;
        Cats.Cat[] cats = Cats.cats(type);
        boolean ok = false;
        for (Cats.Cat c : cats) if (c.key.equals(category)) ok = true;
        if (!ok) category = cats[0].key;
        rebuildCategories();
        refreshSign();
    }

    private void refreshTimeText() {
        if (timeValue == null) return;
        String label;
        if (Dates.ymd(occurredAt).equals(Dates.ymd(Dates.now()))) {
            label = "今天 " + Dates.hm(occurredAt);
        } else {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(occurredAt);
            int nowYear = Calendar.getInstance().get(Calendar.YEAR);
            label = (c.get(Calendar.YEAR) == nowYear ? "" : c.get(Calendar.YEAR) + "年")
                    + (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日 "
                    + Dates.hm(occurredAt);
        }
        timeValue.setText(label);
    }

    private void pickDateTime() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(occurredAt);
        DatePickerDialog dp = new DatePickerDialog(act, new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(DatePicker view, int year, int month, int day) {
                Calendar cc = Calendar.getInstance();
                cc.setTimeInMillis(occurredAt);
                cc.set(year, month, day);
                occurredAt = cc.getTimeInMillis();
                refreshTimeText();
                pickTime();
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dp.show();
    }

    private void pickTime() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(occurredAt);
        TimePickerDialog tp = new TimePickerDialog(act, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(TimePicker view, int hour, int minute) {
                Calendar cc = Calendar.getInstance();
                cc.setTimeInMillis(occurredAt);
                cc.set(Calendar.HOUR_OF_DAY, hour);
                cc.set(Calendar.MINUTE, minute);
                cc.set(Calendar.SECOND, 0);
                cc.set(Calendar.MILLISECOND, 0);
                occurredAt = cc.getTimeInMillis();
                refreshTimeText();
            }
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                android.text.format.DateFormat.is24HourFormat(act));
        tp.show();
    }

    private void save() {
        // 双击/连点保护：一次点击只落一笔。没有这个标志位时，
        // 手指抖两下就会写两条一模一样的记录，而且库里没有任何字段能事后区分。
        if (busy) return;
        long cents = Money.parseCents(amountInput.getText().toString());
        if (cents <= 0) {
            toast("先填一个大于 0 的金额");
            amountInput.requestFocus();
            return;
        }
        busy = true;
        if (submit != null) submit.setEnabled(false);
        Tx t = new Tx();
        t.amountCents = cents;
        t.type = type;
        t.channel = channel;
        t.category = category;
        t.note = noteInput.getText().toString().trim();
        t.occurredAt = occurredAt;

        boolean edited = editingId > 0;
        if (edited) {
            t.id = editingId;
            db.update(t);
            toast("已保存修改");
            editingId = -1;
            busy = false;
            if (submit != null) submit.setEnabled(true);
            if (listener != null) listener.onSaved(true);
        } else {
            db.insert(t);
            toast("已记一笔 · " + Cats.typeLabel(type) + " ¥" + Money.fmt(cents));
            clearForNext();
            busy = false;
            if (submit != null) submit.setEnabled(true);
            if (listener != null) listener.onSaved(false);
        }
    }

    private void confirmDelete() {
        new AlertDialog.Builder(act)
                .setTitle("删除这笔记录？")
                .setMessage("删除后不可恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (busy) return;
                        busy = true;
                        if (editingId > 0) db.delete(editingId);
                        editingId = -1;
                        busy = false;
                        if (listener != null) listener.onDeleted();
                    }
                })
                .show();
    }

    // ================= 导入结果 =================

    /**
     * 导入结果提示。
     *
     * <p>v1.0.11 起导入入口搬到了「我的」页：录入页是"刚付完钱马上记一笔"的高频路径，
     * 导航栏右侧放一个批量导入，会让人在急着记账时误触。
     * 这一页只保留结果回填（导入成功后跳明细页，同时在这里轻提示一句）。
     */
    public void notifyImportResult(String message) {
        toast(message);
    }

    private void toast(String s) {
        Toast.makeText(act, s, Toast.LENGTH_SHORT).show();
    }
}
