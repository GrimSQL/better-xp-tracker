package com.rollingxp;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import net.runelite.api.Skill;
import net.runelite.client.util.Filepath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Only accessed on RuneLite's single-threaded executor.
final class Tracker
{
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
    private int[] previous;
    private String profile;
    private long lastSave;
    private long lastSample;
    private boolean readFailed;
    private boolean saveFailed;

    Tracker(Directory pluginDirectory)
    {
        this.pluginDirectory = pluginDirectory;
    }

    void tick(String key, long now, int[] xp)
    {
        if (!key.equals(profile))
        {
            disconnect();
            profile = key;
            String name = Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8));
            readFailed = false;
            saveFailed = false;
            history = load(name + ".bin", now);
            lastSave = now;
            lastSample = now;
        }
        // A clock correction must never put the prefix sums out of order.
        now = Math.max(lastSample, now);
        lastSample = now;
        int[] deltas = new int[xp.length];
        if (previous != null)
        {
            for (Skill skill : Skill.values())
            {
                int index = skill.ordinal();
                if (previous[index] >= 0)
                {
                    deltas[index] = xp[index] - previous[index];
                }
            }
        }
        previous = xp;
        history.sample(now, deltas);
        if (now - lastSave >= 60_000)
        {
            save();
        }
    }

    boolean reset(String key, Skill skill, boolean undo)
    {
        if (previous == null || !profile.equals(key) || skill == null)
        {
            return false;
        }
        history.reset(skill, lastSample, undo);
        save();
        return true;
    }

    History.Snapshot snapshot(int pauseMinutes)
    {
        History.Snapshot snapshot = history.snapshot(lastSample, pauseMinutes, previous);
        snapshot.profile = profile;
        return snapshot;
    }

    AnalysisQuery.Result query(String key, long start, long end, int bins, boolean online, boolean pause, boolean lifetime)
    {
        return previous == null || !profile.equals(key) ? null : history.query(start, end, bins, online, pause, lifetime);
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
        if (previous != null)
        {
            history.disconnect();
            save();
            previous = null;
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
            Filepath temp = directory.createTempFile("history", ".tmp");
            try
            {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(temp.openOutputStream())))
                {
                    history.write(out);
                }
                temp.moveTo(file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                saveFailed = false;
            }
            finally
            {
                temp.deleteIfExists();
            }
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
