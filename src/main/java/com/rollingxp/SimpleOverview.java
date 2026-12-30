package com.rollingxp;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import static com.rollingxp.RollingXpPanel.button;
import static com.rollingxp.RollingXpPanel.line;
import static com.rollingxp.RollingXpPanel.stack;

/** Total and the skills trained in the selected window. */
final class SimpleOverview extends JPanel
{
    private final JPanel periods = stack();
    private final Map<Period, PeriodRow> rows = new EnumMap<>(Period.class);
    private final JButton period = new JButton()
    {
        @Override protected void paintComponent(Graphics g)
        {
            super.paintComponent(g);
            RollingXpPanel.chevron(g, getWidth() - 15, getHeight() / 2, !periods.isVisible());
        }
    };
    private final Graph graph = new Graph();
    private static final int ROW_HEIGHT = 40;
    private static final int HEADER_HEIGHT = 26;
    private static final int GRAPH_HEIGHT = 116;
    private static final int FOOTER_HEIGHT = 36;
    private static final int UNDO_HEIGHT = 24;
    private final Contributor[] top = new Contributor[Skill.values().length];
    private final JPanel skills = stack();
    private final JScrollPane scroll = new JScrollPane(skills, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
        JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    private int visibleRows;
    private Period shownPeriod;
    private RollingXpConfig.SkillOrder shownOrder;
    private final SkillResetMenu.Handler reset;
    private final JButton undo = button("Undo reset", "Restore the full rolling periods for this skill");
    private Skill recent;
    private String profile;

    SimpleOverview(Icon icon, Map<Skill, Icon> icons, Consumer<Period> select, Consumer<Skill> analyze,
        Runnable details, Runnable refresh, SkillResetMenu.Handler reset)
    {
        this.reset = reset;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setOpaque(false);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel title = new JLabel("Total XP", icon, SwingConstants.LEFT);
        title.setIconTextGap(6);
        title.setFont(FontManager.getRunescapeBoldFont());
        title.setForeground(Color.WHITE);
        header.add(title);
        period.setName("All periods");
        period.setFont(FontManager.getRunescapeFont());
        period.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        period.setBorder(BorderFactory.createEmptyBorder(0, 9, 0, 22));
        period.setToolTipText("Show rolling periods and All time");
        period.addActionListener(e ->
        {
            periods.setVisible(!periods.isVisible());
            refresh.run();
        });
        header.add(period, BorderLayout.EAST);
        line(this, header, HEADER_HEIGHT);

        periods.setVisible(false);
        PeriodRow columns = new PeriodRow(null);
        columns.sizeFor(false, false);
        columns.setToolTipText("Close periods");
        columns.getAccessibleContext().setAccessibleName("Close periods");
        columns.addActionListener(e -> period.doClick(0));
        periods.add(columns);
        for (Period p : Period.values())
        {
            PeriodRow row = new PeriodRow(p);
            row.setName("Select " + p.label);
            row.sizeFor(false, false);
            row.addActionListener(e ->
            {
                closePeriods();
                select.accept(p);
                period.requestFocusInWindow();
            });
            rows.put(p, row);
            periods.add(row);
        }
        add(periods);
        graph.addActionListener(e -> analyze.accept(null));
        line(this, graph, GRAPH_HEIGHT);
        scroll.setBorder(null);
        scroll.setAlignmentX(LEFT_ALIGNMENT);
        scroll.getViewport().setBackground(ColorScheme.DARK_GRAY_COLOR);
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_HEIGHT);
        scroll.getAccessibleContext().setAccessibleName("Trained skills");
        add(scroll);
        for (int i = 0; i < top.length; i++)
        {
            Contributor row = new Contributor(icons);
            row.setName("Top skill " + (i + 1));
            row.addActionListener(e -> analyze.accept(row.skill));
            top[i] = row;
            line(skills, row, ROW_HEIGHT);
            row.setPreferredSize(new Dimension(0, ROW_HEIGHT));
        }
        undo.setVisible(false);
        undo.addActionListener(e ->
        {
            if (recent != null)
            {
                reset.change(profile, recent, true);
            }
        });
        line(this, undo, UNDO_HEIGHT);
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.setBorder(BorderFactory.createEmptyBorder(9, 0, 0, 0));
        JButton more = button("Details", "Show all skills, periods, goals, timers and records");
        more.addActionListener(e -> details.run());
        footer.add(more);
        line(this, footer, FOOTER_HEIGHT);
    }

