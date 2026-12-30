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

    private static void invalidateTree(Container container)
    {
        for (Component child : container.getComponents())
        {
            if (child instanceof Container)
            {
                invalidateTree((Container) child);
            }
        }
        container.invalidate();
    }

    private static void render(JComponent component, String name, int width, int height)
    {
        invalidateTree(component);
        component.setSize(width, height);
        layout(component);
        // The viewport reports its actual extent during the first layout pass.
        invalidateTree(component);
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
            int wave = (int) (50 * Math.sin(t / 172.0) + 35 * Math.sin(t / 65.0));
            gains[Skill.STRENGTH.ordinal()] = t < 5400 ? 145 + wave : 203 + wave;
            gains[Skill.HITPOINTS.ordinal()] = gains[Skill.STRENGTH.ordinal()] / 3;
            gains[Skill.SLAYER.ordinal()] = t % 60 == 0 ? 193 : 0;
            gains[Skill.MAGIC.ordinal()] = t < 4200 ? 35 : 0;
            gains[Skill.WOODCUTTING.ordinal()] = t == 3600 ? 195 : 0;
            h.sample(t * 1000L, gains);
        }
        return h;
    }

    @Test public void levelsBeyond99AndCap() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            History h = new History();
            int[] earned = new int[Skill.values().length];
            earned[Skill.WOODCUTTING.ordinal()] = 9_999_999;
            h.sample(0, earned);
            h.sample(1000, new int[Skill.values().length]);
            SkillRow row = new SkillRow(Skill.WOODCUTTING, new SkillIconManager().getSkillImage(Skill.WOODCUTTING));
            int[] xp = new int[Skill.values().length];
            xp[Skill.WOODCUTTING.ordinal()] = net.runelite.api.Experience.getXpForLevel(99);
            row.update(h.snapshot(1000, 5, xp), Period.HOUR, null, true, true);
            assertTrue(row.getToolTipText().contains("level 100"));
            render(row, "long-name", 205, 70);
            xp[Skill.WOODCUTTING.ordinal()] = 199_999_999;
            row.update(h.snapshot(1000, 5, xp), Period.HOUR, null, true, true);
            assertTrue(row.getToolTipText().contains("1 XP to 200M XP"));
            xp[Skill.WOODCUTTING.ordinal()]++;
            row.update(h.snapshot(1000, 5, xp), Period.HOUR, null, true, true);
            assertTrue(row.getToolTipText().contains("200M XP"));
            render(row, "max", 205, 70);
            assertEquals("1h 1m", SkillRow.estimate(601, 600));
        });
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

    @Test public void nativeWindowAndProfileLifetime() throws Exception
    {
        org.junit.Assume.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("profileA");
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            JFrame host = new JFrame();
            try
            {
                host.setContentPane(panel.getWrappedPanel());
                host.setSize(258, 840);
                host.addNotify();
                History h = demo();
                History.Snapshot s = h.snapshot(7200_000, 5, new int[Skill.values().length]);
                s.profile = "profileA";
                panel.updateHistory(s, null);
                host.validate();
                assertTrue(named(panel, "Total chart").getWidth() >= 195);
                assertTrue(allVisible(named(panel, "Details"), panel));
                click(panel, "Details");
                host.validate();
                for (PeriodRow row : find(panel, PeriodRow.class))
                {
                    if (!allVisible(row, panel)) { continue; }
                    assertTrue("native period width " + row.getWidth(), row.getWidth() >= 195);
                    assertTrue(row.getHeight() >= 20);
                }
                panel.setQuery((start, end, bins, online, idle, lifetime, done) ->
                    done.accept(h.query(start, end, bins, online, idle, lifetime)));
                JFrame window = panel.prepareAnalysis(false, null);
                assertEquals("Better XP Tracker", window.getTitle());
                assertTrue(window.isDisplayable());
                assertTrue(window.isResizable());
                assertEquals(900, window.getContentPane().getWidth());
                assertEquals(600, window.getContentPane().getHeight());
                panel.updateHistory(s, null, "Offline");
                assertTrue(find(window.getContentPane(), JPanel.class).stream()
                    .noneMatch(row -> row.getComponentPopupMenu() instanceof SkillResetMenu));
                assertSame(window, panel.prepareAnalysis(true, null));
                assertEquals(1, find(window.getContentPane(), JTabbedPane.class).get(0).getSelectedIndex());
                click(panel, "Simple");
                JComboBox<?> metric = find(window.getContentPane(), JComboBox.class).stream()
                    .filter(box -> "XP/h".equals(box.getSelectedItem())).findFirst().orElseThrow();
                metric.setSelectedIndex(2);
                assertSame(window, panel.prepareAnalysis(false, Skill.STRENGTH));
                assertEquals("XP/h", metric.getSelectedItem());
                assertTrue(find(window.getContentPane(), JCheckBox.class).stream().anyMatch(box ->
                    "Strength".equals(box.getAccessibleContext().getAccessibleName()) && box.isSelected()));
                assertSame(window, panel.prepareAnalysis(false, null));
                assertTrue(find(window.getContentPane(), JCheckBox.class).stream().anyMatch(box ->
                    "Total".equals(box.getAccessibleContext().getAccessibleName()) && box.isSelected()));
                when(config.getRSProfileKey()).thenReturn("profileB");
                History.Snapshot next = h.snapshot(7201_000, 5);
                next.profile = "profileB";
                panel.updateHistory(next, null);
                assertFalse(window.isDisplayable());
            }
            finally
            {
                panel.closeAnalysis();
                host.dispose();
            }
        });
    }

    @Test public void skillPinsGoalsAndSectionState() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("test");
            when(config.getRSProfileConfiguration("rollingxp", "goalSLAYER")).thenReturn("WEEKLY:500000:360");
            when(config.getConfig(RollingXpConfig.class)).thenReturn(new RollingXpConfig()
            {
                @Override public boolean comparison() { return true; }
                @Override public boolean detailed() { return true; }
            });
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            History h = demo();
            int[] xp = new int[Skill.values().length];
            java.util.Arrays.fill(xp, 9_215_233);
            History.Snapshot s = h.snapshot(7200_000, 5, xp);
            s.profile = "test";
            panel.updateHistory(s, null);
            click(panel, "Pin Slayer");
            verify(config).setRSProfileConfiguration("rollingxp", "pinned", "SLAYER");
            click(panel, "Split");
            render(panel.getWrappedPanel(), "split", 242, 740);
            click(panel, "XP/h");
            click(panel, "Periods");
            verify(config).setConfiguration("rollingxp", "hideperiods", true);
            click(panel, "Slayer");
            render(panel.getWrappedPanel(), "skill", 242, 864);
            click(panel, "Edit Slayer goal");
            render(panel.getWrappedPanel(), "goals", 242, 875);
            assertTrue(find(panel, GoalPanel.class).get(0).isVisible());
            click(panel, "Goals");
            click(panel, "Unpin Slayer");
            verify(config).setRSProfileConfiguration("rollingxp", "pinned", "");
            when(config.getConfiguration("rollingxp", "hideperiods")).thenReturn("true");
            when(config.getRSProfileConfiguration("rollingxp", "pinned")).thenReturn("SLAYER");
            RollingXpPanel restored = new RollingXpPanel(new SkillIconManager(), config);
            restored.updateHistory(s, null);
            assertTrue(find(restored, JButton.class).stream().anyMatch(b -> "Periods".equals(b.getName()) && b.isSelected()));
            click(restored, "Unpin Slayer");
            click(restored, "Periods");
            click(restored, "Graph");
            click(restored, "Skills");
            click(restored, "Tools");
            render(restored.getWrappedPanel(), "collapsed", 242, 380);
        });
    }

    @Test public void frozenHistoryStaysBrowsableWithoutProfileEdits() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("test");
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            panel.setResetHandler((profile, skill, undo) -> fail("Frozen reset"));
            History.Snapshot s = demo().snapshot(7200_000, 5);
            s.profile = "test";
            panel.updateHistory(s, null);
            JButton first = named(panel, "Top skill 1");
            JMenuItem oldReset = (JMenuItem) first.getComponentPopupMenu().getComponent(0);
            panel.updateHistory(s, null, "Offline");
            JLabel status = find(panel, JLabel.class).stream()
                .filter(l -> "Tracking status".equals(l.getName())).findFirst().orElseThrow();
            assertTrue(status.isVisible());
            assertEquals("Offline · Last seen " + AnalysisChart.time(s.now, "HH:mm"), status.getText());
            assertTrue(status.getToolTipText().contains("1970"));
            assertEquals("test", panel.profile());
            assertNull(first.getComponentPopupMenu());
            assertFalse(first.getToolTipText().contains("right-click"));
            oldReset.doClick(0);
            render(panel.getWrappedPanel(), "offline", 242, 380);
            click(panel, "All periods");
            click(panel, "Select 7 days");
            click(panel, "Details");
            click(panel, "Slayer");
            assertNull(named(panel, "Slayer").getComponentPopupMenu());
            assertFalse(named(panel, "Goals").isEnabled());
            assertFalse(named(panel, "Edit Slayer goal").isEnabled());
            assertFalse(named(panel, "Pin Slayer").isEnabled());
            assertTrue(named(panel, "Records").isEnabled());
            panel.updateHistory(s, null, "PvP Arena");
            assertEquals("Paused · PvP Arena", status.getText());
            render(panel.getWrappedPanel(), "frozen-details", 242, 580);
            panel.updateHistory(s, null);
            assertFalse(status.isVisible());
            assertTrue(named(panel, "Pin Slayer").isEnabled());
            assertTrue(named(panel, "Edit Slayer goal").isEnabled());
            assertNotNull(named(panel, "Slayer").getComponentPopupMenu());
            panel.updateHistory(null, null, "PvP Arena");
            assertEquals("Paused · PvP Arena", status.getText());
            render(panel.getWrappedPanel(), "arena", 225, 85);
        });
    }

    @Test public void restoredHistoryKeepsOfflineSelectionUntilProfileSettingsAreAvailable() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getConfig(RollingXpConfig.class)).thenReturn(new RollingXpConfig()
            {
                @Override public boolean detailed() { return true; }
                @Override public boolean rememberSkill() { return true; }
            });
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            History.Snapshot s = demo().snapshot(7200_000, 5);
            s.profile = "test";
            panel.updateHistory(s, null, "Offline");
            click(panel, "Slayer");
            panel.updateHistory(s, null, "PvP Arena");
            JComboBox<?> skill = find(panel, JComboBox.class).stream()
                .filter(box -> "Skill".equals(box.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();
            assertEquals("Slayer", skill.getSelectedItem());
            when(config.getRSProfileKey()).thenReturn("test");
            when(config.getRSProfileConfiguration("rollingxp", "lastSkill")).thenReturn("MAGIC");
            when(config.getRSProfileConfiguration("rollingxp", "pinned")).thenReturn("SLAYER");
            panel.updateHistory(s, null);
            assertEquals("Magic", skill.getSelectedItem());
            assertTrue(named(panel, "Unpin Slayer").isEnabled());
        });
    }

    @Test public void resetMenuTargetsTheOriginalSkillAndSupportsBothUndoPaths() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("test");
            when(config.getConfig(RollingXpConfig.class)).thenReturn(new RollingXpConfig()
            {
                @Override public SkillOrder skillOrder() { return SkillOrder.MOST_XP; }
            });
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            History h = demo();
            Runnable refresh = () ->
            {
                History.Snapshot s = h.snapshot(7200_000, 5);
                s.profile = "test";
                panel.updateHistory(s, null);
            };
            panel.setResetHandler((profile, skill, undo) ->
            {
                assertEquals("test", profile);
                assertEquals(Skill.STRENGTH, skill);
                h.reset(skill, 7200_000, undo);
                refresh.run();
            });
            refresh.run();
            JPopupMenu menu = named(panel, "Top skill 1").getComponentPopupMenu();
            JMenuItem reset = (JMenuItem) menu.getComponent(0);
            assertEquals("Reset Strength", reset.getText());
            click(panel, "All periods");
            click(panel, "Select 7 days");
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Fishing"));
            reset.doClick(0);
            assertEquals(0, h.snapshot(7200_000, 5).gained(Period.WEEK, Skill.STRENGTH));
            assertTrue(allVisible(named(panel, "Undo reset"), panel));
            render(panel.getWrappedPanel(), "reset-simple", 242, 352);
            click(panel, "Undo reset");
            assertFalse(named(panel, "Undo reset").isVisible());
            click(panel, "Details");
            JButton row = named(panel, "Strength");
            ((JMenuItem) row.getComponentPopupMenu().getComponent(0)).doClick(0);
            assertTrue(allVisible(row, panel));
            assertTrue(row.getToolTipText().contains("0 XP gained"));
            JPopupMenu actions = row.getComponentPopupMenu();
            assertSame(actions, named(panel, "Pin Strength").getComponentPopupMenu());
            render(actions, "reset-menu", actions.getPreferredSize().width, actions.getPreferredSize().height);
            ((JMenuItem) actions.getComponent(1)).doClick(0);
            assertEquals(1, row.getComponentPopupMenu().getComponentCount());
            when(config.getRSProfileKey()).thenReturn("other");
            reset.doClick(0);
            assertTrue(h.snapshot(7200_000, 5).gained(Period.WEEK, Skill.STRENGTH) > 0);
        });
    }

    @Test public void simplePreferencesSwitchSortAndLimitWithoutChangingTotals() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            class Preferences implements RollingXpConfig
            {
                SkillLimit limit = SkillLimit.ALL;
                SkillOrder order = SkillOrder.ACTIVE_FIRST;
                @Override public SkillLimit simpleSkills() { return limit; }
                @Override public SkillOrder skillOrder() { return order; }
            }
            Preferences prefs = new Preferences();
            ConfigManager config = mock(ConfigManager.class);
            when(config.getConfig(RollingXpConfig.class)).thenReturn(prefs);
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            History h = new History();
            h.sample(-10_000, new int[Skill.values().length]);
            for (int t = 0; t <= 1800; t += 10)
            {
                int[] xp = new int[Skill.values().length];
                int melee = t < 1350 ? 660 + (int) (125 * Math.sin(t / 100.0)) : 0;
                int spell = t >= 1500 ? 385 + (int) (65 * Math.cos(t / 80.0)) : 0;
                xp[Skill.STRENGTH.ordinal()] = melee;
                xp[Skill.MAGIC.ordinal()] = spell;
                xp[Skill.HITPOINTS.ordinal()] = (melee + spell) / 3;
                xp[Skill.SLAYER.ordinal()] = t % 60 == 0 ? 646 : 0;
                xp[Skill.PRAYER.ordinal()] = t % 50 == 0 ? 170 : 0;
                xp[Skill.DEFENCE.ordinal()] = spell / 2;
                xp[Skill.ATTACK.ordinal()] = t == 110 ? 752 : 0;
                h.sample(t * 1000L, xp);
            }
            int[] last = new int[Skill.values().length];
            last[Skill.PRAYER.ordinal()] = 10;
            h.sample(1810_000, last);
            History.Snapshot s = h.snapshot(1810_000, 5);
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple-magic", 242, 402);
            render(panel.getWrappedPanel(), "simple-magic-full", 242, 482);
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Magic"));
            assertTrue(named(panel, "Top skill 6").getToolTipText().contains("Strength"));
            assertTrue(named(panel, "Top skill 7").isVisible());
            String total = named(panel, "Total chart").getToolTipText();
            prefs.limit = RollingXpConfig.SkillLimit.THREE;
            prefs.order = RollingXpConfig.SkillOrder.MOST_XP;
            panel.reloadPreferences("skillOrder");
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Strength"));
            assertTrue(named(panel, "Top skill 3").isVisible());
            assertFalse(named(panel, "Top skill 4").isVisible());
            prefs.order = RollingXpConfig.SkillOrder.MOST_RECENT;
            prefs.limit = RollingXpConfig.SkillLimit.FIVE;
            panel.reloadPreferences("simpleSkills");
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Prayer"));
            assertTrue(named(panel, "Top skill 5").isVisible());
            assertFalse(named(panel, "Top skill 6").isVisible());
            assertEquals(total, named(panel, "Total chart").getToolTipText());
            RollingXpPanel reopened = new RollingXpPanel(new SkillIconManager(), config);
            reopened.updateHistory(s, null);
            assertTrue(named(reopened, "Top skill 1").getToolTipText().contains("Prayer"));
            assertFalse(named(reopened, "Top skill 6").isVisible());
        });
    }

    @Test public void simpleFollowsMagicAfterSwitchAndScrollsToEveryTrainedSkill() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), mock(ConfigManager.class));
            History h = new History();
            int[] previous = new int[Skill.values().length];
            java.util.Arrays.fill(previous, 20);
            previous[Skill.STRENGTH.ordinal()] = 89_262;
            previous[Skill.HITPOINTS.ordinal()] = 36_318;
            previous[Skill.SLAYER.ordinal()] = 19_450;
            previous[Skill.MAGIC.ordinal()] = 0;
            h.sample(0, previous);
            h.disconnect();
            int[] spell = new int[previous.length];
            spell[Skill.MAGIC.ordinal()] = 248;
            spell[Skill.HITPOINTS.ordinal()] = 82;
            h.sample(360_000, spell);
            h.sample(365_000, new int[previous.length]);
            History.Snapshot s = h.snapshot(365_000, 5);
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple-switch", 242, 478);
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Magic"));
            assertTrue(named(panel, "Top skill 2").getToolTipText().contains("Hitpoints"));
            assertTrue(named(panel, "Top skill 3").getToolTipText().contains("Strength"));
            JButton last = named(panel, "Top skill " + previous.length);
            assertTrue(allVisible(last, panel));
            JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, last);
            assertTrue(scroll.getVerticalScrollBar().isVisible());
            assertFalse(scroll.getHorizontalScrollBar().isVisible());
            scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
            int y = scroll.getViewport().getViewPosition().y;
            assertTrue(y > 0);
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple-bottom", 242, 478);
            assertEquals(y, scroll.getViewport().getViewPosition().y);
            assertTrue(scroll.getViewport().getViewRect().contains(last.getBounds()));
        });
    }

    @Test public void simpleRowsShowIndividualRatesEvenWhenOneTimerPauses() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), mock(ConfigManager.class));
            History h = new History();
            for (int t = 0; t <= 450; t += 10)
            {
                int[] gains = new int[Skill.values().length];
                gains[Skill.STRENGTH.ordinal()] = t == 0 || t == 240 ? 4208 : 0;
                gains[Skill.RANGED.ordinal()] = t == 90 ? 4286 : 0;
                gains[Skill.SLAYER.ordinal()] = t == 300 ? 3592 : 0;
                gains[Skill.HITPOINTS.ordinal()] = t == 120 ? 2806 : 0;
                h.sample(t * 1000L, gains);
            }
            History.Snapshot s = h.snapshot(450_000, 5);
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple-combat", 242, 362);
            assertFalse(s.running(Skill.RANGED));
            Skill[] skills = {Skill.STRENGTH, Skill.SLAYER, Skill.RANGED, Skill.HITPOINTS};
            String[] rates = {"67,328 XP/h", "86,208 XP/h", "51,432 XP/h", "33,672 XP/h"};
            for (int i = 0; i < skills.length; i++)
            {
                JButton row = named(panel, "Top skill " + (i + 1));
                assertTrue(row.getAccessibleContext().getAccessibleName().contains(rates[i]));
                // The rate must also be painted on the right, outside the share bar.
                BufferedImage pixels = new BufferedImage(row.getWidth(), row.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = pixels.createGraphics();
                row.printAll(g);
                g.dispose();
                int color = s.running(skills[i]) ? SkillPalette.color(skills[i]).getRGB()
                    : net.runelite.client.ui.ColorScheme.LIGHT_GRAY_COLOR.getRGB();
                int ink = 0;
                for (int y = row.getHeight() / 2; y < row.getHeight(); y++)
                {
                    for (int x = row.getWidth() * 2 / 3; x < row.getWidth(); x++)
                    {
                        if (pixels.getRGB(x, y) == color) { ink++; }
                    }
                }
                assertTrue("Missing visible rate for " + skills[i], ink > 10);
            }
            find(panel, JCheckBox.class).stream().filter(b -> "Logged-in time only".equals(b.getText()))
                .findFirst().orElseThrow().doClick(0);
            assertTrue(named(panel, "Top skill 3").getToolTipText().contains("4,286 XP/h"));
        });
    }

    @Test public void allTimeCanBeSelectedFromBothViews() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), mock(ConfigManager.class));
            History h = demo();
            int[] xp = new int[Skill.values().length];
            xp[Skill.MINING.ordinal()] = 123456;
            h.sample(Period.WEEK.millis * 3, xp);
            h.sample(Period.WEEK.millis * 3 + 10_000, new int[xp.length]);
            long now = Period.WEEK.millis * 3 + 10_000;
            h.prune(now);
            panel.updateHistory(h.snapshot(now, 5), null);
            click(panel, "All periods");
            click(panel, "Select All time");
            assertEquals("All time", named(panel, "All periods").getText());
            assertTrue(named(panel, "Total chart").getToolTipText().contains("692,824 XP"));
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Mining"));
            assertTrue(named(panel, "Top skill 2").getToolTipText().contains("Fishing"));
            render(panel.getWrappedPanel(), "simple-lifetime", 242, 482);
            click(panel, "Details");
            assertEquals("All time", named(panel, "Graph").getText());
            click(panel, "7 days");
            click(panel, "All time");
            render(panel.getWrappedPanel(), "all-time", 242, 820);
            click(panel, "Simple");
            assertEquals("All time", named(panel, "All periods").getText());
        });
    }

    @Test public void simpleOverviewKeepsTotalsAndOpensAllPeriods() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            when(config.getRSProfileKey()).thenReturn("test");
            when(config.getRSProfileConfiguration("rollingxp", "pinned")).thenReturn("MAGIC");
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            History h = demo();
            History.Snapshot s = h.snapshot(7200_000, 5, new int[Skill.values().length]);
            s.profile = "test";
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple", 242, 362);
            SimpleOverview overview = find(panel, SimpleOverview.class).get(0);
            assertTrue(overview.isVisible());
            assertEquals(0, find(panel, PeriodRow.class).stream().filter(r -> allVisible(r, panel)).count());
            assertEquals(4, find(overview, JButton.class).stream()
                .filter(b -> b.getName() != null && b.getName().startsWith("Top skill") && allVisible(b, panel)).count());
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Strength"));
            assertTrue(named(panel, "Top skill 2").getToolTipText().contains("Hitpoints"));
            assertTrue(named(panel, "Top skill 3").getToolTipText().contains("Slayer"));
            assertTrue(named(panel, "Total chart").getToolTipText().contains("97,413 XP"));
            JButton chart = named(panel, "Total chart");
            java.awt.event.MouseEvent hover = new java.awt.event.MouseEvent(chart,
                java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, 115, 64, 0, false);
            chart.dispatchEvent(hover);
            assertTrue(chart.getToolTipText(hover).contains("XP/h"));
            render(panel.getWrappedPanel(), "simple-hover", 242, 362);
            chart.dispatchEvent(new java.awt.event.MouseEvent(chart,
                java.awt.event.MouseEvent.MOUSE_EXITED, 0, 0, 0, 0, 0, false));
            click(panel, "All periods");
            panel.updateHistory(s, null);
            render(panel.getWrappedPanel(), "simple-periods", 242, 716);
            assertEquals(Period.values().length + 1, find(panel, PeriodRow.class).stream().filter(r -> allVisible(r, panel)).count());
            render(panel.getWrappedPanel(), "simple-scroll", 242, 365);
            assertTrue(panel.getWidth() < 242);
            click(panel, "Select 7 days");
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Strength"));
            assertTrue(named(panel, "Top skill 4").getToolTipText().contains("Fishing"));
            assertEquals("Last 7 days", named(panel, "All periods").getText());
            render(panel.getWrappedPanel(), "simple-week", 242, 322);
            click(panel, "Details");
            assertFalse(overview.isVisible());
            assertEquals("Last 7 days", named(panel, "Graph").getText());
            assertTrue(allVisible(named(panel, "Unpin Magic"), panel));
            verify(config).setConfiguration("rollingxp", "detailed", true);
            click(panel, "5 min");
            click(panel, "Slayer");
            click(panel, "Simple");
            assertTrue(overview.isVisible());
            assertEquals("Last 5 min", named(panel, "All periods").getText());
            assertTrue(named(panel, "Total chart").getToolTipText().contains("9,204 XP"));
            verify(config).setConfiguration("rollingxp", "detailed", false);
            History.Snapshot paused = h.snapshot(7560_000, 5);
            paused.profile = "test";
            panel.updateHistory(paused, null);
            assertFalse(named(panel, "Top skill 1").isVisible());
            click(panel, "All periods");
            click(panel, "Select 1 hour");
            render(panel.getWrappedPanel(), "simple-paused", 242, 322);
            assertTrue(named(panel, "Total chart").getAccessibleContext().getAccessibleName().contains("paused"));
            int[] single = new int[Skill.values().length];
            single[Skill.WOODCUTTING.ordinal()] = 12345678;
            h.sample(8000_000, single);
            h.sample(8001_000, new int[Skill.values().length]);
            History.Snapshot fresh = h.snapshot(8001_000, 5);
            fresh.profile = "test";
            panel.updateHistory(fresh, null);
            click(panel, "All periods");
            click(panel, "Select 5 min");
            assertTrue(named(panel, "Top skill 1").getToolTipText().contains("Woodcutting"));
            assertFalse(named(panel, "Top skill 2").isVisible());
            render(panel.getWrappedPanel(), "simple-single", 225, 242);
            panel.updateHistory(null, null);
            assertFalse(overview.isVisible());
        });
    }

    @Test public void previewAndControls() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(RuneLiteLAF.setup());
            ConfigManager config = mock(ConfigManager.class);
            RollingXpPanel panel = new RollingXpPanel(new SkillIconManager(), config);
            render(panel.getWrappedPanel(), "login", 242, 120);
            assertFalse(find(panel, JButton.class).stream().anyMatch(b -> "Timers".equals(b.getName()) && b.isVisible()));
            History h = new History();
            h.sample(0, new int[Skill.values().length]);
            panel.updateHistory(h.snapshot(0, 5), null);
            render(panel.getWrappedPanel(), "empty", 242, 200);
            click(panel, "Details");
            h = demo();
            int[] current = new int[Skill.values().length];
            java.util.Arrays.fill(current, 7_000_000);
            current[Skill.STRENGTH.ordinal()] = 12_345_678;
            current[Skill.HITPOINTS.ordinal()] = 14_112_345;
            current[Skill.SLAYER.ordinal()] = 9_000_000;
            History.Snapshot snapshot = h.snapshot(7200_000, 5, current);
            panel.updateHistory(snapshot, null);
            render(panel.getWrappedPanel(), "total", 242, 825);
            click(panel, "Strength");
            click(panel, "XP gained");
            click(panel, "Chart");
            render(panel.getWrappedPanel(), "curve", 242, 900);
            XpChart chart = find(panel, XpChart.class).get(0);
            assertEquals(196, chart.getHeight());
            chart.dispatchEvent(new java.awt.event.MouseEvent(chart, java.awt.event.MouseEvent.MOUSE_MOVED,
                0, 0, 130, 45, 0, false));
            render(panel.getWrappedPanel(), "reading", 242, 820);
            click(panel, "Chart");
            click(panel, "XP/h");
            find(panel, JComboBox.class).get(0).setSelectedIndex(0);
            render(panel.getWrappedPanel(), "scroll", 242, 490);
            assertEquals(103, chart.getHeight());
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
            click(panel, "Timers");
            minutes.setValue(2);
            panel.updateHistory(h.snapshot(7200_000, 2, current), null);
            assertEquals(2, panel.pauseMinutes());
            verify(config).setConfiguration("rollingxp", "minutes", 2);
            click(panel, "12 hours");
            click(panel, "Woodcutting");
            assertEquals("Woodcutting", skill.getSelectedItem());
            render(panel.getWrappedPanel(), "paused", 242, 820);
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
            panel.updateHistory(h.snapshot(7201_000, 2, large), null);
            render(panel.getWrappedPanel(), "large", 242, 720);
            panel.updateHistory(null, null);
            assertFalse(SwingUtilities.isDescendingFrom(skill, panel) && allVisible(skill, panel));
        });
    }

    private static boolean allVisible(Component child, Component root)
    {
        return child == root || child.isVisible() && allVisible(child.getParent(), root);
    }

    private static void click(RollingXpPanel panel, String name)
    {
        named(panel, name).doClick(0);
    }

    static JButton named(RollingXpPanel panel, String name)
    {
        return find(panel, JButton.class).stream().filter(b -> name.equals(b.getName())).findFirst().orElseThrow();
    }
}
