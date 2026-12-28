package com.rollingxp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.TreeMap;
import net.runelite.api.Skill;
import org.junit.Test;
import static com.rollingxp.Period.*;
import static net.runelite.api.Skill.*;
import static org.junit.Assert.*;

public class ArchiveTest
{
    private final TreeMap<Long, long[]> totals = new TreeMap<>();
    private Archive archive = new Archive(this::through);

    private long through(Skill skill, long time)
    {
        Map.Entry<Long, long[]> entry = totals.floorEntry(time);
        if (entry == null)
        {
            return 0;
        }
        long[] pair = entry.getValue();
        return skill == MINING ? pair[0] : skill == SMITHING ? pair[1] : pair[0] + pair[1];
    }

    private void sample(long time, int mining, int smithing, boolean newSession)
    {
        int[] deltas = new int[Skill.values().length];
        deltas[MINING.ordinal()] = mining;
        deltas[SMITHING.ordinal()] = smithing;
        totals.put(time, new long[]{
            through(MINING, time) + Math.max(0, mining),
            through(SMITHING, time) + Math.max(0, smithing)
        });
        archive.sample(time, deltas, newSession);
    }

    private byte[] save() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        archive.write(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    @Test public void exactRollingRecordsAcrossSessionBoundaries()
    {
        for (Period p : new Period[]{FIVE_MINUTES, HALF_HOUR, HOUR, DAY, WEEK})
        {
            totals.clear();
            archive = new Archive(this::through);
            sample(0, 100, 0, true);
            sample(p.millis - 1, 25, 50, true);
            sample(p.millis, 10, 0, false);
            Archive.Snapshot snapshot = archive.snapshot();
            Archive.Record best = snapshot.best(null, p);
            assertEquals(-1, best.start);
            assertEquals(p.millis - 1, best.end);
            assertEquals(175, best.xp);
            assertEquals(100, best.cumulative(0));
            assertEquals(175, best.cumulative(best.size() - 1));
            assertEquals(125, snapshot.best(MINING, p).xp);
            assertEquals(50, snapshot.best(SMITHING, p).xp);
            assertNull(snapshot.best(AGILITY, p));
        }
    }

    @Test public void longestSessionRequiresTrainingForIndividualSkills()
    {
        sample(0, 0, 0, true);
        sample(1_000, 30, 0, false);
        sample(6_000, 0, 0, false);
        Archive.Snapshot previous = archive.snapshot();
        sample(10_000, 0, 100, true);
        sample(20_000, -10, 0, false);
        sample(100_000, 0, 0, true);
        sample(120_000, 0, 0, false);
        Archive.Snapshot snapshot = archive.snapshot();
        assertEquals(6_000, snapshot.longest(MINING).end);
        assertEquals(30, snapshot.longest(MINING).cumulative(4));
        assertEquals(10_000, snapshot.longest(SMITHING).start);
        assertEquals(100_000, snapshot.longest(null).start);
        assertEquals(0, snapshot.longest(null).xp);
        assertNull(snapshot.longest(AGILITY));
        assertNull(previous.longest(SMITHING));
        assertEquals(30, previous.gained(null, 0, Long.MAX_VALUE));
        assertEquals(130, snapshot.gained(null, 0, Long.MAX_VALUE));
    }

    @Test public void localCalendarRangesSurviveDstAndRestart() throws IOException
    {
        ZoneId zone = ZoneId.of("Europe/Stockholm");
        LocalDate date = LocalDate.of(2026, 10, 25);
        long day = date.atStartOfDay(zone).toInstant().toEpochMilli();
        long monday = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        sample(day - 1, 7, 0, true);
        sample(day, 8, 0, false);
        sample(monday - 1, 9, 2, true);
        sample(monday, 3, 5, false);
        byte[] bytes = save();
        totals.clear();
        archive = Archive.read(new DataInputStream(new ByteArrayInputStream(bytes)), this::through);
        sample(monday + 1, 1, 0, true);
        sample(monday + 5 * WEEK.millis, 1, 0, true);
        Archive.Snapshot snapshot = archive.snapshot();
        assertEquals(day - 1, snapshot.firstSeen());
        assertEquals(7, snapshot.gained(null, snapshot.firstSeen(), day));
        assertEquals(0, snapshot.gained(null, 0, snapshot.firstSeen()));
        assertEquals(17, snapshot.gained(MINING, day, monday));
        assertEquals(19, snapshot.gained(null, day, monday));
        assertEquals(9, snapshot.gained(null, monday, monday + WEEK.millis));
        assertEquals(19, snapshot.best(null, HOUR).xp);
        assertEquals(0, snapshot.best(null, HOUR).cumulative(28));
        assertEquals(7, snapshot.longest(SMITHING).xp);
    }

    @Test public void migrationFreezesOldRecordsBeforePruningAndDoesNotReplayTwice() throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeUTF("RollingXP1");
        out.writeInt(2);
        out.writeLong(0);
        out.writeLong(240_000);
        // A gain right at logout belongs to the ending session, even on an instant reconnect.
        out.writeLong(240_000);
        out.writeLong(241_000);
        out.writeInt(2);
        for (String name : new String[]{"MINING", "TOTAL"})
        {
            out.writeUTF(name);
            out.writeInt(2);
            out.writeLong(1_000);
            out.writeLong(40);
            out.writeLong(240_000);
            out.writeLong(65);
        }
        long now = 5 * WEEK.millis;
        History history = History.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), now);
        bytes.reset();
        history.write(out);
        history = History.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), now);
        History.Snapshot snapshot = history.snapshot(now, 5);
        assertEquals(0, snapshot.gained(WEEK, MINING));
        assertEquals(65, snapshot.archive().gained(null, 0, now));
        assertEquals(40, snapshot.archive().best(MINING, FIVE_MINUTES).cumulative(10));
        assertEquals(65, snapshot.archive().longest(null).xp);
    }

    @Test public void denseGainsAreSummarizedAndRecordsRemainReadableAfterPruning() throws IOException
    {
        for (int i = 0; i < 10_000; i++)
        {
            sample(i * 600L, 10, 1, i == 0);
        }
        archive.freezeRecords();
        totals.clear();
        byte[] bytes = save();
        assertTrue(bytes.length < 10_000);
        archive = Archive.read(new DataInputStream(new ByteArrayInputStream(bytes)), this::through);
        Archive.Snapshot snapshot = archive.snapshot();
        assertEquals(5_500, snapshot.best(null, FIVE_MINUTES).xp);
        assertEquals(110_000, snapshot.best(null, WEEK).xp);
        assertEquals(110_000, snapshot.longest(null).xp);
        assertEquals(100_000, snapshot.gained(MINING, 0, Long.MAX_VALUE));
        assertThrows(IOException.class, () -> Archive.read(
            new DataInputStream(new ByteArrayInputStream(bytes, 0, bytes.length - 1)), this::through));
    }
}
