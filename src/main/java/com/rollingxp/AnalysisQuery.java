package com.rollingxp;

import java.util.function.Consumer;
import net.runelite.api.Skill;

/** Reads a range on the tracker queue and returns only immutable numbers to Swing. */
@FunctionalInterface
interface AnalysisQuery
{
    void request(long start, long end, int bins, boolean online, boolean pause, boolean lifetime, Consumer<Result> callback);

    final class Result
    {
        final long start;
        final long end;
        final int bins;
        private final long[][] xp;
        private final long[][] rates;
        private final long[] times;
        private final long[] fullXp;

        Result(long start, long end, int bins, long[][] xp, long[][] rates, long[] times, long[] fullXp)
        {
            this.start = start;
            this.end = end;
            this.bins = bins;
            this.xp = xp;
            this.rates = rates;
            this.times = times;
            this.fullXp = fullXp;
        }

        long fullXp(Skill skill) { return fullXp[History.index(skill)]; }

        long gained(Skill skill)
        {
            return cumulative(skill, bins - 1);
        }

        long duration(Skill skill)
        {
            return times[History.index(skill)];
        }

        long rate(Skill skill)
        {
            return hourly(gained(skill), duration(skill));
        }

        long cumulative(Skill skill, int bin)
        {
            return bin < 0 ? 0 : xp[History.index(skill)][bin];
        }

        long rate(Skill skill, int bin)
        {
            return rates[History.index(skill)][bin];
        }

        static long hourly(long gain, long time)
        {
            return time <= 0 ? -1 : Math.round(gain * 3_600_000.0 / time);
        }
    }
}
