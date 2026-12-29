package com.rollingxp;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.RuneLite;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PluginTest
{
    @Mock Client client;
    @Mock ConfigManager config;
    @Mock ClientToolbar toolbar;
    @Mock ScheduledExecutorService executor;
    @Spy SkillIconManager icons = new SkillIconManager();
    @InjectMocks RollingXpPlugin plugin;

    @Test public void pluginHubAndClientUseTheSameNameAndSearchTerms() throws Exception
    {
        Properties hub = new Properties();
        try (InputStream input = Files.newInputStream(Path.of("runelite-plugin.properties")))
        {
            hub.load(input);
        }
        PluginDescriptor descriptor = RollingXpPlugin.class.getAnnotation(PluginDescriptor.class);
        assertEquals("Better XP Tracker", descriptor.name());
        assertEquals("better-xp-tracker", descriptor.internalName());
        assertEquals("rolling-xp", descriptor.legacyDataDirectory());
        assertEquals(descriptor.name(), hub.getProperty("displayName"));
        assertEquals(RollingXpPlugin.class.getName(), hub.getProperty("plugins"));
        assertArrayEquals(descriptor.tags(), hub.getProperty("tags").split(","));
    }

    @Test public void toolbarAndLoginLifecycle() throws Exception
    {
        Path legacy = RuneLite.RUNELITE_DIR.toPath().resolve("rolling-xp");
        Path directory = RuneLite.PLUGIN_DATA.resolve("better-xp-tracker");
        Path testHome = Path.of("build/test-home").toAbsolutePath();
        assertTrue(directory.toAbsolutePath().startsWith(testHome));
        assertTrue(legacy.toAbsolutePath().startsWith(testHome));
        // A previous run may have left an empty directory in the isolated test home.
        Files.deleteIfExists(directory);
        Files.createDirectories(legacy);
        String profile = UUID.randomUUID().toString();
        String filename = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            profile.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".bin";
        History previous = new History();
        int[] gains = new int[Skill.values().length];
        gains[Skill.AGILITY.ordinal()] = 50;
        previous.sample(System.currentTimeMillis() - 60_000, gains);
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(legacy.resolve(filename))))
        {
            previous.write(out);
        }
        when(config.getRSProfileKey()).thenReturn(profile);
        when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
        when(client.getSkillExperience(Skill.AGILITY)).thenReturn(1000, 1100, 9000, 9025);
        doAnswer(call ->
        {
            call.getArgument(0, Runnable.class).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        EventBus bus = new EventBus(error -> { throw new AssertionError(error); });
        SwingUtilities.invokeAndWait(plugin::startUp);
        bus.register(plugin);
        ArgumentCaptor<NavigationButton> added = ArgumentCaptor.forClass(NavigationButton.class);
        verify(toolbar).addNavigation(added.capture());
        assertEquals("Better XP Tracker", added.getValue().getTooltip());
        assertEquals(20, added.getValue().getIcon().getWidth());
        assertTrue(added.getValue().getPanel() instanceof RollingXpPanel);
        RollingXpPanel panel = (RollingXpPanel) added.getValue().getPanel();
        for (GameState state : new GameState[]{GameState.LOGGING_IN, GameState.HOPPING})
        {
            GameStateChanged change = new GameStateChanged();
            change.setGameState(state);
            bus.post(change);
            if (state == GameState.HOPPING)
            {
                SwingUtilities.invokeAndWait(() -> assertEquals(profile, panel.profile()));
            }
            bus.post(new GameTick());
            bus.post(new GameTick());
            bus.post(new GameTick());
        }
        SwingUtilities.invokeAndWait(() ->
        {
            JMenuItem reset = (JMenuItem) PanelTest.named(panel, "Top skill 1").getComponentPopupMenu().getComponent(0);
            assertEquals("Reset Agility", reset.getText());
            reset.doClick(0);
        });
        SwingUtilities.invokeAndWait(() ->
        {
            assertTrue(PanelTest.named(panel, "Undo reset").isVisible());
            assertTrue(PanelTest.named(panel, "Total chart").getToolTipText().contains("175 XP"));
        });
        GameStateChanged logout = new GameStateChanged();
        logout.setGameState(GameState.LOGIN_SCREEN);
        bus.post(logout);
        SwingUtilities.invokeAndWait(() -> assertNull(panel.profile()));
        bus.unregister(plugin);
        SwingUtilities.invokeAndWait(plugin::shutDown);
        verify(toolbar).removeNavigation(added.getValue());
        verify(client, times(4)).getSkillExperience(Skill.AGILITY);
        assertFalse(Files.exists(legacy));
        Path file = directory.resolve(filename);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file))))
        {
            long now = System.currentTimeMillis();
            History.Snapshot snapshot = History.read(in, now).snapshot(now, 5);
            assertEquals(0, snapshot.gained(Period.HOUR, Skill.AGILITY));
            assertEquals(175, snapshot.fullXp(Period.HOUR, Skill.AGILITY));
            assertEquals(175, snapshot.gained(Period.HOUR, History.TOTAL));
        }
        Files.delete(file);
    }
}
