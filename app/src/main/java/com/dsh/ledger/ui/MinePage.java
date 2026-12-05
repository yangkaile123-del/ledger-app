package com.dsh.ledger.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.util.Dates;
import com.dsh.ledger.util.Money;

/**
 * 「我的」——第四个页签。
 *
 * <p>骨架完全沿用 {@link BasePage}：固定 44dp 导航栏 + weight=1 滚动区 + 可留空的页脚。
 * 这一页只做两件事：
 * <ol>
 *   <li>把「导入」从录入页挪过来（录入页是"记一笔"的高频路径，导航栏右侧留给它不划算）；</li>
 *   <li>给一个能看见"账本里到底有多少条"的地方——条数、最早/最晚时间、两个渠道各自的条数。</li>
 * </ol>
 *
 * <p>字阶沿用全工程的那一套：34（大标题，由 header 提供）/ 20 / 17 / 15 / 13 / 11。
 * 颜色不单独承载信息——每行都是"标签 + 值"的文字组合，颜色只做附加提示。
 */
public class MinePage extends BasePage {

    public interface Listener {
        /** 点了「导入」：交给 Activity 去拉起系统文件选择器。 */
        void onPickImportFile();

        /** 点了「导出」：交给 Activity 去拉起"保存到"选择器并写 CSV。 */
        void onExportFile();
    }

    private final Listener listener;
    private LinearLayout content;

    public MinePage(Activity a, Listener l) {
        super(a, "我的", null);
        this.listener = l;
        build();
    }

    private void build() {
        body.removeAllViews();
        header.setSubtitle(null);
        header.getLargeTitle().setText("我的");

        content = Ui.col(act);
        body.addView(content);

        attachTitleSlot();
        refresh();
    }

    /** 数据变了（导入/录入/删除）时由 Activity 调，刷新"账本概况"里的数字。 */
    public void refresh() {
        if (content == null) return;
        content.removeAllViews();

        Db db = Db.get(act);
        long total = db.count();
        long now = Dates.now();
        long from = 0L, to = now + 366L * 24 * 3600 * 1000;   // 给一个足够宽的时间窗，覆盖到未来
        long exp = db.sum(from, to, null, Cats.TYPE_EXPENSE);
        long inc = db.sum(from, to, null, Cats.TYPE_INCOME);

        // ---------- 账本概况 ----------
        content.addView(Ui.sectionHeader(act, "账本概况"));

        LinearLayout card = Ui.rowsCard(act);
        card.addView(valueRow("记录总数", total + " 笔"));

        card.addView(separator());
        card.addView(channelRow(Cats.WECHAT.key, count(db, Cats.WECHAT.key, from, to)));
        card.addView(separator());
        card.addView(channelRow(Cats.ALIPAY.key, count(db, Cats.ALIPAY.key, from, to)));

        content.addView(card);
        content.addView(Ui.sectionFooter(act,
                "支出合计 ¥" + Money.fmt(exp)
                        + "，收入合计 ¥" + Money.fmt(inc)
                        + "。统计口径与「统计」页一致。"));

        // ---------- 账单导入 / 导出 ----------
        content.addView(Ui.sectionHeader(act, "账单导入与导出"));
        LinearLayout ioCard = Ui.rowsCard(act);
        ioCard.addView(actionRow("导入", "微信 .xlsx / 支付宝 .csv", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onPickImportFile();
            }
        }));
        ioCard.addView(separator());
        ioCard.addView(actionRow("导出", "整本账导出成 .csv", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onExportFile();
            }
        }));
        content.addView(ioCard);
        content.addView(Ui.sectionFooter(act,
                "导入支持微信支付账单（.xlsx）与支付宝交易明细（.csv），"
                        + "库里已有的同一条会自动跳过，重复导入不会记成两笔。"
                        + "导出是「日期,时间,收支,金额,分类,渠道,备注」的 CSV，"
                        + "和导入模板同一列序，导回来能逐笔对上。"));

        // ---------- 说明 ----------
        content.addView(Ui.sectionHeader(act, "关于"));
        LinearLayout aboutCard = Ui.rowsCard(act);
        aboutCard.addView(valueRow("版本", versionName()));
        aboutCard.addView(separator());
        aboutCard.addView(valueRow("数据位置", "本机 SQLite（不上传）"));
        content.addView(aboutCard);

        content.addView(Ui.spacer(act, 24));
    }

    // ---------------- 行 ----------------

    private View valueRow(String label, String value) {
        LinearLayout row = Ui.row(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), 0);

        TextView l = Ui.tv(act, label, 17, Ui.TEXT);
        l.setSingleLine(true);
        row.addView(l, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView v = Ui.tv(act, value, 15, Ui.SUB);
        v.setSingleLine(true);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setMinimumHeight(Ui.dp(act, 44));
        return row;
    }

    /** 渠道行：品牌色圆点 + 渠道名 + 条数。圆点是附加提示，文字自己说得清。 */
    private View channelRow(String channelKey, int n) {
        LinearLayout row = Ui.row(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), 0);

        Cats.Channel ch = Cats.channel(channelKey);
        View dot = new View(act);
        dot.setBackground(Ui.oval(ch.color));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(act, 8), Ui.dp(act, 8));
        dlp.rightMargin = Ui.dp(act, 8);
        row.addView(dot, dlp);

        TextView l = Ui.tv(act, ch.label, 17, Ui.TEXT);
        l.setSingleLine(true);
        row.addView(l, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView v = Ui.tv(act, n + " 笔", 15, Ui.SUB);
        v.setSingleLine(true);
        Ui.mono(v);
        row.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setMinimumHeight(Ui.dp(act, 44));
        return row;
    }

    /** 动作行：左边动作名（TINT），右边一句说明（SUB）。整行 52dp 可点，点击区高于 48dp。 */
    private View actionRow(String label, String detail, View.OnClickListener click) {
        LinearLayout row = Ui.row(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), 0);

        TextView l = Ui.tv(act, label, 17, Ui.TINT);
        l.setSingleLine(true);
        row.addView(l, Ui.lpW(act, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView d = Ui.tv(act, detail, 13, Ui.SUB);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        d.setGravity(Gravity.END);
        row.addView(d, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setMinimumHeight(Ui.dp(act, 48));
        row.setOnClickListener(click);
        Ui.selectable(row);
        return row;
    }

    private View separator() {
        return Ui.separator(act, 16);
    }

    private static int count(Db db, String channelKey, long from, long to) {
        return db.list(from, to, channelKey, null).size();
    }

    private String versionName() {
        try {
            String v = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
            return v == null ? "-" : v;
        } catch (Exception e) {
            return "-";
        }
    }
}
