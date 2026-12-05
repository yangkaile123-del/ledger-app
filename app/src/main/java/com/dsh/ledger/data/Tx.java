package com.dsh.ledger.data;

/** 一条流水记录。金额单位：分。 */
public class Tx {
    public long id = -1;
    public long amountCents;
    public String type = Cats.TYPE_EXPENSE;
    public String channel = Cats.WECHAT.key;
    public String category = "other";
    public String note = "";
    public long occurredAt;
    public long createdAt;
    public long updatedAt;
    /** 仅导入链路使用：源文件里的行号，用来在失败时指出是哪一行。不入库。 */
    public int rowNo;

    public boolean isExpense() { return Cats.isExpense(type); }

    public String channelLabel() { return Cats.channel(channel).label; }

    public String categoryLabel() { return Cats.catLabel(type, category); }
}
