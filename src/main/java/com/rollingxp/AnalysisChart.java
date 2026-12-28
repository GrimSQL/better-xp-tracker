package com.rollingxp;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

// All series share the same scale. Missing timer data breaks a line instead of dropping it to zero.
final class AnalysisChart extends JPanel
{
    static final class Line
    {
        final String label;
        final Color color;
        final long[] values;
        final boolean previous;
        final long average;

        Line(String label, Color color, long[] values, boolean previous, long average)
        {
            this.label = label;
            this.color = color;
            this.values = values;
            this.previous = previous;
            this.average = average;
        }
    }

    private static final BasicStroke SOLID = new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final BasicStroke DASH = new BasicStroke(1.25f, 0, 0, 1, new float[]{7, 5}, 0);
    private static final BasicStroke DOT = new BasicStroke(1.6f, 0, 0, 1, new float[]{2, 4}, 0);
    private static final int LEFT = 54;
    private static final int TOP = 24;
    private final List<Line> lines = new ArrayList<>();
    private long start;
    private long end;
    private int count;
    private boolean rates;
    private int anchor = -1;
    private int mouse = -1;
    private String empty = "Waiting for XP history";

    AnalysisChart(BiConsumer<Long, Long> select)
    {
        setBackground(ColorScheme.DARKER_GRAY_COLOR);
        setFont(FontManager.getRunescapeFont());
        setFocusable(true);
        getAccessibleContext().setAccessibleName("XP chart, use arrow keys to inspect intervals");
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        MouseAdapter events = new MouseAdapter()
        {
            @Override public void mouseMoved(MouseEvent e) { point(clamp(e.getX())); }
            @Override public void mouseDragged(MouseEvent e) { point(clamp(e.getX())); }
            @Override public void mouseExited(MouseEvent e) { if (anchor < 0) { point(-1); } }

            @Override
            public void mousePressed(MouseEvent e)
            {
                requestFocusInWindow();
                if (select != null && SwingUtilities.isLeftMouseButton(e) && count > 0)
                {
                    anchor = clamp(e.getX());
                    point(anchor);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e)
            {
                if (anchor >= 0)
                {
                    int x = clamp(e.getX());
                    long a = time(Math.min(x, anchor));
                    long b = time(Math.max(x, anchor));
                    boolean dragged = Math.abs(x - anchor) >= 3;
                    anchor = -1;
                    point(-1);
                    if (dragged && b > a)
                    {
                        select.accept(a, b);
                    }
                }
            }
        };
        addMouseListener(events);
        addMouseMotionListener(events);
        registerKeyboardAction(e -> step(-1), KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> step(1), KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> { anchor = -1; point(-1); },
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), WHEN_FOCUSED);
    }

    boolean dragging()
    {
        return anchor >= 0;
    }

    void plot(long from, long to, boolean hourly, List<Line> series, String emptyText)
    {
        start = from;
        end = to;
        rates = hourly;
        lines.clear();
        lines.addAll(series);
        count = series.isEmpty() ? 0 : series.get(0).values.length;
        empty = emptyText;
        repaint();
    }

    private int width() { return Math.max(1, getWidth() - LEFT - 18); }
    private int clamp(int x) { return Math.max(LEFT, Math.min(LEFT + width(), x)); }
    private long time(int x) { return start + (end - start) * (clamp(x) - LEFT) / width(); }
    private int bin()
    {
        int delta = clamp(mouse) - LEFT;
        // A cumulative point is at the right boundary of its bin, not the next sample.
        return Math.max(0, Math.min(count - 1, rates ? delta * count / width()
            : (int) Math.round((double) delta * count / width()) - 1));
    }
    private int x(int i) { return LEFT + (int) Math.round((i + (rates ? 0.5 : 1)) * width() / count); }

    private void point(int x)
    {
        mouse = x;
        repaint();
    }

    private void step(int direction)
    {
        if (count > 0)
        {
            int i = mouse < 0 ? (direction > 0 ? 0 : count - 1) : bin() + direction;
            point(x(Math.max(0, Math.min(count - 1, i))));
        }
    }

