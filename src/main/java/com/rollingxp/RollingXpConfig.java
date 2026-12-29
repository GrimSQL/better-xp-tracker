package com.rollingxp;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup(RollingXpConfig.GROUP)
public interface RollingXpConfig extends Config
{
    String GROUP = "rollingxp";

    @ConfigItem(position = -1, keyName = "detailed", name = "Detailed view",
        description = "Show the full dashboard instead of Total XP and the compact skill list")
    default boolean detailed() { return false; }

    @ConfigItem(position = 0, keyName = "period", name = "Starting period",
        description = "Period shown when opening the plugin for a character")
    default Period period() { return Period.HOUR; }

    @ConfigItem(position = 1, keyName = "rememberSkill", name = "Remember skill",
        description = "Start on the last selected skill for each character instead of Total")
    default boolean rememberSkill() { return false; }

    @ConfigItem(position = 2, keyName = "online", name = "Logged-in time only",
        description = "Exclude logged-out time from XP/h")
    default boolean online() { return true; }

    @ConfigItem(position = 3, keyName = "pause", name = "Auto-pause",
        description = "Pause idle skills when using logged-in time")
    default boolean pause() { return true; }

    @Range(min = 1, max = 60)
    @ConfigItem(position = 4, keyName = "minutes", name = "Minutes before pause",
        description = "Minutes without XP before that skill stops counting time")
    default int minutes() { return 5; }

    @ConfigItem(position = 5, keyName = "compact", name = "Compact layout",
        description = "Fit more skills and periods in the sidebar")
    default boolean compact() { return true; }

    @ConfigItem(position = 6, keyName = "trends", name = "Show trends",
        description = "Compare XP/h with the previous period of the same length")
    default boolean trends() { return true; }

    @ConfigItem(position = 7, keyName = "bars", name = "Show progress bars",
        description = "Show progress to the next level or goal under each skill")
    default boolean bars() { return true; }

    @ConfigItem(position = 8, keyName = "colors", name = "Skill colors",
        description = "Use skill-specific colors in charts and training progress")
    default boolean colors() { return true; }

    @ConfigItem(position = 9, keyName = "virtual", name = "Virtual levels",
        description = "Show level targets up to 126 after level 99")
    default boolean virtual() { return true; }

    @ConfigItem(position = 10, keyName = "showPaused", name = "Show paused skills",
        description = "Keep paused skills in Details. Pinned skills are always visible")
    default boolean showPaused() { return true; }

    @ConfigItem(position = 11, keyName = "animations", name = "Animate charts",
        description = "Use a short transition when switching chart views")
    default boolean animations() { return false; }

    @ConfigItem(position = 12, keyName = "comparison", name = "Compare on chart",
        description = "Overlay the previous period in the sidebar when enough history exists")
    default boolean comparison() { return false; }

    @ConfigItem(position = 13, keyName = "skillOrder", name = "Skill order",
        description = "Active first ranks active skills by XP in the last minute. Pins stay first in Details.")
    default SkillOrder skillOrder() { return SkillOrder.ACTIVE_FIRST; }

    @ConfigItem(position = 14, keyName = "simpleSkills", name = "Skills in Simple",
        description = "Show all skills with XP in the selected period, or limit the list to three or five")
    default SkillLimit simpleSkills() { return SkillLimit.ALL; }

    enum SkillOrder
    {
        ACTIVE_FIRST("Active first"), MOST_XP("Most XP"), MOST_RECENT("Most recent");

        private final String label;
        SkillOrder(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    enum SkillLimit
    {
        ALL("All", Integer.MAX_VALUE), THREE("3", 3), FIVE("5", 5);

        private final String label;
        final int count;
        SkillLimit(String label, int count) { this.label = label; this.count = count; }
        @Override public String toString() { return label; }
    }
}
