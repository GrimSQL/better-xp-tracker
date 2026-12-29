package com.rollingxp;

public enum Period
{
    FIVE_MINUTES("5 min", 5),
    FIFTEEN_MINUTES("15 min", 15),
    HALF_HOUR("30 min", 30),
    HOUR("1 hour", 60),
    THREE_HOURS("3 hours", 180, 36),
    SIX_HOURS("6 hours", 360, 36),
    HALF_DAY("12 hours", 720, 24),
    DAY("24 hours", 1440, 24),
    THREE_DAYS("3 days", 4320, 36),
    WEEK("7 days", 10080, 28),
    MONTH("30 days", 43200),
    ALL_TIME("All time", 0);

    String title()
    {
        return this == ALL_TIME ? label : "Last " + label;
    }

    final String label;
    final long millis;
    final int intervals;
    final long intervalMillis;

    @Override
    public String toString()
    {
        return label;
    }

    Period(String label, int minutes)
    {
        this(label, minutes, 30);
    }

    Period(String label, int minutes, int intervals)
    {
        this.label = label;
        this.millis = minutes * 60_000L;
        this.intervals = intervals;
        this.intervalMillis = millis / intervals;
    }
}
