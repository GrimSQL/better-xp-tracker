package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import net.runelite.api.Skill;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

final class RollingXpPanel extends PluginPanel
{
    private final JComboBox<String> skill = new JComboBox<>();
    private final Map<String, Skill> choices = new java.util.HashMap<>();
    private final JCheckBox online = new JCheckBox("Logged-in time only");
    private final JCheckBox pause = new JCheckBox("Auto-pause");
    private final JSpinner minutes = new JSpinner(new SpinnerNumberModel(5, 1, 60, 1));
    private final JLabel timer = label("", ColorScheme.LIGHT_GRAY_COLOR);
    private volatile int pauseMinutes;
    private static final String GROUP = "rollingxp";
    private final JLabel status = label("", ColorScheme.LIGHT_GRAY_COLOR);
    private final JPanel content = new JPanel();
    private final JLabel detail = heading("");
    private final JLabel empty = label("No XP in this period.", ColorScheme.LIGHT_GRAY_COLOR);
    private final Map<Period, Row> rows = new EnumMap<>(Period.class);
    private final Map<Skill, SkillRow> skills = new EnumMap<>(Skill.class);
    private static final NumberFormat NUMBERS = NumberFormat.getIntegerInstance(Locale.US);
    private final XpChart chart = new XpChart();
    private final JButton gains = new JButton();
    private final JButton rates = new JButton();
    private final JButton settings = new JButton("Timers");
    private final JLabel range = heading("");
    private boolean showRates = true;
    private final JPanel breakdown = new JPanel();
    private Period selected = Period.HOUR;
    private History.Snapshot snapshot;
    private String warning;

    RollingXpPanel(SkillIconManager icons, ConfigManager config)
    {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(labelTitle("Rolling XP"), BorderLayout.WEST);
        settings.setName("Timers");
        settings.setToolTipText("Show or hide XP/h and auto-pause settings");
        settings.setFont(FontManager.getRunescapeFont());
        settings.setPreferredSize(new Dimension(70, 23));
        top.add(settings, BorderLayout.EAST);
        line(this, top, 23);
        line(this, status, 19);
        status.setFont(FontManager.getRunescapeSmallFont());
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);
        content.setAlignmentX(LEFT_ALIGNMENT);
        add(content);

