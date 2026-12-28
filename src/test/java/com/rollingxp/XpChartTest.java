package com.rollingxp;

import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import org.junit.Test;
import static org.junit.Assert.*;

public class XpChartTest
{
    private static History.Snapshot demo()
    {
        History h = new History();
        for (int t = 0; t <= 7200; t += 10)
        {
            if (t > 4800 && t < 5400)
            {
                continue;
            }
            int[] gains = new int[Skill.values().length];
            gains[Skill.CONSTRUCTION.ordinal()] = 145 + (int) (50 * Math.sin(t / 172.0) + 35 * Math.sin(t / 65.0));
            gains[Skill.WOODCUTTING.ordinal()] = 70;
            gains[Skill.SLAYER.ordinal()] = 31;
            gains[Skill.RUNECRAFT.ordinal()] = 17;
            gains[Skill.MAGIC.ordinal()] = 9;
            h.sample(t * 1000L, gains);
        }
        return h.snapshot(7200_000, 5);
    }

    @Test
    public void shareRowsIncludeAllXp()
    {
        History.Snapshot data = demo();
        XpChartDistribution chart = new XpChartDistribution(data, Period.HOUR);
        assertEquals(4, chart.rows(false));
        assertEquals(5, chart.rows(true));
        assertEquals(chart.amount(3, true) + chart.amount(4, true), chart.amount(3, false));
        assertEquals(data.gained(Period.HOUR, Skill.CONSTRUCTION), chart.amount(0, false));
        assertEquals(-1, chart.hit(100, 103, false));
    }

    private static void render(XpChart chart, String name, int width)
    {
        int height = chart.getPreferredSize().height;
        chart.setSize(width, height);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        chart.printAll(g);
        g.dispose();
        File dir = new File("build/screens");
        dir.mkdirs();
        try
        {
            ImageIO.write(image, "png", new File(dir, "chart-" + name + ".png"));
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }

    @Test
    public void inspectGapsComparisonAndShares() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            XpChart chart = new XpChart();
            Map<Skill, Icon> icons = new EnumMap<>(Skill.class);
            SkillIconManager manager = new SkillIconManager();
            for (Skill s : Skill.values())
            {
                icons.put(s, new ImageIcon(manager.getSkillImage(s, true)));
            }
            chart.setIcons(icons);
            History.Snapshot data = demo();
            chart.showData(data, Period.HOUR, null, true, true, true);
            render(chart, "rate", 222);
            chart.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0)).actionPerformed(null);
            assertTrue(chart.getAccessibleContext().getAccessibleDescription().contains("XP/h"));
            assertFalse(chart.getAccessibleContext().getAccessibleDescription().contains("Previous"));
            chart.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)).actionPerformed(null);
            assertEquals(chart.getToolTipText(), chart.getAccessibleContext().getAccessibleDescription());
            chart.setOptions(false, true, true, false);
            chart.showData(data, Period.HOUR, null, true, true, true);
            render(chart, "compare", 205);
            MouseEvent move = new MouseEvent(chart, MouseEvent.MOUSE_MOVED, 0, 0, 102, 45, 0, false);
            chart.dispatchEvent(move);
            assertTrue(chart.getToolTipText(move).contains("No data"));
            assertTrue(chart.getToolTipText(move).contains("Previous"));
            render(chart, "cursor", 205);
            chart.doClick(0);
            chart.showData(data, Period.HOUR, Skill.CONSTRUCTION, true, true, false);
            render(chart, "curve", 205);
            chart.dispatchEvent(move);
            assertTrue(chart.getToolTipText(move).contains("No data"));
            chart.showData(data, Period.HOUR, Skill.CONSTRUCTION, false, false, false);
            assertFalse(chart.getToolTipText(move).contains("No data"));
            chart.setOptions(true, false, true, false);
            chart.showData(data, Period.HOUR, null, true, true, false);
            render(chart, "shares", 205);
            chart.doClick(0);
            render(chart, "compact", 205);
            chart.dispatchEvent(move);
            assertTrue(chart.getToolTipText(move).contains("Slayer"));
            chart.showData(new History().snapshot(0, 5), Period.HOUR, null, true, true, false);
            render(chart, "empty", 205);
        });
    }
}
