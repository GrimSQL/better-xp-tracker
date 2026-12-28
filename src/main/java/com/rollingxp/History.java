package com.rollingxp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.runelite.api.Skill;

// Confined to the background queue. Entries at the left edge of (now - window, now] expire.
final class History
{
    // RuneLite has no enum entry for total XP. Reserve the last column for it.
    static final Skill TOTAL = null;
    private static final int SKILLS = Skill.values().length;

    private static int index(Skill skill)
    {
        return skill == TOTAL ? SKILLS : skill.ordinal();
    }

    // Keep an extra hour for timers that cross the left edge of the longest window.
    private static final long RETENTION = Period.WEEK.millis + Period.HOUR.millis;
    private final Map<Skill, Series> gains = new HashMap<>();
    private final List<Session> sessions = new ArrayList<>();
    private Session active;

    void sample(long now, int[] deltas)
    {
        if (active == null || now - active.end > 10_000 || now < active.end)
        {
            active = new Session(now, now);
            sessions.add(active);
        }
        active.end = now;
        long overall = 0;
        for (Skill skill : Skill.values())
        {
            int amount = deltas[index(skill)];
            if (amount > 0)
            {
                gains.computeIfAbsent(skill, k -> new Series()).add(now, amount, active);
                overall += amount;
            }
        }
        if (overall > 0)
        {
            gains.computeIfAbsent(TOTAL, k -> new Series()).add(now, overall, active);
        }
    }

    void disconnect()
    {
        active = null;
    }

    Snapshot snapshot(long now, int pauseMinutes)
    {
        return snapshot(now, pauseMinutes, null);
    }

    Snapshot snapshot(long now, int pauseMinutes, int[] currentXp)
    {
        Snapshot result = new Snapshot(currentXp);
        for (Series series : gains.values())
        {
            series.indexTime(pauseMinutes * 60_000L);
        }
        for (Period period : Period.values())
        {
            long start = now - period.millis;
            Timeline timeline = new Timeline(period, start);
            result.charts[period.ordinal()] = timeline;
            for (Map.Entry<Skill, Series> entry : gains.entrySet())
            {
                Series series = entry.getValue();
                int skill = index(entry.getKey());
                int from = series.through(start);
                int to = series.through(now);
                result.xp[period.ordinal()][skill] = series.total(to) - series.total(from);
                result.trained[period.ordinal()][skill] = series.elapsed(now, to) - series.elapsed(start, from);
                if (to > from)
                {
                    timeline.plot(skill, series, from);
                }
                if (to > 0)
                {
                    Gain last = series.entries.get(to - 1);
                    result.running[skill] = last.session == active && now - last.time < series.timeout;
                }
            }
            for (Session session : sessions)
            {
                if (session.end > start && session.start < now)
                {
                    timeline.record(session);
                }
            }
            for (long time : timeline.online)
            {
                result.online[period.ordinal()] += time;
            }
        }
        result.since = sessions.isEmpty() ? now : sessions.get(0).start;
        result.now = now;
        return result;
    }

    // Sample the same prefix sums as the table. The UI never reads the mutable event lists.
    static final class Timeline
    {
        final Period period;
        final long start;
        private final long[] online;
        private final long[][] cumulative = new long[SKILLS + 1][];
        private final long[][] intervalXp = new long[SKILLS + 1][];
        private final long[][] active = new long[SKILLS + 1][];

        Timeline(Period period, long start)
        {
            this.period = period;
            this.start = start;
            online = new long[period.intervals];
        }

        private void record(Session session)
        {
            long step = period.intervalMillis;
            int first = (int) (Math.max(0, session.start - start) / step);
            for (int i = first; i < period.intervals; i++)
            {
                long left = start + i * step;
                if (left >= session.end)
                {
                    break;
                }
                online[i] += Math.min(session.end, left + step) - Math.max(session.start, left);
            }
        }

        private void plot(int skill, Series series, int from)
        {
            cumulative[skill] = new long[period.intervals];
            intervalXp[skill] = new long[period.intervals];
            active[skill] = new long[period.intervals];
            long elapsed = series.elapsed(start, from);
            long previous = series.total(from);
            for (int i = 0; i < period.intervals; i++)
            {
                long end = start + (i + 1) * period.intervalMillis;
                int count = series.through(end);
                cumulative[skill][i] = series.total(count) - series.total(from);
                // A drop exactly on a divider starts its timer in the interval to the right.
                // Count it there for rates, while the cumulative curve shows the value at end.
                int rateEnd = count;
                if (i + 1 < period.intervals)
                {
                    while (rateEnd > from && series.entries.get(rateEnd - 1).time == end)
                    {
                        rateEnd--;
                    }
                }
                intervalXp[skill][i] = series.total(rateEnd) - previous;
                previous = series.total(rateEnd);
                long next = series.elapsed(end, count);
                active[skill][i] = next - elapsed;
                elapsed = next;
            }
        }

        long gained(Skill skill, int i)
        {
            long[] points = cumulative[index(skill)];
            return points == null || i < 0 ? 0 : points[i];
        }

        // A missing denominator is a gap, distinct from a measured zero.
        long rate(Skill skill, int i, boolean playing, boolean idle)
        {
            long[] times = active[index(skill)];
            long time = !playing ? period.intervalMillis : !idle ? online[i] : times == null ? 0 : times[i];
            long[] gains = intervalXp[index(skill)];
            long delta = gains == null ? 0 : gains[i];
            return time == 0 ? -1 : Math.round(delta * 3_600_000.0 / time);
        }
    }

