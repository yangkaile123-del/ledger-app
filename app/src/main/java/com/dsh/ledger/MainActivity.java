package com.dsh.ledger;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;
import com.dsh.ledger.ui.DetailPage;
import com.dsh.ledger.ui.EntryPage;
import com.dsh.ledger.ui.MinePage;
import com.dsh.ledger.ui.StatsPage;
import com.dsh.ledger.ui.TabBar;
import com.dsh.ledger.ui.Ui;
import com.dsh.ledger.util.BillExporter;
import com.dsh.ledger.util.Importer;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 单 Activity + 四页（记一笔 / 明细 / 统计 / 我的）+ 底部 Tab。
 *
 * 页面装配只做三件事：
 * 1. 四页各自持有自己的导航栏与滚动区，切页不重建，滚动位置随之保留；
 * 2. 切页只做 220ms 的淡入 + 6dp 位移（见 Ui.enter），tab 本身不做动效；
 * 3. 数据改动后同时刷新明细与统计（以及「我的」里的账本概况），保证几页看到的是同一份数据库。
 *
 * 导入入口挂在「我的」页（v1.0.11 从录入页挪过来）：选文件 → 按文件名/表头自动识别是微信还是
 * 支付宝 → 后台线程解析写入 → 回到明细。导入与手打走的是同一条 Db.insert，
 * 所以明细、统计、筛选对两者一视同仁，库里完全同构。
 *
 * 不依赖 AndroidX，Android 5.0+ 直接可跑。
 */
