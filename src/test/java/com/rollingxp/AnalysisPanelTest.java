package com.rollingxp;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import org.junit.Test;
import static org.junit.Assert.*;

public class AnalysisPanelTest
{
    private static final long NOW = Instant.parse("2026-12-28T15:00:00Z").toEpochMilli();

    private static History demo()
    {
        History h = new History();
        int[] gains = new int[Skill.values().length];
        gains[Skill.FISHING.ordinal()] = 12345;
        h.sample(NOW - 90 * Period.DAY.millis, gains);
        h.sample(NOW - 90 * Period.DAY.millis + 10_000, new int[Skill.values().length]);
        for (int t = 0; t <= 7200; t += 10)
        {
            gains = new int[Skill.values().length];
            int wave = (int) (50 * Math.sin(t / 172.0) + 35 * Math.sin(t / 65.0));
            gains[Skill.STRENGTH.ordinal()] = t < 5400 ? 145 + wave : 203 + wave;
            gains[Skill.HITPOINTS.ordinal()] = gains[Skill.STRENGTH.ordinal()] / 3;
            gains[Skill.SLAYER.ordinal()] = t % 60 == 0 ? 193 : 0;
            gains[Skill.MAGIC.ordinal()] = t < 4200 ? 35 : 0;
            gains[Skill.WOODCUTTING.ordinal()] = t == 4000 ? 195 : 0;
            h.sample(NOW - (7200 - t) * 1000L, gains);
        }
        return h;
    }

    private static void layout(Container c)
    {
        c.doLayout();
        for (Component child : c.getComponents())
        {
            if (child instanceof Container)
            {
                layout((Container) child);
            }
        }
    }

    private static <T> T find(Container c, Class<T> type, Predicate<T> match)
    {
        for (Component child : c.getComponents())
        {
            if (type.isInstance(child) && match.test(type.cast(child)))
            {
                return type.cast(child);
            }
            if (child instanceof Container)
            {
                T result = find((Container) child, type, match);
                if (result != null)
                {
                    return result;
                }
            }
        }
        return null;
    }