    static final class Snapshot
    {
        private final Timeline[] charts = new Timeline[Period.values().length];
        private final int[] currentXp;
        private final long[][] xp = new long[Period.values().length][SKILLS + 1];
        private final long[] online = new long[Period.values().length];
        private final long[][] trained = new long[Period.values().length][SKILLS + 1];
        private final boolean[] running = new boolean[SKILLS + 1];
        long since;
        long now;

        Snapshot(int[] currentXp)
        {
            this.currentXp = currentXp == null ? null : currentXp.clone();
        }

        Timeline timeline(Period period)
        {
            return charts[period.ordinal()];
        }

        int currentXp(Skill skill)
        {
            return currentXp == null ? -1 : currentXp[skill.ordinal()];
        }

        long gained(Period period, Skill skill)
        {
            return xp[period.ordinal()][index(skill)];
        }

        long onlineMillis(Period period)
        {
            return online[period.ordinal()];
        }

        boolean running(Skill skill)
        {
            return running[index(skill)];
        }

        long duration(Period period, Skill skill, boolean loggedIn, boolean autoPause)
        {
            if (!loggedIn)
            {
                return period.millis;
            }
            return autoPause ? trained[period.ordinal()][index(skill)] : onlineMillis(period);
        }

        long rate(Period period, Skill skill, boolean loggedIn, boolean autoPause)
        {
            long duration = duration(period, skill, loggedIn, autoPause);
            return duration == 0 ? 0 : Math.round(gained(period, skill) * 3_600_000.0 / duration);
        }
    }

    private static final class Session
    {
        final long start;
        long end;

        Session(long start, long end)
        {
            this.start = start;
            this.end = end;
        }
    }

    // Prefix sums make each window two binary searches, even after a week of training.
    private static final class Series
    {
        final List<Gain> entries = new ArrayList<>();
        long base;
        long timeout;
        int indexed;

        void add(long time, long amount, Session session)
        {
            long sum = total(entries.size()) + amount;
            entries.add(new Gain(time, sum, session));
        }

        long total(int count)
        {
            return count == 0 ? base : entries.get(count - 1).sum;
        }

        int through(long time)
        {
            int low = 0;
            int high = entries.size();
            while (low < high)
            {
                int mid = (low + high) >>> 1;
                if (entries.get(mid).time <= time)
                {
                    low = mid + 1;
                }
                else
                {
                    high = mid;
                }
            }
            return low;
        }

        // The current interval can grow until the next drop, logout or idle deadline.
        // Only a new timeout needs a full replay. Otherwise extend the index incrementally.
        void indexTime(long value)
        {
            if (timeout != value)
            {
                timeout = value;
                indexed = 0;
            }
            while (indexed < entries.size())
            {
                Gain gain = entries.get(indexed);
                gain.elapsedBefore = elapsed(gain.time, indexed);
                indexed++;
            }
        }

        long elapsed(long time, int count)
        {
            if (count == 0)
            {
                return 0;
            }
            Gain last = entries.get(count - 1);
            long end = Math.min(time, last.session.end);
            return last.elapsedBefore + Math.min(timeout, end - last.time);
        }
    }

    private static final class Gain
    {
        final long time;
        final long sum;
        final Session session;
        long elapsedBefore;

        Gain(long time, long sum, Session session)
        {
            this.time = time;
            this.sum = sum;
            this.session = session;
        }
    }

    void prune(long now)
    {
        long cutoff = now - RETENTION;
        sessions.removeIf(s -> s.end <= cutoff);
        for (Series series : gains.values())
        {
            int expired = series.through(cutoff);
            series.base = series.total(expired);
            series.entries.subList(0, expired).clear();
            if (expired > 0)
            {
                series.indexed = 0;
            }
        }
    }

    void write(DataOutputStream out) throws IOException
    {
        out.writeUTF("RollingXP1");
        out.writeInt(sessions.size());
        for (Session session : sessions)
        {
            out.writeLong(session.start);
            out.writeLong(session.end);
        }
        out.writeInt(gains.size());
        for (Map.Entry<Skill, Series> entry : gains.entrySet())
        {
            out.writeUTF(entry.getKey() == TOTAL ? "TOTAL" : entry.getKey().name());
            List<Gain> list = entry.getValue().entries;
            out.writeInt(list.size());
            for (Gain gain : list)
            {
                out.writeLong(gain.time);
                out.writeLong(gain.sum - entry.getValue().base);
            }
        }
    }

    static History read(DataInputStream in, long now) throws IOException
    {
        History history = new History();
        if (!"RollingXP1".equals(in.readUTF()))
        {
            throw new IOException("Unknown XP history format");
        }
        int sessions = in.readInt();
        for (int i = 0; i < sessions; i++)
        {
            long start = in.readLong();
            long end = in.readLong();
            if (start <= now && end > now - RETENTION)
            {
                history.sessions.add(new Session(start, Math.min(now, end)));
            }
        }
        int skills = in.readInt();
        for (int i = 0; i < skills; i++)
        {
            String name = in.readUTF();
            Skill skill = "TOTAL".equals(name) ? TOTAL : Skill.valueOf(name);
            Series series = new Series();
            int size = in.readInt();
            int session = 0;
            for (int j = 0; j < size; j++)
            {
                long time = in.readLong();
                long sum = in.readLong();
                if (time <= now - RETENTION)
                {
                    series.base = sum;
                }
                else if (time <= now)
                {
                    while (session < history.sessions.size() && history.sessions.get(session).end < time)
                    {
                        session++;
                    }
                    if (session == history.sessions.size() || history.sessions.get(session).start > time)
                    {
                        throw new IOException("XP outside recorded session");
                    }
                    series.entries.add(new Gain(time, sum, history.sessions.get(session)));
                }
            }
            history.gains.put(skill, series);
        }
        history.prune(now);
        return history;
    }
}