        Map<Skill, Icon> images = new EnumMap<>(Skill.class);
        for (Skill s : Skill.values())
        {
            images.put(s, new ImageIcon(icons.getSkillImage(s, true)));
        }
        skill.addItem("Total");
        Arrays.stream(Skill.values())
            .sorted(Comparator.comparing(Skill::getName)).forEach(s ->
            {
                choices.put(s.getName(), s);
                skill.addItem(s.getName());
            });
        skill.setRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean chosen, boolean focus)
            {
                super.getListCellRendererComponent(list, value, i, chosen, focus);
                Skill s = choices.get(value);
                setText(name(s));
                setIcon(s == null ? null : images.get(s));
                setFont(FontManager.getRunescapeFont());
                setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5));
                return this;
            }
        });
        skill.setMaximumRowCount(8);
        skill.setToolTipText("Compare total XP or one skill across all periods.");
        skill.getAccessibleContext().setAccessibleName("Skill");
        skill.addActionListener(e -> showChart());
        line(content, skill, 28);
        JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        options.setOpaque(false);
        options.setAlignmentX(LEFT_ALIGNMENT);
        options.setVisible(false);
        content.add(options);
        settings.addActionListener(e ->
        {
            options.setVisible(!options.isVisible());
            settings.setText(options.isVisible() ? "Done" : "Timers");
            revalidate();
        });
        online.setSelected(!"false".equals(config.getConfiguration(GROUP, "online")));
        pause.setSelected(!"false".equals(config.getConfiguration(GROUP, "pause")));
        Integer saved = config.getConfiguration(GROUP, "minutes", Integer.class);
        pauseMinutes = saved == null ? 5 : Math.max(1, Math.min(60, saved));
        minutes.setValue(pauseMinutes);
        for (JCheckBox box : new JCheckBox[]{online, pause})
        {
            box.setFont(FontManager.getRunescapeFont());
            box.setForeground(Color.WHITE);
            box.setOpaque(false);
        }
        online.setToolTipText("Use time logged in with this plugin for XP/h. XP gained stays the same.");
        online.addActionListener(e ->
        {
            config.setConfiguration(GROUP, "online", online.isSelected());
            refresh();
        });
        line(options, online, 25);
        JPanel controls = new JPanel(new BorderLayout(4, 0));
        controls.setOpaque(false);
        String help = "Pause each skill's XP/h timer after 1-60 minutes without XP. Total uses any XP.";
        pause.setToolTipText(help);
        pause.addActionListener(e ->
        {
            config.setConfiguration(GROUP, "pause", pause.isSelected());
            refresh();
        });
        minutes.setToolTipText(help);
        minutes.getAccessibleContext().setAccessibleName("Minutes without XP before pausing");
        minutes.addChangeListener(e ->
        {
            pauseMinutes = (int) minutes.getValue();
            config.setConfiguration(GROUP, "minutes", pauseMinutes);
        });
        controls.add(pause, BorderLayout.CENTER);
        JPanel timeout = new JPanel(new BorderLayout(4, 0));
        timeout.setOpaque(false);
        minutes.setPreferredSize(new Dimension(64, 23));
        timeout.add(minutes, BorderLayout.CENTER);
        timeout.add(label("min", Color.WHITE), BorderLayout.EAST);
        controls.add(timeout, BorderLayout.EAST);
        line(options, controls, 24);
        timer.setFont(FontManager.getRunescapeSmallFont());
        JPanel chartTitle = new JPanel(new BorderLayout());
        chartTitle.setOpaque(false);
        chartTitle.add(range, BorderLayout.WEST);
        chartTitle.add(timer, BorderLayout.EAST);
        line(content, chartTitle, 25);
        JPanel metrics = new JPanel(new GridLayout(1, 2, 1, 0));
        metrics.setOpaque(false);
        for (JButton metric : new JButton[]{gains, rates})
        {
            metric.setName(metric == rates ? "XP/h" : "XP gained");
            metric.setToolTipText(metric == rates ? "Chart XP/h for each interval" : "Chart cumulative XP gained");
            metric.setFont(FontManager.getRunescapeBoldFont());
            metric.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            metric.setBorder(BorderFactory.createEmptyBorder());
            metric.addActionListener(e ->
            {
                showRates = metric == rates;
                refresh();
            });
            metrics.add(metric);
        }
        line(content, metrics, 34);
        chart.setAlignmentX(LEFT_ALIGNMENT);
        content.add(chart);
        content.add(Box.createVerticalStrut(4));
        JPanel header = new JPanel(new GridLayout(1, 3));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        header.add(heading("Last"));
        header.add(right(heading("XP gained")));
        header.add(right(heading("XP/h")));
        line(content, header, 23);
        for (Period p : Period.values())
        {
            Row row = new Row(p.label);
            row.addActionListener(e ->
            {
                selected = p;
                showChart();
            });
            rows.put(p, row);
            line(content, row, 21);
            content.add(Box.createVerticalStrut(1));
        }
        content.add(Box.createVerticalStrut(7));
        line(content, detail, 22);
        line(content, empty, 24);
        breakdown.setLayout(new BoxLayout(breakdown, BoxLayout.Y_AXIS));
        breakdown.setOpaque(false);
        breakdown.setAlignmentX(LEFT_ALIGNMENT);
        content.add(breakdown);
        for (Skill s : Skill.values())
        {
            SkillRow row = new SkillRow(s, icons.getSkillImage(s));
            row.addActionListener(e -> skill.setSelectedItem(s.getName()));
            skills.put(s, row);
            line(breakdown, row, 70);
        }
        updateHistory(null, null);
    }

    private void showChart()
    {
        refresh();
        SwingUtilities.invokeLater(() -> getScrollPane().getVerticalScrollBar().setValue(0));
    }

    int pauseMinutes()
    {
        return pauseMinutes;
    }

    private static String name(Skill s)
    {
        return s == null ? "Total" : s.getName();
    }

    void updateHistory(History.Snapshot data, String message)
    {
        snapshot = data;
        warning = message;
        settings.setVisible(data != null);
        content.setVisible(data != null);
        refresh();
    }

    private void refresh()
    {
        if (snapshot == null)
        {
            status.setText("Log in to track XP.");
            status.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
            status.setToolTipText(null);
            return;
        }
        Skill focus = choices.get(skill.getSelectedItem());
        boolean playing = online.isSelected();
        boolean idle = playing && pause.isSelected();
        pause.setEnabled(playing);
        minutes.setEnabled(idle);
        boolean paused = idle && !snapshot.running(focus);
        range.setText("Last " + selected.label);
        timer.setText(!playing ? "Real time" : !idle ? "Logged in"
            : paused ? "Paused" : "Active " + duration(snapshot.duration(selected, focus, true, true)));
        timer.setToolTipText(paused ? "Timer resumes on the next XP gain." : "Change the XP/h basis under Timers.");
        timer.setForeground(paused ? XpChart.GOLD : ColorScheme.LIGHT_GRAY_COLOR);
        chart.showData(snapshot, selected, focus, playing, idle, showRates);
        long age = snapshot.now - snapshot.since;
        status.setText(warning != null ? warning : age < Period.WEEK.millis
            ? "Tracking for " + duration(age) : "7 days of history");
        status.setForeground(warning != null ? Color.YELLOW : ColorScheme.LIGHT_GRAY_COLOR);
        status.setToolTipText(warning == null
            ? "Only XP observed on this device counts. Periods roll forward in real time."
            : "<html>Check the RuneLite client log and access to .runelite/rolling-xp.<br>"
                + "Back up the affected file before restoring it, then restart the plugin.</html>");
        for (Period p : Period.values())
        {
            Row row = rows.get(p);
            long gain = snapshot.gained(p, focus);
            long rate = snapshot.rate(p, focus, playing, idle);
            long elapsed = snapshot.duration(p, focus, playing, idle);
            String amountText = format(gain);
            String rateText = elapsed == 0 ? "-" : format(rate);
            row.amount.setText(amountText);
            row.rate.setText(rateText);
            row.highlight(p == selected);
            if (p == selected)
            {
                metric(gains, amountText + " XP", !showRates, XpChart.GOLD);
                metric(rates, rateText + " XP/h", showRates, XpChart.MINT);
            }
            row.setToolTipText("<html>" + name(focus) + " in the last " + p.label + "<br>"
                + NUMBERS.format(gain) + " XP gained<br>" + (elapsed == 0 ? "Waiting for timer"
                : NUMBERS.format(rate) + " XP/h over " + duration(elapsed))
                + "<br>Click to chart this period</html>");
        }
        detail.setText("XP by skill  /  Last " + selected.label);
        Skill[] sorted = skills.keySet().toArray(new Skill[0]);
        Arrays.sort(sorted, Comparator.comparingLong((Skill s) -> snapshot.gained(selected, s)).reversed());
        int count = 0;
        for (Skill s : sorted)
        {
            SkillRow row = skills.get(s);
            long gain = snapshot.gained(selected, s);
            row.setVisible(gain > 0);
            if (gain > 0)
            {
                if (breakdown.getComponent(count) != row)
                {
                    breakdown.setComponentZOrder(row, count);
                }
                count++;
                row.update(snapshot, selected, focus, playing, idle);
            }
        }
        empty.setVisible(count == 0);
        revalidate();
        repaint();
    }

    private static void metric(JButton button, String text, boolean selected, Color color)
    {
        button.setText(text);
        button.setForeground(selected ? color : Color.WHITE);
        button.setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, selected ? color : ColorScheme.MEDIUM_GRAY_COLOR));
    }

    static String format(long n)
    {
        if (n < 10_000_000)
        {
            return NUMBERS.format(n);
        }
        return String.format(Locale.US, "%.2f%s", n / (n >= 1_000_000_000 ? 1e9 : 1e6), n >= 1_000_000_000 ? "B" : "M");
    }

    private static String duration(long millis)
    {
        long minutes = millis / 60_000;
        if (minutes == 0)
        {
            return millis / 1000 + "s";
        }
        if (minutes < 60)
        {
            return minutes + "m";
        }
        if (minutes >= 1440)
        {
            return minutes / 1440 + "d " + minutes / 60 % 24 + "h";
        }
        return minutes / 60 + "h " + minutes % 60 + "m";
    }

    private static void line(JPanel parent, JComponent child, int height)
    {
        child.setAlignmentX(LEFT_ALIGNMENT);
        child.setPreferredSize(new Dimension(200, height));
        child.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        child.setMinimumSize(new Dimension(0, height));
        parent.add(child);
    }

    private static JLabel label(String text, Color color)
    {
        JLabel label = new JLabel(text);
        label.setForeground(color);
        label.setFont(FontManager.getRunescapeFont());
        return label;
    }

    private static JLabel right(JLabel label)
    {
        label.setHorizontalAlignment(SwingConstants.RIGHT);
        return label;
    }

    private static JLabel heading(String text)
    {
        JLabel label = labelTitle(text);
        label.setForeground(ColorScheme.BRAND_ORANGE);
        return label;
    }

    private static JLabel labelTitle(String text)
    {
        JLabel label = label(text, Color.WHITE);
        label.setFont(FontManager.getRunescapeBoldFont());
        return label;
    }

    private static final class Row extends JButton
    {
        private static final Color SELECTED = new Color(0x323232);
        private static final Color HOVER = new Color(0x343434);
        final JLabel title;
        final JLabel amount = right(label("", Color.WHITE));
        final JLabel rate = right(label("", ColorScheme.LIGHT_GRAY_COLOR));
        private boolean highlighted;

        Row(String text)
        {
            title = label(text, Color.WHITE);
            setName(text);
            getAccessibleContext().setAccessibleName(text);
            setLayout(new GridLayout(1, 3));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            add(title, BorderLayout.WEST);
            add(amount, BorderLayout.EAST);
            add(rate);
            getModel().addChangeListener(e -> paintState());
            addFocusListener(new FocusAdapter()
            {
                @Override public void focusGained(FocusEvent e) { paintState(); }
                @Override public void focusLost(FocusEvent e) { paintState(); }
            });
        }

        void highlight(boolean value)
        {
            highlighted = value;
            title.setForeground(value ? XpChart.GOLD : Color.WHITE);
            title.setFont(value ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeFont());
            rate.setForeground(value ? XpChart.MINT : ColorScheme.LIGHT_GRAY_COLOR);
            paintState();
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            super.paintComponent(g);
            if (hasFocus())
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
        }

        private void paintState()
        {
            setBackground(hasFocus() || getModel().isRollover() ? HOVER
                : highlighted ? SELECTED : ColorScheme.DARKER_GRAY_COLOR);
        }
    }
}
