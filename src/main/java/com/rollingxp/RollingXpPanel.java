package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.text.NumberFormat;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import javax.swing.JFrame;
import javax.swing.WindowConstants;
import net.runelite.client.util.ImageUtil;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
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
    private static final String GROUP = RollingXpConfig.GROUP;
    private final JLabel status = label("", ColorScheme.LIGHT_GRAY_COLOR);
    private final JPanel content = new JPanel();
    private final SimpleOverview simple;
    private boolean detailed;
    private final JButton detail;
    private final JLabel empty = label("No XP in this period.", ColorScheme.LIGHT_GRAY_COLOR);
    private final Map<Period, PeriodRow> rows = new EnumMap<>(Period.class);
    private final Map<Skill, SkillRow> skills = new EnumMap<>(Skill.class);
    private static final NumberFormat NUMBERS = NumberFormat.getIntegerInstance(Locale.US);
    private final XpChart chart = new XpChart();
    private final JButton gains = new JButton();
    private final JButton rates = new JButton();
    private final JButton settings = new JButton("Timers");
    private final Map<Skill, SkillDetails> details = new EnumMap<>(Skill.class);
    private final Map<Skill, JPanel> groups = new EnumMap<>(Skill.class);
    private final Set<Skill> pinned = EnumSet.noneOf(Skill.class);
    private final Set<Skill> expanded = EnumSet.noneOf(Skill.class);
    private final SkillIconManager icons;
    private final ConfigManager config;
    private final RollingXpConfig prefs;
    private final GoalPanel goals;
    private final JButton goalButton = button("Goals", "Set a level, XP, daily or weekly target");
    private final JButton split = button("Split", "Show the distribution of all XP by skill");
    private final JButton overviewToggle;
    private final JButton range;
    private final PeriodRow columns = new PeriodRow(null);
    private final JPanel periods = stack();
    private final JPanel overview = stack();
    private final JPanel live = stack();
    private final JPanel skillsBody = stack();
    private AnalysisQuery query;
    private AnalysisPanel analysis;
    private JFrame frame;
    private boolean distribution;
    private boolean loading;
    private boolean skipScroll;
    private boolean showRates = true;
    private final JPanel breakdown = new JPanel();
    private Period selected = Period.HOUR;
    private History.Snapshot snapshot;
    private SkillResetMenu.Handler resetHandler;
    private String warning;
    private String pauseReason;
    private boolean profileLoaded;
    private final SkillResetMenu.Handler resetAction = this::changeReset;

    RollingXpPanel(SkillIconManager icons, ConfigManager config)
    {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));
        this.icons = icons;
        this.config = config;
        RollingXpConfig registered = config.getConfig(RollingXpConfig.class);
        prefs = registered == null ? new RollingXpConfig() {} : registered;
        detailed = prefs.detailed();
        selected = prefs.period();
        JPanel top = new JPanel(new BorderLayout(3, 0));
        top.setOpaque(false);
        JButton title = overviewToggle = section("Tools", "overview", overview);
        title.setForeground(Color.WHITE);
        top.add(title);
        JPanel tools = new JPanel(new GridLayout(1, 3, 3, 0));
        tools.setOpaque(false);
        JButton analyze = button("Analyze", "Open a resizable chart and compare skills");
        JButton records = button("Records", "Open personal records and long-term history");
        analyze.addActionListener(e -> openAnalysis(false, focus()));
        records.addActionListener(e -> openAnalysis(true, focus()));
        JButton back = button("Simple", "Return to Total XP and the compact skill list");
        back.addActionListener(e -> changeView(false));
        tools.add(back);
        tools.add(analyze);
        tools.add(records);
        tools.setPreferredSize(new Dimension(157, 25));
        top.add(tools, BorderLayout.EAST);
        top.setBorder(BorderFactory.createEmptyBorder(0, 0, 5, 0));
        line(content, top, 30);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);
        content.setAlignmentX(LEFT_ALIGNMENT);
        line(this, status, 19);
        status.setName("Tracking status");
        add(content);
        status.setFont(FontManager.getRunescapeSmallFont());
        content.add(overview);

        Map<Skill, Icon> images = new EnumMap<>(Skill.class);
        for (Skill s : Skill.values())
        {
            images.put(s, new ImageIcon(icons.getSkillImage(s, true)));
        }
        chart.setIcons(images);
        Icon totalIcon = new ImageIcon(ImageUtil.resizeImage(ImageUtil.loadImageResource(getClass(), "icon.png"), 16, 16));
        simple = new SimpleOverview(totalIcon, images, p ->
        {
            selected = p;
            showChart();
        }, s -> openAnalysis(false, s), () -> changeView(true), this::refresh, this::changeReset);
        add(simple);
        getScrollPane().getViewport().addChangeListener(e -> fitSkillList());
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
                setIcon(s == null ? totalIcon : images.get(s));
                setFont(i < 0 && name(s).length() > 9 ? FontManager.getRunescapeSmallFont() : FontManager.getRunescapeFont());
                setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));
                return this;
            }
        });
        skill.setMaximumRowCount(8);
        skill.setToolTipText("Compare total XP or one skill across all periods.");
        skill.getAccessibleContext().setAccessibleName("Skill");
        skill.addActionListener(e ->
        {
            if (loading)
            {
                return;
            }
            Skill focus = focus();
            if (pauseReason == null && profile() != null && profile().equals(config.getRSProfileKey()))
            {
                config.setRSProfileConfiguration(GROUP, "lastSkill", focus == null ? "TOTAL" : focus.name());
            }
            if (!skipScroll)
            {
                showChart();
            }
        });
        JPanel selectors = new JPanel(new BorderLayout(3, 0));
        selectors.setOpaque(false);
        selectors.add(skill);
        JPanel actions = new JPanel(new GridLayout(1, 2, 2, 0));
        actions.setOpaque(false);
        actions.add(goalButton);
        settings.setName("Timers");
        settings.setToolTipText("Adjust XP/h and automatic pause. See the plugin cog for display options.");
        style(settings);
        actions.add(settings);
        actions.setPreferredSize(new Dimension(88, 24));
        selectors.add(actions, BorderLayout.EAST);
        line(overview, selectors, 27);
        JPanel options = stack();
        options.setVisible(false);
        overview.add(options);
        goals = new GoalPanel(config, icons, this::refresh);
        goals.setVisible(false);
        goalButton.addActionListener(e ->
        {
            if (goals.isVisible())
            {
                goals.setVisible(false);
                goalButton.setText("Goals");
            }
            else
            {
                editGoal(focus());
            }
        });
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
            if (loading) { return; }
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
        overview.add(goals);
        timer.setFont(FontManager.getRunescapeSmallFont());
        JPanel chartTitle = new JPanel(new BorderLayout(0, 0));
        chartTitle.setOpaque(false);
        range = section("Graph", "graph", live);
        chartTitle.add(range);
        chartTitle.add(timer, BorderLayout.EAST);
        line(content, chartTitle, 30);
        JPanel metrics = new JPanel(new GridLayout(1, 2, 1, 0));
        metrics.setOpaque(false);
        for (JButton metric : new JButton[]{gains, rates})
        {
            metric.setName(metric == rates ? "XP/h" : "XP gained");
            metric.setToolTipText(metric == rates ? "Chart XP/h for each interval" : "Chart cumulative XP gained");
            style(metric);
            metric.addActionListener(e ->
            {
                distribution = false;
                showRates = metric == rates;
                refresh();
            });
            metrics.add(metric);
        }
        JPanel metricBar = new JPanel(new BorderLayout(1, 0));
        metricBar.setOpaque(false);
        metricBar.add(metrics);
        split.setPreferredSize(new Dimension(35, 25));
        split.addActionListener(e ->
        {
            distribution = true;
            refresh();
        });
        metricBar.add(split, BorderLayout.EAST);
        line(live, metricBar, 26);
        chart.setAlignmentX(LEFT_ALIGNMENT);
        live.add(chart);
        content.add(live);
        columns.sizeFor(prefs.compact(), prefs.trends());
        columns.setToolTipText("Show or hide rolling periods and All time");
        columns.getAccessibleContext().setAccessibleName("Time periods");
        columns.addActionListener(e -> toggle("periods", periods, columns));
        restoreSection("periods", periods, columns);
        content.add(columns);
        for (Period p : Period.values())
        {
            PeriodRow row = new PeriodRow(p);
            row.sizeFor(prefs.compact(), prefs.trends());
            row.addActionListener(e ->
            {
                selected = p;
                if (!live.isVisible())
                {
                    toggle("graph", live, range);
                }
                showChart();
            });
            rows.put(p, row);
            periods.add(row);
        }
        content.add(periods);
        detail = section("Skills", "skills", skillsBody);
        line(content, detail, 31);
        line(skillsBody, empty, 24);
        breakdown.setLayout(new BoxLayout(breakdown, BoxLayout.Y_AXIS));
        breakdown.setOpaque(false);
        breakdown.setAlignmentX(LEFT_ALIGNMENT);
        skillsBody.add(breakdown);
        content.add(skillsBody);
        for (Skill s : Skill.values())
        {
            SkillRow row = new SkillRow(s, icons.getSkillImage(s));
            row.onPin(() -> pin(s));
            row.addActionListener(e ->
            {
                if (!expanded.remove(s))
                {
                    expanded.add(s);
                }
                skipScroll = true;
                skill.setSelectedItem(s.getName());
                skipScroll = false;
                refresh();
                if (expanded.contains(s))
                {
                    reveal(groups.get(s));
                }
            });
            skills.put(s, row);
            JPanel group = stack();
            groups.put(s, group);
            group.add(row);
            breakdown.add(group);
        }
        updateHistory(null, null);
    }

    private void changeView(boolean full)
    {
        detailed = full;
        config.setConfiguration(GROUP, "detailed", full);
        simple.closePeriods();
        showChart();
    }

    private Skill focus()
    {
        return choices.get(skill.getSelectedItem());
    }

    private void pin(Skill s)
    {
        if (pauseReason != null || profile() == null || !profile().equals(config.getRSProfileKey()))
        {
            return;
        }
        if (!pinned.remove(s))
        {
            pinned.add(s);
        }
        config.setRSProfileConfiguration(GROUP, "pinned", pinned.stream().map(Skill::name)
            .collect(java.util.stream.Collectors.joining(",")));
        refresh();
    }

    private void editGoal(Skill selectedSkill)
    {
        if (pauseReason != null)
        {
            return;
        }
        if (!overview.isVisible())
        {
            overview.setVisible(true);
            overviewToggle.setSelected(false);
            config.setConfiguration(GROUP, "hideoverview", false);
        }
        goals.select(selectedSkill);
        goals.setVisible(true);
        goalButton.setText("Done");
        reveal(goals);
    }

    private static void reveal(JComponent row)
    {
        SwingUtilities.invokeLater(() -> row.scrollRectToVisible(new java.awt.Rectangle(0, 0, row.getWidth(), row.getHeight())));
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
        updateHistory(data, message, null);
    }

    void updateHistory(History.Snapshot data, String message, String pauseReason)
    {
        boolean changed = data == null || snapshot == null || !Objects.equals(profile(), data.profile());
        if (changed)
        {
            closeAnalysis();
            simple.closePeriods();
            pinned.clear();
            expanded.clear();
            goals.setVisible(false);
            goalButton.setText("Goals");
            selected = prefs.period();
            profileLoaded = false;
        }
        boolean available = !profileLoaded && data != null && data.profile() != null && data.profile().equals(config.getRSProfileKey());
        if (changed || available)
        {
            loading = true;
            String selectedName = "Total";
            if (available)
            {
                profileLoaded = true;
                String saved = config.getRSProfileConfiguration(GROUP, "pinned");
                String previous = config.getRSProfileConfiguration(GROUP, "lastSkill");
                for (Skill s : Skill.values())
                {
                    if (saved != null && Arrays.asList(saved.split(",")).contains(s.name()))
                    {
                        pinned.add(s);
                    }
                    if (prefs.rememberSkill() && s.name().equals(previous))
                    {
                        selectedName = s.getName();
                    }
                }
            }
            skill.setSelectedItem(selectedName);
            loading = false;
        }
        this.pauseReason = pauseReason;
        goalButton.setEnabled(pauseReason == null);
        goals.setReadOnly(pauseReason != null);
        if (pauseReason != null)
        {
            goals.setVisible(false);
            goalButton.setText("Goals");
        }
        snapshot = data;
        warning = message;
        settings.setVisible(data != null);
        status.setVisible(data == null || message != null || pauseReason != null);
        if (data == null)
        {
            goals.updateHistory(null, selected, online.isSelected(), pause.isSelected());
        }
        refresh();
    }

    private void fitSkillList()
    {
        int height = getScrollPane().getViewport().getExtentSize().height;
        simple.fitList(height - getInsets().top - getInsets().bottom - (status.isVisible() ? 19 : 0));
    }

    private void updateStatus()
    {
        String text = snapshot == null ? "Log in to track XP." : "Tracking for " + duration(snapshot.now - snapshot.since);
        String tip = null;
        if (pauseReason != null)
        {
            boolean offline = "Offline".equals(pauseReason);
            if (!offline)
            {
                text = "Paused \u00b7 " + pauseReason;
            }
            if (snapshot != null)
            {
                if (offline)
                {
                    text = "Offline \u00b7 Last seen " + AnalysisChart.time(snapshot.now, "HH:mm");
                }
                tip = "Last seen " + AnalysisChart.time(snapshot.now, "d MMM yyyy HH:mm:ss");
            }
        }
        status.setText(warning == null ? text : warning);
        status.setForeground(warning == null ? ColorScheme.LIGHT_GRAY_COLOR : Color.YELLOW);
        status.setToolTipText(warning == null ? tip
            : "<html>" + (pauseReason == null ? "" : text + "<br>")
                + "Check the RuneLite client log and access to .runelite/plugin-data/better-xp-tracker.<br>"
                + "Back up the affected file before restoring it, then restart the plugin.</html>");
    }

    private void refresh()
    {
        content.setVisible(snapshot != null && detailed);
        simple.setVisible(snapshot != null && !detailed);
        updateStatus();
        if (snapshot == null)
        {
            return;
        }
        boolean playing = online.isSelected();
        boolean idle = playing && pause.isSelected();
        pause.setEnabled(playing);
        minutes.setEnabled(idle);
        if (analysis != null)
        {
            analysis.setResetHandler(pauseReason == null ? resetAction : null);
            analysis.setSkillColors(prefs.colors());
            analysis.updateHistory(snapshot, playing, idle);
        }
        if (!detailed)
        {
            simple.update(snapshot, selected, playing, idle, prefs, pauseReason == null);
            fitSkillList();
            return;
        }
        Skill focus = focus();
        boolean paused = idle && !snapshot.running(focus);
        range.setText(selected.title());
        double change = snapshot.trend(selected, focus, playing, idle);
        String delta = prefs.trends() && Double.isFinite(change) && !paused
            ? SkillRow.trendText(change) + "   " : "";
        timer.setText(pauseReason != null ? delta + duration(snapshot.duration(selected, focus, playing, idle))
            : delta + (!playing ? "Real time" : !idle ? "Logged in"
            : paused ? "Paused" : "Active " + duration(snapshot.duration(selected, focus, true, true))));
        timer.setToolTipText(pauseReason != null ? "Time counted for XP/h at the last update."
            : paused ? "Timer resumes on the next XP gain."
            : "XP/h change vs previous period and time counted. Change the basis under Timers.");
        timer.setForeground(paused ? XpChart.GOLD : ColorScheme.LIGHT_GRAY_COLOR);
        goals.updateHistory(snapshot, selected, playing, idle);
        chart.setFrozen(pauseReason != null);
        chart.setOptions(distribution, prefs.comparison(), prefs.colors(), prefs.animations());
        chart.showData(snapshot, selected, focus, playing, idle, showRates);
        boolean compact = prefs.compact();
        boolean trends = prefs.trends();
        columns.sizeFor(compact, trends);
        columns.setToolTipText("Show or hide periods. " + status.getText() + ". Hover a row for exact values.");
        for (Period p : Period.values())
        {
            PeriodRow row = rows.get(p);
            row.sizeFor(compact, trends);
            row.update(snapshot, selected, focus, playing, idle);
        }
        long hourly = snapshot.rate(selected, focus, playing, idle);
        String rate = snapshot.duration(selected, focus, playing, idle) == 0 ? "-" : metricText(hourly);
        metric(gains, metricText(snapshot.gained(selected, focus)) + " XP", !distribution && !showRates, XpChart.GOLD);
        metric(rates, rate + " XP/h", !distribution && showRates, SkillPalette.color(focus, !prefs.colors()));
        metric(split, "Split", distribution, XpChart.GOLD);
        detail.setText("Skills  /  " + selected.title());
        Skill[] sorted = skills.keySet().toArray(new Skill[0]);
        Arrays.sort(sorted, Comparator.comparing((Skill s) -> !pinned.contains(s))
            .thenComparing(snapshot.skillOrder(selected, prefs.skillOrder())));
        int count = 0;
        for (Skill s : sorted)
        {
            SkillRow row = skills.get(s);
            JPanel group = groups.get(s);
            Goal.Progress goal = goals.progress(s);
            boolean visible = pinned.contains(s) || s == focus || goal != null || snapshot.resetIn(selected, s)
                || snapshot.gained(selected, s) > 0 && (!idle || prefs.showPaused() || snapshot.running(s));
            group.setVisible(visible);
            if (!visible)
            {
                continue;
            }
            if (breakdown.getComponent(count) != group)
            {
                breakdown.setComponentZOrder(group, count);
            }
            count++;
            boolean open = expanded.contains(s);
            row.setPinEnabled(pauseReason == null);
            row.setCompact(compact);
            row.setShowTrends(trends);
            row.setVirtualLevels(prefs.virtual());
            row.update(snapshot, selected, focus, playing, idle, pinned.contains(s), open, prefs.bars(), !prefs.colors(), goal);
            SkillResetMenu.bind(row, snapshot, s, pauseReason != null || selected == Period.ALL_TIME ? null : resetAction);
            if (open)
            {
                SkillDetails extra = details.computeIfAbsent(s, k ->
                {
                    SkillDetails view = new SkillDetails(k, () -> editGoal(k));
                    group.add(view);
                    return view;
                });
                extra.setVisible(true);
                extra.setFrozen(pauseReason != null);
                extra.setAnimations(prefs.animations());
                extra.setVirtualLevels(prefs.virtual());
                extra.update(snapshot, selected, playing, idle, !prefs.colors(), goal);
            }
            else if (details.containsKey(s))
            {
                details.get(s).setVisible(false);
            }
        }
        empty.setVisible(count == 0);
        revalidate();
        repaint();
    }

    void reloadPreferences(String key)
    {
        if (key.startsWith("hide"))
        {
            return;
        }
        loading = true;
        online.setSelected(prefs.online());
        pause.setSelected(prefs.pause());
        pauseMinutes = Math.max(1, Math.min(60, prefs.minutes()));
        minutes.setValue(pauseMinutes);
        if ("detailed".equals(key))
        {
            detailed = prefs.detailed();
            simple.closePeriods();
        }
        if ("period".equals(key))
        {
            selected = prefs.period();
        }
        loading = false;
        refresh();
    }

    String profile()
    {
        return snapshot == null ? null : snapshot.profile();
    }

    void setResetHandler(SkillResetMenu.Handler handler)
    {
        resetHandler = handler;
    }

    private void changeReset(String profile, Skill skill, boolean undo)
    {
        if (pauseReason == null && resetHandler != null && profile.equals(profile()) && profile.equals(config.getRSProfileKey()))
        {
            resetHandler.change(profile, skill, undo);
        }
    }

    void setQuery(AnalysisQuery query)
    {
        this.query = query;
    }

    private void openAnalysis(boolean records, Skill target)
    {
        if (snapshot == null || query == null)
        {
            return;
        }
        JFrame window = prepareAnalysis(records, target);
        window.setVisible(true);
        if ((window.getExtendedState() & JFrame.ICONIFIED) != 0)
        {
            window.setExtendedState(window.getExtendedState() & ~JFrame.ICONIFIED);
        }
        window.toFront();
    }

    JFrame prepareAnalysis(boolean records, Skill target)
    {
        if (frame == null)
        {
            frame = new JFrame("Better XP Tracker");
            frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            frame.setMinimumSize(new Dimension(780, 530));
            frame.setIconImage(ImageUtil.loadImageResource(getClass(), "icon.png"));
            analysis = new AnalysisPanel(icons, query);
            analysis.setResetHandler(pauseReason == null ? resetAction : null);
            frame.setContentPane(analysis);
            frame.pack();
            frame.setLocationRelativeTo(this);
            frame.addWindowListener(new WindowAdapter()
            {
                @Override public void windowClosed(WindowEvent e)
                {
                    if (frame == e.getWindow())
                    {
                        frame = null;
                        analysis = null;
                    }
                }
            });
        }
        analysis.setSkillColors(prefs.colors());
        if (!detailed && !records)
        {
            analysis.showRate();
        }
        analysis.select(selected, target);
        analysis.updateHistory(snapshot, online.isSelected(), online.isSelected() && pause.isSelected());
        if (records)
        {
            analysis.showRecords();
        }
        return frame;
    }

    void closeAnalysis()
    {
        if (frame != null)
        {
            frame.dispose();
            frame = null;
            analysis = null;
        }
    }

    private static String metricText(long n)
    {
        if (n < 100_000)
        {
            return format(n);
        }
        return SkillRow.compact(n);
    }

    private static void metric(JButton button, String text, boolean selected, Color color)
    {
        button.setText(text);
        button.setFont(FontManager.getRunescapeBoldFont());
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

    static String duration(long millis)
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

    static void line(JPanel parent, JComponent child, int height)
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

    static JPanel stack()
    {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(LEFT_ALIGNMENT);
        return panel;
    }

    private static void style(JButton button)
    {
        button.setFont(FontManager.getRunescapeFont());
        button.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 1));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    static JButton button(String name, String tip)
    {
        JButton button = new JButton(name);
        style(button);
        button.setName(name);
        button.setToolTipText(tip);
        return button;
    }

    static void chevron(Graphics g, int x, int y, boolean closed)
    {
        g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
        for (int i = 0; i < 2; i++)
        {
            if (closed)
            {
                g.drawLine(x + 1 + i, y - 3, x + 4 + i, y);
                g.drawLine(x + 4 + i, y, x + 1 + i, y + 3);
            }
            else
            {
                g.drawLine(x, y - 2 + i, x + 3, y + 1 + i);
                g.drawLine(x + 3, y + 1 + i, x + 6, y - 2 + i);
            }
        }
    }

    private JButton section(String name, String key, JPanel body)
    {
        JButton toggle = new JButton(name)
        {
            @Override
            protected void paintComponent(Graphics g)
            {
                super.paintComponent(g);
                chevron(g, 2, getHeight() / 2, isSelected());
            }
        };
        style(toggle);
        toggle.setName(name);
        toggle.setHorizontalAlignment(SwingConstants.LEFT);
        toggle.setBorder(BorderFactory.createEmptyBorder(0, 15, 0, 0));
        toggle.setContentAreaFilled(false);
        toggle.setForeground(ColorScheme.BRAND_ORANGE);
        toggle.setFont(FontManager.getRunescapeBoldFont());
        toggle.setToolTipText("Show or hide " + key);
        toggle.addActionListener(e -> toggle(key, body, toggle));
        restoreSection(key, body, toggle);
        return toggle;
    }

    private void restoreSection(String key, JPanel body, JButton button)
    {
        boolean hidden = Boolean.parseBoolean(config.getConfiguration(GROUP, "hide" + key));
        body.setVisible(!hidden);
        button.setSelected(hidden);
    }

    private void toggle(String key, JPanel body, JButton button)
    {
        boolean hide = body.isVisible();
        body.setVisible(!hide);
        button.setSelected(hide);
        config.setConfiguration(GROUP, "hide" + key, hide);
        refresh();
    }
}
