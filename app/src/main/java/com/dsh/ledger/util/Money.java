package com.dsh.ledger.util;

import java.text.DecimalFormat;

/** 金额换算。数据库统一以「分」为单位的 long 存储，杜绝浮点误差。 */
public final class Money {
    private Money() {}

    private static final DecimalFormat FMT = new DecimalFormat("#,##0.00");

    public static String fmt(long cents) {
        return FMT.format(cents / 100.0);
    }

    public static String fmtSigned(long cents, String type) {
        return ("expense".equals(type) ? "-" : "+") + FMT.format(cents / 100.0);
    }

    /** "12.34" -> 1234；"12." -> 1200；空串 / 非法 -> -1。 */
    public static long parseCents(String raw) {
        if (raw == null) return -1;
        String s = raw.trim();
        if (s.isEmpty() || ".".equals(s)) return -1;
        if (s.startsWith(".")) s = "0" + s;
        int dot = s.indexOf('.');
        String yuan, frac;
        if (dot < 0) {
            yuan = s; frac = "00";
        } else {
            yuan = s.substring(0, dot);
            frac = s.substring(dot + 1);
            if (frac.length() == 1) frac = frac + "0";
            if (frac.length() > 2) frac = frac.substring(0, 2);
        }
        if (yuan.isEmpty()) yuan = "0";
        try {
            return Long.parseLong(yuan) * 100L + Long.parseLong(frac);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