    static String time(long millis, String pattern)
    {
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(millis));
    }

    static String number(long value)
    {
        return value < 0 ? "-" : String.format(Locale.US, "%,d", value);
    }

    private static String axis(long value)
    {
        if (value < 1000)
        {
            return Long.toString(value);
        }
        double unit = value >= 1e9 ? 1e9 : value >= 1e6 ? 1e6 : 1e3;
        return String.format(Locale.US, value % unit == 0 ? "%.0f%s" : "%.1f%s",
            value / unit, unit == 1e9 ? "B" : unit == 1e6 ? "M" : "K");
    }

    private int y(long n, long max)
    {
        return getHeight() - 32 - (int) Math.round(n * (double) (getHeight() - 32 - TOP) / max);
    }

    @Override
    protected void paintComponent(Graphics graphics)
    {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try
        {
            if (hasFocus())
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
            long peak = 0;
            for (Line line : lines)
            {
                peak = Math.max(peak, line.average);
                for (long n : line.values)
                {
                    peak = Math.max(peak, n);
                }
            }
            if (peak == 0)
            {
                g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
                g.drawString(empty, (getWidth() - g.getFontMetrics().stringWidth(empty)) / 2, getHeight() / 2);
                return;
            }
            long unit = (long) Math.pow(10, Math.floor(Math.log10(peak / 4.0)));
            unit = Math.max(1, unit);
            long max = 4 * unit * (long) Math.ceil(peak / (4.0 * unit));
            drawAxes(g, max);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (Line line : lines)
            {
                drawLine(g, line, max);
            }
            if (mouse >= 0 && count > 0)
            {
                inspect(g, max);
            }
        }
        finally
        {
            g.dispose();
        }
    }

    private void drawAxes(Graphics2D g, long max)
    {
        FontMetrics fm = g.getFontMetrics();
        int right = LEFT + width();
        for (int i = 0; i <= 4; i++)
        {
            long n = max * i / 4;
            int y = y(n, max);
            g.setColor(new Color(0x414141));
            g.drawLine(LEFT, y, right, y);
            String label = axis(n);
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            g.drawString(label, LEFT - fm.stringWidth(label) - 8, y + 4);
        }
        int ticks = (int) Math.max(1, Math.min(end - start, width() / 95));
        String pattern = end - start >= ticks * Period.DAY.millis ? "d MMM" :
            end - start >= Period.DAY.millis ? "EEE HH:mm" : end - start < ticks * 1000L ? "HH:mm:ss.SSS"
                : end - start < Period.HOUR.millis ? "HH:mm:ss" : "HH:mm";
        // Edge labels point inward. Check their full widths as well as centered ticks.
        String[] labels = new String[ticks + 1];
        int[] positions = new int[ticks + 1];
        while (ticks > 0)
        {
            int next = LEFT;
            int i = 0;
            for (; i <= ticks; i++)
            {
                labels[i] = time(start + (end - start) * i / ticks, pattern);
                int size = fm.stringWidth(labels[i]);
                int offset = i == 0 ? 0 : i == ticks ? size : size / 2;
                positions[i] = LEFT + width() * i / ticks - offset;
                if (positions[i] < next)
                {
                    break;
                }
                next = positions[i] + size + 12;
            }
            if (i > ticks)
            {
                break;
            }
            ticks--;
        }
        for (int i = 0; i <= ticks; i++)
        {
            g.drawString(labels[i], positions[i], getHeight() - 10);
        }
    }

    private void drawLine(Graphics2D g, Line line, long max)
    {
        Color color = line.color;
        if (line.average > 0)
        {
            g.setStroke(DASH);
            g.setColor(color);
            g.drawLine(LEFT, y(line.average, max), LEFT + width(), y(line.average, max));
        }
        g.setStroke(line.previous ? DOT : SOLID);
        g.setColor(line.previous ? new Color(color.getRed(), color.getGreen(), color.getBlue(), 165) : color);
        int high = 0;
        for (int i = 0; i < count; i++)
        {
            long value = line.values[i];
            if (value < 0)
            {
                continue;
            }
            if (value > line.values[high])
            {
                high = i;
            }
            int x = x(i);
            int y = y(value, max);
            if (i == 0 && !rates)
            {
                g.drawLine(LEFT, y(0, max), x, y);
            }
            else if (i > 0 && line.values[i - 1] >= 0)
            {
                g.drawLine(x(i - 1), y(line.values[i - 1], max), x, y);
            }
            else
            {
                g.fillOval(x - 2, y - 2, 4, 4);
            }
        }
        if (!line.previous && line.values[high] > 0)
        {
            int x = x(high);
            int y = y(line.values[high], max);
            g.fillOval(x - 4, y - 4, 8, 8);
            if (rates && line == lines.get(lines.size() - 1) && mouse < 0)
            {
                String text = "Peak  " + number(line.values[high]) + " XP/h";
                g.drawString(text, Math.min(x, LEFT + width() - g.getFontMetrics().stringWidth(text)), y - 9);
            }
        }
    }

    private void inspect(Graphics2D g, long max)
    {
        int i = bin();
        int px = x(i);
        int bottom = getHeight() - 32;
        g.setStroke(new BasicStroke(1f));
        if (anchor >= 0)
        {
            int left = Math.min(anchor, mouse);
            int right = Math.max(anchor, mouse);
            g.setColor(new Color(255, 199, 98, 50));
            g.fillRect(left, TOP, right - left, bottom - TOP);
            g.setColor(XpChart.GOLD);
            g.drawRect(left, TOP, right - left, bottom - TOP);
            long a = time(left);
            long b = time(right);
            String pattern = b - a < 60000 ? "d MMM HH:mm:ss.SSS" : "d MMM HH:mm:ss";
            String label = time(a, pattern) + " - " + time(b, pattern);
            g.drawString(label, LEFT, TOP - 6);
            return;
        }
        g.setColor(Color.WHITE);
        g.drawLine(px, TOP, px, bottom);
        for (Line line : lines)
        {
            if (line.values[i] >= 0)
            {
                g.setColor(line.color);
                g.fillOval(px - 3, y(line.values[i], max) - 3, 6, 6);
            }
        }
        long a = start + (end - start) * i / count;
        long b = start + (end - start) * (i + 1) / count;
        String pattern = b - a < 1000 ? "HH:mm:ss.SSS" : "d MMM HH:mm:ss";
        String stamp = (rates ? time(a, pattern) + " - " : "") + time(b, pattern);
        int rows = Math.min(lines.size(), Math.max(1, (bottom - TOP - 35) / 18));
        int w = Math.max(216, g.getFontMetrics().stringWidth(stamp) + 22);
        for (Line line : lines)
        {
            w = Math.max(w, g.getFontMetrics().stringWidth(line.label + "   " + reading(line, i)) + 22);
        }
        int left = px > getWidth() / 2 ? Math.max(4, px - 14 - w) : Math.min(getWidth() - w - 4, px + 14);
        g.setColor(new Color(17, 17, 17, 235));
        g.fillRect(left, TOP, w, 32 + rows * 18);
        g.setColor(Color.WHITE);
        g.drawString(stamp, left + 9, TOP + 17);
        for (int row = 0; row < rows; row++)
        {
            Line line = lines.get(lines.size() - 1 - row);
            int y = TOP + 37 + row * 18;
            g.setColor(line.color);
            if (row == rows - 1 && lines.size() > rows)
            {
                g.drawString("+" + (lines.size() - row) + " more", left + 9, y);
                break;
            }
            g.drawString(line.label, left + 9, y);
            String value = reading(line, i);
            g.drawString(value, left + w - 9 - g.getFontMetrics().stringWidth(value), y);
        }
    }

    private String reading(Line line, int index)
    {
        return line.values[index] < 0 ? "No data" : number(line.values[index]) + (rates ? " XP/h" : " XP");
    }
}
