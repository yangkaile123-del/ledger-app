package com.dsh.ledger.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 时间工具：全部围绕「相对本月的偏移量」计算区间，offset=0 表示本月。 */
public final class Dates {
    private Dates() {}

    private static final String[] WEEK = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private static Calendar cal() {
        return Calendar.getInstance(Locale.CHINA);
    }

    /** 某月 1 号 00:00:00.000 的毫秒时间戳。offset 可为负。 */
    public static long monthStart(int offset) {
        Calendar c = cal();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.MONTH, offset);
        return c.getTimeInMillis();
    }

    /** 某月最后时刻之后（即下月 1 号 00:00）的毫秒时间戳。 */
    public static long monthEnd(int offset) {
        return monthStart(offset + 1);
    }

    public static long now() {
        return System.currentTimeMillis();
    }

    /** "2026年12月" */
    public static String monthLabel(int offset) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy年M月", Locale.CHINA);
        return f.format(new Date(monthStart(offset)));
    }

    /** "26年12月"：导航栏右上角放月份切换时用，短到能挤进 61dp。 */
    public static String shortYM(int offset) {
        SimpleDateFormat f = new SimpleDateFormat("yy年M月", Locale.CHINA);
        return f.format(new Date(monthStart(offset)));
    }

    /** "12月" */
    public static String monthShort(int offset) {
        SimpleDateFormat f = new SimpleDateFormat("M月", Locale.CHINA);
        return f.format(new Date(monthStart(offset)));
    }

    /** "2026-12-05" */
    public static String ymd(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ms));
    }

    /** "12月05日 周六" */
    public static String dayLabel(long ms) {
        Calendar c = cal();
        c.setTimeInMillis(ms);
        String md = new SimpleDateFormat("M月dd日", Locale.CHINA).format(new Date(ms));
        return md + " " + WEEK[c.get(Calendar.DAY_OF_WEEK) - 1];
    }

    /** "2026-12-05 16:20" */
    public static String full(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    /** "16:20" */
    public static String hm(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ms));
    }

    public static int year(long ms) {
        Calendar c = cal();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR);
    }

    public static int month(long ms) {
        Calendar c = cal();
        c.setTimeInMillis(ms);
        return c.get(Calendar.MONTH) + 1;
    }

    public static int day(long ms) {
        Calendar c = cal();
        c.setTimeInMillis(ms);
        return c.get(Calendar.DAY_OF_MONTH);
    }
}
