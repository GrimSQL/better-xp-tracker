package com.rollingxp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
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

    static int index(Skill skill)
    {
        return skill == TOTAL ? SKILLS : skill.ordinal();
    }

    // Keep an extra hour for timers that cross the left edge of the longest window.
    private static final long RETENTION = Period.MONTH.millis + Period.HOUR.millis;
    private static final long RESET_RETENTION = 2 * Period.MONTH.millis;
    private final Map<Skill, Series> gains = new HashMap<>();
    private final EnumMap<Skill, Long> resets = new EnumMap<>(Skill.class);
    private final List<Session> sessions = new ArrayList<>();
    private final ArchivedTimer oldOnline = new ArchivedTimer();
    private boolean missingTimers;
    private long archivedThrough = Long.MIN_VALUE;
    private Session active;
    private Archive archive = new Archive(this::totalThrough);

    private long totalThrough(Skill skill, long time)
    {
        Series series = gains.get(skill);
        return series == null ? 0 : series.total(series.through(time));
    }

    void sample(long now, int[] deltas)
    {
        boolean newSession = active == null || now - active.end > 10_000 || now < active.end;
        if (newSession)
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
        archive.sample(now, deltas, newSession);
    }

    void disconnect()
    {
        active = null;
    }

    // Only the live counters are rebased. The original drops remain available to undo,
    // full-period breakdowns, calendar goals and the records archive.
    void reset(Skill skill, long now, boolean undo)
    {
        if (undo)
        {
            resets.remove(skill);
        }
        else
        {
            resets.put(skill, now);
        }
    }

    private long cutoff(Skill skill)
    {
        return resets.getOrDefault(skill, Long.MIN_VALUE);
    }

    Snapshot snapshot(long now, int pauseMinutes)
    {
        return snapshot(now, pauseMinutes, null);
    }

    Snapshot snapshot(long now, int pauseMinutes, int[] currentXp)
    {
        return snapshot(now, pauseMinutes, currentXp, active);
    }

    // Preserve the last skill ordering without reopening a session or running a timer.
    Snapshot frozen(long now, int pauseMinutes, int[] currentXp)
    {
        Session last = sessions.isEmpty() ? null : sessions.get(sessions.size() - 1);
        return snapshot(now, pauseMinutes, currentXp, last);
    }

    private Snapshot snapshot(long now, int pauseMinutes, int[] currentXp, Session displayed)
    {
        resets.values().removeIf(t -> t <= now - RESET_RETENTION);
        Snapshot result = new Snapshot(currentXp, archive.snapshot(), now, resets);
        result.pauseMinutes = pauseMinutes;
        for (Map.Entry<Skill, Series> entry : gains.entrySet())
        {
            Series series = entry.getValue();
            series.indexTime(pauseMinutes * 60_000L);
            int column = index(entry.getKey());
            int to = series.through(now);
            if (to == 0)
            {
                result.lastGain[column] = result.archive.lastGainBucket(entry.getKey());
                continue;
            }
            Gain last = series.entries.get(to - 1);
            long reset = cutoff(entry.getKey());
            result.lastGain[column] = last.time;
            result.running[column] = last.time > reset && last.session == displayed && now - last.time < series.timeout;
            if (result.running[column])
            {
                long from = Math.max(reset, Math.max(now - 60_000, displayed.start - 1));
                result.recentXp[column] = series.total(to) - series.total(series.through(from));
            }
        }
        result.since = result.firstSeen();
        for (Period period : Period.values())
        {
            if (period == Period.ALL_TIME)
            {
                result.charts[period.ordinal()] = extended(period, result.archive, result.firstSeen(), now, period.intervals);
                continue;
            }
            long start = now - period.millis;
            Timeline timeline = start < archivedThrough + Period.HOUR.millis
                ? extended(period, result.archive, start, now, period.intervals)
                : timeline(period, start, now, period.intervals);
            result.charts[period.ordinal()] = timeline;
            if (start - period.millis >= result.since)
            {
                result.before[period.ordinal()] = period == Period.MONTH
                    ? extended(period, result.archive, start - period.millis, start, period.intervals)
                    : timeline(period, start - period.millis, start, period.intervals);
            }
            for (Map.Entry<Skill, Series> entry : gains.entrySet())
            {
                Series series = entry.getValue();
                int skill = index(entry.getKey());
                long reset = cutoff(entry.getKey());
                int from = series.through(Math.max(start, reset));
                int to = series.through(now);
                if (entry.getKey() != TOTAL && to - from >= 5 && series.consistent(from, to))
                {
                    result.actionCounts[period.ordinal()][skill] = to - from;
                }
            }
        }
        return result;
    }

    private Timeline timeline(Period period, long start, long end, int bins)
    {
        Timeline line = new Timeline(period, start, end, bins);
        for (Map.Entry<Skill, Long> reset : resets.entrySet())
        {
            if (reset.getValue() > start)
            {
                line.clip(index(reset.getKey()), reset.getValue(), sessions);
            }
        }
        for (Map.Entry<Skill, Series> entry : gains.entrySet())
        {
            Series series = entry.getValue();
            int from = series.through(start);
            if (from != series.entries.size() || from > 0 && series.entries.get(from - 1).time + series.timeout > start)
            {
                line.plot(index(entry.getKey()), series, from, cutoff(entry.getKey()));
            }
        }
        for (Session session : sessions)
        {
            if (session.end > start && session.start < end)
            {
                line.record(session);
            }
        }
        return line;
    }

    // All time and the previous month can include data older than the exact rolling history.
    private Timeline extended(Period period, Archive.Snapshot saved, long start, long end, int bins)
    {
        Timeline line = new Timeline(period, start, end, bins);
        line.missingTimers = missingTimers && start <= archivedThrough;
        if (end > start)
        {
            long before = oldOnline.through(start, 0);
            for (int i = 0; i < bins; i++)
            {
                long next = oldOnline.through(line.boundary(i + 1), 0);
                line.online[i] = next - before;
                line.loggedIn += next - before;
                before = next;
            }
            for (Session session : sessions)
            {
                if (session.end > start && session.start < end)
                {
                    line.record(session);
                }
            }
        }
        for (Map.Entry<Skill, Series> entry : gains.entrySet())
        {
            Skill skill = entry.getKey();
            Series series = entry.getValue();
            int column = index(skill);
            boolean includeFirst = period == Period.ALL_TIME && start <= saved.firstSeen();
            int from = includeFirst ? 0 : series.through(start);
            line.plot(column, series, from, Long.MIN_VALUE);
            if (start > archivedThrough + Period.HOUR.millis)
            {
                continue;
            }
            // Only the expired share comes from the archive. A 15-minute bucket
            // straddling the cutoff may also contain drops still in the live series.
            long retained = series.total(series.entries.size()) - series.base;
            long expired = saved.gained(skill, Long.MIN_VALUE, Long.MAX_VALUE) - retained;
            long base = includeFirst ? 0 : Math.min(expired, saved.gained(skill, Long.MIN_VALUE, start));
            long previous = base;
            long elapsed = series.oldActive.through(start, series.timeout);
            for (int i = 0; i < bins; i++)
            {
                long right = line.boundary(i + 1);
                long amount = right >= archivedThrough ? expired
                    : Math.min(expired, saved.gained(skill, Long.MIN_VALUE, right));
                line.cumulative[column][i] += amount - base;
                line.intervalXp[column][i] += amount - previous;
                previous = amount;
                long next = series.oldActive.through(right, series.timeout);
                line.active[column][i] += next - elapsed;
                line.trained[column] += next - elapsed;
                elapsed = next;
            }
            line.fullXp[column] += previous - base;
        }
        return line;
    }

    AnalysisQuery.Result query(long start, long end, int bins, boolean online, boolean pause)
    {
        return query(start, end, bins, online, pause, false);
    }

    AnalysisQuery.Result query(long start, long end, int bins, boolean online, boolean pause, boolean lifetime)
    {
        if (end < start || bins < 1 || bins > 4096 || !lifetime && (end == start || end - start > RETENTION))
        {
            throw new IllegalArgumentException("Invalid graph range");
        }
        Timeline line = lifetime || start < archivedThrough + Period.HOUR.millis
            ? extended(lifetime ? Period.ALL_TIME : null, archive.snapshot(), start, end, bins)
            : timeline(null, start, end, bins);
        long[][] rates = new long[SKILLS + 1][bins];
        long[] times = new long[SKILLS + 1];
        for (int skill = 0; skill <= SKILLS; skill++)
        {
            if (line.cumulative[skill] == null)
            {
                line.cumulative[skill] = new long[bins];
            }
            for (int i = 0; i < bins; i++)
            {
                rates[skill][i] = line.intervalRate(skill, i, online, pause);
            }
            times[skill] = line.duration(skill, online, pause);
        }
        return new AnalysisQuery.Result(start, end, bins, line.cumulative, rates, times, line.fullXp);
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
        private final long[] fullXp = new long[SKILLS + 1];
        private final long[] starts = new long[SKILLS + 1];
        private final long[][] clippedOnline = new long[SKILLS + 1][];
        private final long[] clippedDuration = new long[SKILLS + 1];

        private final long end;
        private final int bins;
        private final long[] trained = new long[SKILLS + 1];
        private long loggedIn;
        private boolean missingTimers;

        Timeline(Period period, long start, long end, int bins)
        {
            this.period = period;
            this.start = start;
            this.end = end;
            this.bins = bins;
            online = new long[bins];
            java.util.Arrays.fill(starts, start);
        }

        long boundary(int i)
        {
            return start + (end - start) * i / bins;
        }

        private void clip(int skill, long reset, List<Session> sessions)
        {
            starts[skill] = Math.min(end, reset);
            long[] times = clippedOnline[skill] = new long[bins];
            if (reset >= end)
            {
                return;
            }
            for (Session session : sessions)
            {
                if (session.end > reset && session.start < end)
                {
                    clippedDuration[skill] += record(session, reset, times);
                }
            }
        }

        private void record(Session session)
        {
            loggedIn += record(session, start, online);
        }

        private long record(Session session, long since, long[] times)
        {
            long total = 0;
            long begin = Math.max(since, session.start);
            int first = (int) ((begin - start) * bins / (end - start));
            for (int i = first; i < bins; i++)
            {
                long left = boundary(i);
                if (left >= session.end)
                {
                    break;
                }
                long overlap = Math.max(0, Math.min(session.end, boundary(i + 1)) - Math.max(begin, left));
                times[i] += overlap;
                total += overlap;
            }
            return total;
        }

        private void plot(int skill, Series series, int from, long reset)
        {
            fullXp[skill] = series.total(series.through(end)) - series.total(from);
            if (reset >= end)
            {
                return;
            }
            int baseline = reset == Long.MIN_VALUE ? 0 : series.through(reset);
            from = Math.max(from, baseline);
            cumulative[skill] = new long[bins];
            intervalXp[skill] = new long[bins];
            active[skill] = new long[bins];
            long elapsed = series.activeSince(start, from, baseline);
            long previous = series.total(from);
            for (int i = 0; i < bins; i++)
            {
                long end = boundary(i + 1);
                if (end <= reset)
                {
                    continue;
                }
                int count = series.through(end);
                cumulative[skill][i] = series.total(count) - series.total(from);
                // A drop exactly on a divider starts its timer in the interval to the right.
                // Count it there for rates, while the cumulative curve shows the value at end.
                int rateEnd = count;
                if (i + 1 < bins)
                {
                    while (rateEnd > from && series.entries.get(rateEnd - 1).time == end)
                    {
                        rateEnd--;
                    }
                }
                intervalXp[skill][i] = series.total(rateEnd) - previous;
                previous = series.total(rateEnd);
                long next = series.activeSince(end, count, baseline);
                active[skill][i] = next - elapsed;
                trained[skill] += next - elapsed;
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
            return intervalRate(index(skill), i, playing, idle);
        }

        private long intervalRate(int skill, int i, boolean playing, boolean idle)
        {
            if (missingTimers && playing)
            {
                return -1;
            }
            long[] times = active[skill];
            long[] logged = clippedOnline[skill] == null ? online : clippedOnline[skill];
            long time = !playing ? boundary(i + 1) - Math.max(starts[skill], boundary(i))
                : !idle ? logged[i] : times == null ? 0 : times[i];
            long[] gains = intervalXp[skill];
            long delta = gains == null ? 0 : gains[i];
            return AnalysisQuery.Result.hourly(delta, time);
        }

        private long duration(int skill, boolean playing, boolean idle)
        {
            if (missingTimers && playing)
            {
                return 0;
            }
            if (!playing || idle)
            {
                return playing ? trained[skill] : end - starts[skill];
            }
            return clippedOnline[skill] == null ? loggedIn : clippedDuration[skill];
        }

        private long average(Skill skill, boolean playing, boolean idle)
        {
            return AnalysisQuery.Result.hourly(gained(skill, bins - 1), duration(index(skill), playing, idle));
        }
    }

    static final class Snapshot
    {
        private final Timeline[] charts = new Timeline[Period.values().length];
        private final Timeline[] before = new Timeline[Period.values().length];
        private final int[][] actionCounts = new int[Period.values().length][SKILLS + 1];
        private final int[] currentXp;
        private final boolean[] running = new boolean[SKILLS + 1];
        private final long[] lastGain = new long[SKILLS + 1];
        private final long[] recentXp = new long[SKILLS + 1];
        private final Archive.Snapshot archive;
        private final EnumMap<Skill, Long> resets;
        private final long dayStart;
        private final long weekStart;
        long since;
        final long now;
        String profile;
        private int pauseMinutes;

        int pauseMinutes() { return pauseMinutes; }

        Snapshot(int[] currentXp, Archive.Snapshot archive, long now, EnumMap<Skill, Long> resets)
        {
            this.resets = new EnumMap<>(resets);
            this.currentXp = currentXp == null ? null : currentXp.clone();
            this.archive = archive;
            this.now = now;
            ZoneId zone = ZoneId.systemDefault();
            LocalDate day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
            dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli();
            weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(zone).toInstant().toEpochMilli();
        }

        String profile() { return profile; }
        long resetAt(Skill skill) { return resets.getOrDefault(skill, Long.MIN_VALUE); }
        boolean sameResets(Snapshot other) { return resets.equals(other.resets); }
        long firstSeen() { return Math.min(now, archive.firstSeen()); }
        boolean missingTimers(Period period) { return timeline(period).missingTimers; }
        boolean resetIn(Period period, Skill skill) { return period != Period.ALL_TIME && resetAt(skill) > now - period.millis; }
        long fullXp(Period period, Skill skill) { return timeline(period).fullXp[index(skill)]; }
        Archive.Snapshot archive() { return archive; }
        long today(Skill skill) { return archive.gained(skill, dayStart, now + 1); }
        long thisWeek(Skill skill) { return archive.gained(skill, weekStart, now + 1); }
        Timeline timeline(Period period) { return charts[period.ordinal()]; }
        Timeline previousTimeline(Period period) { return before[period.ordinal()]; }

        int currentXp(Skill skill)
        {
            return currentXp == null ? -1 : currentXp[skill.ordinal()];
        }

        long gained(Period period, Skill skill)
        {
            return timeline(period).gained(skill, period.intervals - 1);
        }

        long onlineMillis(Period period)
        {
            return timeline(period).loggedIn;
        }

        boolean running(Skill skill)
        {
            return running[index(skill)];
        }

        Comparator<Skill> skillOrder(Period period, RollingXpConfig.SkillOrder order)
        {
            Comparator<Skill> gains = Comparator.comparingLong((Skill s) -> gained(period, s)).reversed();
            if (order == RollingXpConfig.SkillOrder.MOST_RECENT)
            {
                return Comparator.comparingLong((Skill s) -> lastGain[index(s)]).reversed().thenComparing(gains);
            }
            if (order == RollingXpConfig.SkillOrder.MOST_XP)
            {
                return gains;
            }
            return Comparator.comparing((Skill s) -> !running(s))
                .thenComparing(Comparator.comparingLong((Skill s) -> recentXp[index(s)]).reversed())
                .thenComparing(gains);
        }

        long duration(Period period, Skill skill, boolean loggedIn, boolean autoPause)
        {
            return timeline(period).duration(index(skill), loggedIn, autoPause);
        }

        long rate(Period period, Skill skill, boolean loggedIn, boolean autoPause)
        {
            return Math.max(0, timeline(period).average(skill, loggedIn, autoPause));
        }

        double trend(Period period, Skill skill, boolean online, boolean idle)
        {
            Timeline previous = previousTimeline(period);
            if (previous == null || resetAt(skill) > previous.start || previous.duration(index(skill), online, idle) < 60_000
                || duration(period, skill, online, idle) < 60_000)
            {
                return Double.NaN;
            }
            long baseline = previous.average(skill, online, idle);
            return baseline <= 0 ? Double.NaN : 100.0 * (rate(period, skill, online, idle) - baseline) / baseline;
        }

        int actions(Period period, Skill skill)
        {
            return actionCounts[period.ordinal()][index(skill)];
        }

        double xpPerAction(Period period, Skill skill)
        {
            int count = actions(period, skill);
            return count == 0 ? Double.NaN : (double) gained(period, skill) / count;
        }

        long bestRate(Skill skill)
        {
            Archive.Record best = archive.best(skill, Period.FIVE_MINUTES);
            return best == null ? 0 : best.xp * 12;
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
        final ArchivedTimer oldActive = new ArchivedTimer();
        final List<Gain> entries = new ArrayList<>();
        long base;
        long timeout;
        int indexed;
        int equalSince;
        int stableSince;

        void add(long time, long amount, Session session)
        {
            long sum = total(entries.size()) + amount;
            entries.add(new Gain(time, sum, session));
        }

        // XP-bearing ticks only approximate actions. Suppress rates for variable drops.
        boolean consistent(int from, int to)
        {
            return to == indexed && from >= stableSince;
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
                long delta = gain.sum - total(indexed);
                if (indexed == 0)
                {
                    equalSince = stableSince = 0;
                }
                else if (delta != total(indexed) - total(indexed - 1))
                {
                    // A change of one can be XP rounding. Keep the longest two-value suffix.
                    int last = equalSince - 1;
                    if (Math.abs(delta - (total(indexed) - total(indexed - 1))) > 1)
                    {
                        stableSince = indexed;
                    }
                    else if (last >= 0 && delta != total(last + 1) - total(last))
                    {
                        stableSince = equalSince;
                    }
                    equalSince = indexed;
                }
                indexed++;
            }
        }

        // A pre-reset timer cannot carry idle time into the new measurement.
        long activeSince(long time, int count, int baseline)
        {
            return count <= baseline ? 0 : elapsed(time, count) - entries.get(baseline).elapsedBefore;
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
        archive.freezeRecords();
        long cutoff = now - RETENTION;
        archivedThrough = Math.max(archivedThrough, cutoff);
        for (Session session : sessions)
        {
            if (session.end <= cutoff)
            {
                oldOnline.add(session.start, session.end);
            }
        }
        sessions.removeIf(s -> s.end <= cutoff);
        for (Series series : gains.values())
        {
            int expired = series.through(cutoff);
            for (int i = 0; i < expired; i++)
            {
                Gain gain = series.entries.get(i);
                long stop = gain.session.end;
                if (i + 1 < series.entries.size())
                {
                    stop = Math.min(stop, series.entries.get(i + 1).time);
                }
                series.oldActive.add(gain.time, stop);
            }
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
        out.writeUTF("RollingXP2");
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
        archive.write(out);
        // Optional trailer. Existing RollingXP2 files end immediately after the archive.
        out.writeByte(resets.size());
        for (Map.Entry<Skill, Long> reset : resets.entrySet())
        {
            out.writeUTF(reset.getKey().name());
            out.writeLong(reset.getValue());
        }
        out.writeByte(1);
        out.writeBoolean(missingTimers);
        out.writeLong(archivedThrough);
        oldOnline.write(out);
        out.writeByte(gains.size());
        for (Map.Entry<Skill, Series> entry : gains.entrySet())
        {
            out.writeUTF(entry.getKey() == TOTAL ? "TOTAL" : entry.getKey().name());
            entry.getValue().oldActive.write(out);
        }
    }

    // Version 1 stored one series per skill. Replay them in time order once on upgrade,
    // preserving the session boundaries even when the original file is older than two weeks.
    private void importLegacy()
    {
        int[] positions = new int[SKILLS];
        int[] deltas = new int[SKILLS];
        for (Session session : sessions)
        {
            long time = session.start;
            while (true)
            {
                long next = session.end;
                for (Map.Entry<Skill, Series> entry : gains.entrySet())
                {
                    if (entry.getKey() == TOTAL)
                    {
                        continue;
                    }
                    Series series = entry.getValue();
                    int column = index(entry.getKey());
                    int position = positions[column];
                    while (position < series.entries.size() && series.entries.get(position).time <= time)
                    {
                        position++;
                    }
                    deltas[column] = (int) (series.total(position) - series.total(positions[column]));
                    positions[column] = position;
                    if (position < series.entries.size())
                    {
                        next = Math.min(next, series.entries.get(position).time);
                    }
                }
                archive.sample(time, deltas, time == session.start);
                if (time == session.end)
                {
                    break;
                }
                time = next;
            }
        }
    }

    static History read(DataInputStream in, long now) throws IOException
    {
        History history = new History();
        String format = in.readUTF();
        boolean legacy = "RollingXP1".equals(format);
        if (!legacy && !"RollingXP2".equals(format))
        {
            throw new IOException("Unknown XP history format");
        }
        int sessions = in.readInt();
        if (sessions < 0 || sessions > 3_000_000)
        {
            throw new IOException("Invalid number of sessions");
        }
        long lastEnd = Long.MIN_VALUE;
        for (int i = 0; i < sessions; i++)
        {
            long start = in.readLong();
            long end = in.readLong();
            if (start < lastEnd || end < start)
            {
                throw new IOException("Invalid XP session");
            }
            lastEnd = end;
            if (start <= now)
            {
                history.sessions.add(new Session(start, Math.min(now, end)));
            }
        }
        int skills = in.readInt();
        if (skills < 0 || skills > SKILLS + 1)
        {
            throw new IOException("Invalid skill count");
        }
        for (int i = 0; i < skills; i++)
        {
            String name = in.readUTF();
            Skill skill = "TOTAL".equals(name) ? TOTAL : Skill.valueOf(name);
            Series series = new Series();
            int size = in.readInt();
            if (size < 0 || size > 5_000_000 || history.gains.containsKey(skill))
            {
                throw new IOException("Invalid XP series");
            }
            long previousTime = Long.MIN_VALUE;
            long previousSum = 0;
            int session = 0;
            for (int j = 0; j < size; j++)
            {
                long time = in.readLong();
                long sum = in.readLong();
                if (time < previousTime || sum <= previousSum)
                {
                    throw new IOException("Unordered XP history");
                }
                previousTime = time;
                previousSum = sum;
                if (time <= now)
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
        if (legacy)
        {
            history.importLegacy();
        }
        else
        {
            history.archive = Archive.read(in, history::totalThrough);
            int count = in.read();
            if (count > SKILLS)
            {
                throw new IOException("Invalid skill reset count");
            }
            for (int i = 0; i < count; i++)
            {
                Skill skill = Skill.valueOf(in.readUTF());
                long time = in.readLong();
                if (time <= now && time > now - RESET_RETENTION)
                {
                    history.resets.put(skill, time);
                }
            }
            int timerFormat = in.read();
            if (timerFormat == 1)
            {
                history.missingTimers = in.readBoolean();
                history.archivedThrough = in.readLong();
                history.oldOnline.read(in);
                int clocks = in.readUnsignedByte();
                if (clocks != skills)
                {
                    throw new IOException("Invalid archived skill count");
                }
                for (int i = 0; i < clocks; i++)
                {
                    String name = in.readUTF();
                    Series series = history.gains.get("TOTAL".equals(name) ? TOTAL : Skill.valueOf(name));
                    if (series == null)
                    {
                        throw new IOException("Unknown archived skill");
                    }
                    series.oldActive.read(in);
                }
            }
            else if (timerFormat == -1)
            {
                // A pre-upgrade file can contain XP from already discarded sessions.
                Archive.Snapshot saved = history.archive.snapshot();
                long first = history.sessions.isEmpty() ? now : history.sessions.get(0).start;
                history.missingTimers = saved.firstSeen() < first
                    || saved.gained(TOTAL, Long.MIN_VALUE, Long.MAX_VALUE) > history.totalThrough(TOTAL, now);
                if (history.missingTimers)
                {
                    long last = history.sessions.isEmpty() ? now : history.sessions.get(history.sessions.size() - 1).end;
                    history.archivedThrough = last - 2 * Period.WEEK.millis - Period.HOUR.millis;
                }
            }
            else
            {
                throw new IOException("Unsupported archived timers");
            }
        }
        history.prune(now);
        return history;
    }
}
