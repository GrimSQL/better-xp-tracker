package com.rollingxp;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToLongFunction;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.ColorScheme;
import static com.rollingxp.AnalysisChart.number;

final class AnalysisDistribution extends JPanel
{
    private final JLabel title = AnalysisPanel.heading("");
    private final JLabel total = AnalysisPanel.label("");
    private final JPanel rows = new JPanel();
    private final Map<Skill, Row> skills = new EnumMap<>(Skill.class);

    AnalysisDistribution(SkillIconManager icons)
    {
        super(new BorderLayout(0, 8));
        JPanel header = new JPanel(new BorderLayout());
        header.add(title, BorderLayout.WEST);
        header.add(total, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        for (Skill s : Skill.values())
        {
            Row row = new Row(icons, s);
            rows.add(row);
            skills.put(s, row);
        }
        add(AnalysisPanel.scroll(rows));
    }

    void showData(String dates, AnalysisQuery.Result now, AnalysisQuery.Result old, boolean colors)
    {
        showData(dates, now::gained, old == null ? null : old::gained, colors);
    }

    void showData(String dates, ToLongFunction<Skill> gains, ToLongFunction<Skill> before, boolean colors)
    {
        long all = gains.applyAsLong(null);
        title.setText(dates);
        total.setText((all == 0 ? "No XP in this period" : number(all) + " XP")
            + (before == null ? "" : "     Previous   " + number(before.applyAsLong(null)) + " XP"));
        List<Skill> ranked = new ArrayList<>(skills.keySet());
        ranked.sort(Comparator.comparingLong(gains).reversed());
        int index = 0;
        for (Skill s : ranked)
        {
            Row row = skills.get(s);
            long gained = gains.applyAsLong(s);
            long old = before == null ? -1 : before.applyAsLong(s);
            row.setVisible(gained > 0 || old > 0);
            if (row.isVisible())
            {
                if (rows.getComponent(index) != row)
                {
                    rows.setComponentZOrder(row, index);
                }
                index++;
                row.share = all == 0 ? 0 : (double) gained / all;
                row.color = colors ? SkillPalette.color(s) : XpChart.MINT;
                row.amount.setText(number(gained) + " XP" + (old < 0 ? "" : "    Previous  " + number(old) + " XP"));
                row.amount.setPreferredSize(new Dimension(before == null ? 120 : 267, 32));
                row.percent.setText(row.share > 0 && row.share < 0.001 ? "<0.1%"
                    : String.format(Locale.US, "%.1f%%", row.share * 100));
            }
        }
        rows.revalidate();
        rows.repaint();
    }

    private static final class Row extends JPanel
    {
        final JLabel percent = AnalysisPanel.label("");
        final JLabel amount = AnalysisPanel.label("");
        double share;
        Color color;

        Row(SkillIconManager icons, Skill skill)
        {
            super(new BorderLayout(10, 0));
            setOpaque(false);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            setPreferredSize(new Dimension(0, 36));
            setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 12, 0, 12));
            JLabel label = AnalysisPanel.label(skill.getName());
            label.setIcon(new ImageIcon(icons.getSkillImage(skill, true)));
            label.setPreferredSize(new Dimension(113, 32));
            label.setForeground(Color.WHITE);
            add(label, BorderLayout.WEST);
            JPanel figures = new JPanel(new BorderLayout(14, 0));
            figures.setOpaque(false);
            percent.setPreferredSize(new Dimension(54, 32));
            percent.setHorizontalAlignment(JLabel.RIGHT);
            percent.setForeground(Color.WHITE);
            figures.add(percent, BorderLayout.WEST);
            amount.setHorizontalAlignment(JLabel.RIGHT);
            figures.add(amount, BorderLayout.EAST);
            add(figures, BorderLayout.EAST);
            add(new JPanel()
            {
                @Override
                protected void paintComponent(Graphics g)
                {
                    int y = getHeight() / 2 - 5;
                    g.setColor(ColorScheme.MEDIUM_GRAY_COLOR);
                    g.fillRect(0, y, getWidth(), 10);
                    if (share > 0)
                    {
                        g.setColor(color);
                        g.fillRect(0, y, Math.max(1, (int) Math.round(getWidth() * share)), 10);
                    }
                }
            });
        }
    }
}
