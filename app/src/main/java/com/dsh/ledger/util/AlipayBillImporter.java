package com.dsh.ledger.util;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;

import java.util.ArrayList;
import java.util.List;

/**
 * 支付宝交易明细 CSV 解析。
 *
 * <h3>实测文件结构（20261105-20261205 那份）</h3>
 * <pre>
 *  1  ----------------------------------------------------------------
 *  2  支付宝账户：
 *  3  姓名：
 *  4  支付宝账户：19252293005
 *  5  起始时间：[2026-11-05 00:00:00]    终止时间：[2026-12-05 23:59:59]
 *  6  导出类型：[全部]
 *  7  导出时间：[2026-12-05 19:20:59]
 *  8  共123笔记录
 *  9  收入：0笔 0.00元
 * 10  支出：121笔 950.95元
 * 11  不计收支：2笔 391.87元
 * 12  (空行)
 * 13  特别提示：
 * 14-21 1..8 条法律声明
 * 22  (空行)
 * 23  ----------支付宝支付科技有限公司  电子客户回单----------
 * 24  交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
 * 25+ 数据行
 * </pre>
 *
 * <h3>为什么不能"跳过前 N 行"</h3>
 * 导出面板换一次、账户多一个、提示多一条，行号就全错。所以这里按<b>表头内容</b>定位：
 * 第一个「同时含 交易时间 与 金额」的行就是表头，之前的一切（说明、分隔线、空行）全部丢弃。
 *
 * <h3>列映射</h3>
 * <table>
 *   <tr><td>交易时间</td><td>→ occurredAt（yyyy-MM-dd HH:mm:ss）</td></tr>
 *   <tr><td>交易分类</td><td>→ 分类（见 {@link Importer#mapAlipayCategory}）</td></tr>
 *   <tr><td>交易对方 + 商品说明</td><td>→ 备注（截 40 字）</td></tr>
 *   <tr><td>收/支</td><td>→ type；「不计收支」整笔不入账，计入 skipped</td></tr>
 *   <tr><td>金额</td><td>→ amountCents（不带符号，方向只看「收/支」）</td></tr>
 *   <tr><td>收/付款方式</td><td>→ 只用来判断是不是余额宝/银行卡，落备注</td></tr>
 *   <tr><td>交易订单号 / 商家订单号</td><td>→ 不用（太长且无业务含义），但要去掉行尾制表符</td></tr>
 *   <tr><td>渠道</td><td>固定 alipay</td></tr>
 * </table>
 */
final class AlipayBillImporter {

    private AlipayBillImporter() {
    }

