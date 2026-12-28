package com.rollingxp;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.*;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class GoalTest
{
    private static final Skill SKILL = Skill.WOODCUTTING;

    private static int[] xp(int value)
    {
        int[] values = new int[Skill.values().length];
        values[SKILL.ordinal()] = value;
        return values;
    }

    private static History.Snapshot demo()
    {
        long monday = LocalDate.of(2026, 12, 21).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        History history = new History();
        history.sample(monday - 1000, xp(12_000));
        history.sample(monday, xp(4000));
        history.sample(monday + Period.DAY.millis, xp(1000));
        History.Snapshot data = history.snapshot(monday + Period.DAY.millis + 1000, 5, xp(50_000_000));
        data.profile = "profileA";
        return data;
    }

    @Test public void recurringGoalsUseLocalCalendarAndRoundUpRequiredRate()
    {
        History.Snapshot data = demo();
        Goal.Progress daily = new Goal(Goal.Kind.DAILY, 10_001, 90).progress(data, SKILL);
        assertEquals(1000, daily.current);
        assertEquals(9001, daily.remaining);
        assertEquals(6001, daily.requiredRate);
        Goal.Progress weekly = new Goal(Goal.Kind.WEEKLY, 4000, 120).progress(data, SKILL);
        assertEquals(5000, weekly.current);
        assertTrue(weekly.reached);
        assertEquals(0, weekly.remaining);
        assertEquals(0, weekly.requiredRate);
        assertEquals(1, weekly.fraction, 0);
    }

    @Test public void fixedTargetsAndInvalidSettings()
    {
        History.Snapshot data = demo();
        assertTrue(new Goal(Goal.Kind.MAX, 0, 0).progress(data, SKILL).reached);
        assertEquals(Experience.getXpForLevel(120), new Goal(Goal.Kind.LEVEL, 120, 0).progress(data, SKILL).target);
        assertEquals(0.5, new Goal(Goal.Kind.XP100, 0, 0).progress(data, SKILL).fraction, 0);
        assertEquals(1, new Goal(Goal.Kind.CUSTOM, 50_000_001, 0).progress(data, SKILL).remaining);
        assertSame(Goal.NEXT, Goal.decode("CUSTOM:200000001:0"));
        assertSame(Goal.NEXT, Goal.decode("LEVEL:127:0"));
        assertSame(Goal.NEXT, Goal.decode("DAILY:10000:0"));
        assertSame(Goal.NEXT, Goal.decode("bad"));
        History.Snapshot cap = new History().snapshot(0, 5, xp(Experience.MAX_SKILL_XP));
        assertTrue(Goal.NEXT.progress(cap, SKILL).reached);
    }

    @Test public void editSaveReloadAndSwitchAccount() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("profileA");
            AtomicInteger changes = new AtomicInteger();
            GoalPanel panel = new GoalPanel(config, new SkillIconManager(), changes::incrementAndGet);
            History.Snapshot data = demo();
            panel.updateHistory(data, Period.HOUR, false, false);
            panel.select(SKILL);
            List<JComboBox> boxes = find(panel, JComboBox.class);
            assertEquals(Skill.values().length, boxes.get(0).getItemCount());
            JComboBox<?> kind = boxes.get(1);
            JButton save = find(panel, JButton.class).stream().filter(b -> "Save goal".equals(b.getText())).findFirst().orElseThrow();
            kind.setSelectedItem(Goal.Kind.DAILY);
            List<JTextField> fields = find(panel, JTextField.class);
            fields.get(0).setText("10,001");
            fields.get(1).setText("0");
            save.doClick();
            assertEquals(0, changes.get());
            render(panel, "invalid", 205);
            fields.get(1).setText("90");
            panel.updateHistory(data, Period.HOUR, false, false);
            save.doClick();
            verify(config).setRSProfileConfiguration("rollingxp", "goalWOODCUTTING", "DAILY:10001:90");
            assertEquals(1, changes.get());
            assertEquals(6001, panel.progress(SKILL).requiredRate);
            assertNull(panel.progress(Skill.ATTACK));
            render(panel, "daily", 205);
            render(panel, "daily-wide", 222);
            when(config.getRSProfileConfiguration("rollingxp", "goalWOODCUTTING")).thenReturn("DAILY:10001:90");
            panel.updateHistory(null, Period.HOUR, true, true);
            assertNull(panel.progress(SKILL));
            panel.updateHistory(data, Period.HOUR, false, false);
            assertEquals(6001, panel.progress(SKILL).requiredRate);
            kind.setSelectedItem(Goal.Kind.XP20);
            save.doClick();
            render(panel, "reached", 205);
            assertTrue(panel.progress(SKILL).reached);
            kind.setSelectedItem(Goal.Kind.LEVEL);
            fields.get(0).setText("126");
            save.doClick();
            assertEquals(Experience.getXpForLevel(126), panel.progress(SKILL).target);
            render(panel, "virtual", 205);
            kind.setSelectedItem(Goal.Kind.WEEKLY);
            fields.get(0).setText("200000000");
            fields.get(1).setText("1");
            save.doClick();
            assertEquals(11_999_700_000L, panel.progress(SKILL).requiredRate);
            render(panel, "weekly", 205);
            kind.setSelectedItem(Goal.Kind.NEXT);
            save.doClick();
            verify(config).unsetRSProfileConfiguration("rollingxp", "goalWOODCUTTING");
            assertNull(panel.progress(SKILL));
            when(config.getRSProfileKey()).thenReturn("profileB");
            kind.setSelectedItem(Goal.Kind.XP100);
            save.doClick();
            assertEquals(5, changes.get());
            panel.updateHistory(data, Period.HOUR, false, false);
            assertFalse(save.isEnabled());
        });
    }

    private static <T> List<T> find(Container root, Class<T> type)
    {
        List<T> matches = new ArrayList<>();
        root.doLayout();
        for (Component child : root.getComponents())
        {
            if (type.isInstance(child))
            {
                matches.add(type.cast(child));
            }
            if (child instanceof Container)
            {
                matches.addAll(find((Container) child, type));
            }
        }
        return matches;
    }

    private static void render(GoalPanel panel, String name, int width)
    {
        int height = panel.getPreferredSize().height;
        panel.setSize(width, height);
        for (JLabel label : find(panel, JLabel.class))
        {
            if (label.isVisible() && label.getParent().isVisible() && label.getText() != null)
            {
                assertTrue(label.getText(), label.getPreferredSize().width <= label.getWidth());
            }
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        panel.printAll(g);
        g.dispose();
        try
        {
            File dir = new File("build/screens");
            dir.mkdirs();
            ImageIO.write(image, "png", new File(dir, "goal-" + name + ".png"));
        }
        catch (java.io.IOException e)
        {
            throw new AssertionError(e);
        }
    }
}