    private static void render(AnalysisPanel panel, String file, int width, int height)
    {
        panel.setSize(width, height);
        layout(panel);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        panel.printAll(g);
        g.dispose();
        File dir = new File("build/screens");
        dir.mkdirs();
        try
        {
            ImageIO.write(image, "png", new File(dir, "analysis-" + file + ".png"));
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }

    private static void mouse(AnalysisChart chart, int id, int x)
    {
        chart.dispatchEvent(new MouseEvent(chart, id, 0, 0, x, 61, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void missingHistoryAndLateResponse() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History h = new History();
            h.sample(NOW - 10000, new int[Skill.values().length]);
            List<Runnable> replies = new ArrayList<>();
            AnalysisPanel panel = new AnalysisPanel(new SkillIconManager(), (a, b, n, online, pause, lifetime, done) ->
                replies.add(() -> done.accept(h.query(a, b, n, online, pause, lifetime))));
            panel.updateHistory(h.snapshot(NOW, 5), true, true);
            panel.select(Period.WEEK, null);
            find(panel, JCheckBox.class, c -> "Compare previous".equals(c.getText())).doClick(0);
            int requests = replies.size();
            replies.get(requests - 1).run();
            replies.get(0).run();
            assertEquals(requests, replies.size());
            assertNotNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Last 7 days")));
            assertNotNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Not enough history")));
            render(panel, "empty", 750, 490);
            panel.select(Period.HOUR, Skill.MAGIC);
            Runnable staleSkill = replies.get(replies.size() - 1);
            panel.select(Period.FIVE_MINUTES, Skill.DEFENCE);
            replies.get(replies.size() - 1).run();
            staleSkill.run();
            assertNotNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Defence ")));
            panel.select(Period.HALF_DAY, Skill.PRAYER);
            panel.showRecords();
            replies.get(replies.size() - 1).run();
            assertEquals(1, find(panel, JTabbedPane.class, c -> true).getSelectedIndex());
            assertNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Last 12 hours")));
            panel.select(Period.THREE_DAYS, Skill.FISHING);
            panel.updateHistory(null, true, true);
            replies.get(replies.size() - 1).run();
            assertNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Last 3 days")));
        });
    }

    @Test
    public void resetAndUndoRefreshZoomWithoutChangingSkillSelection() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History h = demo();
            List<AnalysisQuery.Result> calls = new ArrayList<>();
            AnalysisPanel panel = new AnalysisPanel(new SkillIconManager(), (a, b, n, online, pause, lifetime, done) ->
            {
                AnalysisQuery.Result result = h.query(a, b, n, online, pause, lifetime);
                calls.add(result);
                done.accept(result);
            });
            Runnable refresh = () ->
            {
                History.Snapshot s = h.snapshot(NOW, 5);
                s.profile = "test";
                panel.updateHistory(s, true, true);
            };
            panel.setResetHandler((profile, skill, undo) ->
            {
                h.reset(skill, NOW, undo);
                refresh.run();
            });
            panel.select(Period.HOUR, Skill.STRENGTH);
            refresh.run();
            find(panel, JButton.class, b -> "Zoom in".equals(b.getText())).doClick(0);
            JLabel name = find(panel, JLabel.class, l -> "Strength".equals(l.getText()));
            JCheckBox toggle = find(panel, JCheckBox.class, c -> "Strength".equals(c.getAccessibleContext().getAccessibleName()));
            assertNull(find(panel, JLabel.class, l -> "Total".equals(l.getText())).getComponentPopupMenu());
            AnalysisQuery.Result before = calls.get(calls.size() - 1);
            assertTrue(before.gained(Skill.STRENGTH) > 0);
            ((JMenuItem) name.getComponentPopupMenu().getComponent(0)).doClick(0);
            AnalysisQuery.Result after = calls.get(calls.size() - 1);
            assertEquals(before.start, after.start);
            assertEquals(before.end, after.end);
            assertEquals(0, after.gained(Skill.STRENGTH));
            assertEquals(before.gained(Skill.STRENGTH), after.fullXp(Skill.STRENGTH));
            assertTrue(toggle.isSelected());
            ((JMenuItem) toggle.getComponentPopupMenu().getComponent(1)).doClick(0);
            assertEquals(before.gained(Skill.STRENGTH), calls.get(calls.size() - 1).gained(Skill.STRENGTH));
        });
    }

    @Test
    public void allTimeAndMonthIncludeOnlyTheirOwnHistory() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History h = demo();
            h.prune(NOW);
            List<AnalysisQuery.Result> calls = new ArrayList<>();
            AnalysisPanel panel = new AnalysisPanel(new SkillIconManager(), (a, b, n, online, pause, lifetime, done) ->
            {
                AnalysisQuery.Result result = h.query(a, b, n, online, pause, lifetime);
                calls.add(result);
                done.accept(result);
            });
            panel.updateHistory(h.snapshot(NOW, 5), true, true);
            panel.select(Period.MONTH, Skill.FISHING);
            assertEquals(0, calls.get(calls.size() - 1).gained(Skill.FISHING));
            JCheckBox compare = find(panel, JCheckBox.class, c -> "Compare previous".equals(c.getText()));
            compare.doClick(0);
            panel.select(Period.ALL_TIME, Skill.FISHING);
            assertFalse(compare.isEnabled());
            assertEquals(12345, calls.get(calls.size() - 1).gained(Skill.FISHING));
            assertEquals(10_000, calls.get(calls.size() - 1).duration(Skill.FISHING));
            render(panel, "lifetime", 900, 600);
            find(panel, JButton.class, b -> "Zoom in".equals(b.getText())).doClick(0);
            assertEquals(45 * Period.DAY.millis, NOW - calls.get(calls.size() - 1).start);
            find(panel, JButton.class, b -> "Reset".equals(b.getText())).doClick(0);
            assertEquals(12345, calls.get(calls.size() - 1).gained(Skill.FISHING));
            panel.select(Period.MONTH, Skill.STRENGTH);
            assertTrue(compare.isEnabled());
            render(panel, "month", 900, 600);
        });
    }

    @Test
    public void analysisAndArchive() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History history = demo();
            List<AnalysisQuery.Result> calls = new ArrayList<>();
            AnalysisPanel panel = new AnalysisPanel(new SkillIconManager(), (a, b, n, online, pause, lifetime, done) ->
            {
                AnalysisQuery.Result result = history.query(a, b, n, online, pause, lifetime);
                calls.add(result);
                done.accept(result);
            });
            panel.select(Period.HOUR, Skill.STRENGTH);
            panel.updateHistory(history.snapshot(NOW, 5), true, true);
            render(panel, "rate", 900, 600);
            JCheckBox compare = find(panel, JCheckBox.class, c -> "Compare previous".equals(c.getText()));
            compare.doClick(0);
            assertEquals(NOW - 2 * Period.HOUR.millis, calls.get(calls.size() - 1).start);
            JCheckBox hp = find(panel, JCheckBox.class, c -> "Hitpoints".equals(c.getAccessibleContext().getAccessibleName()));
            hp.doClick(0);
            AnalysisChart chart = find(panel, AnalysisChart.class, c -> true);
            mouse(chart, MouseEvent.MOUSE_MOVED, 413);
            render(panel, "compare", 900, 600);
            panel.setSkillColors(false);
            render(panel, "muted", 900, 600);
            panel.setSkillColors(true);
            mouse(chart, MouseEvent.MOUSE_PRESSED, 380);
            mouse(chart, MouseEvent.MOUSE_DRAGGED, 100);
            render(panel, "drag", 900, 600);
            mouse(chart, MouseEvent.MOUSE_RELEASED, 100);
            AnalysisQuery.Result selected = calls.get(calls.size() - 2);
            assertTrue(selected.start > NOW - Period.HOUR.millis);
            assertTrue(selected.end < NOW);
            assertNotNull(find(panel, JLabel.class, l -> l.getText() != null
                && l.getText().contains(AnalysisChart.number(selected.gained(Skill.HITPOINTS)) + " XP ")));
            int count = calls.size();
            panel.updateHistory(history.snapshot(NOW + 1000, 5), true, true);
            assertEquals(count, calls.size());
            panel.updateHistory(history.snapshot(NOW + 1000, 10), true, true);
            assertEquals(count + 2, calls.size());
            assertTrue(hp.isSelected());
            find(panel, JButton.class, b -> "Zoom in".equals(b.getText())).doClick(0);
            AnalysisQuery.Result zoomed = calls.get(calls.size() - 2);
            assertTrue(zoomed.end - zoomed.start < selected.end - selected.start);
            find(panel, JButton.class, b -> "Zoom out".equals(b.getText())).doClick(0);
            JComboBox<?> metric = find(panel, JComboBox.class, c -> "XP/h".equals(c.getSelectedItem()));
            metric.setSelectedIndex(1);
            render(panel, "cumulative", 750, 490);
            find(panel, JButton.class, b -> "Reset".equals(b.getText())).doClick(0);
            metric.setSelectedIndex(2);
            render(panel, "distribution", 900, 600);
            metric.setSelectedIndex(1);
            panel.select(Period.FIVE_MINUTES, Skill.STRENGTH);
            render(panel, "zoom", 900, 600);
            int right = chart.getWidth() - 18;
            mouse(chart, MouseEvent.MOUSE_PRESSED, right - 8);
            mouse(chart, MouseEvent.MOUSE_RELEASED, right);
            mouse(chart, MouseEvent.MOUSE_PRESSED, right - 132);
            mouse(chart, MouseEvent.MOUSE_DRAGGED, right - 16);
            render(panel, "milliseconds", 900, 600);
            mouse(chart, MouseEvent.MOUSE_RELEASED, right - 16);
            AnalysisQuery.Result tiny = calls.get(calls.size() - 2);
            assertTrue(tiny.end > tiny.start && tiny.end - tiny.start < 1000);
            assertNotEquals(AnalysisChart.time(tiny.start, "HH:mm:ss.SSS"), AnalysisChart.time(tiny.end, "HH:mm:ss.SSS"));
            panel.showRecords();
            find(panel, JButton.class, b -> "Best 1 hour".equals(b.getName())).doClick(0);
            render(panel, "records", 900, 600);
            assertNotNull(find(panel, JLabel.class, l -> l.getText() != null && l.getText().startsWith("Best 1 hour")));
            find(panel, JButton.class, b -> "Best 7 days".equals(b.getName())).doClick(0);
            Archive.Record weekly = history.snapshot(NOW, 5).archive().best(Skill.STRENGTH, Period.WEEK);
            assertNotNull(find(panel, JLabel.class, l -> (AnalysisPanel.stamp(weekly.start) + " - "
                + AnalysisPanel.stamp(weekly.end)).equals(l.getText())));
            render(panel, "weekly", 750, 490);
            find(panel, JTabbedPane.class, c -> true).setSelectedIndex(2);
            find(panel, JComboBox.class, c -> "Month".equals(c.getSelectedItem())).setSelectedIndex(4);
            render(panel, "history", 900, 600);
            assertNotNull(find(panel, JLabel.class, l -> "12,345 XP".equals(l.getText())));
        });
    }
}
