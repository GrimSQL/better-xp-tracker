package com.rollingxp;

import com.google.inject.Provides;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;

@PluginDescriptor(
    name = "Better XP Tracker",
    internalName = "better-xp-tracker",
    legacyDataDirectory = "rolling-xp",
    description = "Compare XP rates, track goals and review personal records across sessions",
    tags = {"xp", "experience", "tracker", "rolling", "rates", "history", "skills", "graph", "goals", "records", "timer"}
)
public class RollingXpPlugin extends Plugin
{
    @Inject private Client client;
    @Inject private ClientToolbar toolbar;
    @Inject private SkillIconManager icons;
    @Inject private ConfigManager config;
    @Inject private ScheduledExecutorService executor;

    private final Tracker tracker = new Tracker(this::getPluginDirectory);
    private NavigationButton button;
    private volatile RollingXpPanel panel;
    private String paused;
    private String loginProfile;
    private int loginWorld;

    @Provides
    RollingXpConfig provideConfig(ConfigManager manager)
    {
        return manager.getConfig(RollingXpConfig.class);
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (RollingXpConfig.GROUP.equals(event.getGroup()) && event.getProfile() == null)
        {
            SwingUtilities.invokeLater(() ->
            {
                if (panel != null)
                {
                    panel.reloadPreferences(event.getKey());
                }
            });
        }
    }

    @Override
    protected void startUp()
    {
        loginProfile = null;
        paused = "Offline";
        panel = new RollingXpPanel(icons, config);
        RollingXpPanel target = panel;
        target.setResetHandler((profile, skill, undo) -> executor.execute(() ->
        {
            if (target == panel && tracker.reset(profile, skill, undo))
            {
                publish(target, tracker.snapshot(target.pauseMinutes()), tracker.warning(), null);
            }
        }));
        target.setQuery((start, end, bins, online, pause, lifetime, callback) ->
        {
            String profile = target.profile();
            if (profile == null || target != panel)
            {
                return;
            }
            executor.execute(() ->
            {
                AnalysisQuery.Result result = tracker.query(profile, start, end, bins, online, pause, lifetime);
                if (result != null)
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        if (target == panel && profile.equals(target.profile()))
                        {
                            callback.accept(result);
                        }
                    });
                }
            });
        });
        button = NavigationButton.builder()
            .tooltip("Better XP Tracker")
            .priority(6)
            .icon(ImageUtil.resizeImage(ImageUtil.loadImageResource(getClass(), "icon.png"), 20, 20))
            .panel(panel)
            .build();
        toolbar.addNavigation(button);
        executor.execute(() ->
        {
            tracker.restore();
            publish(target, tracker.snapshot(target.pauseMinutes()), tracker.warning(), "Offline");
        });
    }

    @Override
    protected void shutDown()
    {
        panel.closeAnalysis();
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
            pause("Offline");
        }
    }

    private void pause(String reason)
    {
        loginProfile = null;
        if (reason.equals(paused))
        {
            return;
        }
        paused = reason;
        RollingXpPanel target = panel;
        executor.execute(() ->
        {
            tracker.disconnect();
            if (target != null)
            {
                publish(target, tracker.snapshot(target.pauseMinutes()), tracker.warning(), reason);
            }
        });
    }

    private static String temporaryWorld(Set<WorldType> types)
    {
        if (types.contains(WorldType.PVP_ARENA))
        {
            return "PvP Arena";
        }
        if (types.contains(WorldType.QUEST_SPEEDRUNNING))
        {
            return "Quest Speedrunning";
        }
        if (types.contains(WorldType.TOURNAMENT_WORLD))
        {
            return "Tournament";
        }
        if (types.contains(WorldType.BETA_WORLD) || types.contains(WorldType.NOSAVE_MODE))
        {
            return "Beta world";
        }
        return null;
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        if (client.getGameState() != GameState.LOGGED_IN)
        {
            return;
        }
        String reason = temporaryWorld(client.getWorldType());
        if (reason != null)
        {
            pause(reason);
            return;
        }
        // RuneLite assigns distinct RS profiles to regular, League and Deadman characters.
        String profile = config.getRSProfileKey();
        if (profile == null)
        {
            pause("Offline");
            return;
        }
        int world = client.getWorld();
        if (!profile.equals(loginProfile) || world != loginWorld)
        {
            // Require a second tick in this world/profile even if no HOPPING event arrived.
            pause("Offline");
            loginProfile = profile;
            loginWorld = world;
            return;
        }
        int[] xp = new int[Skill.values().length];
        for (Skill skill : Skill.values())
        {
            xp[skill.ordinal()] = client.getSkillExperience(skill);
        }
        // Hitpoints is never untrained. Wait for actual stats instead of seeding
        // a new session from the client's empty skill array during a world change.
        if (xp[Skill.HITPOINTS.ordinal()] <= 0)
        {
            return;
        }
        paused = null;
        long now = System.currentTimeMillis();
        RollingXpPanel target = panel;
        executor.execute(() ->
        {
            tracker.tick(profile, now, xp);
            if (target != null)
            {
                publish(target, tracker.snapshot(target.pauseMinutes()), tracker.warning(), null);
            }
        });
    }

    private void publish(RollingXpPanel target, History.Snapshot snapshot, String warning, String reason)
    {
        SwingUtilities.invokeLater(() ->
        {
            if (target != null && target == panel)
            {
                target.updateHistory(snapshot, warning, reason);
            }
        });
    }
}
