package com.rollingxp;

import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.RuneLite;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;

@PluginDescriptor(
    name = "Rolling XP",
    description = "Compare XP gained and hourly rates over the last five minutes to seven days",
    tags = {"experience", "history", "rates", "skills", "tracker"}
)
public class RollingXpPlugin extends Plugin
{
    @Inject private Client client;
    @Inject private ClientToolbar toolbar;
    @Inject private SkillIconManager icons;
    @Inject private ConfigManager config;
    @Inject private ScheduledExecutorService executor;

    private final Tracker tracker = new Tracker(RuneLite.RUNELITE_DIR.toPath().resolve("rolling-xp"));
    private NavigationButton button;
    private volatile RollingXpPanel panel;
    private boolean syncing;

    @Override
    protected void startUp()
    {
        syncing = true;
        panel = new RollingXpPanel(icons, config);
        button = NavigationButton.builder()
            .tooltip("Rolling XP")
            .priority(6)
            .icon(ImageUtil.resizeImage(ImageUtil.loadImageResource(getClass(), "icon.png"), 20, 20))
            .panel(panel)
            .build();
        toolbar.addNavigation(button);
    }

    @Override
    protected void shutDown()
    {
        panel = null;
        toolbar.removeNavigation(button);
        executor.execute(tracker::disconnect);
    }

    @Subscribe
    public void onClientShutdown(ClientShutdown event)
    {
        event.waitFor(executor.submit(tracker::disconnect));
    }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        GameState state = event.getGameState();
        if (state != GameState.LOGGED_IN && state != GameState.LOADING)
        {
            resetSession();
        }
    }

    private void resetSession()
    {
        syncing = true;
        RollingXpPanel target = panel;
        executor.execute(() ->
        {
            tracker.disconnect();
            publish(target, null, null);
        });
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        if (client.getGameState() != GameState.LOGGED_IN)
        {
            return;
        }
        String profile = config.getRSProfileKey();
        if (profile == null)
        {
            if (!syncing)
            {
                resetSession();
            }
            return;
        }
        // As in the built-in XP tracker, wait for the second tick after login.
        if (syncing)
        {
            syncing = false;
            return;
        }
        int[] xp = new int[Skill.values().length];
        for (Skill skill : Skill.values())
        {
            xp[skill.ordinal()] = client.getSkillExperience(skill);
        }
        long now = System.currentTimeMillis();
        RollingXpPanel target = panel;
        executor.execute(() ->
        {
            tracker.tick(profile, now, xp);
            if (target != null)
            {
                publish(target, tracker.snapshot(target.pauseMinutes()), tracker.warning());
            }
        });
    }

    private void publish(RollingXpPanel target, History.Snapshot snapshot, String warning)
    {
        SwingUtilities.invokeLater(() ->
        {
            if (target != null && target == panel)
            {
                target.updateHistory(snapshot, warning);
            }
        });
    }
}
