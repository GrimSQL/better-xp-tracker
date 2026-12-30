package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import static com.rollingxp.AnalysisChart.number;
import static com.rollingxp.AnalysisChart.time;

final class AnalysisPanel extends JPanel
{
    private static final int RATE = 0;
    private static final int DISTRIBUTION = 2;
    private final JTabbedPane tabs = new JTabbedPane();
    private final AnalysisQuery query;
    private SkillResetMenu.Handler resetHandler;
    private final JComboBox<String> period = new JComboBox<>();
    private final JComboBox<String> metric = new JComboBox<>(new String[]{"XP/h", "Cumulative XP", "XP distribution"});
    private final JCheckBox compare = new JCheckBox("Compare previous");
    private final JButton expand = button("Zoom out", "Double the visible time span", () -> zoom(2));
    private final JButton shrink = button("Zoom in", "Halve the visible time span", () -> zoom(0.5));
    private final JButton live = button("Reset", "Return to the full rolling period", this::reset);
    private final JLabel range = heading("");
    private final JLabel summary = heading("");
    private final JLabel detail = label("");
    private final JLabel legend = label("");
    private final AnalysisChart chart = new AnalysisChart(this::selectRange);
    private final JPanel body = new JPanel(new CardLayout());
    private final JPanel choices = new JPanel();
    private final Map<Skill, JCheckBox> toggles = new LinkedHashMap<>();
    private final Map<Skill, JLabel> amounts = new LinkedHashMap<>();
    private final Set<Skill> selected = new LinkedHashSet<>();
    private final AnalysisArchive records;
    private final AnalysisDistribution distribution;
    private History.Snapshot data;
    private boolean online;
    private boolean pause;
    private boolean colors = true;
    private boolean custom;
    private long start;
    private long end;
    private int revision;
    private AnalysisQuery.Result current;
    private AnalysisQuery.Result previous;

    AnalysisPanel(SkillIconManager icons, AnalysisQuery query)
    {
        super(new BorderLayout());
        this.query = query;
        setBackground(ColorScheme.DARK_GRAY_COLOR);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        setPreferredSize(new Dimension(900, 600));
        selected.add(null);
        records = new AnalysisArchive(icons);
        distribution = new AnalysisDistribution(icons);
        tabs.setFont(FontManager.getRunescapeBoldFont());
        tabs.addTab("Analysis", analysis(icons));
        tabs.addTab("Personal records", records.bests());
        tabs.addTab("History", records.history());
        tabs.addChangeListener(e -> refresh());
        add(tabs);
        reset();
    }

