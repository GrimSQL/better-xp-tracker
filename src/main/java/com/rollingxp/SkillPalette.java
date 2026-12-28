package com.rollingxp;

import java.awt.Color;
import java.util.EnumMap;
import net.runelite.api.Skill;

final class SkillPalette
{
    private static final Color NEUTRAL = new Color(0xb7c7cf);
    private static final Color TOTAL = new Color(0x65e1bd);

    private static final EnumMap<Skill, Color> COLORS = new EnumMap<>(Skill.class);

    static
    {
        COLORS.put(Skill.ATTACK, new Color(0xff8677));
        COLORS.put(Skill.STRENGTH, new Color(0x81dca2));
        COLORS.put(Skill.DEFENCE, new Color(0x8db6ff));
        COLORS.put(Skill.HITPOINTS, new Color(0xff8eab));
        COLORS.put(Skill.RANGED, new Color(0xa6d875));
        COLORS.put(Skill.PRAYER, new Color(0xd2ebf5));
        COLORS.put(Skill.MAGIC, new Color(0xa5adff));
        COLORS.put(Skill.COOKING, new Color(0xe4acf7));
        COLORS.put(Skill.WOODCUTTING, new Color(0x79d5aa));
        COLORS.put(Skill.FLETCHING, new Color(0x72d9d4));
        COLORS.put(Skill.FISHING, new Color(0x83ceff));
        COLORS.put(Skill.FIREMAKING, new Color(0xff995d));
        COLORS.put(Skill.CRAFTING, new Color(0xe6b782));
        COLORS.put(Skill.SMITHING, new Color(0xbecddc));
        COLORS.put(Skill.MINING, new Color(0x9ebad0));
        COLORS.put(Skill.HERBLORE, new Color(0x77de85));
        COLORS.put(Skill.AGILITY, new Color(0x8aabff));
        COLORS.put(Skill.THIEVING, new Color(0xd997e0));
        COLORS.put(Skill.SLAYER, new Color(0xf69486));
        COLORS.put(Skill.FARMING, new Color(0xb8db87));
        COLORS.put(Skill.RUNECRAFT, new Color(0xf6da85));
        COLORS.put(Skill.HUNTER, new Color(0xddad8c));
        COLORS.put(Skill.CONSTRUCTION, new Color(0xe0c699));
        COLORS.put(Skill.SAILING, new Color(0x65d8f0));
    }

    private SkillPalette()
    {
    }

    static Color color(Skill skill, boolean muted)
    {
        return muted ? NEUTRAL : color(skill);
    }

    static Color color(Skill skill)
    {
        return skill == null ? TOTAL : COLORS.getOrDefault(skill, NEUTRAL);
    }
}
