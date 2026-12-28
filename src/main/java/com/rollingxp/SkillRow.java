package com.rollingxp;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.util.Locale;
import javax.swing.JButton;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class SkillRow extends JButton
{
    private final Skill skill;
    private final BufferedImage icon;
    private final Color fill;
    private int level;
    private int remaining;
    private double fraction;
    private String progress;
    private String gainText;
    private String rateText;
    private String leftText;
    private String eta;
    private boolean paused;
    private boolean selected;

    SkillRow(Skill skill, BufferedImage icon)
    {
        this.skill = skill;
        this.icon = icon;
        fill = colorFor(skill);
        setName(skill.getName());
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private static Color colorFor(Skill skill)
    {
        switch (skill)
        {
            case ATTACK:
            case HITPOINTS:
            case SLAYER:
            case FIREMAKING:
                return new Color(0x9d4435);
            case STRENGTH:
            case RANGED:
            case HERBLORE:
            case FARMING:
            case WOODCUTTING:
                return new Color(0x216c50);
            case MAGIC:
            case DEFENCE:
            case AGILITY:
            case FISHING:
            case SAILING:
                return new Color(0x375d94);
            case THIEVING:
            case COOKING:
                return new Color(0x744783);
            default:
                return new Color(0x84601f);
        }
    }

    void update(History.Snapshot data, Period period, Skill focus, boolean playing, boolean idle)
    {
        selected = focus == skill;
        paused = idle && !data.running(skill);
        int xp = Math.min(Experience.MAX_SKILL_XP, data.currentXp(skill));
        long gained = data.gained(period, skill);
        long rate = data.rate(period, skill, playing, idle);
        gainText = "+" + (gained >= 1_000_000 ? compact(gained) : RollingXpPanel.format(gained)) + " XP";
        rateText = rate > 0 ? compact(rate) + " XP/h" : "No rate";
        level = xp < 0 ? 0 : Experience.getLevelForXp(xp);
        String target = "";
        if (level > 0)
        {
            int base = Experience.getXpForLevel(level);
            int next = level == Experience.MAX_VIRT_LEVEL ? Experience.MAX_SKILL_XP : Experience.getXpForLevel(level + 1);
            remaining = next - xp;
            fraction = (double) (xp - base) / (next - base);
            progress = remaining == 0 ? "Max XP" : String.format(Locale.US, "%.1f%%", Math.floor(fraction * 1000) / 10);
            leftText = remaining == 0 ? "200M XP" : compact(remaining) + " left";
            target = level == Experience.MAX_VIRT_LEVEL ? "200M XP" : "level " + (level + 1);
        }
        else
        {
            leftText = "Level unavailable";
            remaining = 0;
        }
        eta = remaining == 0 ? "" : paused ? "Paused" : rate == 0 ? "-" : estimate(remaining, rate);
        String description = String.format(Locale.US, "%s: %,d XP gained, %,d XP/h", skill.getName(), gained, rate);
        String goal = remaining == 0 ? leftText : String.format(Locale.US, "%,d XP to %s", remaining, target);
        setToolTipText("<html>" + description + "<br>" + goal
            + (remaining > 0 && rate > 0 ? " (" + estimate(remaining, rate) + " at this rate)" : "")
            + "<br>Click to chart " + skill.getName() + "</html>");
        getAccessibleContext().setAccessibleName(description + ", " + goal + ", " + eta);
    }

    static String estimate(long xp, long rate)
    {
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

    private static String compact(long n)
    {
        if (n < 10_000)
        {
            return Long.toString(n);
        }
        double unit = n >= 1e9 ? 1e9 : n >= 1e6 ? 1e6 : 1e3;
        return String.format(Locale.US, n / unit < 100 ? "%.1f" : "%.0f", n / unit)
            + (unit == 1e9 ? "B" : unit == 1e6 ? "M" : "K");
    }

    @Override
    protected void paintComponent(Graphics g)
    {
        int width = getWidth();
        int right = width - 6;
        g.setColor(getModel().isRollover() || selected ? new Color(0x323232) : ColorScheme.DARKER_GRAY_COLOR);
        g.fillRect(0, 0, width, getHeight() - 4);
        if (hasFocus())
        {
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            g.drawRect(0, 0, width - 1, getHeight() - 5);
        }
        if (gainText == null)
        {
            return;
        }
        g.drawImage(icon, 6, 3 + (22 - icon.getHeight()) / 2, null);
        g.setFont(FontManager.getRunescapeBoldFont());
        g.setColor(selected ? XpChart.GOLD : Color.WHITE);
        g.drawString(skill.getName(), 32, 19);
        g.setFont(FontManager.getRunescapeFont());
        g.setColor(Color.WHITE);
        g.drawString(gainText, right - g.getFontMetrics().stringWidth(gainText), 19);
        g.setFont(FontManager.getRunescapeSmallFont());
        FontMetrics fm = g.getFontMetrics();
        g.setColor(XpChart.MINT);
        g.drawString(rateText, 6, 38);
        g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
        g.drawString(leftText, width / 2 - fm.stringWidth(leftText) / 2 + 5, 38);
        g.setColor(paused ? XpChart.GOLD : Color.WHITE);
        g.drawString(eta, right - fm.stringWidth(eta), 38);
        if (level > 0)
        {
            g.setColor(new Color(0x393939));
            g.fillRect(6, 44, width - 12, 16);
            g.setColor(fill);
            g.fillRect(6, 44, (int) Math.round((width - 12) * fraction), 16);
            g.setColor(Color.WHITE);
            String next = level == Experience.MAX_VIRT_LEVEL ? "200M" : "Lvl " + (level + 1);
            g.drawString("Lvl " + level, 10, 56);
            g.drawString(progress, (width - fm.stringWidth(progress)) / 2, 56);
            g.drawString(next, right - fm.stringWidth(next) - 4, 56);
        }
    }
}
