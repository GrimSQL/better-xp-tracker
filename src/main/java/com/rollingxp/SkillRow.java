package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Locale;
import javax.swing.JButton;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class SkillRow extends JButton
{
    private static final int PIN_WIDTH = 24;
    private static final Color HOVER = new Color(0x323232);
    private static final Color DOWN = new Color(0xff9f8c);
    private final Skill skill;
    private final BufferedImage icon;
    private final JButton pin = new Pin();
    private boolean compact = true;
    private boolean virtualLevels = true;
    private boolean showTrends = true;
    private boolean selected;
    private boolean expanded;
    private boolean progress;
    private boolean paused;
    private Color accent;
    private Level level;
    private String gainText;
    private String rateText;
    private String eta;
    private String trend;
    private Color trendColor;
    private Goal.Progress goal;

    SkillRow(Skill skill, BufferedImage icon)
    {
        this.skill = skill;
        this.icon = icon;
        setName(skill.getName());
        setLayout(new BorderLayout());
        setBorder(null);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setAlignmentX(LEFT_ALIGNMENT);
        pin.setVisible(false);
        pin.setInheritsPopupMenu(true);
        add(pin, BorderLayout.EAST);
    }

    void setPinEnabled(boolean enabled)
    {
        pin.setEnabled(enabled);
        pin.setVisible(enabled);
    }

    void onPin(Runnable toggle)
    {
        pin.addActionListener(event -> toggle.run());
        pin.setVisible(true);
    }

    void setCompact(boolean enabled)
    {
        compact = enabled;
    }

    void setVirtualLevels(boolean enabled)
    {
        virtualLevels = enabled;
    }

    void setShowTrends(boolean enabled)
    {
        showTrends = enabled;
    }

    void update(History.Snapshot data, Period period, Skill focus, boolean playing, boolean idle)
    {
        update(data, period, focus, playing, idle, false, false, true, false, null);
    }

    void update(History.Snapshot data, Period period, Skill focus, boolean playing, boolean idle,
        boolean pinned, boolean expanded, boolean showProgress, boolean muted, Goal.Progress goal)
    {
        this.expanded = expanded;
        this.goal = goal;
        selected = focus == skill;
        accent = SkillPalette.color(skill, muted);
        pin.setSelected(pinned);
        String action = (pinned ? "Unpin " : "Pin ") + skill.getName();
        pin.setName(action);
        pin.setToolTipText(action);
        pin.getAccessibleContext().setAccessibleName(action);
        paused = playing && idle && !data.running(skill);
        level = new Level(data.currentXp(skill), virtualLevels);
        progress = showProgress && (level.known || goal != null);
        long gained = data.gained(period, skill);
        long rate = data.rate(period, skill, playing, idle);
        gainText = "+" + compact(gained) + " XP";
        rateText = rate > 0 ? compact(rate) + " XP/h" : "No rate";
        long left = goal != null ? goal.remaining : level.remaining;
        eta = data.resetIn(period, skill) && gained == 0 ? "Reset"
            : left == 0 ? "" : paused ? "Paused" : rate == 0 ? "-" : "ETA " + estimate(left, rate);
        double change = showTrends ? data.trend(period, skill, playing, idle) : Double.NaN;
        trend = trendText(change);
        trendColor = change < 0 ? DOWN : change > 0 ? XpChart.MINT : ColorScheme.LIGHT_GRAY_COLOR;
        String description = String.format(Locale.US, "%s: %,d XP gained, %,d XP/h", skill.getName(), gained, rate);
        String target = level.description() + (goal == null ? "" : ", " + goal.description);
        String hint = expanded ? "Hide details" : "Show details and chart";
        setToolTipText("<html>" + description + "<br>" + target
            + (trend.isEmpty() ? "" : "<br>" + trend + " vs previous " + period.label)
            + (left > 0 && rate > 0 ? "<br>" + estimate(left, rate) + " at this rate" : "")
            + (data.resetIn(period, skill) ? "<br>Since reset at " + AnalysisChart.time(data.resetAt(skill), "d MMM HH:mm:ss") : "")
            + "<br>" + hint + (!pin.isEnabled() || period == Period.ALL_TIME ? "" : "<br>Right-click to reset") + "</html>");
        getAccessibleContext().setAccessibleName(description + ", " + target + ", " + eta + ", " + trend + ", " + hint);
        int height = 43 + (compact ? 0 : 17) + (progress ? 23 : 0) + (expanded ? 0 : 4);
        if (getPreferredSize().height != height)
        {
            setPreferredSize(new Dimension(200, height));
            setMinimumSize(new Dimension(0, height));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        }
        repaint();
    }

    static String trendText(double change)
    {
        if (!Double.isFinite(change))
        {
            return "";
        }
        long percent = Math.round(change);
        return percent > 999 ? ">999%" : (percent > 0 ? "+" : "") + percent + "%";
    }

    static String estimate(long xp, long rate)
    {
        if (xp <= 0 || rate <= 0)
        {
            return xp <= 0 ? "Done" : "-";
        }
        long minutes = (xp * 60 + rate - 1) / rate;
        if (minutes > 24 * 60 * 99)
        {
            return minutes / (24 * 60) + "d";
        }
        if (minutes >= 24 * 60)
        {
            return minutes / (24 * 60) + "d " + minutes / 60 % 24 + "h";
        }
        return minutes < 60 ? minutes + "m" : minutes / 60 + "h " + minutes % 60 + "m";
    }

    static String compact(long n)
    {
        if (n < 10_000)
        {
            return Long.toString(n);
        }
        double unit = n >= 1e9 ? 1e9 : n >= 1e6 ? 1e6 : 1e3;
        return String.format(Locale.US, n / unit < 100 ? "%.1f" : "%.0f", n / unit)
            + (unit == 1e9 ? "B" : unit == 1e6 ? "M" : "K");
    }

    static String percent(double fraction)
    {
        return String.format(Locale.US, "%.1f%%", Math.floor(fraction * 1000) / 10);
    }

    @Override
    protected void paintComponent(Graphics g)
    {
        int width = getWidth();
        int right = width - 6;
        int height = getHeight() - (expanded ? 0 : 4);
        g.setColor(getModel().isRollover() || selected ? HOVER : ColorScheme.DARKER_GRAY_COLOR);
        g.fillRect(0, 0, width, height);
        if (hasFocus())
        {
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            g.drawRect(0, 0, width - 1, height - 1);
        }
        if (gainText == null)
        {
            return;
        }
        g.drawImage(icon, 6, 2 + (22 - icon.getHeight()) / 2, null);
        g.setFont(FontManager.getRunescapeBoldFont());
        g.setColor(selected ? accent : Color.WHITE);
        g.drawString(skill.getName(), 32, 18);
        int amountRight = pin.isVisible() ? width - PIN_WIDTH : right;
        g.setFont(FontManager.getRunescapeFont());
        if (amountRight - g.getFontMetrics().stringWidth(gainText) < 34
            + g.getFontMetrics(FontManager.getRunescapeBoldFont()).stringWidth(skill.getName()))
        {
            g.setFont(FontManager.getRunescapeSmallFont());
        }
        g.setColor(Color.WHITE);
        drawRight(g, gainText, amountRight, 18);
        g.setFont(FontManager.getRunescapeSmallFont());
        g.setColor(accent);
        g.drawString(rateText, 6, 38);
        g.setColor(trendColor);
        g.drawString(trend, 14 + g.getFontMetrics().stringWidth(rateText), 38);
        g.setColor(paused ? XpChart.GOLD : Color.WHITE);
        String time = eta;
        if (compact && eta.startsWith("ETA ") && g.getFontMetrics().stringWidth(rateText + trend + eta) + 26 > width)
        {
            time = eta.substring(4);
        }
        drawRight(g, time, right, compact ? 38 : 55);
        if (!compact)
        {
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            long remaining = goal == null ? level.remaining : goal.remaining;
            String left = !level.known && goal == null ? "Level unavailable" : remaining == 0 ? "Completed"
                : String.format(Locale.US, "%,d XP left", remaining);
            if (g.getFontMetrics().stringWidth(left + time) + 20 > width)
            {
                left = compact(remaining) + " XP left";
            }
            g.drawString(left, 6, 55);
        }
        if (progress)
        {
            int y = compact ? 43 : 60;
            double fraction = goal == null ? level.fraction : goal.fraction;
            g.setColor(new Color(0x404040));
            g.fillRect(6, y + 15, width - 12, 3);
            g.setColor(accent);
            g.fillRect(6, y + 15, (int) Math.round((width - 12) * fraction), 3);
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            String center = fraction == 1 ? "Done" : percent(fraction);
            g.drawString(goal == null ? "Lvl " + level.number : "Goal", 6, y + 10);
            g.drawString(center, (width - g.getFontMetrics().stringWidth(center)) / 2, y + 10);
            drawRight(g, goal == null ? level.target : goal.label, right, y + 10);
        }
    }

    private static void drawRight(Graphics g, String text, int right, int y)
    {
        g.drawString(text, right - g.getFontMetrics().stringWidth(text), y);
    }

    static final class Level
    {
        final boolean known;
        final int number;
        final int remaining;
        final double fraction;
        final String target;

        Level(int currentXp, boolean virtual)
        {
            known = currentXp >= 0;
            int xp = Math.max(0, Math.min(Experience.MAX_SKILL_XP, currentXp));
            int cap = virtual ? Experience.MAX_VIRT_LEVEL : Experience.MAX_REAL_LEVEL;
            number = Math.min(cap, Experience.getLevelForXp(xp));
            int base = Experience.getXpForLevel(number);
            int next = number == cap ? Experience.MAX_SKILL_XP : Experience.getXpForLevel(number + 1);
            remaining = known ? next - xp : 0;
            fraction = (double) (xp - base) / (next - base);
            target = number == cap ? "200M XP" : "Lvl " + (number + 1);
        }

        String description()
        {
            return !known ? "Level unavailable" : remaining == 0 ? "200M XP"
                : String.format(Locale.US, "%,d XP to %s", remaining, target.replace("Lvl", "level"));
        }
    }

    private static final class Pin extends JButton
    {
        Pin()
        {
            setContentAreaFilled(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setPreferredSize(new Dimension(PIN_WIDTH, 24));
        }

        @Override
        public boolean contains(int x, int y)
        {
            return y < 24 && super.contains(x, y);
        }

        @Override
        protected void paintComponent(Graphics graphics)
        {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(hasFocus() || getModel().isRollover() ? Color.WHITE
                : isSelected() ? XpChart.GOLD : ColorScheme.LIGHT_GRAY_COLOR);
            g.rotate(Math.PI / 4, 12, 12);
            if (isSelected())
            {
                g.fillRect(9, 6, 6, 7);
            }
            g.drawRect(9, 6, 6, 7);
            g.drawLine(8, 6, 16, 6);
            g.drawLine(7, 13, 17, 13);
            g.drawLine(12, 13, 12, 19);
            g.dispose();
        }
    }
}
