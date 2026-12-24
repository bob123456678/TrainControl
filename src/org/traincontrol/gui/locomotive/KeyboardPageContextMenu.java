package org.traincontrol.gui.locomotive;

import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.util.TooltipText;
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
        menu.show(e.getComponent(), e.getX(), e.getY());
    }
    
    final class RightClickMenu extends JPopupMenu
    {
        /**
         * Its tooltips wrapped where a line will not hold them, as it is shown (FR-112) - whatever set them.
         *
         * @param invoker where it is shown
         * @param x where it is shown
         * @param y where it is shown
         */
        @Override
        public void show(java.awt.Component invoker, int x, int y)
        {
            TooltipText.wrapTheTooltips(this);

            super.show(invoker, x, y);
        }

        JMenuItem menuItem;

        public RightClickMenu(LocomotiveKeyboardPages.Keyboard ui, MouseEvent e)
        {
            menuItem = new JMenuItem(
                I18n.f("page.ui.menuRenamePage", ui.getLocMappingNumber())
            );
            menuItem.addActionListener(event -> ui.locMappingPages().renameCurrentPage(ui.frame()));
            add(menuItem);
            addMove(ui, "page.ui.menuMovePageLeft", -1, "layout.ui.tooltipPageIsFirst");
            addMove(ui, "page.ui.menuMovePageRight", 1, "layout.ui.tooltipPageIsLast");

            addSeparator();

            menuItem = new JMenuItem(
                I18n.t("page.ui.menuCopyMappings")
            );
            menuItem.addActionListener(event -> ui.locMappingPages().copyCurrentPage());
            add(menuItem);

            menuItem = new JMenuItem(
                I18n.t("page.ui.menuPasteMappings")
            );
            if (ui.locMappingPages().pageCopied())
            {
                menuItem.addActionListener(event -> ui.locMappingPages().pasteCopiedPage(ui.frame()));
            }
            else
            {
                menuItem.setEnabled(false);
            }
            add(menuItem);
            addSeparator();

            menuItem = new JMenuItem(
                I18n.t("page.ui.menuMapUnassignedLocomotives")
            );
            menuItem.addActionListener(event -> ui.locMappingPages().mapUnassignedLocomotives());
            menuItem.setToolTipText(I18n.t("page.ui.tooltip.fillHint"));
            add(menuItem);
            addSeparator();

            menuItem = new JMenuItem(
                I18n.t("page.ui.menuResetCurrentMappings")
            );
            menuItem.addActionListener(event -> ui.locMappingPages().clearCurrentPage(ui.frame()));
            add(menuItem);
            addSeparator();

            // No number on this one, though Delete below has one: "Add Page 11" beside "Delete Page 4" invites working
            // out how they relate, which is not at all.  Delete keeps its number because it names something that
            // exists.
            menuItem = new JMenuItem(
                I18n.t("page.ui.menuAddPage")
            );
            // Grayed at the ceiling, with the reason on it, as Delete does below.
            if (ui.canAddLocMappingPage())
            {
                menuItem.addActionListener(event -> ui.locMappingPages().addLocMappingPage(ui.frame()));
                menuItem.setToolTipText(I18n.t("page.ui.tooltipAddPage"));
            }
            else
            {
                menuItem.setEnabled(false);
                menuItem.setToolTipText(
                    I18n.f("page.ui.errorTooManyPages", LocomotiveKeyboardPages.MAX_LOC_MAPPINGS));
            }
            add(menuItem);

            // Offered and refused rather than hidden, with the reason on it: an item that comes and goes reads as an
            // interface that cannot make up its mind.
            menuItem = new JMenuItem(
                I18n.f("page.ui.menuDeletePage", ui.getLocMappingNumber())
            );
            if (ui.locMappingPages().canDeleteCurrentPage())
            {
                menuItem.addActionListener(event -> ui.locMappingPages().deleteCurrentLocMappingPage(ui.frame()));
            }
            else
            {
                menuItem.setEnabled(false);
            }

            menuItem.setToolTipText(I18n.t("page.ui.tooltipDeletePage"));
            add(menuItem);
        }

        /** The item that moves the page showing by `by` places (FR-351), grayed with `atTheEnd` where there is none. */
        private void addMove(LocomotiveKeyboardPages.Keyboard ui, String text, int by, String atTheEnd)
        {
            JMenuItem item = new JMenuItem(I18n.t(text));
            item.addActionListener(event ->
                ui.locMappingPages().movePage(ui.getLocMappingNumber(), ui.getLocMappingNumber() + by));

            if (!ui.locMappingPages().canMovePage(ui.getLocMappingNumber(), ui.getLocMappingNumber() + by))
            {
                item.setEnabled(false);
                item.setToolTipText(I18n.t(atTheEnd));
            }

            add(item);
        }
    }
}
   