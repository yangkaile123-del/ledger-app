package com.dsh.ledger.util;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 微信支付账单（.xlsx）→ tx 表。
 *
 * <h3>为什么单独一个类</h3>
 * 微信导出的不是 CSV，是真正的 xlsx：一个 ZIP，里面是 sheet1.xml + sharedStrings.xml。
 * xlsx 的列并不是按位置排的——{@code <c r="F19">} 省略了值为空的单元格，
 * 所以"第 6 个 &lt;c&gt;"并不等于"第 6 列"。必须读单元格的 r 属性换算成列号，
 * 否则一行里少一个"商品"，后面所有列就整体错位一格。这是本类存在的唯一理由。
 *
 * <h3>实测到的列结构（这份文件的实际表头，第 18 行）</h3>
 * <pre>
 * A 交易时间   B 交易类型   C 交易对方   D 商品      E 收/支   F 金额(元)
 * G 支付方式   H 当前状态   I 交易单号    J 商户单号   K 备注
 * </pre>
 * 表头之前的行是导出信息（微信昵称、时间范围、导出类型/时间、统计笔数、注…）与
 * 一条 {@code ----微信支付账单明细列表----} 分隔线；用"表头必须是文字、数据行首列必须是
 * 日期或 Excel 序列号"这两条定位表头，不依赖行号，导出面板变了也还能用。
 *
 * <h3>字段映射</h3>
 * <ul>
 *   <li>A 交易时间 → occurredAt。两种形态都认：日期字符串（本文件存的就是字符串，
 *       带 [s1] 的自定义格式 yyyy-mm-dd hh:mm:ss），或 Excel 日期序列号
 *       （46361.36597222222 = 2026-12-05 08:47:00，小数部分是当天的时间比例）。</li>
 *   <li>E 收/支 → type。{@code 中性交易}（充值/提现/理财通/信用卡还款）不入账，计入 skipped——
 *       它既不是收入也不是支出，硬塞进任何一边都会让统计偏差。</li>
 *   <li>F 金额(元) → amountCents。单元格是数字，可能没有小数点（79 就是 79.00）。</li>
 *   <li>B 交易类型 + D 商品 + K 备注 → 分类与备注（见 {@link #mapCategory}）。</li>
 *   <li>渠道固定为微信支付：这份文件只可能来自微信。</li>
 * </ul>
 * 写入复用 {@code Db.insert(Tx)}，与手打记录完全同构。
 */
public final class WechatBillImporter {

    private WechatBillImporter() {
    }

    /** xlsx 解出来的逻辑表格。 */
    private static final class Sheet {
        final List<String[]> rows = new ArrayList<String[]>();
        /** 每个单元格自己的数据类型（t="s" / t="str" / 数字），用来判断"这是字符串还是数字"。 */
        final List<boolean[]> isText = new ArrayList<boolean[]>();
    }

    /**
     * 从字节流解析并写入。
     *
     * @param explicitChannel 只有在文件名认不出渠道时才会用到；微信账单固定 wechat
     */
    public static Importer.Result importXlsx(InputStream raw, Db db, Importer.Result r,
                                             String explicitChannel) throws Exception {
        if (r == null) r = new Importer.Result();
        Sheet sheet = readSheet(raw);
        if (sheet.rows.isEmpty()) {
            r.errors.add("这个 xlsx 里没有读到任何单元格");
            return r;
        }

        int headerRow = findHeaderRow(sheet);
        if (headerRow < 0) {
            r.errors.add("没找到表头行（需要包含「交易时间」「收/支」「金额」）");
            return r;
        }
        ColumnMap map = ColumnMap.fromHeader(sheet.rows.get(headerRow));
        if (!map.ok()) {
            r.errors.add("表头缺少「" + (map.time < 0 ? "交易时间" : "金额(元)") + "」列");
            return r;
        }

        long now = Dates.now();
        int count = 0;
        for (int i = headerRow + 1; i < sheet.rows.size(); i++) {
            int rowNo = i + 1;   // 给用户看的行号，按 Excel 的习惯从 1 开始
            String[] row = sheet.rows.get(i);
            boolean[] text = sheet.isText.get(i);
            if (row.length == 0) continue;
            boolean blank = true;
            for (String c : row) {
                if (c != null && c.trim().length() > 0) {
                    blank = false;
                    break;
                }
            }
            if (blank) continue;

            if (count >= Importer.MAX_ROWS) {
                r.skipped++;
                continue;
            }
            try {
                Tx t = toTx(row, text, map, explicitChannel, rowNo, now);
                if (t == null) {
                    r.skipped++;          // 中性交易等"不入账"的行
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

    private static Tx toTx(String[] row, boolean[] text, ColumnMap m, String explicitChannel,
                           int rowNo, long now) {
        String timeS = cell(row, m.time);
        long occurredAt = parseWechatTime(timeS);
        if (occurredAt <= 0) throw new IllegalArgumentException("时间认不出：" + timeS);

        String kind = cell(row, m.kind);          // 收/支
        String amountS = cell(row, m.amount);
        long cents = parseYuan(amountS);
        if (cents <= 0) throw new IllegalArgumentException("金额认不出：" + amountS);

        String type;
        if (kind.contains("中性")) {
            return null;                          // 中性交易：不入账
        } else if (kind.contains("收")) {
            type = Cats.TYPE_INCOME;
        } else if (kind.contains("支")) {
            type = Cats.TYPE_EXPENSE;
        } else {
            // 「收/支」为空时看金额符号；都没有就按支出
            if (amountS.trim().startsWith("-")) type = Cats.TYPE_EXPENSE;
            else if (amountS.trim().startsWith("+")) type = Cats.TYPE_INCOME;
            else type = Cats.TYPE_EXPENSE;
        }

        String typeName = cell(row, m.tradeType);  // 交易类型：商户消费 / 转账 / 微信红包 / 其他
        String goods = cell(row, m.goods);         // 商品
        String remark = cell(row, m.remark);       // 备注

        Tx t = new Tx();
        t.amountCents = cents;
        t.type = type;
        t.channel = resolveChannel(explicitChannel);
        t.category = mapCategory(type, typeName, goods, remark);
        t.note = buildNote(typeName, goods, remark, rowNo);
        t.occurredAt = occurredAt;
        t.createdAt = now;
        t.updatedAt = now;
        t.rowNo = rowNo;
        return t;
    }

    private static String resolveChannel(String explicit) {
        String s = explicit == null ? "" : explicit.trim().toLowerCase(java.util.Locale.US);
        if (s.equals(Cats.ALIPAY.key)) return Cats.ALIPAY.key;
        return Cats.WECHAT.key;
    }

    /**
     * 微信的「交易类型」比支付宝的「交易分类」粗，而「商品」里常带商户名。
     * 先按交易类型定一个粗分类，再从商品/备注里捞更具体的线索；捞不到就保留粗分类。
     * 规则写在代码里而不是配置里：分类只有 12 个，查表比一堆 if 更难维护。
     */
    static String mapCategory(String type, String tradeType, String goods, String remark) {
        String all = ((tradeType == null ? "" : tradeType) + " "
                + (goods == null ? "" : goods) + " "
                + (remark == null ? "" : remark)).toLowerCase(java.util.Locale.US);

        if (Cats.TYPE_INCOME.equals(type)) {
            if (tradeType != null && tradeType.contains("红包")) return "redpacket";
            if (contains(all, "退款", "退货", "refund")) return "refund";
            if (contains(all, "工资", "薪资", "salary")) return "salary";
            if (contains(all, "奖金", "年终", "bonus")) return "bonus";
            if (contains(all, "理财", "收益", "基金", "利息")) return "invest";
            if (tradeType != null && tradeType.contains("转账")) return "other_in";
            return "other_in";
        }

        if (contains(all, "餐饮", "美食", "外卖", "咖啡", "奶茶", "炸肉", "便利店", "超市",
                "luckin", "coffee", "瑞幸", "星巴克", "古茗", "喜茶", "肯德基", "麦当劳")) {
            return "food";
        }
        if (contains(all, "地铁", "公交", "打车", "出租", "滴滴", "高铁", "火车", "机票",
                "航空", "加油", "停车", "车费")) {
            return "transport";
        }
        if (contains(all, "话费", "流量", "宽带", "移动", "联通", "电信", "网费")) return "telecom";
        if (contains(all, "房租", "物业", "水电", "燃气", "居住")) return "housing";
        if (contains(all, "药", "医院", "门诊", "挂号", "体检", "医疗")) return "medical";
        if (contains(all, "学费", "课程", "培训", "教育", "书店", "图书", "考试")) return "study";
        if (contains(all, "电影", "游戏", "会员", "视频", "音乐", "娱乐", "网吧", "KTV")) return "fun";
        if (contains(all, "旅行", "酒店", "民宿", "景点", "门票", "旅游")) return "travel";
        if (contains(all, "日用", "洗衣", "理发", "纸巾", "清洁")) return "daily";
        if (contains(all, "拼多多", "淘宝", "京东", "天猫", "购物", "商城", "订单")) return "shopping";
        if (tradeType != null && tradeType.contains("红包")) return "gift";
        if (tradeType != null && tradeType.contains("转账")) return "gift";
        if (tradeType != null && tradeType.contains("商户消费")) return "shopping";
        return "other";
    }

    private static boolean contains(String hay, String... needles) {
        for (String n : needles) {
            if (hay.contains(n.toLowerCase(java.util.Locale.US))) return true;
        }
        return false;
    }

    /** 备注：交易类型 + 商品 + 备注拼起来，去掉微信用来占位的 "/"，截到 40 字（与手打上限一致）。 */
    private static String buildNote(String tradeType, String goods, String remark, int rowNo) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, tradeType);
        appendPart(sb, goods);
        appendPart(sb, remark);
        String s = sb.toString().trim();
        if (s.isEmpty()) s = "微信账单第 " + rowNo + " 行";
        if (s.length() > 40) s = s.substring(0, 40);
        return s;
    }

    private static void appendPart(StringBuilder sb, String s) {
        if (s == null) return;
        String x = s.trim();
        if (x.isEmpty() || x.equals("/") || x.equals("-")) return;
        if (sb.length() > 0) sb.append(' ');
        sb.append(x);
    }

    // ---------------- 值解析 ----------------

    private static String cell(String[] row, int idx) {
        if (idx < 0 || idx >= row.length || row[idx] == null) return "";
        return row[idx].trim();
    }

    /**
     * 微信的时间列两种形态都有：日期字符串，或 Excel 序列号。
     * 序列号规律：整数部分是从 1899-12-30 起的天数，小数部分是当天的比例。
     */
    static long parseWechatTime(String s) {
        String x = s == null ? "" : s.trim();
        if (x.isEmpty()) return -1;

        // 形态一：yyyy-MM-dd HH:mm:ss / yyyy/M/d H:mm / yyyy年M月d日 HH:mm
        if (x.matches(".*\\d{4}.*") && (x.contains("-") || x.contains("/") || x.contains("年"))) {
            String norm = x.replace("年", "-").replace("月", "-").replace("日", " ")
                    .replace("/", "-").replace("T", " ");
            String[] p = norm.split("\\s+");
            if (p.length >= 1) {
                int[] ymd = parseYmd(p[0]);
                int hh = 0, mm = 0, ss = 0;
                if (p.length >= 2) {
                    String[] tp = p[1].replace("：", ":").split(":");
                    if (tp.length >= 1) hh = intOr(tp[0], 0);
                    if (tp.length >= 2) mm = intOr(tp[1], 0);
                    if (tp.length >= 3) ss = intOr(tp[2], 0);
                }
                return at(ymd[0], ymd[1], ymd[2], hh, mm, ss);
            }
        }

        // 形态二：Excel 序列号
        try {
            double v = Double.parseDouble(x);
            if (v > 20000 && v < 80000) {
                long days = (long) Math.floor(v);
                double frac = v - days;
                // 从 1899-12-30 起算（Excel 的 0 点，已含 1900 闰年 bug 的补偿）
                long base = at(1899, 12, 30, 0, 0, 0);
                long day = base + days * 86400000L;
                long time = Math.round(frac * 86400000d);
                return day + time - (day + time) % 1000L;   // 抹掉毫秒级的浮点噪声
            }
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    /** F 列金额：单元格是数字，"79" 就是 79.00 元。 */
    static long parseYuan(String s) {
        String x = s == null ? "" : s.trim();
        x = x.replace("¥", "").replace("￥", "").replace("元", "")
                .replace(",", "").replace(" ", "").replace("\u00A0", "");
        if (x.isEmpty()) return -1;
        boolean neg = x.startsWith("-") || x.startsWith("\uFF0D");
        if (neg) x = x.substring(1);
        long cents = Money.parseCents(x);
        if (cents < 0) return -1;
        return neg ? -cents : cents;
    }

    private static int[] parseYmd(String s) {
        String[] p = s.split("-");
        if (p.length < 3) throw new IllegalArgumentException("日期认不出：" + s);
        int y = intOr(p[0], 0), m = intOr(p[1], 0), d = intOr(p[2], 0);
        if (y < 1970 || y > 2200 || m < 1 || m > 12 || d < 1 || d > 31) {
            throw new IllegalArgumentException("日期越界：" + s);
        }
        return new int[]{y, m, d};
    }

    private static int intOr(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static long at(int y, int mo, int d, int hh, int mm, int ss) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(y, mo - 1, d, hh, mm, ss);
        return c.getTimeInMillis();
    }

    // ---------------- 表头定位 ----------------

    /** 找到「表头」那一行：同一行里同时出现"交易时间"和"收/支"或"金额"。 */
    private static int findHeaderRow(Sheet sheet) {
        for (int i = 0; i < sheet.rows.size(); i++) {
            String[] r = sheet.rows.get(i);
            boolean hasTime = false, hasAmount = false, hasKind = false;
            for (String c : r) {
                if (c == null) continue;
                String x = c.replace(" ", "").replace("\u00A0", "");
                if (x.contains("交易时间")) hasTime = true;
                if (x.contains("金额")) hasAmount = true;
                if (x.contains("收/支") || x.contains("收支") || x.equals("收/支")) hasKind = true;
            }
            if (hasTime && (hasAmount || hasKind)) return i;
        }
        return -1;
    }

    /** 列名 → 下标。找不到的列留 -1，派生逻辑按"这一格为空"处理。 */
    private static final class ColumnMap {
        int time = -1, tradeType = -1, payee = -1, goods = -1, kind = -1,
                amount = -1, payMethod = -1, status = -1, tradeNo = -1, merchantNo = -1, remark = -1;

        boolean ok() {
            return time >= 0 && amount >= 0;
        }

        static ColumnMap fromHeader(String[] head) {
            ColumnMap m = new ColumnMap();
            for (int i = 0; i < head.length; i++) {
                String h = head[i] == null ? "" : head[i].replace(" ", "").replace("\u00A0", "");
                if (h.isEmpty()) continue;
                if (m.time < 0 && h.contains("交易时间")) m.time = i;
                else if (m.tradeType < 0 && h.contains("交易类型")) m.tradeType = i;
                else if (m.payee < 0 && h.contains("交易对方")) m.payee = i;
                else if (m.goods < 0 && h.contains("商品")) m.goods = i;
                else if (m.kind < 0 && (h.contains("收/支") || h.equals("收支"))) m.kind = i;
                else if (m.amount < 0 && h.contains("金额")) m.amount = i;
                else if (m.payMethod < 0 && h.contains("支付方式")) m.payMethod = i;
                else if (m.status < 0 && h.contains("当前状态")) m.status = i;
                else if (m.tradeNo < 0 && h.contains("交易单号")) m.tradeNo = i;
                else if (m.merchantNo < 0 && h.contains("商户单号")) m.merchantNo = i;
                else if (m.remark < 0 && h.contains("备注")) m.remark = i;
            }
            return m;
        }
    }

    // ---------------- xlsx 读取（只用 JDK 自带 xml/zip） ----------------

    /**
     * 最少量的 OOXML 读取：只需要 sheet1 的单元格与 sharedStrings。
     * 用 SAX 而不是 DOM：发票级别的账单动辄上万行，DOM 会把整棵树留在内存里。
     * 单元格用 r 属性换算列号——这是本类唯一不能省的一步（见类注释）。
     */
    private static Sheet readSheet(InputStream raw) throws Exception {
        byte[] sheetXml = null;
        byte[] sharedXml = null;
        String sheetName = null;

        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(raw));
        try {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String name = e.getName();
                if (name.endsWith("xl/sharedStrings.xml")) {
                    sharedXml = slurp(zin);
                } else if (name.startsWith("xl/worksheets/") && name.endsWith(".xml")) {
                    // 多 sheet 时取第一个（微信账单只有一个 sheet）
                    if (sheetXml == null) {
                        sheetXml = slurp(zin);
                        sheetName = name;
                    }
                }
            }
        } finally {
            try {
                zin.close();
            } catch (Exception ignored) {
            }
        }
        if (sheetXml == null) throw new IllegalStateException("这个文件里没有工作表（不是 xlsx？）");

        List<String> shared = parseSharedStrings(sharedXml);
        Sheet s = new Sheet();
        parseWorksheet(sheetXml, shared, s);
        return s;
    }

    private static byte[] slurp(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** sharedStrings：每个 &lt;si&gt; 一组，组内可能有多段 &lt;t&gt;（富文本），要拼起来。 */
    private static List<String> parseSharedStrings(byte[] xml) throws Exception {
        List<String> out = new ArrayList<String>();
        if (xml == null) return out;
        javax.xml.parsers.SAXParser p = sax();
        final List<StringBuilder> buf = new ArrayList<StringBuilder>();
        final boolean[] inT = {false};
        p.parse(new java.io.ByteArrayInputStream(xml), new org.xml.sax.helpers.DefaultHandler() {
            @Override
            public void startElement(String u, String n, String q, org.xml.sax.Attributes a) {
                if ("si".equals(q)) buf.add(new StringBuilder());
                else if ("t".equals(q)) inT[0] = true;
            }

            @Override
            public void endElement(String u, String n, String q) {
                if ("t".equals(q)) inT[0] = false;
            }

            @Override
            public void characters(char[] ch, int start, int len) {
                if (inT[0] && !buf.isEmpty()) buf.get(buf.size() - 1).append(ch, start, len);
            }
        });
        for (StringBuilder b : buf) out.add(b.toString());
        return out;
    }

    /**
     * sheet1：每行存成"按列号展开的数组"。
     * {@code t="s"} 是共享字符串，{@code t="str"} 是公式结果，其余是数字。
     */
    private static void parseWorksheet(byte[] xml, final List<String> shared, final Sheet out) throws Exception {
        javax.xml.parsers.SAXParser p = sax();
        p.parse(new java.io.ByteArrayInputStream(xml), new org.xml.sax.helpers.DefaultHandler() {
            String[] cur = null;
            boolean[] curText = null;
            int curCol = -1;
            boolean isShared = false;
            boolean isStr = false;
            final StringBuilder val = new StringBuilder();
            final StringBuilder inline = new StringBuilder();
            boolean inV = false, inInlineT = false;

            @Override
            public void startElement(String u, String n, String q, org.xml.sax.Attributes a) {
                if ("row".equals(q)) {
                    cur = new String[0];
                    curText = new boolean[0];
                } else if ("c".equals(q)) {
                    curCol = colIndex(a.getValue("r"));
                    String t = a.getValue("t");
                    isShared = "s".equals(t);
                    isStr = "str".equals(t) || "inlineStr".equals(t);
                    val.setLength(0);
                    inline.setLength(0);
                } else if ("v".equals(q)) {
                    inV = true;
                } else if ("t".equals(q)) {
                    inInlineT = true;
                }
            }

            @Override
            public void endElement(String u, String n, String q) {
                if ("v".equals(q)) {
                    inV = false;
                } else if ("t".equals(q)) {
                    inInlineT = false;
                } else if ("c".equals(q)) {
                    String text;
                    if (isShared) {
                        int idx = intOr(val.toString(), -1);
                        text = (idx >= 0 && idx < shared.size()) ? shared.get(idx) : "";
                    } else if (isStr) {
                        text = inline.length() > 0 ? inline.toString() : val.toString();
                    } else {
                        text = val.toString();
                    }
                    put(curCol, text, isShared || isStr);
                } else if ("row".equals(q)) {
                    out.rows.add(cur);
                    out.isText.add(curText);
                    cur = null;
                }
            }

            @Override
            public void characters(char[] ch, int start, int len) {
                if (inV) val.append(ch, start, len);
                else if (inInlineT) inline.append(ch, start, len);
            }

            void put(int col, String text, boolean textCell) {
                if (cur == null) {
                    cur = new String[0];
                    curText = new boolean[0];
                }
                if (col < 0) col = cur.length;       // 没写 r 的单元格按顺序接在后面
                if (col >= cur.length) {
                    int n = col + 1;
                    String[] a = new String[n];
                    boolean[] b = new boolean[n];
                    System.arraycopy(cur, 0, a, 0, cur.length);
                    System.arraycopy(curText, 0, b, 0, curText.length);
                    cur = a;
                    curText = b;
                }
                cur[col] = text;
                curText[col] = textCell;
            }
        });
    }

    /** "BC19" → 54。xlsx 的列名是 26 进制的字母，从 0 开始数。 */
    static int colIndex(String ref) {
        if (ref == null || ref.isEmpty()) return -1;
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') col = col * 26 + (c - 'A' + 1);
            else if (c >= 'a' && c <= 'z') col = col * 26 + (c - 'a' + 1);
            else break;
        }
        return col - 1;
    }

    private static javax.xml.parsers.SAXParser sax() throws Exception {
        javax.xml.parsers.SAXParserFactory f = javax.xml.parsers.SAXParserFactory.newInstance();
        f.setNamespaceAware(false);
        // 账单里没有任何外部实体，关掉 DTD 与外部实体既省事也避免 XXE 那类解析器告警
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        try {
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Exception ignored) {
        }
        return f.newSAXParser();
    }
}
