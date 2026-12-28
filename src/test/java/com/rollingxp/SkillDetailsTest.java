package com.rollingxp;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import org.junit.Test;
import static org.junit.Assert.*;

public class SkillDetailsTest
{
    private static final Skill SKILL = Skill.WOODCUTTING;

    @Test
    public void capAndTrend()
    {
        int xp = Experience.getXpForLevel(99);
        assertEquals("Lvl 100", new SkillRow.Level(xp, true).target);
        assertEquals("200M XP", new SkillRow.Level(xp, false).target);
        assertEquals(0, new SkillRow.Level(Experience.MAX_SKILL_XP, true).remaining);
        assertFalse(new SkillRow.Level(-1, false).known);
        assertEquals("", SkillRow.trendText(Double.NaN));
        assertEquals("-23%", SkillRow.trendText(-23.3));
        assertEquals(">999%", SkillRow.trendText(1001));
        assertEquals("-", SkillRow.estimate(9, 0));
        assertEquals("Done", SkillRow.estimate(0, 0));
        assertNotNull(SkillPalette.color(null));
        assertEquals(SkillPalette.color(SKILL, true), SkillPalette.color(null, true));
    }

    @Test
    public void pinIsIndependentAndActionsNeedConsistentDrops() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History history = new History();
            int[] xp = new int[Skill.values().length];
            xp[SKILL.ordinal()] = 12_345_678;
            int[] deltas = new int[xp.length];
            AtomicInteger pin = new AtomicInteger();
            AtomicInteger edit = new AtomicInteger();
            AtomicInteger open = new AtomicInteger();
            SkillRow row = new SkillRow(SKILL, new SkillIconManager().getSkillImage(SKILL));
            row.onPin(pin::incrementAndGet);
            row.addActionListener(e -> open.incrementAndGet());
            SkillDetails details = new SkillDetails(SKILL, edit::incrementAndGet);
            Period period = Period.FIVE_MINUTES;
            for (int i = 0; i <= 60; i++)
            {
                deltas[SKILL.ordinal()] = i <= 30 ? 100 : 150;
                history.sample(10_000L * i, deltas);
            }
            History.Snapshot data = history.snapshot(600_000, 5, xp);
            Goal.Progress goal = new Goal(Goal.Kind.XP200, 0, 0).progress(data, SKILL);
            row.update(data, period, SKILL, true, true, true, true, true, false, goal);
            details.update(data, period, true, true, false, goal);
            assertTrue(row.getToolTipText().contains("+50%"));
            assertTrue(hasLabel(details, "XP/action"));
            assertTrue(hasLabel(details, "Actions to goal"));
            assertTrue(hasLabel(details, "150.0"));
            JPanel list = new JPanel();
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            list.add(row);
            list.add(details);
            render(list, "skill-details", 205);
            render(list, "skill-wide", 242);
            JButton toggle = (JButton) row.getComponent(0);
            assertEquals("Unpin Woodcutting", toggle.getName());
            assertSame(toggle, SwingUtilities.getDeepestComponentAt(row, row.getWidth() - 12, 12));
            assertSame(row, SwingUtilities.getDeepestComponentAt(row, row.getWidth() - 12, 35));
            toggle.doClick();
            assertEquals(1, pin.get());
            assertEquals(0, open.get());
            row.doClick();
            assertEquals(1, open.get());
            for (Component child : details.getComponents())
            {
                if (child instanceof JButton && "Edit goal".equals(((JButton) child).getText()))
                {
                    ((JButton) child).doClick();
                }
            }
            assertEquals(1, edit.get());
            deltas[SKILL.ordinal()] = 50_000;
            history.sample(601_000, deltas);
            data = history.snapshot(601_000, 5, xp);
            row.setCompact(false);
            row.setShowTrends(false);
            row.update(data, period, SKILL, true, true, false, true, false, true, null);
            details.update(data, period, true, true, true, null);
            assertFalse(hasLabel(details, "XP/action"));
            assertFalse(hasLabel(details, "Actions to goal"));
            assertFalse(row.getToolTipText().contains("vs previous"));
            render(list, "skill-muted", 205);
        });
    }

    private static boolean hasLabel(Container root, String text)
    {
        for (Component child : root.getComponents())
        {
            if (child.isVisible() && ((child instanceof JLabel && text.equals(((JLabel) child).getText()))
                || (child instanceof Container && hasLabel((Container) child, text))))
            {
                return true;
            }
        }
        return false;
    }

    private static void layout(Container root)
    {
        root.doLayout();
        for (Component child : root.getComponents())
        {
            if (child instanceof Container)
            {
                layout((Container) child);
            }
        }
    }

    private static void render(JComponent list, String name, int width)
    {
        list.invalidate();
        list.setSize(width, list.getPreferredSize().height);
        layout(list);
        BufferedImage image = new BufferedImage(width, list.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        list.printAll(g);
        g.dispose();
        File dir = new File("build/screens");
        dir.mkdirs();
        try
        {
            ImageIO.write(image, "png", new File(dir, name + ".png"));
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }
}
