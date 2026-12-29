package com.rollingxp;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Prefix sums for time that has left the rolling history. */
final class ArchivedTimer
{
    private static final class Run
    {
        final long start;
        long last;
        long stop;
        long before;

        Run(long start, long last, long stop)
        {
            this.start = start;
            this.last = last;
            this.stop = stop;
        }

        long end(long timeout)
        {
            return timeout == 0 ? stop : Math.min(last + timeout, stop);
        }
    }

    private final List<Run> runs = new ArrayList<>();
    private long timeout;
    private int indexed;

    void add(long start, long stop)
    {
        if (stop <= start)
        {
            return;
        }
        // Even the shortest configurable pause covers gaps of a minute or less.
        // Store only the ends of a continuous run and its final idle tail.
        if (!runs.isEmpty())
        {
            Run previous = runs.get(runs.size() - 1);
            if (previous.stop == start && start - previous.last <= 60_000)
            {
                previous.last = start;
                previous.stop = stop;
                return;
            }
        }
        runs.add(new Run(start, start, stop));
    }

    long through(long time, long limit)
    {
        if (timeout != limit)
        {
            timeout = limit;
            indexed = 0;
        }
        while (indexed < runs.size())
        {
            if (indexed > 0)
            {
                Run prev = runs.get(indexed - 1);
                runs.get(indexed).before = prev.before + prev.end(timeout) - prev.start;
            }
            indexed++;
        }
        int low = 0;
        int high = runs.size();
        while (low < high)
        {
            int mid = (low + high) >>> 1;
            if (runs.get(mid).start < time)
            {
                low = mid + 1;
            }
            else
            {
                high = mid;
            }
        }
        if (low == 0)
        {
            return 0;
        }
        Run run = runs.get(low - 1);
        return run.before + Math.min(time, run.end(timeout)) - run.start;
    }

    void write(DataOutputStream out) throws IOException
    {
        out.writeInt(runs.size());
        for (Run run : runs)
        {
            out.writeLong(run.start);
            out.writeLong(run.last);
            out.writeLong(run.stop);
        }
    }

    void read(DataInputStream in) throws IOException
    {
        int count = in.readInt();
        if (count < 0 || count > 5_000_000)
        {
            throw new IOException("Invalid archived timer count");
        }
        long previous = Long.MIN_VALUE;
        for (int i = 0; i < count; i++)
        {
            Run run = new Run(in.readLong(), in.readLong(), in.readLong());
            if (run.start < previous || run.last < run.start || run.stop <= run.last)
            {
                throw new IOException("Invalid archived timer range");
            }
            runs.add(run);
            previous = run.stop;
        }
    }
}
