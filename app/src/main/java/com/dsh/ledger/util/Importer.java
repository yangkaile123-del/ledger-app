package com.dsh.ledger.util;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 账单导入：把「微信支付账单」与「支付宝交易明细」的导出文件灌进 tx 表。
 *
 * <h3>分工</h3>
 * <ul>
 *   <li>本类：读字节 → 判编码 → 判渠道（按表头/文件名）→ 交给对应的解析器 → 统一写入。</li>
 *   <li>{@link AlipayBillImporter}：支付宝 CSV（GBK、带说明行、13 列）。</li>
 *   <li>{@link WechatBillImporter}：微信 xlsx（真 ZIP + OOXML，单元格按 r 属性定位列）。</li>
 *   <li>{@link LegacyBillImporter}：早期自定义的「日期,时间,收支,金额,分类,渠道,备注」模板。</li>
 * </ul>
 * 三条路径最后都走 {@code Db.insert(Tx)}，所以导入记录与手打记录在库里完全同构，
 * 明细 / 统计 / 筛选不需要任何特判。库名、版本、表结构、查询签名一行没改。
 *
 * <h3>支付宝文件的实际形态（实测）</h3>
 * <pre>
 * 1-21 行  导出信息 + 特别提示（"支付宝支付科技有限公司"、"起始时间：[…]"…）
 * 23 行    ----支付宝支付科技有限公司 电子客户回单----
 * 24 行    交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,
 *          交易订单号,商家订单号,备注,          ← 注意末尾还有一个空列
 * 25-147   数据行（金额不带符号，方向看「收/支」列；订单号后面有一个制表符）
 * </pre>
 * 编码是 GBK（不是 UTF-8），这是"中文表头全变问号"的根因。
 *
 * <h3>微信文件的实际形态（实测）</h3>
 * <pre>
 * 1-5 行   微信支付账单明细 / 微信昵称 / 时间范围 / 导出类型 / 导出时间
 * 7-10 行  共23笔记录 / 收入… / 支出… / 中性交易…
 * 12-15 行 注 1..4
 * 17 行    ----微信支付账单明细列表----
 * 18 行    交易时间 交易类型 交易对方 商品 收/支 金额(元) 支付方式 当前状态 交易单号 商户单号 备注
 * 19-41    数据行（A 列是 Excel 日期序列号，F 列是数字）
 * </pre>
 */
public final class Importer {

    /** 与 MainActivity 约定的请求码。 */
    public static final int REQUEST_CODE = 0x1D0;

    /** 单次导入上限，防止误选超大文件把后台线程拖太久。 */
    public static final int MAX_ROWS = 5000;

    /** 文件名 / 表头里出现这些词就判定为微信。 */
    private static final String[] WECHAT_HINTS = {"微信", "wechat", "weixin"};
    /** 文件名 / 表头里出现这些词就判定为支付宝。 */
    private static final String[] ALIPAY_HINTS = {"支付宝", "alipay"};

    private Importer() {
    }

    /** 导入结果，给 UI 弹提示用。 */
    public static final class Result {
        public int inserted;
        public int skipped;
        /** 其中有多少行是因为「库里已有同一条」被跳过（已包含在 skipped 里）。 */
        public int duplicates;
        /** 识别出来的账单来源，用于回显"从微信账单导入了 N 笔"。 */
        public String source = "";
        /** 现有记录 + 本次已写入的指纹；导入开始时由 importBytes 从库里装填。 */
        public final java.util.Set<String> seen = new java.util.HashSet<String>();
        public final List<String> errors = new ArrayList<String>();

        /**
         * 判重并登记。返回 false 表示这一行与库里已有记录（或本文件前面刚写入的行）重复。
         *
         * <p>登记与写入必须成对：只有真正落库的行才进 seen，否则同一文件里
         * 前一行被判重跳过、后一行同指纹就会被误判成"已存在"而丢弃。
         */
        public boolean accept(Tx t) {
            String k = Dedup.key(t);
            if (!seen.add(k)) {
                duplicates++;
                skipped++;
                return false;
            }
            return true;
        }

