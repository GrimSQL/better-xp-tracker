package com.rollingxp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.Skill;

// Owned by History. Reuse its exact prefix sums until a winning curve is frozen.
final class Archive
{
    private static final Skill[] SKILLS = Skill.values();
    private static final int TOTAL = SKILLS.length;
    private static final Period[] WINDOWS = {
        Period.FIVE_MINUTES, Period.HALF_HOUR, Period.HOUR, Period.DAY, Period.WEEK
    };
    private static final int SESSION = WINDOWS.length;
    private static final int STRIDE = SESSION + 1;
    private static final long BUCKET = 15 * 60_000L;

    interface Totals
    {
        long through(Skill skill, long time);
    }

    private final Totals totals;
    private final List<Bucket> closed = new ArrayList<>();
    private Bucket[] published = new Bucket[0];
    private Bucket current;
    private final long[] sessionXp = new long[TOTAL + 1];
    private long sessionStart;
    private long firstSeen = Long.MAX_VALUE;
    private final Slot[] slots = new Slot[(TOTAL + 1) * STRIDE];

    Archive(Totals totals)
    {
        this.totals = totals;
        Arrays.setAll(slots, i -> new Slot());
    }

    private static int index(Skill skill)
    {
        return skill == null ? TOTAL : skill.ordinal();
    }

    void sample(long time, int[] deltas, boolean newSession)
    {
        if (newSession || firstSeen == Long.MAX_VALUE)
        {
            sessionStart = time;
            Arrays.fill(sessionXp, 0);
        }
        firstSeen = Math.min(firstSeen, time);
        long total = 0;
        for (int i = 0; i <= TOTAL; i++)
        {
            long gain = i == TOTAL ? total : Math.max(0, deltas[i]);
            if (gain != 0)
            {
                if (i != TOTAL)
                {
                    total += gain;
                }
                add(time, i, gain);
            }
            if (i == TOTAL || sessionXp[i] > 0)
            {
                slots[i * STRIDE + SESSION].consider(time - sessionStart, sessionStart, time, sessionXp[i]);
            }
        }
    }

    private void add(long time, int column, long gain)
    {
        long start = Math.floorDiv(time, BUCKET) * BUCKET;
        if (current == null)
        {
            current = new Bucket(start, new long[TOTAL + 1]);
        }
        else if (start > current.start)
        {
            closed.add(current);
            current = new Bucket(start, current.sums.clone());
        }
        current.sums[column] += gain;
        sessionXp[column] += gain;

        // A rolling sum of positive gains can only improve on a gain, even across sessions.
        Skill skill = column == TOTAL ? null : SKILLS[column];
        long end = totals.through(skill, time);
        for (int i = 0; i < WINDOWS.length; i++)
        {
            long left = time - WINDOWS[i].millis;
            long xp = end - totals.through(skill, left);
            slots[column * STRIDE + i].consider(xp, left, time, xp);
        }
    }

    private static final class Slot
    {
        long score;
        long start;
        long end;
        long xp;
        Record record;

        void consider(long value, long from, long to, long amount)
        {
            if (value > score || (value == score && value > 0 && end == to && xp < amount))
            {
                score = value;
                start = from;
                end = to;
                xp = amount;
                record = null;
            }
        }
    }

    // Before publication, saving or pruning, only build curves that actually changed.
    void freezeRecords()
    {
        for (int i = 0; i < slots.length; i++)
        {
            Slot slot = slots[i];
            if (slot.score == 0 || slot.record != null)
            {
                continue;
            }
            int column = i / STRIDE;
            Skill skill = column == TOTAL ? null : SKILLS[column];
            int window = i % STRIDE;
            int n = window == SESSION ? 30 : WINDOWS[window].intervals;
            long[] points = new long[n];
            long base = totals.through(skill, slot.end) - slot.xp;
            for (int j = 1; j < n; j++)
            {
                long t = slot.start + (slot.end - slot.start) * j / n;
                points[j - 1] = Math.max(0, totals.through(skill, t) - base);
            }
            points[n - 1] = slot.xp;
            slot.record = new Record(slot.start, slot.end, points);
        }
    }

    static final class Record
    {
        final long start;
        final long end;
        final long xp;
        private final long[] points;

        private Record(long start, long end, long[] points)
        {
            this.start = start;
            this.end = end;
            this.points = points;
            this.xp = points[points.length - 1];
        }

        int size()
        {
            return points.length;
        }

        long cumulative(int i)
        {
            return i < 0 ? 0 : points[i];
        }
    }

    private static final class Bucket
    {
        final long start;
        final long[] sums;

        Bucket(long start, long[] sums)
        {
            this.start = start;
            this.sums = sums;
        }
    }

    Snapshot snapshot()
    {
        freezeRecords();
        if (closed.size() != published.length)
        {
            published = closed.toArray(new Bucket[0]);
        }
        Bucket live = current == null ? null : new Bucket(current.start, current.sums.clone());
        Record[] records = new Record[slots.length];
        Arrays.setAll(records, i -> slots[i].record);
        return new Snapshot(firstSeen, published, live, records);
    }

    static final class Snapshot
    {
        private final long firstSeen;
        private final Bucket[] closed;
        private final Bucket current;
        private final Record[] records;

        private Snapshot(long firstSeen, Bucket[] closed, Bucket current, Record[] records)
        {
            this.firstSeen = firstSeen;
            this.closed = closed;
            this.current = current;
            this.records = records;
        }

