package com.rollingxp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.api.Skill;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static com.rollingxp.Period.*;
import static net.runelite.api.Skill.*;
import static org.junit.Assert.*;

public class HistoryTest
{
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static int[] xp(int mining, int smithing)
    {
        int[] values = new int[Skill.values().length];
        values[MINING.ordinal()] = mining;
        values[SMITHING.ordinal()] = smithing;
        return values;
    }

    private static void idle(History history, long from, long to)
    {
        for (long t = from + 10_000; t <= to; t += 10_000)
        {
            history.sample(t, xp(0, 0));
        }
    }

    @Test public void resetRebasesOnlyOneSkillAcrossAllClocksAndUndoIncludesNewXp()
    {
        History h = new History();
        h.sample(0, xp(100, 50));
        idle(h, 0, 30_000);
        h.reset(MINING, 30_000, false);
        History.Snapshot zero = h.snapshot(30_000, 5);
        assertFalse(zero.running(MINING));
        assertTrue(zero.running(SMITHING));
        for (Period p : Period.values())
        {
            if (p == ALL_TIME)
            {
                assertEquals(100, zero.gained(p, MINING));
                continue;
            }
            assertEquals(0, zero.gained(p, MINING));
            assertEquals(0, zero.duration(p, MINING, true, true));
            assertEquals(100, zero.fullXp(p, MINING));
            assertEquals(150, zero.gained(p, History.TOTAL));
        }
        idle(h, 30_000, 50_000);
        h.sample(50_000, xp(25, 0));
        idle(h, 50_000, 70_000);
        History.Snapshot s = h.snapshot(70_000, 5);
        assertEquals(25, s.gained(HOUR, MINING));
        assertEquals(50, s.gained(HOUR, SMITHING));
        assertEquals(175, s.gained(HOUR, History.TOTAL));
        assertEquals(125, s.today(MINING));
        assertEquals(125, s.thisWeek(MINING));
        assertEquals(20_000, s.duration(HOUR, MINING, true, true));
        assertEquals(40_000, s.duration(HOUR, MINING, true, false));
        assertEquals(40_000, s.duration(HOUR, MINING, false, false));
        assertEquals(4500, s.rate(HOUR, MINING, true, true));
        assertEquals(70_000, s.duration(HOUR, History.TOTAL, true, true));
        AnalysisQuery.Result zoom = h.query(-10_000, 70_000, 8, true, true);
        assertEquals(-1, zoom.rate(MINING, 3));
        assertEquals(25, zoom.gained(MINING));
        assertEquals(125, zoom.fullXp(MINING));
        assertEquals(4500, zoom.rate(MINING));
        assertEquals(100, h.query(-10_000, 10_000, 2, true, true).fullXp(MINING));
        h.reset(MINING, 70_000, true);
        History.Snapshot restored = h.snapshot(70_000, 5);
        assertEquals(125, restored.gained(HOUR, MINING));
        assertEquals(70_000, restored.duration(HOUR, MINING, true, true));
        assertEquals(25, s.gained(HOUR, MINING));
    }

    @Test public void resetSeparatesActionsAndHandlesPartialBinsAndRollingExpiry()
    {
        History h = new History();
        for (int i = 1; i <= 5; i++)
        {
            h.sample(i * 5000, xp(100, 0));
        }
        assertEquals(5, h.snapshot(25_000, 5).actions(HOUR, MINING));
        h.reset(MINING, 25_000, false);
        assertEquals(0, h.snapshot(25_000, 5).actions(HOUR, MINING));
        for (int i = 6; i <= 10; i++)
        {
            h.sample(i * 5000, xp(10, 0));
        }
        assertEquals(5, h.snapshot(50_000, 5).actions(HOUR, MINING));
        for (boolean online : new boolean[]{true, false})
        {
            AnalysisQuery.Result result = h.query(0, 50_000, 2, online, false);
            assertEquals(-1, result.rate(MINING, 0));
            assertEquals(7200, result.rate(MINING, 1));
            assertEquals(50, result.gained(MINING));
            assertEquals(550, result.fullXp(MINING));
            assertEquals(15_000, h.query(0, 40_000, 1, online, false).duration(MINING));
        }
        idle(h, 50_000, 340_000);
        History.Snapshot s = h.snapshot(340_000, 5);
        assertFalse(s.resetIn(FIVE_MINUTES, MINING));
        assertEquals(20, s.gained(FIVE_MINUTES, MINING));
        assertEquals(300_000, s.duration(FIVE_MINUTES, MINING, true, true));
        assertEquals(50, s.gained(HOUR, MINING));
        assertEquals(550, s.fullXp(HOUR, MINING));
    }