    static Importer.Result importText(String text, Db db, Importer.Result r) {
        if (r == null) r = new Importer.Result();
        if (text == null || text.trim().isEmpty()) {
            r.errors.add("文件是空的");
            return r;
        }

        List<String> lines = splitLines(text);
        int headerIdx = findHeader(lines);
        if (headerIdx < 0) {
            r.errors.add("没找到表头行（需要同时包含「交易时间」与「金额」）");
            return r;
        }

        ColumnMap map = ColumnMap.fromHeader(split(lines.get(headerIdx)));
        if (!map.ok()) {
            r.errors.add("表头缺少必需列："
                    + (map.time < 0 ? "交易时间 " : "")
                    + (map.amount < 0 ? "金额 " : "")
                    + (map.direction < 0 ? "收/支" : ""));
            return r;
        }

        long now = Dates.now();
        int count = 0;
        for (int i = headerIdx + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null) continue;
            String trim = line.trim();
            if (trim.isEmpty()) continue;
            // 文件尾可能还有分隔线或第二条回单抬头，非数据行直接跳过
            if (trim.startsWith("---") || trim.startsWith("===")) continue;

            List<String> cells = split(line);
            if (cells.isEmpty()) continue;
            // 首列不像时间就不是数据行（比如又一段说明）
            String timeS = get(cells, map.time);
            if (!looksLikeTime(timeS)) continue;

            if (count >= Importer.MAX_ROWS) {
                r.skipped++;
                continue;
            }
            int rowNo = i + 1;   // 给用户看的行号，按文本行号从 1 开始
            try {
                Tx t = toTx(cells, map, rowNo, now);
                if (t == null) {
                    r.skipped++;
                    continue;
                }
                if (!r.accept(t)) continue;   // 库里已有 / 本文件前面刚写过同一条
                long id = db.insert(t);
                if (id > 0) {
                    r.inserted++;
                    count++;
                } else {
                    r.errors.add("第 " + rowNo + " 行写入失败");
                }
            } catch (Exception e) {
                r.skipped++;
                r.errors.add("第 " + rowNo + " 行：" + e.getMessage());
            }
        }
        return r;
    }

    // ---------------- 行 → Tx ----------------

    private static Tx toTx(List<String> cells, ColumnMap m, int rowNo, long now) {
        String timeS = get(cells, m.time);
        long occurredAt = parseDateTime(timeS);
        if (occurredAt <= 0) throw new IllegalArgumentException("时间认不出：" + timeS);

        String dirS = get(cells, m.direction);
        if (Importer.isNeutral(dirS)) {
            // 「不计收支」= 余额宝自动转入 / 充值 / 提现这类资金搬运，不是消费也不是收入
            return null;
        }
        String type = Importer.parseDirection(dirS);

        String amountS = get(cells, m.amount);
        long cents = parseYuan(amountS);
        if (cents <= 0) throw new IllegalArgumentException("金额认不出：" + amountS);

        String alipayCat = get(cells, m.category);
        String goods = get(cells, m.goods);
        String payee = get(cells, m.payee);
        String payMethod = get(cells, m.payMethod);
        String remark = get(cells, m.remark);

        Tx t = new Tx();
        t.amountCents = cents;
        t.type = type;
        t.channel = Cats.ALIPAY.key;
        t.category = Importer.mapAlipayCategory(type, alipayCat, goods, get(cells, m.status));
        t.note = Importer.normalizeNote(payee, goods, remark);
        if (t.note.isEmpty()) t.note = Importer.normalizeNote(alipayCat, payMethod);
        t.occurredAt = occurredAt;
        t.createdAt = now;
        t.updatedAt = now;
        t.rowNo = rowNo;
        return t;
    }

    /** 支付宝的金额列没有符号（实测 121 笔全是 "4.49" 这种）。 */
    static long parseYuan(String s) {
        String x = Importer.cleanAmount(s);
        if (x.isEmpty()) return -1;
        boolean neg = x.startsWith("-");
        if (neg) x = x.substring(1);
        long cents = Money.parseCents(x);
        if (cents < 0) return -1;
        return neg ? -cents : cents;
    }

    /** yyyy-MM-dd HH:mm:ss / yyyy/M/d H:mm / yyyy-MM-dd。 */
    static long parseDateTime(String s) {
        String x = s == null ? "" : s.trim();
        if (x.isEmpty()) return -1;
        x = x.replace("年", "-").replace("月", "-").replace("日", " ")
                .replace("/", "-").replace("T", " ");
        String[] p = x.split("\\s+");
        if (p.length == 0) return -1;
        String[] d = p[0].split("-");
        if (d.length < 3) return -1;
        int y = Importer.intOr(d[0], 0);
        int mo = Importer.intOr(d[1], 0);
        int dd = Importer.intOr(d[2], 0);
        if (y < 1970 || y > 2200 || mo < 1 || mo > 12 || dd < 1 || dd > 31) return -1;
        int hh = 0, mi = 0, ss = 0;
        if (p.length >= 2) {
            String[] tp = p[1].replace("：", ":").split(":");
            if (tp.length >= 1) hh = Importer.intOr(tp[0], 0);
            if (tp.length >= 2) mi = Importer.intOr(tp[1], 0);
            if (tp.length >= 3) ss = Importer.intOr(tp[2], 0);
        }
        if (hh > 23) hh = 23;
        if (mi > 59) mi = 59;
        if (ss > 59) ss = 59;
        return Importer.at(y, mo, dd, hh, mi, ss);
    }

    static boolean looksLikeTime(String s) {
        String x = s == null ? "" : s.trim();
        return x.matches("\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}.*") || x.matches("\\d{8}");
    }

    // ---------------- 表头 ----------------

    private static int findHeader(List<String> lines) {
        int limit = Math.min(lines.size(), 200);
        for (int i = 0; i < limit; i++) {
            String l = lines.get(i);
            if (l == null) continue;
            String f = l.replace("\u00A0", "");
            if (f.contains("交易时间") && f.contains("金额")
                    && (f.contains("收/支") || f.contains("收支"))) {
                return i;
            }
        }
        return -1;
    }

    private static final class ColumnMap {
        int time = -1, category = -1, payee = -1, account = -1, goods = -1,
                direction = -1, amount = -1, payMethod = -1, status = -1,
                tradeNo = -1, merchantNo = -1, remark = -1;

        boolean ok() {
            return time >= 0 && amount >= 0 && direction >= 0;
        }

        static ColumnMap fromHeader(List<String> head) {
            ColumnMap m = new ColumnMap();
            for (int i = 0; i < head.size(); i++) {
                String h = head.get(i) == null ? "" : head.get(i).replace(" ", "").replace("\u00A0", "");
                if (h.isEmpty()) continue;
                if (m.time < 0 && h.contains("交易时间")) m.time = i;
                else if (m.category < 0 && h.contains("交易分类")) m.category = i;
                else if (m.payee < 0 && h.contains("交易对方")) m.payee = i;
                else if (m.account < 0 && h.contains("对方账号")) m.account = i;
                else if (m.goods < 0 && h.contains("商品说明")) m.goods = i;
                else if (m.direction < 0 && (h.contains("收/支") || h.equals("收支"))) m.direction = i;
                else if (m.amount < 0 && h.equals("金额")) m.amount = i;
                else if (m.payMethod < 0 && h.contains("付款方式")) m.payMethod = i;
                else if (m.status < 0 && h.contains("交易状态")) m.status = i;
                else if (m.tradeNo < 0 && h.contains("交易订单号")) m.tradeNo = i;
                else if (m.merchantNo < 0 && h.contains("商家订单号")) m.merchantNo = i;
                else if (m.remark < 0 && h.contains("备注")) m.remark = i;
            }
            return m;
        }
    }

    // ---------------- 分词 ----------------

    private static List<String> splitLines(String text) {
        List<String> out = new ArrayList<String>();
        String[] raw = text.split("\r\n|\n|\r", -1);
        for (String s : raw) out.add(s);
        return out;
    }

    private static String get(List<String> cells, int idx) {
        if (idx < 0 || idx >= cells.size()) return "";
        String s = cells.get(idx);
        return s == null ? "" : s.trim();
    }

    /**
     * RFC4180 分词：带引号的字段内允许逗号与换行（换行已在行级切开了，这里只处理逗号与转义引号）。
     * 顺带把行尾多余的制表符与空列吃掉——实测订单号那两列后面各带一个 \t。
     */
    static List<String> split(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (q && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    q = !q;
                }
            } else if ((ch == ',' || ch == '\t') && !q) {
                // 分隔符：逗号与制表符都当分隔（实测一行里两者混用）
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        out.add(cur.toString().trim());
        return out;
    }
}
