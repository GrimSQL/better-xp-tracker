package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class SkillDetails extends JPanel
{
    private static final String ACTION_HINT = "<html>Estimated from XP drops. Multiple gains on one tick<br>"
        + "count as one action. Mixed activities can skew estimates.</html>";
    private final Skill skill;
    private final Metric active;
    private final Metric best;
    private final Metric average;
    private final Metric actions;
    private final Metric left;
    private final Metric next;
    private final Metric nextXp;
    private final Metric goalTime;
    private final Metric goalXp;
    private final XpChart chart = new XpChart();
    private final JButton edit = new JButton();
    private boolean animations;
    private boolean virtualLevels = true;

    SkillDetails(Skill skill, Runnable editGoal)
    {
        this.skill = skill;
        setName(skill.getName() + " details");
        setAlignmentX(LEFT_ALIGNMENT);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBackground(ColorScheme.DARKER_GRAY_COLOR);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 4, 0, ColorScheme.DARK_GRAY_COLOR),
            BorderFactory.createEmptyBorder(3, 6, 6, 6)));
        active = line("Active time", "Training time excluding logout and inactivity, regardless of timer settings");
        best = line("Best XP/h (5m)", "Best recorded five-minute gain converted to XP per hour");
        average = line("XP/action", ACTION_HINT);
        actions = line("Actions/h", ACTION_HINT);
        left = line("Actions left", ACTION_HINT);
        next = line("Next level", "Estimated training time at the selected period's XP rate");
        nextXp = line("XP left", "XP remaining until the next level or 200M XP");
        goalTime = line("Goal", "Estimated training time to reach your goal at this rate");
        goalXp = line("XP left", "XP still needed for your goal");
        edit.setFont(FontManager.getRunescapeFont());
        edit.setForeground(Color.WHITE);
        edit.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        edit.setAlignmentX(LEFT_ALIGNMENT);
        edit.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        edit.setPreferredSize(new Dimension(180, 24));
        edit.setName("Edit " + skill.getName() + " goal");
        edit.setToolTipText("Open goal settings for " + skill.getName());
        edit.addActionListener(event -> editGoal.run());
        add(edit);
        chart.setName(skill.getName() + " chart");
        chart.setAlignmentX(LEFT_ALIGNMENT);
        add(chart);
    }

    void setFrozen(boolean frozen)
    {
        chart.setFrozen(frozen);
        edit.setEnabled(!frozen);
        edit.setVisible(!frozen);
    }

    private Metric line(String label, String hint)
    {
        Metric metric = new Metric(label, hint);
        add(metric);
        return metric;
    }

    void setVirtualLevels(boolean enabled)
    {
        virtualLevels = enabled;
    }

    void setAnimations(boolean enabled)
    {
        animations = enabled;
    }

    void update(History.Snapshot data, Period period, boolean playing, boolean idle, boolean muted, Goal.Progress goal)
    {
        long rate = data.rate(period, skill, playing, idle);
        long elapsed = data.duration(period, skill, playing, idle);
        long peak = data.bestRate(skill);
        active.value.setText(RollingXpPanel.duration(data.duration(period, skill, true, true)));
        best.value.setText(peak == 0 ? "-" : RollingXpPanel.format(peak));

        Color accent = SkillPalette.color(skill, muted);
        SkillRow.Level level = new SkillRow.Level(data.currentXp(skill), virtualLevels);
        next.setVisible(level.known);
        nextXp.setVisible(level.known && level.remaining > 0);
        next.target(level.target, level.fraction, level.remaining, rate, accent);
        nextXp.value.setText(RollingXpPanel.format(level.remaining));
        nextXp.hint(level.description());
        goalTime.setVisible(goal != null);
        goalXp.setVisible(goal != null && !goal.reached);
        if (goal != null)
        {
            goalTime.target("Goal " + goal.label, goal.fraction, goal.remaining, rate, accent);
            goalTime.hint(goal.description + " at the current XP rate");
            goalXp.value.setText(RollingXpPanel.format(goal.remaining));
            goalXp.hint(String.format(Locale.US, "%,d XP left for %s", goal.remaining, goal.description));
        }
        edit.setText(goal == null ? "Set goal" : "Edit goal");

        double perAction = data.xpPerAction(period, skill);
        int count = data.actions(period, skill);
        boolean reliable = Double.isFinite(perAction) && perAction > 0;
        long remaining = goal == null ? level.remaining : goal.remaining;
        average.setVisible(reliable);
        actions.setVisible(reliable && elapsed > 0);
        left.setVisible(reliable && remaining > 0);
        if (reliable)
        {
            average.value.setText(String.format(Locale.US, "%,.1f", perAction));
            if (elapsed > 0)
            {
                actions.value.setText(RollingXpPanel.format(Math.round(count * 3_600_000.0 / elapsed)));
            }
            left.label.setText(goal == null ? "Actions to " + level.target : "Actions to goal");
            left.value.setText(RollingXpPanel.format((long) Math.ceil(remaining / perAction)));
        }
        chart.setOptions(false, false, !muted, animations);
        chart.showData(data, period, skill, playing, idle, true);
        revalidate();
    }

    @Override
    public Dimension getMaximumSize()
    {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    private static final class Metric extends JPanel
    {
        final JLabel label = new JLabel();
        final JLabel value = new JLabel();

        Metric(String text, String hint)
        {
            super(new BorderLayout());
            setOpaque(false);
            setAlignmentX(LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
            setPreferredSize(new Dimension(180, 18));
            label.setFont(FontManager.getRunescapeSmallFont());
            label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
            label.setText(text);
            value.setFont(FontManager.getRunescapeFont());
            value.setForeground(Color.WHITE);
            add(label, BorderLayout.WEST);
            add(value, BorderLayout.EAST);
            hint(hint);
        }

        void hint(String text)
        {
            label.setToolTipText(text);
            value.setToolTipText(text);
        }

        void target(String name, double fraction, long remaining, long rate, Color accent)
        {
            label.setForeground(accent);
            label.setText(name + "   " + SkillRow.percent(fraction));
            value.setText(SkillRow.estimate(remaining, rate));
        }
    }
}