    private JPanel analysis(SkillIconManager icons)
    {
        JPanel page = page();
        JPanel controls = new JPanel(new BorderLayout());
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        for (Period p : Period.values())
        {
            period.addItem(p.label);
        }
        period.setSelectedIndex(Period.HOUR.ordinal());
        setup(period, "Period", 106);
        setup(metric, "Chart type", 135);
        period.addActionListener(e -> reset());
        metric.addActionListener(e -> display());
        compare.setFont(FontManager.getRunescapeFont());
        compare.setToolTipText("Show the equally long period immediately before this one");
        compare.addActionListener(e -> refresh());
        filters.add(label("Period"));
        filters.add(period);
        filters.add(metric);
        filters.add(compare);
        controls.add(filters, BorderLayout.WEST);
        JPanel zoom = new JPanel(new GridLayout(1, 3, 5, 0));
        zoom.add(shrink);
        zoom.add(expand);
        zoom.add(live);
        controls.add(zoom, BorderLayout.EAST);
        controls.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        page.add(controls, BorderLayout.NORTH);

        JPanel graph = new JPanel(new BorderLayout(10, 0));
        choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
        choices.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        addSkill(icons, null);
        Arrays.stream(Skill.values()).sorted(Comparator.comparing(Skill::getName)).forEach(s -> addSkill(icons, s));
        JPanel skills = new JPanel(new BorderLayout(0, 6));
        skills.setPreferredSize(new Dimension(212, 0));
        JPanel head = new JPanel(new BorderLayout());
        head.add(heading("Skills"), BorderLayout.WEST);
        head.add(label("XP gained"), BorderLayout.EAST);
        head.setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 18));
        skills.add(head, BorderLayout.NORTH);
        skills.add(scroll(choices));
        graph.add(skills, BorderLayout.WEST);
        JPanel plot = new JPanel(new BorderLayout(0, 6));
        JPanel title = new JPanel(new GridLayout(3, 1));
        title.add(range);
        title.add(summary);
        title.add(detail);
        title.setPreferredSize(new Dimension(0, 68));
        plot.add(title, BorderLayout.NORTH);
        plot.add(chart);
        plot.add(legend, BorderLayout.SOUTH);
        graph.add(plot);
        body.add(graph, "chart");
        body.add(distribution, "distribution");
        page.add(body);
        return page;
    }

    void setResetHandler(SkillResetMenu.Handler handler)
    {
        if (resetHandler != handler)
        {
            resetHandler = handler;
            display();
        }
    }

    private void addSkill(SkillIconManager icons, Skill skill)
    {
        JPanel row = new JPanel(new BorderLayout());
        row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        row.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 7));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 29));
        row.setPreferredSize(new Dimension(0, 29));
        JCheckBox toggle = new JCheckBox();
        toggle.setOpaque(false);
        toggle.setToolTipText("Toggle " + name(skill) + " on the chart");
        toggle.getAccessibleContext().setAccessibleName(name(skill));
        toggle.addActionListener(e ->
        {
            if (toggle.isSelected())
            {
                selected.add(skill);
            }
            else if (selected.size() > 1)
            {
                selected.remove(skill);
            }
            display();
        });
        row.add(toggle, BorderLayout.WEST);
        JLabel text = label(name(skill));
        if (skill != null)
        {
            text.setIcon(new ImageIcon(icons.getSkillImage(skill, true)));
        }
        text.setToolTipText(toggle.getToolTipText());
        text.addMouseListener(new java.awt.event.MouseAdapter()
        {
            @Override public void mouseClicked(java.awt.event.MouseEvent e)
            {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e))
                {
                    toggle.doClick(0);
                }
            }
        });
        row.add(text);
        JLabel xp = label("");
        toggle.setInheritsPopupMenu(true);
        text.setInheritsPopupMenu(true);
        xp.setInheritsPopupMenu(true);
        xp.setHorizontalAlignment(SwingConstants.RIGHT);
        row.add(xp, BorderLayout.EAST);
        amounts.put(skill, xp);
        toggles.put(skill, toggle);
        choices.add(row);
    }

    void select(Period p, Skill skill)
    {
        selected.clear();
        selected.add(skill);
        records.select(skill);
        tabs.setSelectedIndex(0);
        period.setSelectedIndex(p.ordinal());
    }

    void showRate()
    {
        metric.setSelectedIndex(RATE);
    }

    void showRecords()
    {
        tabs.setSelectedIndex(1);
    }

    void setSkillColors(boolean enabled)
    {
        if (colors != enabled)
        {
            colors = enabled;
            records.colors(enabled);
            display();
        }
    }

    void updateHistory(History.Snapshot data, boolean online, boolean pause)
    {
        boolean changed = this.online != online || this.pause != pause
            || (this.data != null && data != null && (this.data.pauseMinutes() != data.pauseMinutes()
                || !this.data.sameResets(data)));
        this.data = data;
        this.online = online;
        this.pause = pause;
        if (data == null)
        {
            revision++;
            current = previous = null;
            display();
        }
        else if (!chart.dragging() && (!custom || changed || current == null || tabs.getSelectedIndex() != 0))
        {
            refresh();
        }
    }

    private boolean lifetime()
    {
        return period.getSelectedIndex() == Period.ALL_TIME.ordinal();
    }

    private long window()
    {
        return lifetime() ? Math.max(1, data.now - data.firstSeen()) : Period.values()[period.getSelectedIndex()].millis;
    }

    private void reset()
    {
        custom = false;
        refresh();
    }

    private void zoom(double factor)
    {
        long limit = lifetime() ? window() : Period.MONTH.millis;
        long span = Math.min(limit, Math.max(1000, Math.round((end - start) * factor)));
        long center = (end + start) / 2;
        long to = custom ? Math.min(data.now, Math.max(data.now - limit + span, center + span / 2)) : end;
        selectRange(to - span, to);
    }

    private void selectRange(long from, long to)
    {
        custom = true;
        start = from;
        end = to;
        refresh();
    }

    private void refresh()
    {
        int generation = ++revision;
        if (data == null)
        {
            display();
            return;
        }
        if (tabs.getSelectedIndex() != 0)
        {
            records.update(data.archive(), data.now, tabs.getSelectedIndex() == 1);
            return;
        }
        if (!custom)
        {
            end = data.now;
            start = end - window();
        }
        long span = end - start;
        int bins = custom ? (int) Math.min(60, Math.max(1, span / 1000))
            : span >= Period.HALF_DAY.millis ? 3 * Period.values()[period.getSelectedIndex()].intervals
            : 2 * Period.values()[period.getSelectedIndex()].intervals;
        compare.setEnabled(!lifetime());
        query.request(start, end, bins, online, pause, lifetime(), result ->
        {
            if (revision != generation)
            {
                return;
            }
            if (!lifetime() && compare.isSelected() && result.start - span >= data.since)
            {
                query.request(result.start - span, result.start, bins, online, pause, false, old ->
                {
                    if (revision == generation)
                    {
                        current = result;
                        previous = old;
                        display();
                    }
                });
            }
            else
            {
                current = result;
                previous = null;
                display();
            }
        });
    }

    private void display()
    {
        boolean split = metric.getSelectedIndex() == DISTRIBUTION;
        ((CardLayout) body.getLayout()).show(body, split ? "distribution" : "chart");
        live.setEnabled(custom && data != null);
        shrink.setEnabled(!split && data != null && end - start > 1000);
        expand.setEnabled(!split && data != null && end - start < (lifetime() ? window() : Period.MONTH.millis));
        if (current == null)
        {
            return;
        }
        String pattern = current.end - current.start < 60000 ? "d MMM HH:mm:ss.SSS" : "d MMM yyyy HH:mm:ss";
        String dates = (custom ? "Selection    " : Period.values()[period.getSelectedIndex()].title() + "    ")
            + time(current.start, pattern) + " - " + time(current.end, pattern);
        boolean missing = !lifetime() && compare.isSelected() && current.start - (current.end - current.start) < data.since;
        if (split)
        {
            distribution.showData(dates + (missing ? "    Previous period unavailable" : ""), current, previous, colors);
            return;
        }

        List<Skill> order = new ArrayList<>(toggles.keySet());
        order.sort(Comparator.comparingInt((Skill s) -> s == null ? 0 : current.gained(s) > 0 ? 1 : 2)
            .thenComparing(Comparator.comparingLong((Skill s) -> current.gained(s)).reversed()));
        for (int i = 0; i < order.size(); i++)
        {
            Skill skill = order.get(i);
            JCheckBox toggle = toggles.get(skill);
            JComponent row = (JComponent) toggle.getParent();
            SkillResetMenu.bind(row, data, skill, lifetime() ? null : resetHandler);
            if (choices.getComponent(i) != row)
            {
                choices.setComponentZOrder(row, i);
            }
            toggle.setSelected(selected.contains(skill));
            JLabel amount = amounts.get(skill);
            amount.setText(RollingXpPanel.format(current.gained(skill)));
            amount.setForeground(toggle.isSelected() ? color(skill) : ColorScheme.LIGHT_GRAY_COLOR);
            row.setBackground(toggle.isSelected() ? new Color(0x343434) : ColorScheme.DARKER_GRAY_COLOR);
            row.setToolTipText(name(skill) + "   " + number(current.gained(skill)) + " XP   "
                + number(current.rate(skill)) + " XP/h" + (skill == null || lifetime() || resetHandler == null ? "" : ". Right-click to reset."));
            amount.setToolTipText(row.getToolTipText());
        }
        choices.revalidate();
        choices.repaint();

        boolean rates = metric.getSelectedIndex() == RATE;
        List<AnalysisChart.Line> series = new ArrayList<>();
        Skill focus = null;
        for (Skill s : selected)
        {
            focus = s;
            if (previous != null && data.resetAt(s) <= previous.start)
            {
                series.add(line(s, previous, rates, true));
            }
            series.add(line(s, current, rates, false));
        }
        range.setText(dates);
        summary.setForeground(color(focus));
        long reset = lifetime() ? Long.MIN_VALUE : data.resetAt(focus);
        summary.setText(name(focus) + "    " + stats(current, focus)
            + (reset > current.start ? "    Reset " + time(reset, "d MMM HH:mm:ss") : ""));
        boolean rebased = previous != null && reset > previous.start;
        detail.setText(rebased ? "Comparison needs two full periods since the reset."
            : missing ? "Not enough history for the previous period"
            : previous == null ? "Drag across the chart to measure a shorter span. Reset restores the full period."
            : "Previous    " + stats(previous, focus));
        detail.setToolTipText(previous == null || rebased ? null : time(previous.start, pattern) + " - " + time(previous.end, pattern));
        long interval = (current.end - current.start) / current.bins;
        String step = interval < 1000 || interval % 1000 == 0 ? duration(interval)
            : String.format(java.util.Locale.US, "%.2fs", interval / 1000.0);
        legend.setText((rates ? "XP/h over " + step + "    Dashed line = average    Dot = peak" : "XP gained since the start of the period")
            + (previous == null ? "" : "    Dotted line = previous"));
        chart.plot(current.start, current.end, rates, series,
            current.gained(null) == 0 ? "No XP in this period" : "No data for the selected skills");
    }

    private String stats(AnalysisQuery.Result result, Skill skill)
    {
        return number(result.gained(skill)) + " XP    " + number(result.rate(skill)) + " XP/h    "
            + duration(result.duration(skill)) + (!online ? " elapsed" : pause ? " active" : " online");
    }

    private Color color(Skill skill)
    {
        if (colors)
        {
            return SkillPalette.color(skill);
        }
        if (selected.size() > 1)
        {
            // Separate muted series by selection order, independent of the skill palette.
            int position = 0;
            for (Skill s : selected)
            {
                if (skill == s)
                {
                    return Color.getHSBColor(0.57f + position * 0.618034f, 0.26f, 0.88f);
                }
                position++;
            }
        }
        return metric.getSelectedIndex() == RATE ? XpChart.MINT : XpChart.GOLD;
    }

    private AnalysisChart.Line line(Skill skill, AnalysisQuery.Result result, boolean rates, boolean old)
    {
        long[] values = new long[result.bins];
        for (int i = 0; i < values.length; i++)
        {
            long right = result.start + (result.end - result.start) * (i + 1) / values.length;
            values[i] = !lifetime() && (right < data.since || right <= data.resetAt(skill)) ? -1
                : rates ? result.rate(skill, i) : result.cumulative(skill, i);
        }
        return new AnalysisChart.Line((old ? "Prev. " : "") + name(skill), color(skill), values,
            old, rates && !old ? result.rate(skill) : -1);
    }

    static String duration(long millis)
    {
        long seconds = millis / 1000;
        if (millis > 0 && seconds == 0)
        {
            return millis + "ms";
        }
        String text = (seconds >= 86400 ? seconds / 86400 + "d " : "")
            + (seconds / 3600 % 24 > 0 ? seconds / 3600 % 24 + "h " : "")
            + (seconds / 60 % 60 > 0 ? seconds / 60 % 60 + "m " : "");
        return seconds % 60 > 0 || text.isEmpty() ? text + seconds % 60 + "s" : text.trim();
    }

    static String name(Skill skill) { return skill == null ? "Total" : skill.getName(); }
    static String stamp(long time) { return time(time, "d MMM yyyy HH:mm:ss"); }

    static JPanel page()
    {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBackground(ColorScheme.DARK_GRAY_COLOR);
        panel.setBorder(BorderFactory.createEmptyBorder(12, 10, 10, 10));
        return panel;
    }

    static JScrollPane scroll(JComponent content)
    {
        JScrollPane pane = new JScrollPane(content, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pane.setBorder(null);
        pane.getVerticalScrollBar().setUnitIncrement(29);
        pane.getViewport().setBackground(ColorScheme.DARKER_GRAY_COLOR);
        return pane;
    }

    static void setup(JComboBox<?> combo, String label, int width)
    {
        combo.setFont(FontManager.getRunescapeFont());
        combo.setToolTipText(label);
        combo.getAccessibleContext().setAccessibleName(label);
        combo.setPreferredSize(new Dimension(width, 28));
    }

    static JButton button(String name, String help, Runnable action)
    {
        JButton button = new JButton(name);
        button.setFont(FontManager.getRunescapeFont());
        button.setToolTipText(help);
        button.addActionListener(e -> action.run());
        return button;
    }

    static JLabel label(String text)
    {
        JLabel label = new JLabel(text);
        label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
        label.setFont(FontManager.getRunescapeFont());
        return label;
    }

    static JLabel heading(String text)
    {
        JLabel label = label(text);
        label.setFont(FontManager.getRunescapeBoldFont());
        label.setForeground(ColorScheme.BRAND_ORANGE);
        return label;
    }
}
