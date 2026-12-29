package com.rollingxp;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.util.Locale;
import javax.swing.JButton;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/** The header and all rows share the same right edges, including at scrollbar width. */
final class PeriodRow extends JButton
{
    private static final Color HOVER = new Color(0x343434);
    private static final Color DOWN = new Color(0xff9f8c);
    private final Period period;
    private boolean trends;
    private boolean current;
    private String amount = "";
    private String rate = "";
    private double trend;

    PeriodRow(Period period)
    {
        this.period = period;
        setName(period == null ? "Periods" : period.label);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setAlignmentX(LEFT_ALIGNMENT);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    void sizeFor(boolean compact, boolean showTrends)
    {
        trends = showTrends;
        int height = period == null ? 29 : compact ? 23 : 27;
        if (getPreferredSize().height != height || !isPreferredSizeSet())
        {
            setMinimumSize(new Dimension(0, height));
            setPreferredSize(new Dimension(200, height));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        }
    }

    void update(History.Snapshot data, Period selected, Skill skill, boolean online, boolean idle)
    {
        current = period == selected;
        long xp = data.gained(period, skill);
        long time = data.duration(period, skill, online, idle);
        long hourly = data.rate(period, skill, online, idle);
        amount = shortNumber(xp);
        rate = time == 0 ? "-" : shortNumber(hourly);
        trend = data.trend(period, skill, online, idle);
        String label = (skill == null ? "Total" : skill.getName()) + (period == Period.ALL_TIME
            ? " since " + AnalysisChart.time(data.firstSeen(), "d MMM yyyy HH:mm") : " in the last " + period.label);
        String stats = String.format(Locale.US, "%,d XP gained, ", xp) + (time == 0 ? "waiting for timer"
            : String.format(Locale.US, "%,d XP/h over ", hourly) + RollingXpPanel.duration(time));
        if (online && data.missingTimers(period))
        {
            stats = String.format(Locale.US, "%,d XP gained. Older timer data unavailable.", xp);
        }
        String change = !trends || period == Period.ALL_TIME ? "" : Double.isFinite(trend)
            ? String.format(Locale.US, "<br>%+.1f%% XP/h vs previous %s", trend, period.label)
            : "<br>Trend needs two recorded periods,<br>a minute of timing in each and a previous rate.";
        setToolTipText("<html>" + label + "<br>" + stats + change + "<br>Click to chart this period</html>");
        getAccessibleContext().setAccessibleName(label + ", " + stats);
    }

    private static String shortNumber(long n)
    {
        if (n < 1_000_000)
        {
            return RollingXpPanel.format(n);
        }
        double unit = n >= 1e9 ? 1e9 : 1e6;
        return String.format(Locale.US, n / unit < 100 ? "%.1f" : "%.0f", n / unit) + (unit == 1e9 ? "B" : "M");
    }

    private static void right(Graphics g, String value, int x, int y)
    {
        g.drawString(value, x - g.getFontMetrics().stringWidth(value), y);
    }

    @Override
    protected void paintComponent(Graphics g)
    {
        int w = getWidth();
        int h = getHeight();
        boolean header = period == null;
        g.setColor(getModel().isRollover() ? HOVER : header ? ColorScheme.DARK_GRAY_COLOR :
            current ? new Color(0x303738) : ColorScheme.DARKER_GRAY_COLOR);
        g.fillRect(0, 0, w, h - 1);
        g.setFont(header || current ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeFont());
        int y = h / 2 + 4;
        int rateEnd = trends ? w - 48 : w - 5;
        int gainedEnd = (rateEnd + 53) / 2;
        g.setColor(header ? ColorScheme.BRAND_ORANGE : current ? XpChart.GOLD : Color.WHITE);
        if (header)
        {
            RollingXpPanel.chevron(g, 3, h / 2, isSelected());
            g.setColor(ColorScheme.BRAND_ORANGE);
            g.drawString(isSelected() ? "Periods" : "Period", 16, y);
            if (isSelected())
            {
                right(g, "Show all", w - 5, y);
            }
        }
        else
        {
            g.drawString(period.label.replace(" hours", " hr").replace(" hour", " hr"), 5, y);
        }
        if (!header || !isSelected())
        {
            if (!header)
            {
                g.setColor(Color.WHITE);
                g.setFont(FontManager.getRunescapeFont());
            }
            right(g, header ? "Gained" : amount, gainedEnd, y);
            if (!header)
            {
                g.setColor(current ? XpChart.MINT : new Color(0xc5c5c5));
            }
            right(g, header ? "XP/h" : rate, rateEnd, y);
            if (trends)
            {
                if (header)
                {
                    right(g, "Trend", w - 5, y);
                }
                else
                {
                    drawTrend(g, w - 5, y, trend);
                }
            }
        }
        if (hasFocus())
        {
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            g.drawRect(0, 0, w - 1, h - 2);
        }
    }

    static void drawTrend(Graphics g, int x, int y, double value)
    {
        g.setFont(FontManager.getRunescapeSmallFont());
        if (!Double.isFinite(value) || Math.round(value) == 0)
        {
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            right(g, Double.isFinite(value) ? "0%" : "-", x, y);
            return;
        }
        String text = Math.abs(value) >= 999.5 ? "999+" : Math.round(Math.abs(value)) + "%";
        g.setColor(value > 0 ? XpChart.MINT : DOWN);
        right(g, text, x, y);
        FontMetrics fm = g.getFontMetrics();
        int left = x - fm.stringWidth(text) - 9;
        int up = value > 0 ? -1 : 1;
        g.fillPolygon(new int[]{left, left + 6, left + 3},
            new int[]{y - 4 - 2 * up, y - 4 - 2 * up, y - 4 + 3 * up}, 3);
    }
}