        long firstSeen()
        {
            return firstSeen;
        }

        // After individual drops expire, use the first bucket that reached the final sum.
        long lastGainBucket(Skill skill)
        {
            int column = index(skill);
            if (current == null || current.sums[column] == 0)
            {
                return Long.MIN_VALUE;
            }
            int low = 0;
            int high = closed.length;
            while (low < high)
            {
                int mid = (low + high) >>> 1;
                if (closed[mid].sums[column] < current.sums[column])
                {
                    low = mid + 1;
                }
                else
                {
                    high = mid;
                }
            }
            return low < closed.length ? closed[low].start : current.start;
        }

        Record best(Skill skill, Period period)
        {
            for (int i = 0; i < WINDOWS.length; i++)
            {
                if (period == WINDOWS[i])
                {
                    return records[index(skill) * STRIDE + i];
                }
            }
            return null;
        }

        Record longest(Skill skill)
        {
            return records[index(skill) * STRIDE + SESSION];
        }

        // Include bucket starts in [from, to). Local midnights fall on quarter-hour boundaries.
        long gained(Skill skill, long from, long to)
        {
            return to <= from ? 0 : before(index(skill), to) - before(index(skill), from);
        }

        private long before(int column, long time)
        {
            // The first bucket may start before tracking did.
            if (time <= firstSeen)
            {
                return 0;
            }
            if (current != null && current.start < time)
            {
                return current.sums[column];
            }
            int low = 0;
            int high = closed.length;
            while (low < high)
            {
                int mid = (low + high) >>> 1;
                if (closed[mid].start < time)
                {
                    low = mid + 1;
                }
                else
                {
                    high = mid;
                }
            }
            return low == 0 ? 0 : closed[low - 1].sums[column];
        }
    }

    void write(DataOutputStream out) throws IOException
    {
        freezeRecords();
        out.writeLong(firstSeen);
        out.writeInt(TOTAL);
        for (Skill skill : SKILLS)
        {
            out.writeUTF(skill.name());
        }
        out.writeInt(closed.size() + (current == null ? 0 : 1));
        long[] previous = new long[TOTAL + 1];
        for (int i = 0; i <= closed.size() && current != null; i++)
        {
            Bucket b = i == closed.size() ? current : closed.get(i);
            out.writeLong(b.start);
            // Store only changed columns. Reconstruct Total and prefix sums when loading.
            for (int j = 0; j < TOTAL; j++)
            {
                if (b.sums[j] > previous[j])
                {
                    out.writeByte(j);
                    out.writeLong(b.sums[j] - previous[j]);
                }
            }
            out.writeByte(255);
            previous = b.sums;
        }
        for (Slot slot : slots)
        {
            Record r = slot.record;
            out.writeBoolean(r != null);
            if (r != null)
            {
                out.writeLong(r.start);
                out.writeLong(r.end);
                out.writeInt(r.size());
                for (long point : r.points)
                {
                    out.writeLong(point);
                }
            }
        }
    }

    static Archive read(DataInputStream in, Totals totals) throws IOException
    {
        Archive archive = new Archive(totals);
        archive.firstSeen = in.readLong();
        int count = in.readInt();
        require(count >= 0 && count <= TOTAL);
        int[] columns = new int[count + 1];
        boolean[] seen = new boolean[TOTAL];
        for (int i = 0; i < count; i++)
        {
            int column = Skill.valueOf(in.readUTF()).ordinal();
            require(!seen[column]);
            seen[column] = true;
            columns[i] = column;
        }
        columns[count] = TOTAL;
        int buckets = in.readInt();
        require(buckets >= 0 && buckets <= 4_000_000);
        long[] sums = new long[TOTAL + 1];
        for (int i = 0; i < buckets; i++)
        {
            long start = in.readLong();
            require(start % BUCKET == 0);
            if (archive.current != null)
            {
                require(start > archive.current.start);
                archive.closed.add(archive.current);
            }
            int last = -1;
            for (int j = in.readUnsignedByte(); j != 255; j = in.readUnsignedByte())
            {
                require(j > last && j < count);
                long gain = in.readLong();
                require(gain > 0 && gain <= Long.MAX_VALUE - sums[TOTAL]);
                sums[columns[j]] += gain;
                sums[TOTAL] += gain;
                last = j;
            }
            archive.current = new Bucket(start, sums.clone());
        }
        for (int column : columns)
        {
            for (int i = 0; i < STRIDE; i++)
            {
                if (in.readBoolean())
                {
                    long start = in.readLong();
                    long end = in.readLong();
                    int size = in.readInt();
                    require(end > start && size > 0 && size <= 1024);
                    long[] points = new long[size];
                    for (int j = 0; j < size; j++)
                    {
                        points[j] = in.readLong();
                        require(points[j] >= (j == 0 ? 0 : points[j - 1]));
                    }
                    Slot slot = archive.slots[column * STRIDE + i];
                    Record record = new Record(start, end, points);
                    slot.consider(i == SESSION ? end - start : record.xp, start, end, record.xp);
                    slot.record = record;
                }
            }
        }
        return archive;
    }

    private static void require(boolean valid) throws IOException
    {
        if (!valid)
        {
            throw new IOException("Invalid XP archive");
        }
    }
}
