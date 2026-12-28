package com.rollingxp;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javax.swing.JButton;
import javax.swing.KeyStroke;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class XpChart extends JButton
{
    static final Color MINT = new Color(0x65e1bd);
    static final Color GOLD = new Color(0xffc762);
    private static final Color GRID = new Color(0x414141);
    private static final int LEFT = 38;
    private static final int TOP = 12;
    private History.Timeline timeline;
    private Skill skill;
    private boolean rates = true;
    private boolean playing;
    private boolean idle;
    private boolean expanded;
    private int cursor = -1;
    private long since;

    XpChart()
    {
        setName("Chart");
        getAccessibleContext().setAccessibleName("XP chart, press space to resize and arrow keys to inspect intervals");
        setFont(FontManager.getRunescapeSmallFont());
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText("Click to enlarge. Use Left and Right to inspect intervals.");
        setBorderPainted(false);
        setContentAreaFilled(false);
        setFocusPainted(false);
        addActionListener(event ->
        {
            expanded = !expanded;
            setToolTipText(expanded ? "Click to shrink" : "Click to enlarge");
            resizeChart();
        });
        MouseAdapter inspect = new MouseAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                if (timeline != null)
                {
                    point((e.getX() - LEFT) * timeline.period.intervals / plotWidth());
                }
            }

            @Override
            public void mouseExited(MouseEvent e)
            {
                point(-1);
            }
        };
        addMouseMotionListener(inspect);
        addMouseListener(inspect);
        registerKeyboardAction(e -> point(cursor < 0 ? timeline.period.intervals - 1 : Math.max(0, cursor - 1)),
            KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(cursor + 1), KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(-1), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), WHEN_FOCUSED);
        resizeChart();
    }

    private void resizeChart()
    {
        int height = expanded ? 196 : 103;
        setPreferredSize(new Dimension(200, height));
        setMinimumSize(new Dimension(0, height));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        if (getParent() != null)
        {
            getParent().invalidate();
        }
        revalidate();
        repaint();
    }

    private void point(int i)
    {
        cursor = timeline == null ? -1 : Math.min(timeline.period.intervals - 1, Math.max(-1, i));
        repaint();
    }

    void showData(History.Snapshot data, Period period, Skill skill, boolean playing, boolean idle, boolean rates)
    {
        if (timeline == null || timeline.period != period || this.skill != skill)
        {
            cursor = -1;
        }
        timeline = data.timeline(period);
        since = data.since;
        this.skill = skill;
        this.playing = playing;
        this.idle = idle;
        this.rates = rates;
        repaint();
    }

    private int plotWidth()
    {
        return Math.max(1, getWidth() - LEFT - 9);
    }

    private long value(int i)
    {
        if (timeline.start + (i + 1) * timeline.period.intervalMillis < since)
        {
            return -1;
        }
        return rates ? timeline.rate(skill, i, playing, idle) : timeline.gained(skill, i);
    }

    private String reading(int i)
    {
        long end = timeline.start + (i + 1) * timeline.period.intervalMillis;
        String pattern = timeline.period.millis > Period.DAY.millis ? "EEE HH:mm" :
            timeline.period.intervalMillis < 60_000 ? "HH:mm:ss" : "HH:mm";
        DateTimeFormatter time = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault());
        String label = time.format(Instant.ofEpochMilli(end));
        if (rates)
        {
            label = time.format(Instant.ofEpochMilli(end - timeline.period.intervalMillis)) + " - " + label;
        }
        long n = value(i);
        String number = n >= 10_000_000 ? axis(n) : String.format(Locale.US, "%,d", n);
        return label + "   " + (n < 0 ? "No data" : number + (rates ? " XP/h" : " XP"));
    }

    private static String axis(long n)
    {
        if (n < 1000)
        {
            return Long.toString(n);
        }
        double unit = n >= 1e9 ? 1e9 : n >= 1e6 ? 1e6 : 1e3;
        return String.format(Locale.US, n / unit < 10 ? "%.1f" : "%.0f", n / unit)
            + (unit == 1e9 ? "B" : unit == 1e6 ? "M" : "K");
    }

    @Override
    protected void paintComponent(Graphics graphics)
    {
        Graphics2D g = (Graphics2D) graphics.create();
        try
        {
            g.setColor(ColorScheme.DARKER_GRAY_COLOR);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (timeline == null)
            {
                return;
            }
            if (hasFocus())
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
            Period period = timeline.period;
            int count = period.intervals;
            int bottom = getHeight() - 23;
            int width = plotWidth();
            int right = LEFT + width;
            FontMetrics fm = g.getFontMetrics();
            long peak = 0;
            for (int i = 0; i < count; i++)
            {
                peak = Math.max(peak, value(i));
            }
            if (peak == 0)
            {
                String text = timeline.gained(skill, count - 1) == 0 ? "No XP in this period" : "Waiting for timer";
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, getHeight() / 2 + 4);
                return;
            }
            int steps = expanded ? 4 : 2;
            for (int j = 0; j <= steps; j++)
            {
                int y = bottom - (bottom - TOP) * j / steps;
                g.setColor(GRID);
                g.drawLine(LEFT, y, right, y);
                String text = axis(peak * j / steps);
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawString(text, LEFT - 5 - fm.stringWidth(text), y + 4);
            }
            Color accent = rates ? MINT : GOLD;
            Path2D line = new Path2D.Double();
            double start = LEFT + width * Math.max(0.0, (double) (since - timeline.start) / period.millis);
            line.moveTo(start, bottom);
            int pointX = 0;
            int pointY = 0;
            for (int i = 0; i < count; i++)
            {
                int x = LEFT + i * width / count;
                int next = LEFT + (i + 1) * width / count;
                long n = value(i);
                int y = bottom - (int) Math.round((bottom - TOP) * (double) Math.max(0, n) / peak);
                if (i == cursor)
                {
                    pointX = rates ? (x + next) / 2 : next;
                    pointY = y;
                }
                if (n < 0)
                {
                    continue;
                }
                if (rates)
                {
                    g.setColor(i == cursor ? Color.WHITE : accent);
                    g.fillRect(x, Math.min(bottom - 1, y), Math.max(1, next - x - 1), Math.max(1, bottom - y));
                }
                else
                {
                    line.lineTo(next, y);
                }
            }
            if (!rates)
            {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Path2D area = new Path2D.Double(line);
                area.lineTo(right, bottom);
                area.closePath();
                g.setColor(new Color(255, 199, 98, 36));
                g.fill(area);
                g.setColor(accent);
                g.setStroke(new BasicStroke(2f));
                g.draw(line);
                g.fillOval(right - 3, TOP - 3, 6, 6);
            }
            if (cursor >= 0)
            {
                g.setColor(Color.WHITE);
                if (!rates || value(cursor) < 0)
                {
                    g.setStroke(new BasicStroke(1f));
                    g.drawLine(pointX, TOP, pointX, bottom);
                    if (value(cursor) >= 0)
                    {
                        g.fillOval(pointX - 3, pointY - 3, 6, 6);
                    }
                }
                String label = reading(cursor);
                g.drawString(label, (getWidth() - fm.stringWidth(label)) / 2, bottom + 16);
            }
            else
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                String leftLabel = period.label + " ago";
                int gapStart = LEFT + fm.stringWidth(leftLabel);
                int gapEnd = right - fm.stringWidth("Now");
                g.drawString(leftLabel, LEFT, bottom + 16);
                long seconds = period.intervalMillis / 1000;
                String unit = seconds < 60 ? seconds + "s" : seconds < 3600 ? seconds / 60 + "m" : seconds / 3600 + "h";
                String step = unit + (rates ? " bars" : " steps");
                if (gapEnd - gapStart < fm.stringWidth(step) + 18)
                {
                    step = unit;
                }
                g.drawString(step, (gapStart + gapEnd - fm.stringWidth(step)) / 2, bottom + 16);
                g.drawString("Now", gapEnd, bottom + 16);
            }
        }
        finally
        {
            g.dispose();
        }
    }
}
