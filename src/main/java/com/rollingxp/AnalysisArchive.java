package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.ColorScheme;
import static com.rollingxp.AnalysisChart.number;
import static com.rollingxp.AnalysisChart.time;
import static com.rollingxp.AnalysisPanel.button;
import static com.rollingxp.AnalysisPanel.duration;
import static com.rollingxp.AnalysisPanel.heading;
import static com.rollingxp.AnalysisPanel.label;
import static com.rollingxp.AnalysisPanel.name;
import static com.rollingxp.AnalysisPanel.stamp;

final class AnalysisArchive
{
    private static final Period[] BESTS = {
        Period.FIVE_MINUTES, Period.HALF_HOUR, Period.HOUR, Period.DAY, Period.WEEK, null
    };
    private final JPanel bests = AnalysisPanel.page();
    private final JPanel history = AnalysisPanel.page();
    private final JComboBox<String> skill = new JComboBox<>();
    private final Skill[] sorted = Skill.values();
    private final AnalysisChart curve = new AnalysisChart(null);
    private final JLabel title = heading("");
    private final JLabel dates = label("");
    private final JButton[] rows = new JButton[BESTS.length];
    private final AnalysisDistribution breakdown;
    private final JComboBox<String> unit = new JComboBox<>(new String[]{"Day", "Week", "Month", "Year", "All time"});
    private final JButton back = button("Earlier", "Show the preceding period", () -> move(-1));
    private final JButton forward = button("Later", "Show the following period", () -> move(1));
    private final JButton latest = button("Latest", "Show the current period", () -> move(0));
    private int offset;
    private int active;
    private Archive.Snapshot archive;
    private long now;
    private boolean colors = true;
    private boolean showingBests;

    AnalysisArchive(SkillIconManager icons)
    {
        breakdown = new AnalysisDistribution(icons);
        Arrays.sort(sorted, Comparator.comparing(Skill::getName));
        skill.addItem("Total");
        for (Skill s : sorted)
        {
            skill.addItem(s.getName());
        }
        AnalysisPanel.setup(skill, "Personal records by skill", 150);
        skill.addActionListener(e -> drawBests());
        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        header.add(skill);
        header.add(label("Choose a record to see the XP gained during that period."));
        bests.add(header, BorderLayout.NORTH);
        JPanel list = new JPanel(new GridLayout(BESTS.length + 1, 1, 0, 5));
        list.add(heading("Personal records"));
        for (int i = 0; i < rows.length; i++)
        {
            int index = i;
            rows[i] = button("", "Show cumulative XP for this record", () ->
            {
                active = index;
                drawBests();
            });
            rows[i].setName(recordName(i));
            list.add(rows[i]);
        }
        list.setPreferredSize(new Dimension(214, 245));
        JPanel left = new JPanel(new BorderLayout());
        left.add(list, BorderLayout.NORTH);
        bests.add(left, BorderLayout.WEST);
        JPanel graph = new JPanel(new BorderLayout(0, 8));
        JPanel info = new JPanel(new GridLayout(2, 1, 0, 5));
        info.add(title);
        info.add(dates);
        graph.add(info, BorderLayout.NORTH);
        graph.add(curve);
        bests.add(graph);

        AnalysisPanel.setup(unit, "Calendar period in local time", 105);
        unit.setSelectedIndex(2);
        unit.addActionListener(e -> move(0));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        controls.add(unit);
        controls.add(back);
        controls.add(forward);
        controls.add(latest);
        history.add(controls, BorderLayout.NORTH);
        history.add(breakdown);
        history.add(label("Local calendar periods. XP is saved in 15-minute intervals. Weeks start on Monday."),
            BorderLayout.SOUTH);
    }

    JPanel bests() { return bests; }
    JPanel history() { return history; }

    void select(Skill s)
    {
        skill.setSelectedItem(name(s));
    }

    void colors(boolean enabled)
    {
        colors = enabled;
        update(archive, now, showingBests);
    }

    void update(Archive.Snapshot data, long end, boolean best)
    {
        archive = data;
        now = end;
        showingBests = best;
        if (best)
        {
            drawBests();
        }
        else
        {
            drawHistory();
        }
    }

    private static String recordName(int i)
    {
        return BESTS[i] == null ? "Longest session" : "Best " + BESTS[i].label;
    }

    private void drawBests()
    {
        if (archive == null)
        {
            return;
        }
        Skill focus = skill.getSelectedIndex() == 0 ? null : sorted[skill.getSelectedIndex() - 1];
        Archive.Record chosen = null;
        for (int i = 0; i < rows.length; i++)
        {
            Archive.Record record = BESTS[i] == null ? archive.longest(focus) : archive.best(focus, BESTS[i]);
            String value = record == null ? "-" : BESTS[i] == null ? duration(record.end - record.start) :
                number(record.xp) + " XP";
            rows[i].setEnabled(record != null);
            rows[i].setText(recordName(i) + "     " + value);
            rows[i].setForeground(i == active ? XpChart.GOLD : Color.WHITE);
            if (i == active)
            {
                chosen = record;
            }
        }
        if (chosen == null)
        {
            title.setText(recordName(active) + "   " + name(focus));
            dates.setText("No record yet");
            curve.plot(0, 0, false, List.of(), "No record for this skill yet");
            return;
        }
        title.setText(recordName(active) + "    " + name(focus) + "    " + number(chosen.xp) + " XP");
        dates.setText(stamp(chosen.start) + " - " + stamp(chosen.end));
        long[] points = new long[chosen.size()];
        for (int i = 0; i < points.length; i++)
        {
            points[i] = chosen.cumulative(i);
        }
        Color color = colors ? SkillPalette.color(focus) : XpChart.GOLD;
        curve.plot(chosen.start, chosen.end, false,
            List.of(new AnalysisChart.Line(name(focus), color, points, false, -1)), "No XP gained in this session");
    }

    private void move(int delta)
    {
        offset = delta == 0 ? 0 : Math.min(0, offset + delta);
        drawHistory();
    }

    private long boundary(int n)
    {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        switch (unit.getSelectedIndex())
        {
            case 0: date = date.plusDays(n); break;
            case 1: date = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(n); break;
            case 2: date = date.withDayOfMonth(1).plusMonths(n); break;
            default: date = date.withDayOfYear(1).plusYears(n);
        }
        return date.atStartOfDay(zone).toInstant().toEpochMilli();
    }

    private void drawHistory()
    {
        if (archive == null)
        {
            return;
        }
        boolean all = unit.getSelectedIndex() == 4;
        long first = Math.min(now, archive.firstSeen());
        long start = all ? Long.MIN_VALUE : boundary(offset);
        long end = all ? now + 1 : boundary(offset + 1);
        back.setEnabled(!all && first < start);
        forward.setEnabled(offset < 0);
        latest.setEnabled(offset < 0);
        String label = all ? "All time    Since " + time(first, "d MMM yyyy")
            : time(start, "d MMM yyyy") + (unit.getSelectedIndex() == 0 ? "" : " - " + time(end - 1, "d MMM yyyy"));
        breakdown.showData(label, s -> archive.gained(s, start, end), null, colors);
    }
}
