package com.threemsystems.rentmanager;

import android.view.Gravity;

public final class ReportColumn {
    public static final int MONEY_MIN_DP = 136;

    public final String key;
    public final String title;
    public final int widthDp;
    public final int gravity;
    public final boolean emphasize;
    public final boolean money;

    private ReportColumn(String key, String title, int widthDp, int gravity, boolean emphasize, boolean money) {
        this.key = key;
        this.title = title;
        this.widthDp = widthDp;
        this.gravity = gravity;
        this.emphasize = emphasize;
        this.money = money;
    }

    public static ReportColumn of(String key, String title, int widthDp) {
        return new ReportColumn(key, title, widthDp, Gravity.START | Gravity.CENTER_VERTICAL, false, false);
    }

    public static ReportColumn center(String key, String title, int widthDp) {
        return new ReportColumn(key, title, widthDp, Gravity.CENTER, false, false);
    }

    public static ReportColumn end(String key, String title, int widthDp) {
        return new ReportColumn(key, title, widthDp, Gravity.END | Gravity.CENTER_VERTICAL, false, false);
    }

    public static ReportColumn money(String key, String title) {
        return money(key, title, MONEY_MIN_DP);
    }

    public static ReportColumn money(String key, String title, int widthDp) {
        return new ReportColumn(
                key,
                title,
                Math.max(widthDp, MONEY_MIN_DP),
                Gravity.END | Gravity.CENTER_VERTICAL,
                true,
                true
        );
    }
}
