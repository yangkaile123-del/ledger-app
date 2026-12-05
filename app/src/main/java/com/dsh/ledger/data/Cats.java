package com.dsh.ledger.data;

/** 渠道与分类的静态定义。渠道固定两个：微信支付、支付宝。 */
public final class Cats {
    private Cats() {}

    public static final String TYPE_EXPENSE = "expense";
    public static final String TYPE_INCOME = "income";

    public static boolean isExpense(String type) { return TYPE_EXPENSE.equals(type); }

    public static String typeLabel(String type) {
        return isExpense(type) ? "支出" : "收入";
    }

    // ---------------- 渠道 ----------------

    public static final class Channel {
        public final String key, label;
        public final int color, light;

        Channel(String key, String label, int color, int light) {
            this.key = key; this.label = label; this.color = color; this.light = light;
        }
    }

    public static final Channel WECHAT = new Channel("wechat", "微信支付", 0xFF07C160, 0xFFE6F8EE);
    public static final Channel ALIPAY = new Channel("alipay", "支付宝", 0xFF1677FF, 0xFFE8F1FF);
    public static final Channel[] CHANNELS = {WECHAT, ALIPAY};

    public static Channel channel(String key) {
        for (Channel c : CHANNELS) if (c.key.equals(key)) return c;
        return WECHAT;
    }

    // ---------------- 分类 ----------------

    public static final class Cat {
        public final String key, label;

        Cat(String key, String label) { this.key = key; this.label = label; }
    }

    public static final Cat[] EXPENSE = {
            new Cat("food", "餐饮"),
            new Cat("transport", "交通"),
            new Cat("shopping", "购物"),
            new Cat("housing", "居住"),
            new Cat("daily", "日用"),
            new Cat("fun", "娱乐"),
            new Cat("medical", "医疗"),
            new Cat("study", "学习"),
            new Cat("gift", "人情"),
            new Cat("telecom", "通讯"),
            new Cat("travel", "旅行"),
            new Cat("other", "其他"),
    };

    public static final Cat[] INCOME = {
            new Cat("salary", "工资"),
            new Cat("bonus", "奖金"),
            new Cat("redpacket", "红包"),
            new Cat("invest", "理财"),
            new Cat("refund", "退款"),
            new Cat("parttime", "兼职"),
            new Cat("other_in", "其他"),
    };

    public static Cat[] cats(String type) {
        return isExpense(type) ? EXPENSE : INCOME;
    }

    public static String catLabel(String type, String key) {
        for (Cat c : cats(type)) if (c.key.equals(key)) return c.label;
        return "其他";
    }
}
