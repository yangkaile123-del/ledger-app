package com.dsh.ledger.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.dsh.ledger.util.Dates;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地 SQLite 存储。单表 tx，金额为分。
 * 说明：记账数据量在万级以内，查询在 UI 线程同步执行；量级上来后再换后台线程/分页即可。
 */
public class Db extends SQLiteOpenHelper {

    public static final String TABLE = "tx";
    public static final String DB_NAME = "ledger.db";
    public static final int DB_VERSION = 1;

    private static Db INSTANCE;

    public static synchronized Db get(Context ctx) {
        if (INSTANCE == null) INSTANCE = new Db(ctx.getApplicationContext());
        return INSTANCE;
    }

    private Db(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "amount_cents INTEGER NOT NULL DEFAULT 0," +
                "type TEXT NOT NULL," +
                "channel TEXT NOT NULL," +
                "category TEXT NOT NULL," +
                "note TEXT NOT NULL DEFAULT ''," +
                "occurred_at INTEGER NOT NULL," +
                "created_at INTEGER NOT NULL," +
                "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_tx_time ON " + TABLE + "(occurred_at)");
        db.execSQL("CREATE INDEX idx_tx_channel ON " + TABLE + "(channel, occurred_at)");
        db.execSQL("CREATE INDEX idx_tx_cat ON " + TABLE + "(category, occurred_at)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 暂无升级路径
    }

    // ---------------- 写 ----------------

    public long insert(Tx t) {
        long now = System.currentTimeMillis();
        t.createdAt = now;
        t.updatedAt = now;
        long id = getWritableDatabase().insert(TABLE, null, values(t));
        t.id = id;
        return id;
    }

    public int update(Tx t) {
        t.updatedAt = System.currentTimeMillis();
        return getWritableDatabase().update(TABLE, values(t), "_id=?", new String[]{String.valueOf(t.id)});
    }

    public int delete(long id) {
        return getWritableDatabase().delete(TABLE, "_id=?", new String[]{String.valueOf(id)});
    }

    private ContentValues values(Tx t) {
        ContentValues v = new ContentValues();
        v.put("amount_cents", t.amountCents);
        v.put("type", t.type);
        v.put("channel", t.channel);
        v.put("category", t.category);
        v.put("note", t.note == null ? "" : t.note);
        v.put("occurred_at", t.occurredAt);
        v.put("created_at", t.createdAt == 0 ? System.currentTimeMillis() : t.createdAt);
        v.put("updated_at", t.updatedAt == 0 ? System.currentTimeMillis() : t.updatedAt);
        return v;
    }

    // ---------------- 读 ----------------

    public Tx get(long id) {
        Cursor c = getReadableDatabase().query(TABLE, null, "_id=?", new String[]{String.valueOf(id)}, null, null, null);
        try {
            return c.moveToFirst() ? read(c) : null;
        } finally {
            c.close();
        }
    }

    public long count() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE, null);
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    /**
     * 明细查询。所有筛选条件可为 null（不限制）。
     */
    public List<Tx> list(Long from, Long to, String channel, String category) {
        StringBuilder where = new StringBuilder("1=1");
        List<String> args = new ArrayList<>();
        if (from != null) { where.append(" AND occurred_at>=?"); args.add(String.valueOf(from)); }
        if (to != null) { where.append(" AND occurred_at<?"); args.add(String.valueOf(to)); }
        if (channel != null) { where.append(" AND channel=?"); args.add(channel); }
        if (category != null) { where.append(" AND category=?"); args.add(category); }

        Cursor c = getReadableDatabase().query(TABLE, null, where.toString(), args.toArray(new String[0]),
                null, null, "occurred_at DESC, _id DESC");
        List<Tx> out = new ArrayList<>();
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** 某区间内按渠道的支出/收入合计。返回 key -> [支出, 收入]。 */
    public Map<String, long[]> sumByChannel(long from, long to) {
        Map<String, long[]> out = new LinkedHashMap<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT channel, type, SUM(amount_cents) FROM " + TABLE +
                        " WHERE occurred_at>=? AND occurred_at<? GROUP BY channel, type",
                new String[]{String.valueOf(from), String.valueOf(to)});
        try {
            while (c.moveToNext()) {
                String ch = c.getString(0);
                String type = c.getString(1);
                long sum = c.getLong(2);
                long[] pair = out.get(ch);
                if (pair == null) { pair = new long[]{0, 0}; out.put(ch, pair); }
                if (Cats.isExpense(type)) pair[0] += sum; else pair[1] += sum;
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** 某区间内按分类汇总，type 指定支出/收入，按金额降序。 */
    public List<CatSum> sumByCategory(long from, long to, String type) {
        List<CatSum> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category, SUM(amount_cents) s FROM " + TABLE +
                        " WHERE occurred_at>=? AND occurred_at<? AND type=? GROUP BY category ORDER BY s DESC",
                new String[]{String.valueOf(from), String.valueOf(to), type});
        try {
            while (c.moveToNext()) out.add(new CatSum(c.getString(0), c.getLong(1)));
        } finally {
            c.close();
        }
        return out;
    }

    /** 某区间单渠道单类型的合计。channel 为 null 表示不限制渠道。 */
    public long sum(long from, long to, String channel, String type) {
        String sql = "SELECT SUM(amount_cents) FROM " + TABLE + " WHERE occurred_at>=? AND occurred_at<? AND type=?";
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(from));
        args.add(String.valueOf(to));
        args.add(type);
        if (channel != null) { sql += " AND channel=?"; args.add(channel); }
        Cursor c = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]));
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    /** 最近 n 个月（含本月）每月的支出/收入合计，下标 0 最早。 */
    public long[][] monthlyTotals(int n) {
        long[][] out = new long[2][n];
        for (int i = 0; i < n; i++) {
            int offset = i - (n - 1);
            long from = Dates.monthStart(offset), to = Dates.monthEnd(offset);
            out[0][i] = sum(from, to, null, Cats.TYPE_EXPENSE);
            out[1][i] = sum(from, to, null, Cats.TYPE_INCOME);
        }
        return out;
    }

    private Tx read(Cursor c) {
        Tx t = new Tx();
        t.id = c.getLong(c.getColumnIndexOrThrow("_id"));
        t.amountCents = c.getLong(c.getColumnIndexOrThrow("amount_cents"));
        t.type = c.getString(c.getColumnIndexOrThrow("type"));
        t.channel = c.getString(c.getColumnIndexOrThrow("channel"));
        t.category = c.getString(c.getColumnIndexOrThrow("category"));
        t.note = c.getString(c.getColumnIndexOrThrow("note"));
        t.occurredAt = c.getLong(c.getColumnIndexOrThrow("occurred_at"));
        t.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        t.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        return t;
    }

    public static final class CatSum {
        public final String key;
        public final long sum;

        public CatSum(String key, long sum) { this.key = key; this.sum = sum; }
    }
}
