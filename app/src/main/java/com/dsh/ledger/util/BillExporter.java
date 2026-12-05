package com.dsh.ledger.util;

import com.dsh.ledger.data.Cats;
import com.dsh.ledger.data.Tx;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.List;
import java.util.Locale;

/**
 * 导出成 CSV：「日期,时间,收支,金额,分类,渠道,备注」。
 *
 * <p>列序刻意与 {@code LegacyBillImporter} 的模板一致——导出的文件能被自己的导入器原样读回去，
 * 这就是往返验证的闭环：导出 → 清库/换库 → 导入 → 明细与统计应当逐笔吻合。
 *
 * <p>三个细节：
 * <ul>
 *   <li>写 UTF-8 BOM：不带 BOM 的 UTF-8 CSV 在 Excel 里打开是乱码；自家导入器识别 BOM 后照常解析。</li>
 *   <li>金额写成 {@code 12.34} 这种纯小数，不用千分位：千分位虽然也能被解析器吃掉，
 *       但它会让"每行一个数"这件事在别的工具里变成字符串。</li>
 *   <li>含逗号/引号/换行的字段用双引号包起来、内部引号翻倍（RFC 4180），
 *       因为备注是自由文本，本来就允许出现逗号。</li>
 * </ul>
 */
public final class BillExporter {

    /** 与导入模板完全一致的列序。 */
    public static final String HEADER = "日期,时间,收支,金额,分类,渠道,备注";

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private BillExporter() {
    }

    /**
     * 把记录写成 CSV 字节流。
     *
     * @return 写出的记录条数（不含表头）
     */
    public static int write(OutputStream os, List<Tx> rows) throws IOException {
        if (os == null) throw new IOException("没有可写的输出流");
        int n = rows == null ? 0 : rows.size();

        StringBuilder sb = new StringBuilder(64 + n * 48);
        sb.append(HEADER).append("\r\n");
        if (rows != null) {
            for (Tx t : rows) {
                sb.append(cell(Dates.ymd(t.occurredAt))).append(',');
                sb.append(cell(Dates.hm(t.occurredAt))).append(',');
                sb.append(cell(Cats.typeLabel(t.type))).append(',');
                sb.append(cell(amount(t.amountCents))).append(',');
                sb.append(cell(Cats.catLabel(t.type, t.category))).append(',');
                sb.append(cell(Cats.channel(t.channel).label)).append(',');
                sb.append(cell(t.note == null ? "" : t.note)).append("\r\n");
            }
        }

        os.write(BOM);
        Writer w = new OutputStreamWriter(os, "UTF-8");
        try {
            w.write(sb.toString());
            w.flush();
        } finally {
            w.close();
        }
        return n;
    }

    /** 分 → 「12.34」。不带千分位，不带货币符号。 */
    public static String amount(long cents) {
        long c = Math.abs(cents);
        return String.format(Locale.US, "%d.%02d", c / 100, c % 100);
    }

    /** 需要时加引号并转义（RFC 4180）。 */
    static String cell(String s) {
        if (s == null) return "";
        boolean quote = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == ',' || ch == '"' || ch == '\n' || ch == '\r' || ch == '\t') {
                quote = true;
                break;
            }
        }
        if (!quote) return s;
        StringBuilder sb = new StringBuilder(s.length() + 8);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') sb.append("\"\"");
            else if (ch == '\n' || ch == '\r' || ch == '\t') sb.append(' ');
            else sb.append(ch);
        }
        sb.append('"');
        return sb.toString();
    }

    /** 建议文件名：记一笔-20261205.csv。 */
    public static String suggestFileName() {
        return "记一笔-" + Dates.ymd(Dates.now()).replace("-", "") + ".csv";
    }
}
