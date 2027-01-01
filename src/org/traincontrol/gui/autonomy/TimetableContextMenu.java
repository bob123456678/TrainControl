package org.traincontrol.gui.autonomy;

import java.awt.Color;
import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any timetable entry is right-clicked
 * @author Adam
 */
public class TimetableContextMenu extends PopupMenuTrigger
{    
    protected TimetableTab.Main ui;
    
    public TimetableContextMenu(TimetableTab.Main u)
    {
        this.ui = u;
    }
    
    @Override
    protected void showPopup(MouseEvent e)
    {
        if (ui.getTimetableEntryAtCursor(e) != null)
        {
            RightClickMenu menu = new RightClickMenu(ui, e);
            TooltipText.wrapTheTooltips(menu);
            menu.show(e.getComponent(), e.getX(), e.getY());
        }
    }
    
    final class RightClickMenu extends JPopupMenu
    {
        /** Why the items are gray, or null: every handler refuses during a run, so none is offered then. */
        private final String busy;

        public RightClickMenu(TimetableTab.Main ui, MouseEvent e)
        {
            busy = ui.aRunHoldsTheSetup() ? I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING) : null;

            addItem(I18n.t("timetable.ui.menuChangeDelay"), I18n.t("timetable.ui.tooltip.changeDelay"),
                () -> ui.timetableTab().updateTimetableDelay(e));
            addItem(I18n.t("timetable.ui.menuDeleteEntry"), null, () -> ui.timetableTab().deleteTimetableEntry(e));

            addSeparator();

            addItem(I18n.t("timetable.ui.menuRestartTimetable"), I18n.t("timetable.ui.tooltip.restartTimetable"),
                () -> ui.timetableTab().restartTimetable());

            addSeparator();

            addItem(I18n.t("timetable.ui.menuClearTimetable"), I18n.t("timetable.ui.tooltip.clearTimetable"),
                () -> ui.timetableTab().clearTimetable()).setForeground(Color.RED);
        }

        private JMenuItem addItem(String text, String tooltip, Runnable does)
        {
            JMenuItem item = add(UiStyle.item(text, does));
            item.setToolTipText(busy == null ? tooltip : busy);
            item.setEnabled(busy == null);
            return item;
        }
    }
}
   