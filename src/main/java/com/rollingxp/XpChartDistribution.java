package com.rollingxp;

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.Icon;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;

final class XpChartDistribution
{
    private final List<Skill> ranked = new ArrayList<>();
    private final History.Snapshot data;
    private final Period period;
    private final long total;

    XpChartDistribution(History.Snapshot data, Period period)
    {
        this.data = data;
        this.period = period;
        total = data.fullXp(period, History.TOTAL);
        for (Skill s : Skill.values())
        {
            if (data.fullXp(period, s) > 0)
            {
                ranked.add(s);
            }
        }
        ranked.sort(Comparator.comparingLong((Skill s) -> data.fullXp(period, s)).reversed());
    }

    int rows(boolean expanded)
    {
        return Math.min(ranked.size(), expanded ? 9 : 4);
    }

    private boolean remainder(int row, boolean expanded)
    {
        return row == rows(expanded) - 1 && ranked.size() > row + 1;
    }

    long amount(int row, boolean expanded)
    {
        if (!remainder(row, expanded))
        {
            return data.fullXp(period, ranked.get(row));
        }
        long rest = total;
        for (int i = 0; i < row; i++)
        {
            rest -= data.fullXp(period, ranked.get(i));
        }
        return rest;
    }

    private String name(int row, boolean expanded)
    {
        return remainder(row, expanded) ? "Other (" + (ranked.size() - row) + ")" : ranked.get(row).getName();
    }

    String reading(int row, boolean expanded)
    {
        return name(row, expanded) + String.format(Locale.US, "   %,d XP", amount(row, expanded));
    }

    void paint(Graphics2D g, XpChart chart, Map<Skill, Icon> icons, boolean expanded, boolean colors, int cursor)
    {
        int count = rows(expanded);
        int width = chart.getWidth();
        int height = chart.getHeight() - 19;
        int step = Math.min(27, height / count);
        int top = (height - count * step) / 2;
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < count; i++)
        {
            int y = top + i * step;
            boolean other = remainder(i, expanded);
            Skill s = ranked.get(i);
            long xp = amount(i, expanded);
            double share = (double) xp / total;
            if (i == cursor)
            {
                g.setColor(ColorScheme.DARK_GRAY_COLOR);
                g.fillRect(1, y, width - 2, step);
            }
            int center = y + step / 2;
            Icon icon = other ? null : icons.get(s);
            if (icon != null)
            {
                icon.paintIcon(chart, g, 13 - icon.getIconWidth() / 2, center - icon.getIconHeight() / 2);
            }
            g.setColor(Color.WHITE);
            int x = icons.isEmpty() ? 7 : 25;
            String name = name(i, expanded);
            g.drawString(name, x, center + 4);
            String percentage = share < 0.001 ? "<0.1%" : String.format(Locale.US, "%.1f%%", share * 100);
            g.drawString(percentage, width - 7 - fm.stringWidth(percentage), center + 4);
            int left = x + 72;
            int length = width - left - 48;
            g.setColor(ColorScheme.MEDIUM_GRAY_COLOR);
            g.fillRect(left, center - 3, length, 6);
            g.setColor(other ? ColorScheme.LIGHT_GRAY_COLOR : SkillPalette.color(s, !colors));
            g.fillRect(left, center - 3, Math.max(1, (int) Math.round(length * share)), 6);
        }
        String text = cursor < 0 ? String.format(Locale.US, "Total   %,d XP", total) : reading(cursor, expanded);
        g.setColor(cursor < 0 ? ColorScheme.LIGHT_GRAY_COLOR : Color.WHITE);
        g.drawString(text, (width - fm.stringWidth(text)) / 2, chart.getHeight() - 6);
    }

    int hit(int y, int height, boolean expanded)
    {
        int count = rows(expanded);
        if (count == 0)
        {
            return -1;
        }
        int step = Math.max(1, Math.min(27, (height - 19) / count));
        int offset = y - (height - 19 - count * step) / 2;
        return offset < 0 || offset >= step * count ? -1 : offset / step;
    }
}
