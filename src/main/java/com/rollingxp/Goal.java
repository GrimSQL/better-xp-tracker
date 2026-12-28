package com.rollingxp;

import java.util.Locale;
import net.runelite.api.Experience;
import net.runelite.api.Skill;

final class Goal
{
    enum Kind
    {
        NEXT("Next level"), MAX("Level 99"), LEVEL("Custom level"),
        XP20("20M XP"), XP50("50M XP"), XP100("100M XP"), XP200("200M XP"),
        CUSTOM("Custom XP"), DAILY("Daily XP"), WEEKLY("Weekly XP");

        final String label;

        Kind(String label)
        {
            this.label = label;
        }

        boolean recurring()
        {
            return this == DAILY || this == WEEKLY;
        }

        @Override public String toString()
        {
            return label;
        }
    }

    static final Goal NEXT = new Goal(Kind.NEXT, 0, 0);
    final Kind kind;
    final int amount;
    final int minutes;

    Goal(Kind kind, int amount, int minutes)
    {
        this.kind = kind;
        this.amount = amount;
        this.minutes = minutes;
        if (kind == Kind.LEVEL && (amount < 2 || amount > Experience.MAX_VIRT_LEVEL))
        {
            throw new IllegalArgumentException("Enter a level from 2 to " + Experience.MAX_VIRT_LEVEL);
        }
        if ((kind == Kind.CUSTOM || kind.recurring()) && (amount < 1 || amount > Experience.MAX_SKILL_XP))
        {
            throw new IllegalArgumentException("Enter 1 to 200,000,000 XP");
        }
        int limit = kind == Kind.DAILY ? 1440 : 10080;
        if (kind.recurring() && (minutes < 1 || minutes > limit))
        {
            throw new IllegalArgumentException("Enter 1 to " + limit + " minutes");
        }
    }

    String encode()
    {
        return kind.name() + ":" + amount + ":" + minutes;
    }

    static Goal decode(String stored)
    {
        if (stored != null)
        {
            String[] parts = stored.split(":", -1);
            if (parts.length == 3)
            {
                try
                {
                    return new Goal(Kind.valueOf(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                }
                catch (IllegalArgumentException ignored)
                {
                    // Ignore a malformed or unknown setting for this skill only.
                }
            }
        }
        return NEXT;
    }

    Progress progress(History.Snapshot data, Skill skill)
    {
        int xp = data.currentXp(skill);
        if (xp < 0)
        {
            return null;
        }
        switch (kind)
        {
            case NEXT:
                int level = Experience.getLevelForXp(Math.min(xp, Experience.MAX_SKILL_XP));
                int base = Experience.getXpForLevel(level);
                return level == Experience.MAX_VIRT_LEVEL
                    ? new Progress("200M XP", xp, base, Experience.MAX_SKILL_XP, 0)
                    : new Progress("Lvl " + (level + 1), xp, base, Experience.getXpForLevel(level + 1), 0);
            case MAX:
            case LEVEL:
                int targetLevel = kind == Kind.MAX ? 99 : amount;
                return new Progress("Lvl " + targetLevel, xp, 0, Experience.getXpForLevel(targetLevel), 0);
            case DAILY:
                return new Progress("Daily", data.today(skill), 0, amount, minutes);
            case WEEKLY:
                return new Progress("Weekly", data.thisWeek(skill), 0, amount, minutes);
            case CUSTOM:
                return new Progress("Custom", xp, 0, amount, 0);
            case XP20:
                return new Progress(kind.label, xp, 0, 20_000_000, 0);
            case XP50:
                return new Progress(kind.label, xp, 0, 50_000_000, 0);
            case XP100:
                return new Progress(kind.label, xp, 0, 100_000_000, 0);
            case XP200:
                return new Progress(kind.label, xp, 0, Experience.MAX_SKILL_XP, 0);
            default:
                throw new AssertionError(kind);
        }
    }

    static final class Progress
    {
        final String label;
        final String description;
        final long current;
        final long target;
        final long remaining;
        final long requiredRate;
        final double fraction;
        final boolean reached;

        private Progress(String label, long current, long base, long target, int minutes)
        {
            this.label = label;
            this.current = current;
            this.target = target;
            description = String.format(Locale.US, "%s (%,d XP)", label, target);
            remaining = Math.max(0, target - current);
            reached = remaining == 0;
            fraction = Math.min(1, (current - base) / (double) (target - base));
            requiredRate = minutes == 0 ? 0 : (remaining * 60 + minutes - 1) / minutes;
        }
    }
}
