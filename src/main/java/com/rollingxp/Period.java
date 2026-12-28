package com.rollingxp;

enum Period
{
    FIVE_MINUTES("5 min", 5),
    FIFTEEN_MINUTES("15 min", 15),
    HALF_HOUR("30 min", 30),
    HOUR("1 hour", 60),
    THREE_HOURS("3 hours", 180),
    SIX_HOURS("6 hours", 360),
    HALF_DAY("12 hours", 720),
    DAY("24 hours", 1440),
    THREE_DAYS("3 days", 4320),
    WEEK("7 days", 10080);

    final String label;
    final long millis;

    Period(String label, int minutes)
    {
        this.label = label;
        this.millis = minutes * 60_000L;
    }
}
