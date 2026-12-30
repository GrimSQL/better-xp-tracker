package com.rollingxp;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Base64;
import net.runelite.api.Skill;
import net.runelite.client.util.Filepath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Only accessed on RuneLite's single-threaded executor.
final class Tracker
{
    private static final int LOGIN_SYNC_TICKS = 5;
    private static final int SYNC_JUMP = 10_000_000;
    private static final Logger LOG = LoggerFactory.getLogger(Tracker.class);

    @FunctionalInterface
    interface Directory
    {
        Filepath get() throws IOException;
    }

    private final Directory pluginDirectory;
    private Filepath directory;
    private Filepath file;
    private History history;
    private int[] lastXp;
    private boolean connected;
    private boolean previewOnly;
    private int syncTicks;
    private String profile;
    private long lastSave;
    private long lastSample;
    private boolean readFailed;
    private boolean saveFailed;

    Tracker(Directory pluginDirectory)
    {
        this.pluginDirectory = pluginDirectory;
    }

    private static String filename(String key)
    {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8)) + ".bin";
    }

    // This small local bookmark is optional. Never use a preview to write live history.
    void restore()
    {
        if (history != null)
        {
            return;
        }
        try
        {
            Filepath root = pluginDirectory.get();
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                root.joinSegment("last-session").openInputStream())))
            {
                if (!"LastSession1".equals(in.readUTF()))
                {
                    return;
                }
                String key = in.readUTF();
                long time = in.readLong();
                int[] xp = new int[Skill.values().length];
                Arrays.fill(xp, -1);
                int count = in.readUnsignedByte();
                for (int i = 0; i < count; i++)
                {
                    xp[Skill.valueOf(in.readUTF()).ordinal()] = in.readInt();
                }
                try (DataInputStream saved = new DataInputStream(new BufferedInputStream(
                    root.joinSegment(filename(key)).openInputStream())))
                {
                    history = History.read(saved, time);
                }
                lastSample = time;
                lastXp = xp;
                profile = key;
                previewOnly = true;
            }
        }
        catch (NoSuchFileException firstRun)
        {
            // Previous versions have no bookmark until the next successful save.
        }
        catch (IOException | IllegalArgumentException e)
        {
            LOG.warn("Cannot restore the last XP view. Waiting for login.", e);
        }
    }

    void tick(String key, long now, int[] xp)
    {
        if (previewOnly || !key.equals(profile))
        {
            disconnect();
            if (!key.equals(profile))
            {
                lastXp = null;
            }
            profile = key;
            previewOnly = false;
            readFailed = false;
            saveFailed = false;
            history = load(filename(key), now);
            lastSave = now;
            lastSample = now;
        }
        // A clock correction must never put the prefix sums out of order.
        now = Math.max(lastSample, now);
        lastSample = now;
        int[] deltas = new int[xp.length];
        // A temporary zero during a hop must not turn a restored level into a gain.
        // Never carry this baseline across profile keys.
        if (lastXp != null && (!connected || syncTicks > 0))
        {
            xp = xp.clone();
            for (int i = 0; i < xp.length; i++)
            {
                if (xp[i] == 0 && lastXp[i] > 0)
                {
                    xp[i] = lastXp[i];
                }
            }
        }
        if (connected)
        {
            for (Skill skill : Skill.values())
            {
                int index = skill.ordinal();
                if (lastXp[index] >= 0)
                {
                    int delta = xp[index] - lastXp[index];
                    // Late stat syncs can arrive after the initial baseline. Rebase only
                    // the affected skill, leaving ordinary gains on this tick intact.
                    if (syncTicks == 0 || delta < SYNC_JUMP)
                    {
                        deltas[index] = delta;
                    }
                }
            }
            if (syncTicks > 0)
            {
                syncTicks--;
            }
        }
        else
        {
            syncTicks = LOGIN_SYNC_TICKS;
            connected = true;
        }
        lastXp = xp;
        history.sample(now, deltas);
        if (now - lastSave >= 60_000)
        {
            save();
        }
    }

    boolean reset(String key, Skill skill, boolean undo)
    {
        if (!connected || !profile.equals(key) || skill == null)
        {
            return false;
        }
        history.reset(skill, lastSample, undo);
        save();
        return true;
    }

    History.Snapshot snapshot(int pauseMinutes)
    {
        if (history == null)
        {
            return null;
        }
        History.Snapshot snapshot = connected ? history.snapshot(lastSample, pauseMinutes, lastXp)
            : history.frozen(lastSample, pauseMinutes, lastXp);
        snapshot.profile = profile;
        return snapshot;
    }

    AnalysisQuery.Result query(String key, long start, long end, int bins, boolean online, boolean pause, boolean lifetime)
    {
        return history == null || !profile.equals(key) ? null : history.query(start, end, bins, online, pause, lifetime);
    }

    String warning()
    {
        if (readFailed)
        {
            return "History unreadable. Session only.";
        }
        return saveFailed ? "Save failed. Retrying in 1 min." : null;
    }

    void disconnect()
    {
        if (connected)
        {
            history.disconnect();
            save();
            connected = false;
        }
    }

    private History load(String filename, long now)
    {
        file = null;
        try
        {
            // RuneLite resolves and migrates the data directory on the background queue.
            directory = pluginDirectory.get();
            file = directory.joinSegment(filename);
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(file.openInputStream())))
            {
                return History.read(in, now);
            }
            catch (NoSuchFileException firstRun)
            {
                return new History();
            }
        }
        catch (IOException | IllegalArgumentException e)
        {
            LOG.warn("Cannot read Better XP Tracker history. Keeping existing file.", e);
            readFailed = true;
            return new History();
        }
    }

    @FunctionalInterface
    private interface Writer
    {
        void write(DataOutputStream out) throws IOException;
    }

    private void replace(Filepath destination, Writer writer) throws IOException
    {
        Filepath temp = directory.createTempFile("history", ".tmp");
        try
        {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(temp.openOutputStream())))
            {
                writer.write(out);
            }
            temp.moveTo(destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        finally
        {
            temp.deleteIfExists();
        }
    }

    private void saveBookmark(DataOutputStream out) throws IOException
    {
        out.writeUTF("LastSession1");
        out.writeUTF(profile);
        out.writeLong(lastSample);
        out.writeByte(Skill.values().length);
        for (Skill skill : Skill.values())
        {
            out.writeUTF(skill.name());
            out.writeInt(lastXp[skill.ordinal()]);
        }
    }

    private void save()
    {
        lastSave = lastSample;
        history.prune(lastSample);
        if (readFailed)
        {
            return;
        }
        try
        {
            directory.createDirectories();
            replace(file, history::write);
            replace(directory.joinSegment("last-session"), this::saveBookmark);
            saveFailed = false;
        }
        catch (IOException e)
        {
            if (!saveFailed)
            {
                LOG.warn("Cannot save Better XP Tracker history", e);
            }
            saveFailed = true;
        }
    }
}
