package com.rollingxp;

import java.awt.AlphaComposite;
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
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import net.runelite.api.Skill;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

final class XpChart extends JButton
{
    static final Color MINT = new Color(0x65e1bd);
    static final Color GOLD = new Color(0xffc762);
    private static final Color GRID = new Color(0x414141);
    private static final int LEFT = 38;
    private static final int TOP = 24;
    private static final Color PREVIOUS = new Color(0xc8bcff);
    private static final BasicStroke DASH = new BasicStroke(1, BasicStroke.CAP_BUTT,
        BasicStroke.JOIN_MITER, 10, new float[]{4, 3}, 0);
    private History.Timeline previous;
    private Map<Skill, Icon> icons = Collections.emptyMap();
    private XpChartDistribution shares;
    private boolean frozen;
    private String endLabel = "Now";
    private boolean distribution;
    private boolean compare;
    private boolean skillColors = true;
    private boolean animations;
    private long average;
    private long transitionStart;
    private final Timer transition = new Timer(16, e ->
    {
        if (System.nanoTime() - transitionStart >= 160_000_000L)
        {
            ((Timer) e.getSource()).stop();
        }
        repaint();
    });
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

        setBorderPainted(false);
        setContentAreaFilled(false);
        setFocusPainted(false);
        addActionListener(event ->
        {
            expanded = !expanded;
            point(-1);
            resizeChart();
        });
        MouseAdapter inspect = new MouseAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                if (timeline != null)
                {
                    int x = e.getX() - LEFT;
                    point(shares != null ? shares.hit(e.getY(), getHeight(), expanded)
                        : x < 0 || x > plotWidth() ? -1 : intervalAt(x));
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
        registerKeyboardAction(e -> point(cursor < 0 ? count() - 1 : Math.max(0, cursor - 1)),
            KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(cursor + 1), KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(-1), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(cursor < 0 ? count() - 1 : Math.max(0, cursor - 1)),
            KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), WHEN_FOCUSED);
        registerKeyboardAction(e -> point(cursor + 1), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), WHEN_FOCUSED);
        resizeChart();
    }

    private void resizeChart()
    {
        setToolTipText((expanded ? "Click to shrink" : "Click to enlarge") + ". Use arrow keys to inspect.");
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

    private int count()
    {
        return shares != null ? shares.rows(expanded) : timeline == null ? 0 : timeline.period.intervals;
    }

    private void point(int i)
    {
        cursor = Math.min(count() - 1, Math.max(-1, i));
        getAccessibleContext().setAccessibleDescription(cursor < 0 ? null : reading());
        repaint();
    }

    void setIcons(Map<Skill, Icon> images)
    {
        icons = images;
    }

    void setFrozen(boolean frozen)
    {
        this.frozen = frozen;
    }

    void setOptions(boolean distribution, boolean compare, boolean skillColors, boolean animations)
    {
        this.distribution = distribution;
        this.compare = compare;
        this.skillColors = skillColors;
        this.animations = animations;
        if (!animations)
        {
            transition.stop();
        }
    }

    void showData(History.Snapshot data, Period period, Skill skill, boolean playing, boolean idle, boolean rates)
    {
        endLabel = frozen ? AnalysisChart.time(data.now, "HH:mm") : "Now";
        if (timeline == null || timeline.period != period || this.skill != skill || this.rates != rates
            || distribution != (shares != null))
        {
            point(-1);
            if (animations && timeline != null && isShowing())
            {
                transitionStart = System.nanoTime();
                transition.restart();
            }
        }
        timeline = data.timeline(period);
        previous = compare && data.resetAt(skill) <= timeline.start - period.millis
            ? data.previousTimeline(period) : null;
        shares = distribution ? new XpChartDistribution(data, period) : null;
        since = period == Period.ALL_TIME ? data.firstSeen() : Math.max(data.since, data.resetAt(skill));
        this.skill = skill;
        this.playing = playing;
        this.idle = idle;
        this.rates = rates;
        average = rates ? data.rate(period, skill, playing, idle) : 0;
        point(cursor);
    }

    private int plotWidth()
    {
        return Math.max(1, getWidth() - LEFT - 9);
    }

    private int intervalAt(int x)
    {
        // Bars cover [left, right). A cumulative point belongs to the interval ending there.
        int offset = rates ? x + 1 : x;
        return Math.max(0, (offset * count() - 1) / plotWidth());
    }

    private long value(History.Timeline series, int i)
    {
        if (series.boundary(i + 1) < since)
        {
            return -1;
        }
        long rate = series.rate(skill, i, playing, idle);
        if (rates)
        {
            return rate;
        }
        long xp = series.gained(skill, i);
        // Keep a final drop even if its timer has not started yet.
        return rate < 0 && xp == series.gained(skill, i - 1) ? -1 : xp;
    }

    private String interval(History.Timeline series)
    {
        long start = series.boundary(cursor);
        if (series.period == Period.ALL_TIME && series.boundary(cursor + 1) - start >= Period.HOUR.millis)
        {
            return AnalysisChart.time(start, "d MMM HH:mm") + " - " + AnalysisChart.time(series.boundary(cursor + 1), "d MMM HH:mm");
        }
        DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH).withZone(ZoneId.systemDefault());
        DateTimeFormatter day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).withZone(ZoneId.systemDefault());
        Instant end = Instant.ofEpochMilli(series.boundary(cursor + 1));
        return (rates ? time.format(Instant.ofEpochMilli(start)) + " - " : "") + time.format(end) + "  " + day.format(end);
    }

    private String number(long value)
    {
        return value < 0 ? "No data" : String.format(Locale.US, "%,d", value) + (rates ? " XP/h" : " XP");
    }

    private String reading()
    {
        if (shares != null)
        {
            return shares.reading(cursor, expanded);
        }
        String text = interval(timeline) + "   " + number(value(timeline, cursor));
        return previous == null ? text : text + "   Previous " + interval(previous) + "   " + number(value(previous, cursor));
    }

    @Override
    public String getToolTipText(MouseEvent e)
    {
        String action = expanded ? "Click to shrink" : "Click to enlarge";
        return cursor < 0 ? getToolTipText()
            : "<html>" + reading().replace("   Previous ", "<br>Previous ") + "<br>" + action + "</html>";
    }

    private static String axis(long n)
    {
        if (n < 1000)
        {
            return Long.toString(n);
        }
        String units = "KMBTQ";
        double amount = n / 1000.0;
        int i = 0;
        while (amount >= 999.5 && i < units.length() - 1)
        {
            amount /= 1000.0;
            i++;
        }
        return String.format(Locale.US, amount < 10 ? "%.1f" : "%.0f", amount) + units.charAt(i);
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

            if (transition.isRunning())
            {
                float remaining = Math.max(0, 1 - (System.nanoTime() - transitionStart) / 160_000_000f);
                g.setComposite(AlphaComposite.SrcOver.derive(1 - 0.45f * remaining * remaining));
            }
            if (shares != null)
            {
                if (count() == 0)
                {
                    center(g, "No XP in this period", getHeight() / 2 + 4);
                }
                else
                {
                    shares.paint(g, this, icons, expanded, skillColors, cursor);
                }
                return;
            }
            paintTimeline(g);
        }
        finally
        {
            g.dispose();
        }
    }

    private void center(Graphics2D g, String text, int baseline)
    {
        g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
        g.drawString(text, (getWidth() - g.getFontMetrics().stringWidth(text)) / 2, baseline);
    }

    private int x(int i)
    {
        int start = LEFT + i * plotWidth() / count();
        int end = LEFT + (i + 1) * plotWidth() / count();
        return rates ? (start + end) / 2 : end;
    }

    private int y(long n, long scale)
    {
        int bottom = getHeight() - 22;
        return bottom - (int) Math.round((bottom - TOP) * (double) n / scale);
    }

    private void paintTimeline(Graphics2D g)
    {
        int peak = 0;
        long scale = average;
        for (int i = 0; i < count(); i++)
        {
            if (value(timeline, i) > value(timeline, peak))
            {
                peak = i;
            }
            if (previous != null)
            {
                scale = Math.max(scale, value(previous, i));
            }
        }
        long high = value(timeline, peak);
        scale = Math.max(scale, high);
        if (scale <= 0)
        {
            center(g, timeline.gained(skill, count() - 1) == 0 ? "No XP in this period" : "Waiting for timer",
                getHeight() / 2 + 4);
            return;
        }
        paintGrid(g, scale);
        Color accent = SkillPalette.color(skill, !skillColors);
        if (rates)
        {
            paintBars(g, scale, accent);
        }
        else
        {
            trace(g, timeline, scale, accent);
        }
        if (previous != null)
        {
            trace(g, previous, scale, PREVIOUS);
        }
        if (high > 0)
        {
            marker(g, x(peak), y(high, scale), accent);
        }
        if (cursor >= 0)
        {
            paintCursor(g, scale);
        }
        else
        {
            paintLegend(g, high, accent);
        }
    }

    private void paintGrid(Graphics2D g, long scale)
    {
        int bottom = getHeight() - 22;
        int right = LEFT + plotWidth();
        FontMetrics fm = g.getFontMetrics();
        int steps = (int) Math.min(scale, expanded ? 4 : 2);
        for (int j = 0; j <= steps; j++)
        {
            int y = bottom - (bottom - TOP) * j / steps;
            g.setColor(GRID);
            g.drawLine(LEFT, y, right, y);
            String text = axis(scale * j / steps);
            g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
            g.drawString(text, LEFT - 5 - fm.stringWidth(text), y + 4);
        }
    }

    private void paintBars(Graphics2D g, long scale, Color accent)
    {
        int bottom = getHeight() - 22;
        int right = LEFT + plotWidth();
        for (int i = 0; i < count(); i++)
        {
            long n = value(timeline, i);
            if (n < 0)
            {
                continue;
            }
            int left = LEFT + i * plotWidth() / count();
            int end = LEFT + (i + 1) * plotWidth() / count();
            int top = Math.min(bottom - 1, y(n, scale));
            g.setColor(i == cursor ? Color.WHITE : accent);
            g.fillRect(left, top, Math.max(1, end - left - 1), bottom - top);
        }
        if (average == 0)
        {
            return;
        }
        int mean = y(average, scale);
        g.setStroke(DASH);
        g.setColor(ColorScheme.DARKER_GRAY_COLOR);
        g.drawLine(LEFT, mean + 1, right, mean + 1);
        g.setColor(Color.WHITE);
        g.drawLine(LEFT, mean, right, mean);
    }

    private void paintCursor(Graphics2D g, long scale)
    {
        int bottom = getHeight() - 22;
        int right = LEFT + plotWidth();
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Color.WHITE);
        int px = x(cursor);
        long n = value(timeline, cursor);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(px, TOP - 3, px, bottom);
        if (n >= 0)
        {
            int py = y(n, scale);
            g.setStroke(DASH);
            g.drawLine(LEFT, py, right, py);
            marker(g, px, py, Color.WHITE);
        }
        center(g, interval(timeline), bottom + 16);
        g.setColor(Color.WHITE);
        String text = number(n);
        g.drawString(text, 7, 13);
        if (previous != null)
        {
            long prior = value(previous, cursor);
            if (prior >= 0 && prior != n)
            {
                marker(g, px, y(prior, scale), PREVIOUS);
            }
            String label = "Prev " + (prior < 0 ? "N/A" : axis(prior));
            g.setColor(PREVIOUS);
            if (fm.stringWidth(text + label) + 18 <= getWidth())
            {
                g.drawString(label, right - fm.stringWidth(label), 13);
            }
        }
    }

    private void paintLegend(Graphics2D g, long high, Color accent)
    {
        int bottom = getHeight() - 22;
        int right = LEFT + plotWidth();
        FontMetrics fm = g.getFontMetrics();
        String label = (rates ? "Peak " : "Gained ") + (high < 0 ? "N/A" : axis(high));
        g.setColor(accent);
        g.fillOval(8, 7, 6, 6);
        g.setColor(Color.WHITE);
        g.drawString(label, 18, 13);
        if (rates)
        {
            String avg = "Avg " + axis(average);
            int start = right - fm.stringWidth(avg);
            g.setStroke(DASH);
            g.drawLine(start - 15, 9, start - 3, 9);
            g.drawString(avg, start, 13);
        }
        String left = timeline.period == Period.ALL_TIME ? AnalysisChart.time(timeline.start, "d MMM") : timeline.period.label + " ago";
        String step = stepLabel();
        int last = right - fm.stringWidth(endLabel);
        g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
        g.drawString(left, 7, bottom + 16);
        g.drawString(endLabel, last, bottom + 16);
        int start = 7 + fm.stringWidth(left);
        if (compare && timeline.period != Period.ALL_TIME)
        {
            step = previous == null ? "No prior data" : "Previous";
            g.setColor(previous == null ? ColorScheme.LIGHT_GRAY_COLOR : PREVIOUS);
        }
        int mid = (start + last - fm.stringWidth(step)) / 2;
        if (previous != null)
        {
            g.setStroke(new BasicStroke(2));
            g.drawLine(mid - 10, bottom + 12, mid, bottom + 12);
            mid += 5;
        }
        g.drawString(step, mid, bottom + 16);
    }

    private String stepLabel()
    {
        if (timeline.period == Period.ALL_TIME)
        {
            return "All time";
        }
        long seconds = timeline.period.intervalMillis / 1000;
        String unit = seconds < 60 ? seconds + "s" : seconds < 3600 ? seconds / 60 + "m" : seconds / 3600 + "h";
        return unit + (rates ? " bars" : " steps");
    }

    private void marker(Graphics2D g, int x, int y, Color color)
    {
        g.setColor(ColorScheme.DARKER_GRAY_COLOR);
        g.fillOval(x - 4, y - 4, 8, 8);
        g.setColor(color);
        g.fillOval(x - 3, y - 3, 6, 6);
    }

    private void trace(Graphics2D g, History.Timeline series, long scale, Color color)
    {
        Graphics2D line = (Graphics2D) g.create();
        line.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int bottom = getHeight() - 22;
        for (int i = 0; i < count(); i++)
        {
            if (value(series, i) < 0)
            {
                continue;
            }
            int left = rates ? x(i) : LEFT + i * plotWidth() / count();
            int firstY = y(rates ? value(series, i) : series.gained(skill, i - 1), scale);
            Path2D path = new Path2D.Double();
            path.moveTo(left, firstY);
            do
            {
                path.lineTo(x(i), y(value(series, i), scale));
                i++;
            }
            while (i < count() && value(series, i) >= 0);
            if (series == timeline)
            {
                Path2D area = new Path2D.Double(path);
                area.lineTo(x(i - 1), bottom);
                area.lineTo(left, bottom);
                area.closePath();
                line.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 38));
                line.fill(area);
            }
            else
            {
                line.setColor(ColorScheme.DARKER_GRAY_COLOR);
                line.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                line.draw(path);
            }
            line.setColor(color);
            line.setStroke(new BasicStroke(series == timeline ? 2f : 1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            line.draw(path);
        }
        line.dispose();
    }
}
