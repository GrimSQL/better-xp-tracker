package com.rollingxp;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import net.runelite.api.Skill;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class PanelTest
{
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

    private static <T> List<T> find(Container root, Class<T> type)
    {
        List<T> result = new ArrayList<>();
        for (Component child : root.getComponents())
        {
            if (type.isInstance(child))
            {
                result.add(type.cast(child));
            }
            if (child instanceof Container)
            {
                result.addAll(find((Container) child, type));
            }
        }
        return result;
    }

    private static void render(JComponent component, String name, int width, int height)
    {
        component.setSize(width, height);
        layout(component);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        component.printAll(g);
        g.dispose();
        try
        {
            File dir = new File("build/screens");
            dir.mkdirs();
            ImageIO.write(image, "png", new File(dir, name + ".png"));
        }
        catch (Exception e)
        {
            throw new AssertionError(e);
        }
    }

    private static History demo()
    {
        History h = new History();
        for (int hours : new int[]{102, 58, 31, 16, 8, 4})
        {
            for (int t = 0; t <= 3600; t += 10)
            {
                int[] gains = new int[Skill.values().length];
                gains[Skill.FISHING.ordinal()] = 137 + hours;
                h.sample((t - hours * 3600L) * 1000, gains);
            }
        }
        for (int t = 0; t <= 7200; t += 10)
        {
            int[] gains = new int[Skill.values().length];
            gains[Skill.STRENGTH.ordinal()] = t < 5400 ? 145 : t < 6350 ? 210 : t < 6900 ? 193 : 247;
            gains[Skill.HITPOINTS.ordinal()] = gains[Skill.STRENGTH.ordinal()] / 3;
            gains[Skill.SLAYER.ordinal()] = t % 60 == 0 ? 193 : 0;
            gains[Skill.MAGIC.ordinal()] = t < 4200 ? 35 : 0;
            gains[Skill.WOODCUTTING.ordinal()] = t == 3600 ? 195 : 0;
            h.sample(t * 1000L, gains);
        }
        return h;
    }

    @Test public void toolbarIcon() throws Exception
    {
        File file = new File("icon.png");
        BufferedImage icon = ImageIO.read(file);
        assertEquals(48, icon.getWidth());
        assertEquals(48, icon.getHeight());
        assertEquals(0, icon.getRGB(0, 0) >>> 24);
        assertArrayEquals(Files.readAllBytes(file.toPath()),
            RollingXpPlugin.class.getResourceAsStream("icon.png").readAllBytes());
    }

    @Test public void previewAndControls() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            render(panel.getWrappedPanel(), "login", 242, 120);
            History h = new History();
            h.sample(0, new int[Skill.values().length]);
            panel.updateHistory(h.snapshot(0, 5), null);
            render(panel.getWrappedPanel(), "empty", 242, 540);
            h = demo();
            History.Snapshot snapshot = h.snapshot(7200_000, 5);
            panel.updateHistory(snapshot, null);
            render(panel.getWrappedPanel(), "total", 242, 640);
            render(panel.getWrappedPanel(), "scroll", 242, 490);
            assertTrue(panel.getWidth() < 242);
            JButton hour = find(panel, JButton.class).stream().filter(b -> "1 hour".equals(b.getName()))
                .findFirst().orElseThrow();
            hour.getModel().setRollover(true);
            render(panel.getWrappedPanel(), "hover", 242, 490);
            hour.getModel().setRollover(false);
            List<JCheckBox> boxes = find(panel, JCheckBox.class);
            JComboBox<?> skill = find(panel, JComboBox.class).get(0);
            JSpinner minutes = find(panel, JSpinner.class).get(0);
            assertEquals("Total", skill.getSelectedItem());
            JComboBox<?> combo = skill;
            javax.swing.plaf.basic.ComboPopup popup = (javax.swing.plaf.basic.ComboPopup)
                combo.getUI().getAccessibleChild(combo, 0);
            popup.getList().setSelectedIndex(1);
            render(new JScrollPane(popup.getList()), "menu", combo.getWidth(), 184);
            assertTrue(boxes.get(0).isSelected());
            assertTrue(boxes.get(1).isSelected());
            assertEquals(5, panel.pauseMinutes());
            minutes.setValue(2);
            panel.updateHistory(h.snapshot(7200_000, 2), null);
            assertEquals(2, panel.pauseMinutes());
            verify(config).setConfiguration("rollingxp", "minutes", 2);
            click(panel, "12 hours");
            click(panel, "Woodcutting");
            assertEquals("Woodcutting", skill.getSelectedItem());
            render(panel.getWrappedPanel(), "paused", 242, 660);
            boxes.get(1).doClick();
            assertFalse(minutes.isEnabled());
            verify(config).setConfiguration("rollingxp", "pause", false);
            boxes.get(0).doClick();
            assertFalse(boxes.get(1).isEnabled());
            verify(config).setConfiguration("rollingxp", "online", false);
            render(panel.getWrappedPanel(), "wall", 242, 660);
            panel.updateHistory(snapshot, "History unreadable. Session only.");
            assertTrue(find(panel, JLabel.class).stream().anyMatch(label -> label.getToolTipText() != null
                && label.getToolTipText().contains("client log")));
            render(panel.getWrappedPanel(), "error", 242, 125);
            int[] large = new int[Skill.values().length];
            java.util.Arrays.fill(large, 180_000_000);
            h.sample(7201_000, large);
            skill.setSelectedIndex(0);
            panel.updateHistory(h.snapshot(7201_000, 2), null);
            render(panel.getWrappedPanel(), "large", 242, 720);
            panel.updateHistory(null, null);
            assertFalse(skill.getParent().isVisible());
        });
    }

    private static void click(RollingXpPanel panel, String name)
    {
        find(panel, JButton.class).stream().filter(b -> name.equals(b.getName())).findFirst().orElseThrow().doClick();
    }
}