    void closePeriods()
    {
        periods.setVisible(false);
    }

    void fitList(int height)
    {
        // When the period table is open, let RuneLite scroll the whole panel with one scrollbar.
        int available = height - HEADER_HEIGHT - GRAPH_HEIGHT - FOOTER_HEIGHT - (undo.isVisible() ? UNDO_HEIGHT : 0);
        int rows = periods.isVisible() || height <= 0 ? visibleRows
            : Math.min(visibleRows, Math.max(1, available / ROW_HEIGHT));
        int pixels = rows * ROW_HEIGHT;
        if (!scroll.isPreferredSizeSet() || scroll.getPreferredSize().height != pixels)
        {
            scroll.setPreferredSize(new Dimension(200, pixels));
            scroll.setMinimumSize(new Dimension(0, pixels));
            scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, pixels));
            revalidate();
        }
        scroll.setWheelScrollingEnabled(rows < visibleRows);
        scroll.setVisible(rows > 0);
    }

    void update(History.Snapshot data, Period selected, boolean online, boolean idle, RollingXpConfig prefs, boolean editable)
    {
        boolean colors = prefs.colors();
        period.setText(selected == Period.HOUR ? "Last hour" : selected.title());
        if (periods.isVisible())
        {
            rows.values().forEach(row -> row.update(data, selected, null, online, idle));
        }
        graph.update(data, selected, online, idle, colors);
        Skill[] sorted = Skill.values();
        RollingXpConfig.SkillOrder order = prefs.skillOrder();
        Arrays.sort(sorted, Comparator.comparing((Skill s) -> data.gained(selected, s) == 0)
            .thenComparing(data.skillOrder(selected, order)));
        int limit = prefs.simpleSkills().count;
        visibleRows = 0;
        for (int i = 0; i < top.length; i++)
        {
            if (i >= limit || data.gained(selected, sorted[i]) == 0)
            {
                top[i].setVisible(false);
                continue;
            }
            visibleRows++;
            top[i].update(data, selected, sorted[i], online, idle, colors, editable);
            SkillResetMenu.bind(top[i], data, sorted[i], !editable || selected == Period.ALL_TIME ? null : reset);
        }
        if (shownPeriod != selected || shownOrder != order || !java.util.Objects.equals(profile, data.profile()))
        {
            scroll.getVerticalScrollBar().setValue(0);
        }
        shownPeriod = selected;
        shownOrder = order;
        // A reset may remove a skill from the list immediately.
        profile = data.profile();
        recent = null;
        long latest = data.now - 15_000;
        for (Skill skill : sorted)
        {
            if (data.resetAt(skill) > latest)
            {
                recent = skill;
                latest = data.resetAt(skill);
            }
        }
        undo.setVisible(editable && recent != null && profile != null);
        if (recent != null)
        {
            undo.setText("Undo " + recent.getName() + " reset");
        }
        revalidate();
        repaint();
    }

    private abstract static class Control extends JButton
    {
        Control()
        {
            setBorderPainted(false);
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        void surface(Graphics g, int y, int height)
        {
            g.setColor(getModel().isRollover() ? new Color(0x323232) : ColorScheme.DARKER_GRAY_COLOR);
            g.fillRect(0, y, getWidth(), height);
            if (hasFocus())
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawRect(0, y, getWidth() - 1, height - 1);
            }
        }

        void right(Graphics g, String text, int y)
        {
            g.drawString(text, getWidth() - 10 - g.getFontMetrics().stringWidth(text), y);
        }
    }

    private static final class Contributor extends Control
    {
        private final Map<Skill, Icon> icons;
        private Skill skill;
        private long xp;
        private String gainText;
        private String rateText;
        private boolean active;
        private double share;
        private Color accent;

        Contributor(Map<Skill, Icon> icons)
        {
            this.icons = icons;
            addFocusListener(new FocusAdapter()
            {
                @Override public void focusGained(FocusEvent e)
                {
                    scrollRectToVisible(new java.awt.Rectangle(0, 0, getWidth(), getHeight()));
                }
            });
        }

        void update(History.Snapshot data, Period period, Skill skill, boolean online, boolean idle, boolean colors, boolean editable)
        {
            this.skill = skill;
            xp = data.gained(period, skill);
            setVisible(true);
            active = data.running(skill);
            share = (double) xp / data.gained(period, null);
            accent = SkillPalette.color(skill, !colors);
            String summary = skill.getName() + "   " + AnalysisChart.number(xp) + " XP   " + SkillRow.percent(share);
            boolean timed = data.duration(period, skill, online, idle) > 0;
            long hourly = data.rate(period, skill, online, idle);
            gainText = "+" + SkillRow.compact(xp) + " XP";
            rateText = (timed ? SkillRow.compact(hourly) : "-") + " XP/h";
            String rate = timed ? AnalysisChart.number(hourly) + " XP/h" : "Waiting for timer";
            String state = !editable ? "Paused" : active ? "Active" : idle ? "Paused" : "Inactive";
            setToolTipText("<html>" + summary + "<br>" + rate + "   " + state
                + (data.resetIn(period, skill) ? "<br>Since reset at " + AnalysisChart.time(data.resetAt(skill), "d MMM HH:mm:ss") : "")
                + (period == Period.ALL_TIME ? "<br>Click for all recorded XP" : editable ? "<br>Click for chart, right-click to reset" : "<br>Click for chart") + "</html>");
            getAccessibleContext().setAccessibleName(summary + ", " + rate + ", " + state + ", open chart");
        }

        @Override protected void paintComponent(Graphics g)
        {
            if (xp <= 0) { return; }
            surface(g, 0, getHeight() - 1);
            Icon icon = icons.get(skill);
            icon.paintIcon(this, g, 17 - icon.getIconWidth() / 2, 19 - icon.getIconHeight() / 2);
            g.setFont(FontManager.getRunescapeFont());
            g.setColor(active ? Color.WHITE : ColorScheme.LIGHT_GRAY_COLOR);
            g.drawString(skill.getName(), 34, 19);
            right(g, gainText, 16);
            // Reserve the same space for rates on every row so shares stay comparable.
            int length = Math.max(1, getWidth() - 34 - 10 - 84);
            g.setColor(new Color(0x3c3c3c));
            g.fillRect(34, 26, length, 2);
            g.setColor(accent);
            g.fillRect(34, 26, Math.max(1, (int) Math.round(length * share)), 2);
            if (!active)
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            }
            right(g, rateText, 32);
        }
    }

    private static final class Graph extends Control
    {
        private long[] values = new long[0];
        private long peak;
        private long xp;
        private String rate;
        private Color accent;
        private boolean paused;
        private boolean missingTimers;
        private History.Timeline timeline;
        private int cursor = -1;

        Graph()
        {
            setName("Total chart");
            MouseAdapter inspect = new MouseAdapter()
            {
                @Override public void mouseMoved(MouseEvent event)
                {
                    cursor = intervalAt(event);
                    repaint();
                }

                @Override public void mouseExited(MouseEvent event)
                {
                    cursor = -1;
                    repaint();
                }
            };
            addMouseListener(inspect);
            addMouseMotionListener(inspect);
        }

        void update(History.Snapshot data, Period period, boolean online, boolean idle, boolean colors)
        {
            timeline = data.timeline(period);
            xp = data.gained(period, null);
            accent = SkillPalette.color(null, !colors);
            paused = idle && !data.running(null) && xp > 0;
            missingTimers = online && data.missingTimers(period);
            long time = data.duration(period, null, online, idle);
            long hourly = data.rate(period, null, online, idle);
            rate = time > 0 ? SkillRow.compact(hourly) + " XP/h" : "";
            String stats = AnalysisChart.number(xp) + " XP" + (time > 0
                ? "   " + AnalysisChart.number(hourly) + " XP/h over " + RollingXpPanel.duration(time) : "");
            setToolTipText("<html>" + stats + "<br>Open analysis</html>");
            getAccessibleContext().setAccessibleName(stats + (paused ? ", paused" : "") + ", open analysis");
            if (values.length != period.intervals)
            {
                values = new long[period.intervals];
                cursor = -1;
            }
            peak = 0;
            for (int i = 0; i < values.length; i++)
            {
                long end = timeline.boundary(i + 1);
                values[i] = period != Period.ALL_TIME && end < data.since ? -1 : timeline.rate(null, i, online, idle);
                peak = Math.max(peak, values[i]);
            }
        }

        private int intervalAt(MouseEvent event)
        {
            if (event.getY() < 45 || values.length == 0 || peak == 0)
            {
                return -1;
            }
            return Math.max(0, Math.min(values.length - 1, Math.round((event.getX() - 10f)
                * (values.length - 1) / Math.max(1, getWidth() - 20))));
        }

        @Override public String getToolTipText(MouseEvent event)
        {
            int i = intervalAt(event);
            if (i < 0) { return getToolTipText(); }
            long start = timeline.boundary(i);
            long step = timeline.boundary(i + 1) - start;
            String fmt = step < 60000 ? "HH:mm:ss" : step >= Period.HOUR.millis ? "d MMM HH:mm" : "HH:mm";
            return "<html>" + AnalysisChart.time(start, fmt) + " - " + AnalysisChart.time(start + step, fmt)
                + "<br>" + (values[i] < 0 ? "No timing data" : AnalysisChart.number(values[i]) + " XP/h")
                + "<br>Open analysis</html>";
        }

        @Override protected void paintComponent(Graphics graphics)
        {
            if (timeline == null) { return; }
            Graphics2D g = (Graphics2D) graphics.create();
            try
            {
                surface(g, 7, getHeight() - 14);
                g.setFont(FontManager.getRunescapeBoldFont());
                g.setColor(Color.WHITE);
                g.drawString("+" + SkillRow.compact(xp) + " XP", 10, 30);
                g.setColor(accent);
                right(g, rate, 30);
                g.setFont(FontManager.getRunescapeFont());
                if (peak == 0)
                {
                    String text = xp == 0 ? "No XP in this period"
                        : missingTimers ? "Older timer data unavailable" : "Waiting for timer";
                    g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                    g.drawString(text, (getWidth() - g.getFontMetrics().stringWidth(text)) / 2, 73);
                    return;
                }
                drawRate(g);
                if (paused)
                {
                    g.setColor(XpChart.GOLD);
                    right(g, "Paused", 51);
                }
            }
            finally
            {
                g.dispose();
            }
        }

        private void drawRate(Graphics2D g)
        {
            int bottom = getHeight() - 18;
            int top = paused ? 60 : 46;
            g.setColor(new Color(0x383838));
            g.drawLine(10, bottom, getWidth() - 10, bottom);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            // Each run ends at the next missing interval. Never interpolate across a logout.
            for (int i = 0; i < values.length; i++)
            {
                if (values[i] < 0) { continue; }
                int first = i;
                int left = x(i);
                Path2D line = new Path2D.Double();
                line.moveTo(left, y(i, top, bottom));
                while (i + 1 < values.length && values[i + 1] >= 0)
                {
                    i++;
                    line.lineTo(x(i), y(i, top, bottom));
                }
                int right = x(i);
                int y = y(i, top, bottom);
                if (i == first)
                {
                    // Give an isolated sample a visible height without joining it to other sessions.
                    g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 90));
                    g.drawLine(right, bottom, right, y);
                }
                g.setColor(accent);
                g.draw(line);
                if (i == first || i == values.length - 1)
                {
                    g.fillOval(right - 3, y - 3, 6, 6);
                }
                line.lineTo(right, bottom);
                line.lineTo(left, bottom);
                line.closePath();
                g.setPaint(new GradientPaint(0, top, new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 80),
                    0, bottom, new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0)));
                g.fill(line);
            }
            if (cursor >= 0)
            {
                int x = x(cursor);
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.setStroke(new BasicStroke(1f));
                g.drawLine(x, top - 4, x, bottom);
                if (values[cursor] >= 0)
                {
                    g.setColor(Color.WHITE);
                    g.fillOval(x - 3, y(cursor, top, bottom) - 3, 6, 6);
                }
            }
        }

        private int y(int i, int top, int bottom)
        {
            return (int) Math.round(bottom - (bottom - top) * (double) values[i] / peak);
        }

        private int x(int i)
        {
            return 10 + (getWidth() - 20) * i / (values.length - 1);
        }
    }
}
