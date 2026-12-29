package com.rollingxp;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import net.runelite.api.Skill;
import net.runelite.client.ui.FontManager;

/** A ranking row can switch skills while its context menu is still open. */
final class SkillResetMenu extends JPopupMenu
{
    @FunctionalInterface
    interface Handler
    {
        void change(String profile, Skill skill, boolean undo);
    }

    private final String profile;
    private final Skill skill;
    private final boolean canUndo;

    static void bind(JComponent row, History.Snapshot data, Skill skill, Handler handler)
    {
        String profile = data.profile();
        if (skill == null || profile == null || handler == null)
        {
            row.setComponentPopupMenu(null);
            return;
        }
        boolean canUndo = data.resetAt(skill) != Long.MIN_VALUE;
        SkillResetMenu old = (SkillResetMenu) row.getComponentPopupMenu();
        if (old == null || old.skill != skill || !profile.equals(old.profile) || old.canUndo != canUndo)
        {
            row.setComponentPopupMenu(new SkillResetMenu(profile, skill, canUndo, handler));
        }
    }

    private SkillResetMenu(String profile, Skill skill, boolean canUndo, Handler handler)
    {
        this.profile = profile;
        this.skill = skill;
        this.canUndo = canUndo;
        item("Reset " + skill.getName(), "Restart XP gained and XP/h. Total and history stay intact.", handler, false);
        if (canUndo)
        {
            item("Undo reset", "Show the full rolling periods again, including new XP.", handler, true);
        }
    }

    private void item(String label, String hint, Handler handler, boolean undo)
    {
        JMenuItem item = new JMenuItem(label);
        item.setFont(FontManager.getRunescapeFont());
        item.setToolTipText(hint);
        item.addActionListener(e -> handler.change(profile, skill, undo));
        add(item);
    }
}
