package com.dsh.ledger.util;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 早期自定义模板的导入：「日期,时间,收支,金额,分类,渠道,备注」。
 *
 * <p>保留它是为了不打断已经按模板整理过的数据；微信 / 支付宝的原始导出不走这里。
 * 规则与第一版一致：
 * <ul>
 *   <li>首行首格不是日期就当表头跳过；</li>
 *   <li>第 7 段往后整段算备注（备注里可以有逗号）；</li>
 *   <li>金额带正负号时以符号为准（-28.50 记支出，+1200 记收入）；</li>
 *   <li>分类写中文名或 key 都认，认不出落到该方向的 other / other_in；</li>
 *   <li>渠道写 微信/微信支付/wechat、支付宝/alipay，其余落微信支付。</li>
 * </ul>
 */
final class LegacyBillImporter {

    private LegacyBillImporter() {
    }

    static Importer.Result importText(String text, Db db, Importer.Result r) {
        if (r == null) r = new Importer.Result();
        if (text == null || text.trim().isEmpty()) {
            r.errors.add("文件是空的");
            return r;
        }

        String[] lines = text.split("\r\n|\n|\r");
        long now = Dates.now();
        int count = 0;
        boolean first = true;

        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            int rowNo = i + 1;
            if (raw == null) continue;
            String line = raw.trim();
            if (line.isEmpty()) continue;

            if (first) {
                first = false;
                String cell0 = firstCell(line);
                if (!looksLikeDate(cell0)) continue;      // 表头
            }
            if (count >= Importer.MAX_ROWS) {
                r.skipped++;
                continue;
            }
            try {
                Tx t = parseLine(line, rowNo, now);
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
        if (r.inserted == 0 && r.errors.isEmpty()) {
            r.errors.add("这个文件看起来既不是微信/支付宝账单，也不是模板格式");
        }
        return r;
    }

    private static Tx parseLine(String line, int rowNo, long now) {
        List<String> cells = AlipayBillImporter.split(line);
        if (cells.size() < 4) throw new IllegalArgumentException("至少要有 日期/时间/收支/金额 4 列");

        String dateS = get(cells, 0);
        String timeS = get(cells, 1);
        String typeS = get(cells, 2);
        String amountS = get(cells, 3);
        String catS = get(cells, 4);
        String chanS = get(cells, 5);
        StringBuilder noteB = new StringBuilder();
        for (int i = 6; i < cells.size(); i++) {
            if (i > 6) noteB.append(',');
            noteB.append(cells.get(i));
        }
        String noteS = Importer.normalizeNote(noteB.toString());

        boolean neg = amountS.startsWith("-") || amountS.startsWith("\uFF0D");
        boolean pos = amountS.startsWith("+");
        long cents = Money.parseCents(Importer.cleanAmount(amountS).replace("+", ""));
        if (cents <= 0) throw new IllegalArgumentException("金额无法识别：" + amountS);

        String type;
        if (neg) type = Cats.TYPE_EXPENSE;
        else if (pos) type = Cats.TYPE_INCOME;
        else type = Importer.parseDirection(typeS);

        long occurredAt = parseDateTime(dateS, timeS);

        Tx t = new Tx();
        t.amountCents = cents;
        t.type = type;
        t.channel = parseChannel(chanS);
        t.category = parseCategory(catS, type);
        t.note = noteS;
        t.occurredAt = occurredAt;
        t.createdAt = now;
        t.updatedAt = now;
        t.rowNo = rowNo;
        return t;
    }

    // ---------------- 字段 ----------------

    private static String get(List<String> cells, int idx) {
        if (idx < 0 || idx >= cells.size()) return "";
        String s = cells.get(idx);
        return s == null ? "" : s.trim();
    }

    private static String parseChannel(String s) {
        String x = s.trim().toLowerCase(Locale.US);
        if (x.isEmpty()) return Cats.WECHAT.key;
        if (x.contains("支付宝") || x.contains("alipay")) return Cats.ALIPAY.key;
        return Cats.WECHAT.key;
    }

    private static String parseCategory(String s, String type) {
        Cats.Cat[] cats = Cats.cats(type);
        String x = s.trim();
        if (x.isEmpty()) return cats[cats.length - 1].key;
        for (Cats.Cat c : cats) {
            if (c.key.equalsIgnoreCase(x) || c.label.equals(x)) return c.key;
        }
        for (Cats.Cat c : cats) {
            if (c.label.startsWith(x) || x.startsWith(c.label)) return c.key;
        }
        return cats[cats.length - 1].key;
    }

    private static long parseDateTime(String dateS, String timeS) {
        int[] ymd = parseDate(dateS);
        int hh = 0, mm = 0;
        if (timeS != null && !timeS.isEmpty()) {
            String t = timeS.replace("：", ":");
            String[] parts = t.split(":");
            if (parts.length >= 2) {
                hh = Importer.intOr(parts[0], 0);
                mm = Importer.intOr(parts[1], 0);
            }
        }
        if (hh < 0) hh = 0;
        if (hh > 23) hh = 23;
        if (mm < 0) mm = 0;
        if (mm > 59) mm = 59;
        return Importer.at(ymd[0], ymd[1], ymd[2], hh, mm, 0);
    }

    private static int[] parseDate(String s) {
        String x = s == null ? "" : s.trim();
        if (x.isEmpty()) throw new IllegalArgumentException("日期为空");
        x = x.replace("年", "-").replace("月", "-").replace("日", "")
                .replace("/", "-").replace(".", "-");
        if (x.matches("\\d{8}")) {
            int y = Integer.parseInt(x.substring(0, 4));
            int m = Integer.parseInt(x.substring(4, 6));
            int d = Integer.parseInt(x.substring(6, 8));
            checkDate(y, m, d);
            return new int[]{y, m, d};
        }
        String[] p = x.split("-");
        if (p.length < 3) throw new IllegalArgumentException("日期格式认不出：" + s);
        int y = Importer.intOr(p[0], 0);
        int m = Importer.intOr(p[1], 0);
        int d = Importer.intOr(p[2], 0);
        checkDate(y, m, d);
        return new int[]{y, m, d};
    }

    private static void checkDate(int y, int m, int d) {
        if (y < 1970 || y > 2200) throw new IllegalArgumentException("年份越界：" + y);
        if (m < 1 || m > 12) throw new IllegalArgumentException("月份越界：" + m);
        if (d < 1 || d > 31) throw new IllegalArgumentException("日期越界：" + d);
    }

    // ---------------- 分词 ----------------

    private static String firstCell(String line) {
        List<String> c = AlipayBillImporter.split(line);
        return c.isEmpty() ? "" : c.get(0);
    }

    private static boolean looksLikeDate(String cell) {
        String x = cell.trim().replace("\"", "");
        return x.matches("\\d{4}[-/年.]?\\d{1,2}[-/月.]?\\d{1,2}日?") || x.matches("\\d{8}");
    }

    /** 未使用但保留：调用方可能需要预览前几行。 */
    static List<String> headLines(String text, int n) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        String[] lines = text.split("\r\n|\n|\r");
        for (int i = 0; i < Math.min(n, lines.length); i++) out.add(lines[i]);
        return out;
    }
}
