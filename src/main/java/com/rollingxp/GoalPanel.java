package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.swing.*;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class GoalPanel extends JPanel
{
    private static final String GROUP = "rollingxp";
    private final ConfigManager config;
    private final Runnable onChange;
    private final Map<Skill, Goal> goals = new EnumMap<>(Skill.class);
    private final JComboBox<Skill> skill = new JComboBox<>();
    private final JComboBox<Goal.Kind> kind = new JComboBox<>(Goal.Kind.values());
    private final JTextField amount = new JTextField();
    private final JTextField minutes = new JTextField();
    private final JButton save = new JButton("Save goal");
    private final JLabel input = new JLabel();
    private final JPanel amountRow = row(input, amount, "Enter the target for this skill.");
    private final JPanel timeRow = row(new JLabel("Minutes left"), minutes,
        "How many minutes you plan to train before reset. Update this estimate manually.");
    private final JLabel reset = new JLabel();
    private final JLabel error = new JLabel();
    private final JLabel active = new JLabel();
    private final JLabel percent = new JLabel();
    private final JLabel left = new JLabel();
    private final JLabel eta = new JLabel();
    private final JLabel needed = new JLabel();
    private final JPanel rateRow = row(new JLabel("Required"), needed,
        "Remaining XP divided by your planned training time.");
    private History.Snapshot data;
    private Period period;
    private boolean online;
    private boolean pause;
    private boolean readOnly;

    GoalPanel(ConfigManager config, SkillIconManager icons, Runnable onChange)
    {
        this.config = config;
        this.onChange = onChange;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setBackground(ColorScheme.DARK_GRAY_COLOR);
        Map<Skill, Icon> images = new EnumMap<>(Skill.class);
        Arrays.stream(Skill.values()).sorted(Comparator.comparing(Skill::getName)).forEach(s ->
        {
            skill.addItem(s);
            images.put(s, new ImageIcon(icons.getSkillImage(s, true)));
        });
        skill.setRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean selected, boolean focus)
            {
                super.getListCellRendererComponent(list, value, i, selected, focus);
                Skill s = (Skill) value;
                setText(s.getName());
                setIcon(images.get(s));
                setFont(FontManager.getRunescapeFont());
                setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5));
                return this;
            }
        });
        skill.setMaximumRowCount(8);
        addLine(row(new JLabel("Skill"), skill, "Choose a skill to view or change its goal."), 28);
        addLine(row(new JLabel("Goal"), kind, "Next level restores the automatic level target."), 28);
        addLine(amountRow, 25);
        addLine(timeRow, 25);
        addLine(reset, 18);
        addLine(error, 18);
        addLine(save, 25);
        addLine(row(active, percent, "Progress toward the saved goal."), 22);
        addLine(row(left, eta, "Estimated training time at the selected period's XP/h."), 18);
        addLine(rateRow, 18);
        for (JTextField field : new JTextField[]{amount, minutes})
        {
            field.setHorizontalAlignment(SwingConstants.RIGHT);
            field.addActionListener(e -> save.doClick());
        }
        for (JLabel label : new JLabel[]{reset, error, left, eta, needed, percent})
        {
            label.setFont(FontManager.getRunescapeSmallFont());
        }
        reset.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
        error.setForeground(XpChart.GOLD);
        active.setFont(FontManager.getRunescapeBoldFont());
        needed.setForeground(XpChart.MINT);
        save.setFont(FontManager.getRunescapeFont());
        save.setToolTipText("Save this goal for the selected skill on this RuneScape profile.");
        save.addActionListener(e -> save());
        skill.addActionListener(e -> load());
        kind.addActionListener(e -> fields());
        load();
    }

    private static JPanel row(JLabel label, JComponent control, String hint)
    {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        label.setLabelFor(control);
        label.setToolTipText(hint);
        control.setToolTipText(hint);
        if (!(control instanceof JLabel))
        {
            control.setBackground(ColorScheme.DARKER_GRAY_COLOR);
            label.setPreferredSize(new Dimension(control instanceof JComboBox ? 40 : 86, 22));
        }
        else
        {
            ((JLabel) control).setHorizontalAlignment(SwingConstants.RIGHT);
        }
        label.setFont(FontManager.getRunescapeFont());
        control.setFont(FontManager.getRunescapeFont());
        row.add(label, BorderLayout.WEST);
        row.add(control, BorderLayout.CENTER);
        row.setBorder(BorderFactory.createEmptyBorder(1, 0, 1, 0));
        return row;
    }

    private void addLine(JComponent component, int height)
    {
        component.setAlignmentX(LEFT_ALIGNMENT);
        component.setPreferredSize(new Dimension(200, height));
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        component.setMinimumSize(new Dimension(0, height));
        add(component);
    }

    void select(Skill s)
    {
        if (s != null && skill.getSelectedItem() != s)
        {
            skill.setSelectedItem(s);
        }
    }

    private Skill selected()
    {
        return (Skill) skill.getSelectedItem();
    }

    private static String key(Skill s)
    {
        return "goal" + s.name();
    }

    void setReadOnly(boolean readOnly)
    {
        this.readOnly = readOnly;
        save.setEnabled(!readOnly && data != null && data.profile() != null);
    }

    void updateHistory(History.Snapshot snapshot, Period period, boolean online, boolean pause)
    {
        this.period = period;
        this.online = online;
        this.pause = pause;
        boolean cached = readOnly && data != null && snapshot != null && Objects.equals(data.profile(), snapshot.profile());
        if (!cached && snapshot != null && !Objects.equals(snapshot.profile(), config.getRSProfileKey()))
        {
            snapshot = null;
        }
        boolean changed = data == null || snapshot == null || !Objects.equals(data.profile(), snapshot.profile());
        data = snapshot;
        if (changed)
        {
            goals.clear();
            if (data != null && data.profile() != null)
            {
                for (Skill s : Skill.values())
                {
                    goals.put(s, Goal.decode(config.getRSProfileConfiguration(GROUP, key(s))));
                }
            }
            load();
        }
        else
        {
            refresh();
        }
    }

    private void load()
    {
        Goal goal = goals.getOrDefault(selected(), Goal.NEXT);
        kind.setSelectedItem(goal.kind);
        fields();
        refresh();
    }

    private void fields()
    {
        Goal.Kind type = (Goal.Kind) kind.getSelectedItem();
        Goal goal = goals.getOrDefault(selected(), Goal.NEXT);
        boolean level = type == Goal.Kind.LEVEL;
        amountRow.setVisible(level || type == Goal.Kind.CUSTOM || type.recurring());
        input.setText(level ? "Target level" : type.recurring() ? "XP to gain" : "Total XP");
        String hint = level ? "Target level from 2 to " + Experience.MAX_VIRT_LEVEL + ", including virtual levels."
            : type.recurring() ? "XP to earn each " + (type == Goal.Kind.DAILY ? "day." : "week.")
            : "Total skill XP to reach, up to 200,000,000.";
        input.setToolTipText(hint);
        amount.setToolTipText(hint);
        amount.setText(type == goal.kind && goal.amount > 0 ? Integer.toString(goal.amount) : "");
        minutes.setText(type == goal.kind && goal.minutes > 0 ? Integer.toString(goal.minutes) : "60");
        timeRow.setVisible(type.recurring());
        reset.setVisible(type.recurring());
        reset.setText(type == Goal.Kind.DAILY ? "Resets at local midnight" : "Resets Monday at local midnight");
        error.setVisible(false);
        revalidate();
    }

    private void save()
    {
        Skill s = selected();
        if (readOnly || data == null || data.profile() == null || !data.profile().equals(config.getRSProfileKey()))
        {
            return;
        }
        Goal.Kind type = (Goal.Kind) kind.getSelectedItem();
        Goal goal;
        try
        {
            String text = amount.getText().trim();
            if (text.matches("[0-9]{1,3}(,[0-9]{3})+"))
            {
                text = text.replace(",", "");
            }
            int value = amountRow.isVisible() ? Integer.parseInt(text) : 0;
            int time = type.recurring() ? Integer.parseInt(minutes.getText().trim()) : 0;
            goal = new Goal(type, value, time);
        }
        catch (IllegalArgumentException ex)
        {
            error.setText(ex instanceof NumberFormatException ? "Enter whole numbers only" : ex.getMessage());
            error.setVisible(true);
            revalidate();
            return;
        }
        if (type == Goal.Kind.NEXT)
        {
            config.unsetRSProfileConfiguration(GROUP, key(s));
        }
        else
        {
            config.setRSProfileConfiguration(GROUP, key(s), goal.encode());
        }
        goals.put(s, goal);
        error.setVisible(false);
        refresh();
        onChange.run();
    }

    Goal.Progress progress(Skill s)
    {
        Goal goal = goals.get(s);
        return data == null || goal == null || goal.kind == Goal.Kind.NEXT ? null : goal.progress(data, s);
    }

    private void refresh()
    {
        Skill s = selected();
        Goal goal = goals.getOrDefault(s, Goal.NEXT);
        Goal.Progress p = data == null ? null : goal.progress(data, s);
        save.setEnabled(!readOnly && data != null && data.profile() != null);
        rateRow.setVisible(p != null && p.requiredRate > 0);
        active.setForeground(p != null && p.reached ? XpChart.MINT : Color.WHITE);
        active.setText(p == null ? "Waiting for skill XP" : p.label.endsWith(" XP") ? p.label
            : p.label + "  " + String.format(Locale.US, "%,d XP", p.target));
        percent.setText(p == null ? "" : SkillRow.percent(p.fraction));
        active.setToolTipText(p == null ? null : String.format(Locale.US, "%,d of %,d XP", p.current, p.target));
        left.setText(p == null ? "" : p.reached ? "Goal reached" : String.format(Locale.US, "%,d XP left", p.remaining));
        long rate = data == null ? 0 : data.rate(period, s, online, pause);
        eta.setText(p == null || p.reached ? "" : rate == 0 ? "No rate" : "ETA " + SkillRow.estimate(p.remaining, rate));
        needed.setText(p == null ? "" : String.format(Locale.US, "%,d XP/h", p.requiredRate));
    }
}