public class MainActivity extends Activity implements EntryPage.Listener, DetailPage.Listener,
        MinePage.Listener {

    private FrameLayout container;
    private TabBar tabBar;
    private EntryPage entry;
    private DetailPage detail;
    private StatsPage stats;
    private MinePage mine;
    private int current = 0;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ProgressDialog importing;
    private ProgressDialog exporting;
    /** 当前待导入文件的显示名（用于识别微信 / 支付宝）。 */
    private String importName = "";
    /** 导出用的 requestCode，与导入（Importer.REQUEST_CODE）区分开。 */
    private static final int REQ_EXPORT = 0x1D1;
    /** 明细页「导出当前结果」用的 requestCode：带一份现成的行集合去写文件。 */
    private static final int REQ_EXPORT_ROWS = 0x1D2;
    /** 明细页传过来的那几行，等文件选择器回来后再写。 */
    private List<Tx> pendingExportRows;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window w = getWindow();
        w.setStatusBarColor(Ui.BAR);
        w.setNavigationBarColor(Ui.BAR);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        container = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        clp.weight = 1;
        root.addView(container, clp);

        root.addView(TabBar.topHairline(this));

        tabBar = new TabBar(this);
        tabBar.setOnSelect(new TabBar.OnSelect() {
            @Override
            public void onSelect(int index) {
                show(index);
            }
        });
        root.addView(tabBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        setContentView(root);
        applyInsets(root);

        entry = new EntryPage(this);
        entry.setListener(this);
        detail = new DetailPage(this);
        detail.setListener(this);
        stats = new StatsPage(this);
        mine = new MinePage(this, this);

        show(0);
    }

    private void applyInsets(final View root) {
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                    android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    v.setPadding(0, sys.top, 0, Math.max(sys.bottom, ime.bottom));
                    return insets;
                }
            });
            root.requestApplyInsets();
        } else {
            root.setPadding(0, statusBarHeight(), 0, navBarHeight());
        }
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private int navBarHeight() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private void show(int index) {
        show(index, true);
    }

    /**
     * @param refresh 是否顺手刷新目标页。调用方刚刚 refreshAll() 过就传 false，
     *                否则会白跑一整轮查询 + 整月行重建（保存、删除、导入都是这种情况）。
     */
    private void show(int index, boolean refresh) {
        if (index == current && container.getChildCount() > 0) {
            tabBar.setSelected(index);
            if (refresh) refreshPage(index);
            return;
        }
        current = index;
        container.removeAllViews();
        View page = index == 0 ? entry : index == 1 ? detail : index == 2 ? stats : mine;
        container.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (refresh) refreshPage(index);
        tabBar.setSelected(index);
        Ui.enter(page);
    }

    private void refreshPage(int index) {
        if (index == 1) detail.refresh();
        if (index == 2) stats.refresh();
        if (index == 3) mine.refresh();
    }

    private void refreshAll() {
        detail.refresh();
        stats.refresh();
        mine.refresh();
    }

    // ---------------- 回调 ----------------

    @Override
    public void onSaved(boolean edited) {
        refreshAll();
        // 两种保存都要落到明细：新增后停在同一页，用户得自己点一下才知道记没记上，
        // 而"入库就能在流水里看到"正是这个 app 最该立刻给出的确认。
        if (edited) entry.reset();
        show(1, false);
    }

    @Override
    public void onDeleted() {
        entry.reset();
        refreshAll();
        show(1, false);
    }

    @Override
    public void onCancelEdit() {
        entry.reset();
        show(1);
    }

    @Override
    public void onEdit(Tx t) {
        entry.edit(t);
        show(0);
    }

    @Override
    public void onDataChanged() {
        stats.refresh();
    }

    @Override
    public void onBackPressed() {
        if (entry != null && entry.isEditing()) {
            entry.reset();
            show(1);
            return;
        }
        if (current != 0) {
            show(0);
            return;
        }
        super.onBackPressed();
    }

    // ---------------- 导入账单 ----------------

    /**
     * 「我的」页的「导入」会调到这里。
     *
     * <p>微信导出的 .xlsx 与支付宝导出的 .csv 都要能选中，所以 MIME 给得很宽：
     * 各家 ROM 的文件选择器对 xlsx 的 MIME 上报不一致（有的报
     * application/vnd.openxmlformats-officedocument.spreadsheetml.sheet，有的干脆不报），
     * 于是用星号通配兜底，真正靠文件头和表头判断格式，不靠扩展名。
     */
    @Override
    public void onPickImportFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel", "text/csv", "text/comma-separated-values",
                "text/tab-separated-values", "text/plain", "text/*", "*/*"});
        try {
            startActivityForResult(Intent.createChooser(i, "选择微信 / 支付宝账单文件"), Importer.REQUEST_CODE);
        } catch (Exception e) {
            Toast.makeText(this, "这台设备没有可用的文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    /** 导出整本账：拉起系统"保存到"选择器，写 CSV。 */
    @Override
    public void onExportFile() {
        long total = Db.get(this).count();
        if (total == 0) {
            Toast.makeText(this, "账本还是空的，先记一笔或导入账单", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/csv");
        i.putExtra(Intent.EXTRA_TITLE, BillExporter.suggestFileName());
        try {
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "这台设备没有可用的文件保存入口（账本里现有 " + total + " 笔）",
                    Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 明细页「导出当前结果」：把列表里那几行（已按月份 / 渠道 / 分类 / 关键词筛过）导出。
     *
     * <p>行集合是明细页给的现成结果，这里原样写盘 —— 不重新拼 SQL，
     * 免得「看到的」与「导出的」对不上（尤其是关键词过滤，那一层在 UI 里）。
     */
    @Override
    public void onExportRows(List<Tx> rows) {
        if (rows == null || rows.isEmpty()) {
            Toast.makeText(this, "当前筛选结果里没有记录可导出", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingExportRows = new ArrayList<Tx>(rows);
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/csv");
        i.putExtra(Intent.EXTRA_TITLE, BillExporter.suggestFileName());
        try {
            startActivityForResult(i, REQ_EXPORT_ROWS);
        } catch (Exception e) {
            pendingExportRows = null;
            Toast.makeText(this, "这台设备没有可用的文件保存入口（筛选结果 " + rows.size() + " 笔）",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 选择器给的显示名：表头认不出渠道时拿它兜底。 */
    private String displayName(Uri uri) {
        try {
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                try {
                    int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.moveToFirst()) {
                        String n = c.getString(idx);
                        if (n != null && !n.isEmpty()) return n;
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQ_EXPORT) {
            Uri target = data.getData();
            if (target == null) return;
            doExport(target, displayName(target), null);
            return;
        }

        if (requestCode == REQ_EXPORT_ROWS) {
            Uri target = data.getData();
            if (target == null) return;
            List<Tx> rows = pendingExportRows;
            pendingExportRows = null;
            if (rows == null || rows.isEmpty()) return;
            doExport(target, displayName(target), rows);
            return;
        }

        if (requestCode != Importer.REQUEST_CODE) return;
        final Uri uri = data.getData();
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        importName = displayName(uri);
        showImportFormatThen(uri);
    }

    /**
     * 导入前确认一次。
     *
     * <p>现在不再要求用户按固定模板整理数据——微信导出的 .xlsx 与支付宝导出的 .csv
     * 直接丢进来就行，程序按文件名、文件头（PK 是 xlsx）和表头列名自动识别。
     * 这个对话框存在的意义只有一个：告诉用户"会跳过哪些行"，免得导完之后发现少了几笔。
     */
    private void showImportFormatThen(final Uri uri) {
        String msg = "会自动识别：\n"
                + "· 微信支付账单（.xlsx 导出文件，从「微信支付账单明细」那张表读）\n"
                + "· 支付宝交易明细（.csv 导出文件，自动跳过前面的导出信息与特别提示）\n\n"
                + "逐笔读 时间 / 收或支 / 金额 / 对方与商品说明，映射到现有分类与渠道：\n"
                + "· 微信账单 → 渠道「微信支付」，支付宝账单 → 渠道「支付宝」\n"
                + "· 金额为 0 或「中性交易」「不计收支」的行不入账，计入跳过\n"
                + "· 同一条记录重复导入不会记成两笔：按 时间(到分钟) + 金额 + 收支 + 分类 + 备注 判重，\n"
                + "  库里已有的直接跳过，结果里会写明新增多少 / 跳过多少\n"
                + "· 导入的记录和手动记的完全同构，明细 / 统计 / 筛选无需特判\n\n"
                + "文件：" + (importName == null || importName.isEmpty() ? "（未命名）" : importName);
        new AlertDialog.Builder(this)
                .setTitle("导入账单")
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("开始导入", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        doImport(uri);
                    }
                })
                .show();
    }

    private void doImport(final Uri uri) {
        importing = ProgressDialog.show(this, null, "正在导入…", true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Importer.Result r;
                try {
                    r = Importer.importFromUri(MainActivity.this, uri, importName);
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            dismissImporting();
                            Toast.makeText(MainActivity.this,
                                    "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                final Importer.Result result = r;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        dismissImporting();
                        onImported(result);
                    }
                });
            }
        }, "ledger-import").start();
    }

    private void dismissImporting() {
        if (importing != null) {
            try {
                importing.dismiss();
            } catch (Exception ignored) {
            }
            importing = null;
        }
    }

    /**
     * 导出：后台线程把给定行写成 CSV 到选定 Uri。
     *
     * <p>{@code rows == null} 表示整本账（「我的」页的备份导出）；
     * 传一组行则是明细页「导出当前结果」，此时导的正是屏幕上那一份筛选结果。
     */
    private void doExport(final Uri target, final String name, final List<Tx> given) {
        exporting = ProgressDialog.show(this, null, "正在导出…", true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                int n;
                try {
                    List<Tx> rows = given != null ? given
                            : Db.get(MainActivity.this).list(null, null, null, null);
                    OutputStream os = getContentResolver().openOutputStream(target, "wt");
                    if (os == null) throw new IllegalStateException("打不开目标文件");
                    try {
                        n = BillExporter.write(os, rows);
                    } finally {
                        try {
                            os.close();
                        } catch (Exception ignored) {
                        }
                    }
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            dismissExporting();
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("导出失败")
                                    .setMessage(String.valueOf(e.getMessage()))
                                    .setPositiveButton("知道了", null)
                                    .show();
                        }
                    });
                    return;
                }
                final int written = n;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        dismissExporting();
                        String shown = name == null || name.isEmpty() ? "所选文件" : name;
                        Toast t = Toast.makeText(MainActivity.this,
                                "已导出 " + written + " 笔到 " + shown, Toast.LENGTH_LONG);
                        t.setGravity(Gravity.BOTTOM, 0, Ui.dp(MainActivity.this, 96));
                        t.show();
                    }
                });
            }
        }, "ledger-export").start();
    }

    private void dismissExporting() {
        if (exporting != null) {
            try {
                exporting.dismiss();
            } catch (Exception ignored) {
            }
            exporting = null;
        }
    }

    /** 导入收尾：刷新两页、跳到明细，并明确告诉用户进了多少笔。 */
    private void onImported(Importer.Result r) {
        refreshAll();
        if (r.inserted > 0) {
            entry.resetKeepingPrefs();
            show(1, false);
            Toast t = Toast.makeText(this, r.message(), Toast.LENGTH_LONG);
            t.setGravity(Gravity.BOTTOM, 0, Ui.dp(this, 96));
            t.show();
        } else {
            // 一笔都没进：留在导入发起页，把失败原因给全，别让用户以为导成功了
            show(3, false);
            StringBuilder sb = new StringBuilder(r.message());
            int n = Math.min(3, r.errors.size());
            for (int i = 0; i < n; i++) sb.append('\n').append(r.errors.get(i));
            if (r.errors.size() > n) sb.append("\n…共 ").append(r.errors.size()).append(" 行有问题");
            new AlertDialog.Builder(this)
                    .setTitle("没有导入任何记录")
                    .setMessage(sb.toString())
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }
}