    @Test public void skillResetPersistsAcrossLoginsAndRejectsStaleProfiles()
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 0, xp(1000, 5000));
        tracker.tick("main", 1000, xp(1100, 5050));
        assertFalse(tracker.reset("alt", MINING, false));
        assertFalse(tracker.reset("main", History.TOTAL, false));
        assertTrue(tracker.reset("main", MINING, false));
        tracker.tick("main", 5000, xp(1100, 5050));
        tracker.disconnect();
        assertFalse(tracker.reset("main", MINING, true));
        tracker = temporaryTracker();
        tracker.tick("main", 100_000, xp(1300, 5050));
        tracker.tick("main", 101_000, xp(1325, 5050));
        tracker.tick("main", 104_000, xp(1325, 5050));
        History.Snapshot s = tracker.snapshot(5);
        assertEquals(25, s.gained(HOUR, MINING));
        assertEquals(175, s.gained(HOUR, History.TOTAL));
        assertEquals(3000, s.duration(HOUR, MINING, true, true));
        assertEquals(8000, s.duration(HOUR, MINING, true, false));
        assertEquals(103_000, s.duration(HOUR, MINING, false, false));
        assertTrue(tracker.reset("main", MINING, true));
        assertEquals(125, tracker.snapshot(5).gained(HOUR, MINING));
    }

    @Test public void allTimeSurvivesPruningAndRestartWithIndependentClocks() throws IOException
    {
        History h = new History();
        h.sample(0, xp(100, 0));
        idle(h, 0, 30_000);
        h.sample(30_000, xp(25, 50));
        idle(h, 30_000, 150_000);
        h.sample(150_000, xp(10, 0));
        idle(h, 150_000, 180_000);
        h.disconnect();
        long later = 5 * WEEK.millis;
        h.sample(later, xp(20, 0));
        idle(h, later, later + 20_000);
        long now = later + 20_000;
        h.reset(MINING, now, false);
        for (int pass = 0; pass < 3; pass++)
        {
            History.Snapshot s = h.snapshot(now, 5);
            assertEquals(205, s.gained(ALL_TIME, History.TOTAL));
            assertEquals(155, s.gained(ALL_TIME, MINING));
            assertEquals(0, s.gained(WEEK, MINING));
            assertEquals(20, s.gained(WEEK, History.TOTAL));
            assertEquals(200_000, s.duration(ALL_TIME, MINING, true, true));
            assertEquals(150_000, s.duration(ALL_TIME, SMITHING, true, true));
            assertEquals(200_000, s.duration(ALL_TIME, SMITHING, true, false));
            assertEquals(now, s.duration(ALL_TIME, SMITHING, false, false));
            assertEquals(2790, s.rate(ALL_TIME, MINING, true, true));
            assertTrue(Double.isNaN(s.trend(ALL_TIME, MINING, true, true)));
            AnalysisQuery.Result result = h.query(0, now, 60, true, true, true);
            assertEquals(155, result.gained(MINING));
            assertEquals(135, result.cumulative(MINING, 0));
            assertEquals(2790, result.rate(MINING));
            assertEquals(140_000, h.snapshot(now, 1).duration(ALL_TIME, MINING, true, true));
            assertEquals(60_000, h.snapshot(now, 1).duration(ALL_TIME, SMITHING, true, true));
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            h.write(new java.io.DataOutputStream(bytes));
            h = History.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())), now);
            h.prune(now);
        }
    }

    @Test public void allTimeKeepsOneContinuousSessionAcrossTheRetentionBoundary()
    {
        History h = new History();
        for (int i = 0; i <= 30; i++)
        {
            h.sample(i * 10_000, xp(10, 0));
        }
        long later = MONTH.millis + HOUR.millis + 120_000;
        h.prune(later);
        History.Snapshot s = h.snapshot(later, 1);
        assertEquals(310, s.gained(ALL_TIME, MINING));
        assertEquals(300_000, s.duration(ALL_TIME, MINING, true, true));
        assertEquals(300_000, s.duration(ALL_TIME, MINING, true, false));
        assertEquals(155_000, h.query(145_000, 300_000, 10, true, true, true).duration(MINING));
        h.prune(later + 200_000);
        assertEquals(300_000, h.snapshot(later + 200_000, 5).duration(ALL_TIME, MINING, true, true));
        assertEquals(310, h.snapshot(later + 200_000, 5).gained(ALL_TIME, MINING));
    }

    @Test public void monthDropsGainsIndividuallyAndKeepsThePreviousMonth()
    {
        History h = new History();
        h.sample(0, xp(0, 0));
        h.sample(1000, xp(70, 0));
        h.sample(6000, xp(0, 0));
        h.sample(MONTH.millis, xp(30, 0));
        h.sample(MONTH.millis + 1, xp(15, 0));
        h.sample(MONTH.millis + 5000, xp(0, 0));
        long now = 2 * MONTH.millis;
        h.sample(now, xp(20, 0));
        h.prune(now);
        History.Snapshot s = h.snapshot(now, 5);
        assertEquals(35, s.gained(MONTH, MINING));
        assertEquals(100, s.previousTimeline(MONTH).gained(MINING, MONTH.intervals - 1));
        assertEquals(135, s.gained(ALL_TIME, MINING));
        assertEquals(10_000, s.duration(ALL_TIME, MINING, true, true));
        assertEquals(5000, s.duration(MONTH, MINING, true, true));
        assertEquals(20, h.snapshot(now + 1, 5).gained(MONTH, MINING));
    }

    @Test public void upgradeReadsPreTimerFilesWithoutInventingMissingTime() throws IOException
    {
        History h = new History();
        h.sample(0, xp(100, 0));
        h.sample(5000, xp(0, 0));
        for (boolean old : new boolean[]{false, true})
        {
            long now = old ? 2 * MONTH.millis : 5000;
            if (old)
            {
                h.sample(now, xp(25, 0));
                h.prune(now);
            }
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            h.write(new java.io.DataOutputStream(bytes));
            // Version 1.2.1 ended immediately after the XP archive.
            java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()));
            assertEquals("RollingXP2", in.readUTF());
            in.skipBytes(in.readInt() * 16);
            for (int i = in.readInt(); i > 0; i--)
            {
                in.readUTF();
                in.skipBytes(in.readInt() * 16);
            }
            Archive.read(in, (skill, time) -> 0);
            byte[] legacy = java.util.Arrays.copyOf(bytes.toByteArray(), bytes.size() - in.available());
            History loaded = History.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(legacy)), now);
            History.Snapshot s = loaded.snapshot(now, 5);
            assertEquals(old ? 125 : 100, s.gained(ALL_TIME, MINING));
            assertEquals(old, s.missingTimers(ALL_TIME));
            assertEquals(old ? 0 : 5000, s.duration(ALL_TIME, MINING, true, true));
            assertEquals(now, s.duration(ALL_TIME, MINING, false, false));
        }
    }

    @Test public void rankingHonorsTimeoutAndKeepsOldAllTimeSkillsInRecencyOrder()
    {
        History h = new History();
        h.sample(0, xp(9000, 0));
        idle(h, 0, 120_000);
        h.sample(120_000, xp(0, 5));
        History.Snapshot shortPause = h.snapshot(120_000, 1);
        History.Snapshot longPause = h.snapshot(120_000, 5);
        assertFalse(shortPause.running(MINING));
        assertTrue(longPause.running(MINING));
        assertTrue(longPause.skillOrder(HOUR, RollingXpConfig.SkillOrder.ACTIVE_FIRST).compare(SMITHING, MINING) < 0);
        h.sample(HOUR.millis, xp(0, 10));
        h.prune(2 * MONTH.millis);
        History.Snapshot old = h.snapshot(2 * MONTH.millis, 5);
        assertTrue(old.skillOrder(ALL_TIME, RollingXpConfig.SkillOrder.MOST_RECENT).compare(SMITHING, MINING) < 0);
        assertTrue(old.skillOrder(ALL_TIME, RollingXpConfig.SkillOrder.ACTIVE_FIRST).compare(MINING, SMITHING) < 0);
    }

    @Test public void exactRollingBoundaries()
    {
        for (Period p : Period.values())
        {
            if (p == ALL_TIME) { continue; }
            History history = new History();
            history.sample(1, xp(100, 50));
            history.sample(2, xp(20, 0));
            assertEquals(170, history.snapshot(p.millis, 5).gained(p, History.TOTAL));
            assertEquals(20, history.snapshot(p.millis + 1, 5).gained(p, History.TOTAL));
            assertEquals(0, history.snapshot(p.millis + 2, 5).gained(p, History.TOTAL));
        }
    }

    @Test public void precedingRateUsesTheSameClockAndRequiresEnoughObservations()
    {
        History h = new History();
        h.sample(0, xp(0, 0));
        idle(h, 0, 100_000);
        h.sample(100_000, xp(1000, 0));
        idle(h, 100_000, 400_000);
        h.sample(400_000, xp(1500, 20));
        idle(h, 400_000, 600_000);
        History.Snapshot s = h.snapshot(600_000, 1);
        assertEquals(50.0, s.trend(FIVE_MINUTES, MINING, true, true), 0.001);
        assertEquals(50.0, s.trend(FIVE_MINUTES, MINING, false, false), 0.001);
        assertTrue(Double.isNaN(s.trend(FIVE_MINUTES, SMITHING, true, false)));
        assertTrue(Double.isNaN(s.trend(HOUR, MINING, true, false)));
        assertNull(s.previousTimeline(WEEK));
        assertEquals(1000, s.previousTimeline(FIVE_MINUTES).gained(MINING, 29));
        assertEquals(18_000, s.bestRate(MINING));
        assertEquals(1500, h.query(300_000, 600_000, 17, true, true).gained(MINING));
        assertEquals(90_000, h.query(300_000, 600_000, 17, true, true).rate(MINING));
        assertEquals(62_000, h.query(120_000, 422_000, 19, true, true).duration(MINING));
    }

    @Test public void actionsNeedFiveConsistentNonTotalDrops()
    {
        History h = new History();
        for (int i = 1; i <= 5; i++)
        {
            h.sample(i * 5000, xp(i % 2 + 19, i * 5));
        }
        History.Snapshot first = h.snapshot(25_000, 5);
        assertEquals(5, first.actions(HOUR, MINING));
        assertEquals(19.6, first.xpPerAction(HOUR, MINING), 0.001);
        assertTrue(Double.isNaN(first.xpPerAction(HOUR, SMITHING)));
        assertTrue(Double.isNaN(first.xpPerAction(HOUR, History.TOTAL)));
        h.sample(30_000, xp(21, 0));
        assertTrue(Double.isNaN(h.snapshot(30_000, 5).xpPerAction(HOUR, MINING)));
        for (int i = 1; i <= 5; i++)
        {
            h.sample(400_000 + i * 1000, xp(20, 0));
        }
        History.Snapshot last = h.snapshot(405_000, 5);
        assertEquals(5, last.actions(FIVE_MINUTES, MINING));
        assertEquals(0, last.actions(HOUR, MINING));
    }

    @Test public void cumulativeChartMatchesTableForEveryWindow()
    {
        History h = new History();
        long now = WEEK.millis;
        for (long t = 0; t <= now; t += 119_000)
        {
            h.sample(t, xp(100, 25));
        }
        h.sample(now, xp(1, 2));
        History.Snapshot s = h.snapshot(now, 5);
        for (Period p : Period.values())
        {
            History.Timeline timeline = s.timeline(p);
            assertEquals(now, timeline.boundary(p.intervals));
            for (Skill skill : new Skill[]{MINING, SMITHING, AGILITY, History.TOTAL})
            {
                for (int i = 0; i < p.intervals; i++)
                {
                    assertTrue(timeline.gained(skill, i) >= timeline.gained(skill, i - 1));
                }
                assertEquals(s.gained(p, skill), timeline.gained(skill, p.intervals - 1));
            }
        }
    }

    @Test public void rateAtDividerUsesFollowingActiveTime()
    {
        History h = new History();
        h.sample(0, xp(0, 0));
        idle(h, 0, 120_000);
        h.sample(120_000, xp(195, 0));
        idle(h, 120_000, 240_000);
        History.Timeline line = h.snapshot(HOUR.millis, 2).timeline(HOUR);
        assertEquals(195, line.gained(MINING, 0));
        assertEquals(-1, line.rate(MINING, 0, true, true));
        assertEquals(5850, line.rate(MINING, 1, true, true));
        assertEquals(0, line.rate(MINING, 0, true, false));
        assertEquals(-1, line.rate(MINING, 2, true, false));
        assertEquals(0, line.rate(MINING, 2, false, false));
    }

    @Test public void chartExcludesIdleAndLoggedOutTime()
    {
        History h = new History();
        h.sample(0, xp(0, 0));
        h.sample(5000, xp(100, 0));
        idle(h, 5000, 85_000);
        h.disconnect();
        h.sample(100_000, xp(0, 0));
        idle(h, 100_000, 120_000);
        History.Timeline line = h.snapshot(HOUR.millis, 1).timeline(HOUR);
        assertEquals(6000, line.rate(MINING, 0, true, true));
        assertEquals(3429, line.rate(MINING, 0, true, false));
        assertEquals(3000, line.rate(MINING, 0, false, false));
        assertEquals(6000, line.rate(History.TOTAL, 0, true, true));
    }

    @Test public void timersPauseIndependentlyAndRecalculate()
    {
        History h = new History();
        h.sample(0, xp(100, 0));
        idle(h, 0, 90_000);
        h.sample(90_000, xp(0, 500));
        idle(h, 90_000, 120_000);
        History.Snapshot s = h.snapshot(120_000, 1);
        assertFalse(s.running(MINING));
        assertTrue(s.running(SMITHING));
        assertTrue(s.running(History.TOTAL));
        assertEquals(60_000, s.duration(HOUR, MINING, true, true));
        assertEquals(30_000, s.duration(HOUR, SMITHING, true, true));
        assertEquals(90_000, s.duration(HOUR, History.TOTAL, true, true));
        assertEquals(6000, s.rate(HOUR, MINING, true, true));
        assertEquals(3000, s.rate(HOUR, MINING, true, false));
        assertEquals(100, s.rate(HOUR, MINING, false, false));
        assertEquals(100, s.rate(HOUR, MINING, false, true));
        assertEquals(3000, h.snapshot(120_000, 5).rate(HOUR, MINING, true, true));
        h.sample(120_000, xp(50, 0));
        idle(h, 120_000, 150_000);
        s = h.snapshot(150_000, 1);
        assertEquals(90_000, s.duration(HOUR, MINING, true, true));
        assertTrue(s.running(MINING));
        assertFalse(s.running(SMITHING));
        assertEquals(650, s.gained(HOUR, History.TOTAL));
    }

    @Test public void windowClipsAnAlreadyRunningTimer()
    {
        History h = new History();
        h.sample(0, xp(100, 0));
        idle(h, 0, 180_000);
        h.sample(180_000, xp(15, 0));
        idle(h, 180_000, 330_000);
        History.Snapshot s = h.snapshot(330_000, 2);
        assertEquals(15, s.gained(FIVE_MINUTES, MINING));
        assertEquals(210_000, s.duration(FIVE_MINUTES, MINING, true, true));
        assertEquals(300_000, s.onlineMillis(FIVE_MINUTES));
    }

    private Tracker temporaryTracker()
    {
        return new Tracker(() -> Filepath.Unchecked.getRooted(temp.getRoot().toPath()));
    }

    @Test public void failedMigrationCannotOverwriteAnotherProfile()
    {
        Filepath root = Filepath.Unchecked.getRooted(temp.getRoot().toPath());
        AtomicBoolean fail = new AtomicBoolean();
        Tracker tracker = new Tracker(() ->
        {
            if (fail.getAndSet(true))
            {
                throw new IOException("Migration failed");
            }
            return root;
        });
        tracker.tick("main", 0, xp(1000, 0));
        tracker.tick("main", 1000, xp(1100, 0));
        tracker.tick("alt", 2000, xp(5000, 0));
        assertNotNull(tracker.warning());
        tracker.tick("alt", 3000, xp(5300, 0));
        assertEquals(300, tracker.snapshot(5).gained(HOUR, MINING));
        tracker.disconnect();
        Tracker reloaded = temporaryTracker();
        reloaded.tick("main", 4000, xp(1100, 0));
        assertEquals(100, reloaded.snapshot(5).gained(HOUR, MINING));
    }

    @Test public void offlineViewRestoresLastProfileAtItsOwnTimeAndCannotChangeHistory() throws Exception
    {
        Tracker tracker = temporaryTracker();
        tracker.restore();
        assertNull(tracker.snapshot(5));
        tracker.tick("other", 0, xp(1000, 0));
        tracker.tick("other", 600, xp(1200, 0));
        tracker.tick("main", 1000, xp(1000, 1000));
        tracker.tick("main", 2000, xp(1100, 1000));
        tracker.tick("main", 5000, xp(1100, 1000));
        History.Snapshot live = tracker.snapshot(5);
        tracker.disconnect();
        for (int i = 0; i < 2; i++)
        {
            History.Snapshot frozen = tracker.snapshot(5);
            assertEquals("main", frozen.profile());
            assertEquals(5000, frozen.now);
            assertEquals(1100, frozen.currentXp(MINING));
            assertTrue(frozen.running(MINING));
            assertEquals(100, frozen.gained(FIVE_MINUTES, MINING));
            assertEquals(live.rate(HOUR, MINING, true, true), frozen.rate(HOUR, MINING, true, true));
            assertFalse(tracker.reset("main", MINING, false));
            assertNull(tracker.query("other", 0, 5000, 5, true, true, false));
            assertEquals(100, tracker.query("main", 0, 5000, 5, true, true, false).gained(MINING));
            tracker = temporaryTracker();
            tracker.restore();
        }
        tracker.tick("main", MONTH.millis * 2, xp(123456, 0));
        assertEquals(0, tracker.snapshot(5).gained(HOUR, MINING));
        assertEquals(100, tracker.snapshot(5).gained(ALL_TIME, MINING));
        tracker.tick("other", MONTH.millis * 2 + 600, xp(2000, 0));
        assertEquals(200, tracker.snapshot(5).gained(ALL_TIME, MINING));
    }

    @Test public void brokenPreviewCannotOverwriteHistory() throws Exception
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 0, xp(100, 0));
        tracker.tick("main", 1000, xp(150, 0));
        tracker.disconnect();
        Files.write(temp.getRoot().toPath().resolve("last-session"), new byte[]{1, 2});
        Tracker restart = temporaryTracker();
        restart.restore();
        assertNull(restart.snapshot(5));
        restart.tick("main", 2000, xp(150, 0));
        assertEquals(50, restart.snapshot(5).gained(HOUR, MINING));
    }

    @Test public void transientZeroDuringHopDoesNotReplayEarlierXp()
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 1000, xp(8000000, 300));
        tracker.disconnect();
        tracker.tick("main", 2000, xp(0, 300));
        tracker.tick("main", 2600, xp(8000000, 310));
        tracker.tick("main", 3200, xp(0, 320));
        tracker.tick("main", 3800, xp(8000000, 330));
        tracker.tick("main", 4400, xp(8000100, 340));
        assertEquals(100, tracker.snapshot(5).gained(ALL_TIME, MINING));
        assertEquals(40, tracker.snapshot(5).gained(ALL_TIME, SMITHING));
        tracker.tick("other", 5000, xp(0, 0));
        tracker.tick("other", 5600, xp(50, 0));
        assertEquals(50, tracker.snapshot(5).gained(ALL_TIME, MINING));
    }

    @Test public void delayedLoginSyncDoesNotCountAsTraining()
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 1000, xp(1000, 1000));
        tracker.tick("main", 1600, xp(150001000, 150001000));
        tracker.tick("main", 2200, xp(150001100, 150001000));
        assertEquals(100, tracker.snapshot(5).gained(ALL_TIME, History.TOTAL));
        tracker.disconnect();
        tracker.tick("main", 5000, xp(1000, 1000));
        tracker.tick("main", 5600, xp(10001000, 501000));
        assertEquals(500100, tracker.snapshot(5).gained(ALL_TIME, History.TOTAL));
    }

    @Test public void logoutAndWorldHopDoNotCountOfflineTimeOrXp()
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 0, xp(1000, 5000));
        tracker.tick("main", 1000, xp(1100, 5025));
        tracker.tick("main", 5000, xp(1100, 5025));
        tracker.disconnect();
        tracker.tick("main", 100_000, xp(10000, 5050));
        tracker.tick("main", 101_000, xp(10020, 5050));
        tracker.tick("main", 104_000, xp(10020, 5050));
        History.Snapshot s = tracker.snapshot(5);
        assertEquals(145, s.gained(HOUR, History.TOTAL));
        assertEquals(9000, s.onlineMillis(HOUR));
        assertEquals(7000, s.duration(HOUR, MINING, true, true));
        assertEquals(4000, s.duration(HOUR, SMITHING, true, true));
        assertFalse(s.running(SMITHING));
    }

    @Test public void restartAccountChangeAndWeekExpiry()
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 0, xp(9000, 0));
        tracker.tick("main", 1000, xp(9100, 0));
        tracker.tick("main", 4000, xp(9100, 0));
        tracker.tick("alt", 5000, xp(30000, 30000));
        assertEquals(0, tracker.snapshot(5).gained(WEEK, History.TOTAL));
        tracker.tick("alt", 6000, xp(30001, 30000));
        tracker.disconnect();
        tracker = temporaryTracker();
        tracker.tick("main", 7000, xp(9500, 10));
        assertEquals(100, tracker.snapshot(5).gained(WEEK, History.TOTAL));
        assertEquals(3000, tracker.snapshot(5).duration(HOUR, MINING, true, true));
        tracker.tick("main", 8000, xp(1, 10));
        tracker.tick("main", 9000, xp(5, 10));
        assertEquals(104, tracker.snapshot(5).gained(WEEK, History.TOTAL));
        tracker.tick("main", WEEK.millis + 1000, xp(5, 10));
        assertEquals(4, tracker.snapshot(5).gained(WEEK, History.TOTAL));
        tracker.tick("main", WEEK.millis + HOUR.millis + 15_000, xp(105, 10));
        assertEquals(100, tracker.snapshot(5).gained(WEEK, History.TOTAL));
        tracker.disconnect();
        tracker = temporaryTracker();
        tracker.tick("main", WEEK.millis + HOUR.millis + 20_000, xp(105, 10));
        assertEquals(100, tracker.snapshot(5).gained(WEEK, MINING));
        assertNull(tracker.warning());
    }

    @Test public void clippedHistoryIsNotReintroducedBySaving()
    {
        History h = new History();
        h.sample(0, xp(10, 0));
        long later = WEEK.millis + HOUR.millis;
        h.sample(later, xp(15, 0));
        h.sample(later + 1000, xp(0, 0));
        h.snapshot(later + 1000, 5);
        h.prune(later + 1000);
        History.Snapshot s = h.snapshot(later + 1000, 5);
        assertEquals(15, s.gained(WEEK, History.TOTAL));
        assertEquals(1000, s.duration(WEEK, History.TOTAL, true, true));
    }

    @Test public void unreadableFileIsPreserved() throws Exception
    {
        Tracker tracker = temporaryTracker();
        tracker.tick("main", 0, xp(0, 0));
        tracker.disconnect();
        Path file = temp.getRoot().listFiles((dir, name) -> name.endsWith(".bin"))[0].toPath();
        byte[] bad = {1, 2, 3};
        Files.write(file, bad);
        tracker = temporaryTracker();
        tracker.tick("main", 100, xp(0, 0));
        assertNotNull(tracker.warning());
        tracker.disconnect();
        assertArrayEquals(bad, Files.readAllBytes(file));
    }
}