        public String message() {
            String from = source == null || source.isEmpty() ? "" : ("从" + source + "账单");
            if (inserted == 0 && skipped == 0 && errors.isEmpty()) return "文件里没有可导入的账单";
            String dup = duplicates > 0 ? "（其中重复 " + duplicates + " 笔）" : "";
            if (errors.isEmpty()) {
                return from + "导入：新增 " + inserted + " 笔 / 跳过 " + skipped + " 笔" + dup;
            }
            return from + "导入：新增 " + inserted + " 笔 / 跳过 " + skipped + " 笔，失败 "
                    + errors.size() + " 行（首条：" + errors.get(0) + "）";
        }
    }

    // ---------------- 对外入口 ----------------

    /**
     * 从 Uri 读并写入数据库。必须在后台线程调用。
     *
     * @param fileName 选择器给的显示名，用来在表头认不出渠道时兜底（可为 null）
     */
    public static Result importFromUri(Context ctx, Uri uri, String fileName) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        InputStream in = cr.openInputStream(uri);
        if (in == null) throw new IllegalStateException("打不开这个文件");
        byte[] data;
        try {
            data = readAll(in);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
        return importBytes(ctx, data, fileName);
    }

    /** 字节数组 → 识别 → 解析 → 写库。拆出来是为了不接数据库也能自测。 */
    public static Result importBytes(Context ctx, byte[] data, String fileName) throws Exception {
        Db db = Db.get(ctx);
        Result r = new Result();
        // 去重基线：读一次现有记录，后面每条都拿它比。解析侧判重，库结构不动。
        r.seen.addAll(Dedup.load(db));

        if (data == null || data.length == 0) {
            r.errors.add("文件是空的");
            return r;
        }

        // ---------- 1. 先按二进制判 xlsx（'PK' 开头的 ZIP） ----------
        boolean zip = data.length > 4 && data[0] == 'P' && data[1] == 'K'
                && (data[2] == 3 || data[2] == 5 || data[2] == 7);

        if (zip) {
            // 微信导出的是 xlsx；也接受"支付宝导出的 xlsx"——列名两边不同，但都有「交易时间/金额」
            if (looksAlipayName(fileName) && !looksWechatName(fileName)) {
                // 支付宝的 xlsx 结构未知，这里不做臆测：直接说明并交给微信 reader 的通用列映射
                r.source = "支付宝";
                return WechatBillImporter.importXlsx(new java.io.ByteArrayInputStream(data), db, r,
                        Cats.ALIPAY.key);
            }
            r.source = "微信";
            return WechatBillImporter.importXlsx(new java.io.ByteArrayInputStream(data), db, r,
                    Cats.WECHAT.key);
        }

        // ---------- 2. 文本：判编码（支付宝是 GBK，其余多半是 UTF-8） ----------
        Charset cs = detectCharset(data);
        String text = new String(data, cs);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);

        // ---------- 3. 判渠道 ----------
        String kind = detectKind(text, fileName);

