package org.traincontrol.gui.locomotive;

import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions for locomotive mapping pages
 * @author Adam
 */
public class KeyboardPageContextMenu extends PopupMenuTrigger
{    
    protected LocomotiveKeyboardPages.Keyboard ui;
    
    public KeyboardPageContextMenu(LocomotiveKeyboardPages.Keyboard u)
    {
        this.ui = u;
    }
    
    @Override
    protected void showPopup(MouseEvent e)
    {
        RightClickMenu menu = new RightClickMenu(ui, e);
        TooltipText.wrapTheTooltips(menu);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }
    
    final class RightClickMenu extends JPopupMenu
    {
        JMenuItem menuItem;

        public RightClickMenu(LocomotiveKeyboardPages.Keyboard ui, MouseEvent e)
        {
            add(UiStyle.item(I18n.f("page.ui.menuRenamePage", ui.getLocMappingNumber()),
                () -> ui.locMappingPages().renameCurrentPage(ui.frame())));
            addMove(ui, "page.ui.menuMovePageLeft", -1, "layout.ui.tooltipPageIsFirst");
            addMove(ui, "page.ui.menuMovePageRight", 1, "layout.ui.tooltipPageIsLast");

            addSeparator();

            add(UiStyle.item(I18n.t("page.ui.menuCopyMappings"),
                () -> ui.locMappingPages().copyCurrentPage()));

            menuItem = add(UiStyle.item(I18n.t("page.ui.menuPasteMappings"),
                () -> ui.locMappingPages().pasteCopiedPage(ui.frame())));
            menuItem.setEnabled(ui.locMappingPages().pageCopied());
            addSeparator();

            menuItem = add(UiStyle.item(I18n.t("page.ui.menuMapUnassignedLocomotives"),
                () -> ui.locMappingPages().mapUnassignedLocomotives()));
            menuItem.setToolTipText(I18n.t("page.ui.tooltip.fillHint"));
            addSeparator();

            add(UiStyle.item(I18n.t("page.ui.menuResetCurrentMappings"),
                () -> ui.locMappingPages().clearCurrentPage(ui.frame())));
            addSeparator();

            // No number on this one, though Delete below has one: "Add Page 11" beside "Delete Page 4" invites working
            // out how they relate, which is not at all.  Delete keeps its number because it names something that
            // exists.
            menuItem = add(UiStyle.item(I18n.t("page.ui.menuAddPage"),
                () -> ui.locMappingPages().addLocMappingPage(ui.frame())));
            // Grayed at the ceiling, with the reason on it, as Delete does below.
            menuItem.setEnabled(ui.canAddLocMappingPage());
            menuItem.setToolTipText(menuItem.isEnabled() ? I18n.t("page.ui.tooltipAddPage")
                : I18n.f("page.ui.errorTooManyPages", LocomotiveKeyboardPages.MAX_LOC_MAPPINGS));

            // Offered and refused rather than hidden, with the reason on it: an item that comes and goes reads as an
            // interface that cannot make up its mind.
            menuItem = add(UiStyle.item(I18n.f("page.ui.menuDeletePage", ui.getLocMappingNumber()),
                () -> ui.locMappingPages().deleteCurrentLocMappingPage(ui.frame())));
            menuItem.setEnabled(ui.locMappingPages().canDeleteCurrentPage());
            menuItem.setToolTipText(I18n.t("page.ui.tooltipDeletePage"));
        }

        /** The item that moves the page showing by `by` places (FR-351), grayed with `atTheEnd` where there is none. */
        private void addMove(LocomotiveKeyboardPages.Keyboard ui, String text, int by, String atTheEnd)
        {
            JMenuItem item = add(UiStyle.item(I18n.t(text),
                () -> ui.locMappingPages().movePage(ui.getLocMappingNumber(), ui.getLocMappingNumber() + by)));

            if (!ui.locMappingPages().canMovePage(ui.getLocMappingNumber(), ui.getLocMappingNumber() + by))
            {
                item.setEnabled(false);
                item.setToolTipText(I18n.t(atTheEnd));
            }
        }
    }
}
   