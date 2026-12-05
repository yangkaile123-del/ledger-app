package com.dsh.ledger.util;

import com.dsh.ledger.data.Db;
import com.dsh.ledger.data.Tx;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 导入去重的指纹。
 *
 * <p>只读不写：从 {@code tx} 表把现有记录取出来，按字段拼指纹，一个进程内用完就丢。
 * 不新增列、不改表结构、不加唯一索引——去重完全活在解析侧，库还是那个库。
 *
 * <p><b>为什么时间只取到分钟：</b>导出的 CSV 写的是 {@code yyyy-MM-dd HH:mm}（账单里本来就没有秒），
 * 再导回来时秒被抹成 0。若指纹用毫秒，自己导出的文件一导回来就会被判成"全新记录"，
 * 这套往返验证就永远对不上。取分钟桶之后：同一天同一分钟、同金额、同类型、同分类、同备注
 * 的两条记录会被视作同一条——这种组合在真实记账里本来就是同一笔被写了两次。
 *
 * <p><b>为什么备注要参与：</b>早中晚三顿都在便利店花同样的钱很常见，金额+分类不足以区分；
 * 而备注（对方、商品、备注）恰好是区分它们的信息。备注为空时它就是空串，不影响判断。
 */
public final class Dedup {

    /** 一分钟的毫秒数：指纹的时间粒度。 */
    private static final long MINUTE = 60L * 1000L;

    private Dedup() {
    }

    /** 一笔记录的稳定指纹：时间(分钟) + 金额(分) + 类型 + 分类 + 备注。 */
    public static String key(Tx t) {
        if (t == null) return "";
        long minute = t.occurredAt / MINUTE;
        String note = t.note == null ? "" : t.note.trim();
        return minute + "|" + t.amountCents + "|"
                + (t.type == null ? "" : t.type) + "|"
                + (t.category == null ? "" : t.category) + "|"
                + note;
    }

    /**
     * 把库里现有记录装进指纹集合。
     *
     * <p>用 {@code db.list(null, null, null, null)} 读全表：查询签名一个字没动，
     * 拿到的是 {@code occurred_at DESC} 的完整列表。几千条量级对内存没有压力。
     */
    public static Set<String> load(Db db) {
        Set<String> set = new HashSet<String>();
        if (db == null) return set;
        List<Tx> all = db.list(null, null, null, null);
        if (all == null) return set;
        for (Tx t : all) set.add(key(t));
        return set;
    }
}