        if ("alipay".equals(kind)) {
            r.source = "支付宝";
            return AlipayBillImporter.importText(text, db, r);
        }
        if ("wechat".equals(kind)) {
            r.source = "微信";
            return AlipayBillImporter.importText(text, db, r);   // 表头同名，复用同一套列映射
        }
        if ("generic".equals(kind)) {
            // 有逗号/制表符但表头认不出：先按支付宝那套列名映射试一次，
            // 认不出表头再退回模板格式，避免把"列顺序不同但列名齐全"的文件丢掉
            r.source = "";
            return AlipayBillImporter.importText(text, db, r);
        }
        r.source = "";
        return LegacyBillImporter.importText(text, db, r);
    }

    // ---------------- 识别 ----------------

    private static boolean looksWechatName(String s) {
        if (s == null) return false;
        String x = s.toLowerCase(Locale.US);
        for (String h : WECHAT_HINTS) if (x.contains(h)) return true;
        return false;
    }

    private static boolean looksAlipayName(String s) {
        if (s == null) return false;
        String x = s.toLowerCase(Locale.US);
        for (String h : ALIPAY_HINTS) if (x.contains(h)) return true;
        return false;
    }

    /**
     * 渠道判定顺序：表头 > 文件名 > 兜底。
     * 表头优先，因为用户可以把文件改名；文件名只在表头认不出时兜底。
     */
    static String detectKind(String text, String fileName) {
        String head = text.length() > 4000 ? text.substring(0, 4000) : text;
        String flat = head.replace(" ", "").replace("\u00A0", "").replace("\t", "");

        // 支付宝：表头有「交易分类」+「商品说明」，且前面通常有"电子客户回单"
        if (flat.contains("交易分类") && (flat.contains("商品说明") || flat.contains("收/付款方式"))) {
            return "alipay";
        }
        if (flat.contains("支付宝") && flat.contains("交易时间")) return "alipay";
        // 微信：表头有「交易类型」+「商品」+「当前状态」，或文件里明写"微信支付账单"
        if (flat.contains("交易类型") && (flat.contains("当前状态") || flat.contains("商品"))) {
            return "wechat";
        }
        if (flat.contains("微信支付账单") || flat.contains("微信昵称")) return "wechat";
        if (flat.contains("支付宝交易明细") || flat.contains("电子客户回单")) return "alipay";

        // 1) 只看表头第一行的列名
        String firstLine = firstNonEmptyLine(text);
        if (firstLine != null) {
            String f = firstLine.replace(" ", "").replace("\u00A0", "");
            if (f.contains("交易分类") || f.contains("商品说明")) return "alipay";
            if (f.contains("交易类型") || f.contains("当前状态")) return "wechat";
            if (looksLikeTemplate(f)) return "legacy";
        }
        // 2) 文件名兜底
        if (looksWechatName(fileName)) return "wechat";
        if (looksAlipayName(fileName)) return "alipay";
        // 3) 有引号/制表符的按通用表处理，其余当自定义模板
        return looksLikeBill(text) ? "generic" : "legacy";
    }

    private static boolean looksLikeTemplate(String f) {
        return f.contains("日期") && f.contains("收支") && f.contains("金额");
    }

    private static String firstNonEmptyLine(String text) {
        String[] lines = text.split("\r\n|\n|\r");
        for (String l : lines) {
            if (l != null && l.trim().length() > 0) return l;
        }
        return null;
    }

    /**
     * 编码判定：先按 UTF-8 严格解码，失败就当 GBK。
     * 支付宝的导出是 GBK；如果硬按 UTF-8 读，中文表头会整片变成 U+FFFD，
     * 于是"找不到表头"——这个坑上一版就踩过。
     */
    static Charset detectCharset(byte[] data) {
        int probe = Math.min(data.length, 65536);
        // UTF-8 BOM
        if (probe >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return Charset.forName("UTF-8");
        }
        int bad = 0, hi = 0;
        for (int i = 0; i < probe; i++) {
            int b = data[i] & 0xFF;
            if (b >= 0x80) hi++;
        }
        // 没有高位字节：纯 ASCII，两者都行
        if (hi == 0) return Charset.forName("UTF-8");

        try {
            java.nio.charset.CharsetDecoder dec = Charset.forName("UTF-8").newDecoder();
            dec.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT);
            dec.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            dec.decode(java.nio.ByteBuffer.wrap(data, 0, probe));
            return Charset.forName("UTF-8");
        } catch (Exception e) {
            bad++;
        }
        if (bad > 0) {
            try {
                return Charset.forName("GB18030");   // GBK 的超集，能解 GB2312/GBK/GB18030
            } catch (Exception e) {
                return Charset.forName("GBK");
            }
        }
        return Charset.forName("UTF-8");
    }

    // ---------------- 工具 ----------------

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** 给 UI 预检用：这看起来像一份账单吗。 */
    public static boolean looksLikeBill(String head) {
        return head != null && (head.contains(",") || head.contains("\t"));
    }

    /** 时间戳 → yyyy-MM-dd（保留给 UI 生成模板用）。 */
    public static String templateDate(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        return f.format(new java.util.Date(ms));
    }

    // ================= 共享的字段解析 =================

    /** 金额清洗：去货币符号、千分位逗号、全角字符、制表符。 */
    static String cleanAmount(String s) {
        if (s == null) return "";
        return s.replace("¥", "").replace("￥", "").replace("元", "")
                .replace(",", "").replace(" ", "").replace("\u00A0", "")
                .replace("\t", "").replace("\uFF0D", "-");
    }

    /** "收/支" → 类型；「不计收支」返回 null（调用方按跳过处理）。 */
    static String parseDirection(String s) {
        String x = s == null ? "" : s.trim();
        if (x.contains("不计")) return null;
        if (x.contains("收")) return Cats.TYPE_INCOME;
        if (x.contains("支")) return Cats.TYPE_EXPENSE;
        if (x.contains("中性")) return null;
        return Cats.TYPE_EXPENSE;
    }

    static boolean isNeutral(String s) {
        String x = s == null ? "" : s.trim();
        return x.contains("不计") || x.contains("中性");
    }

    /**
     * 支付宝「交易分类」→ 应用分类。
     * 先精确表，再关键词兜底；两边都没有就按方向落到 other / other_in。
     */
    static String mapAlipayCategory(String type, String alipayCat, String goods, String status) {
        boolean income = Cats.TYPE_INCOME.equals(type);
        String c = alipayCat == null ? "" : alipayCat.trim();
        String g = goods == null ? "" : goods.trim();
        String all = c + " " + g;

        if (income) {
            if (all.contains("红包")) return "redpacket";
            if (all.contains("退款") || all.contains("退货") || all.contains("副资")) return "refund";
            if (all.contains("工资") || all.contains("薪资")) return "salary";
            if (all.contains("奖金")) return "bonus";
            if (all.contains("理财") || all.contains("收益") || all.contains("余额宝")) return "invest";
            if (all.contains("转账") || all.contains("红包")) return "other_in";
            return "other_in";
        }

        // 实测出现过的：日用百货 / 教育培训 / 文化休闲 / 商业服务 / 餐饮美食 / 投资理财 / 账户存取 / 转账红包
        if (c.contains("餐饮")) return "food";
        if (c.contains("百货") || c.contains("超市") || c.contains("便利店")) return "daily";
        if (c.contains("教育")) return "study";
        if (c.contains("文化") || c.contains("休闲") || c.contains("娱乐")) return "fun";
        if (c.contains("商业") || c.contains("服务")) return "other";
        if (c.contains("投资") || c.contains("理财")) return "invest_hold".equals(c) ? "other" : "fun";
        if (c.contains("交通") || c.contains("出行")) return "transport";
        if (c.contains("医疗") || c.contains("医药")) return "medical";
        if (c.contains("住房") || c.contains("居住") || c.contains("物业")) return "housing";
        if (c.contains("转账") || c.contains("红包")) return "gift";
        if (c.contains("数码") || c.contains("服饰") || c.contains("购物")) return "shopping";
        if (c.contains("通信") || c.contains("通讯")) return "telecom";
        if (c.contains("旅行") || c.contains("旅游")) return "travel";

        // 分类认不出时看商品说明里的关键词（智能货柜、话费、打车…）
        if (g.contains("智能货柜") || g.contains("消费时间")) return "daily";
        if (g.contains("话费") || g.contains("流量") || g.contains("充值-")) return "telecom";
        if (g.contains("打车") || g.contains("地铁") || g.contains("公交")) return "transport";
        if (g.contains("学费") || g.contains("课程")) return "study";
        if (g.contains("电影") || g.contains("会员")) return "fun";
        return "other";
    }

    /** 日期时间统一构造。 */
    static long at(int y, int mo, int d, int hh, int mm, int ss) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, mo - 1, d, hh, mm, ss);
        return c.getTimeInMillis();
    }

    static int intOr(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** 备注统一收口：去掉占位符、合并空白、截到 40 字（与录入页上限一致）。 */
    static String normalizeNote(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) continue;
            String x = p.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
            if (x.isEmpty() || x.equals("/") || x.equals("-") || x.equals("--")) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(x);
        }
        String s = sb.toString().trim();
        if (s.length() > 40) s = s.substring(0, 40);
        return s;
    }
}
