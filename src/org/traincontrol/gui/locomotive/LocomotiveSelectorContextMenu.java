package org.traincontrol.gui.locomotive;

import java.awt.Color;
import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any locomotive DB tile is right-clicked
 * @author Adam
 */
public class LocomotiveSelectorContextMenu extends JPopupMenu
{
    JMenuItem menuItem;

    public LocomotiveSelectorContextMenu(LocomotiveSelector.Main ui, MouseEvent e, Locomotive loc)
    {
        menuItem = new JMenuItem(loc.getName());
        menuItem.setEnabled(false);
        add(menuItem);

        addSeparator();

        // No current button means no key to render - (char) -1 painted as U+FFFF garbage.
        // Without a target the item is meaningless, so it is omitted rather than disabled.
        //
        // ONE CLAUSE, NOT TWO: `getKeyForCurrentButton` returns -1 and never null, so an `!= null` half is dead.
        int currentButtonKey = ui.getKeyForCurrentButton();

        if (currentButtonKey >= 0)
        {
            menuItem = new JMenuItem(
                I18n.f("loc.ui.menuAssignToButton", String.valueOf((char) currentButtonKey))
            );
            menuItem.addActionListener(event -> {
                ui.mapLocToCurrentButton(loc.getName());
                ui.getLocSelector().refreshToolTips();
            });
            add(menuItem);
        }

        add(LocomotiveMenuItems.settings(ui, loc, I18n.t("loc.ui.menuLocomotiveSettings")));

        addSeparator();

        add(LocomotiveMenuItems.deleteFromDatabase(ui, loc, e));

        TooltipText.wrapTheTooltips(this);

        if (e != null) ui.itemsPressFromWindow(this, javax.swing.SwingUtilities.getWindowAncestor(e.getComponent()));
    }
}
   