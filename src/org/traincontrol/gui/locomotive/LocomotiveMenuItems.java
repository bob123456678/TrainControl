package org.traincontrol.gui.locomotive;

import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;

/**
 * The menu items of a locomotive rather than of the place it was right-clicked, shared by
 * {@link LocomotiveButtonContextMenu} and {@link LocomotiveSelectorContextMenu}; each menu orders them among its own.
 *
 * @author Adam
 */
final class LocomotiveMenuItems
{
    /** What the items reach of the main window. */
    interface Main
    {
        boolean openLocomotiveSettings(Locomotive l, LocomotiveSettingsWindow.Tab tab, Integer function);
        LocomotiveActions locomotiveActions();
    }

    private LocomotiveMenuItems()
    {
    }

    /** The item that opens the window on its first tab, under this label; a locomotive that cannot be edited opens locked. */
    static JMenuItem settings(Main ui, Locomotive loc, String label)
    {
        JMenuItem item = new JMenuItem(label);

        item.setName("menu.locomotiveSettings");
        item.addActionListener(event -> ui.openLocomotiveSettings(loc, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null));

        return item;
    }

    static JMenuItem deleteFromDatabase(Main ui, Locomotive loc, MouseEvent evt)
    {
        JMenuItem item = new JMenuItem(I18n.t("loc.ui.menuDeleteFromDatabase"));

        item.setForeground(java.awt.Color.RED);
        item.addActionListener(event -> ui.locomotiveActions().deleteLoc(loc.getName(), evt));

        return item;
    }

    /**
     * Set as, edit or view a multi-unit - the locomotive's own, so the keyboard's menu and the locomotive database's
     * offer the same item.  A multi-unit the Central Station defines is shown, not edited.
     *
     * @param ui the main window
     * @param loc the locomotive
     * @return the item
     */
    static JMenuItem multiUnit(Main ui, Locomotive loc)
    {
        String text = loc.getDecoderType() == Locomotive.decoderType.MULTI_UNIT
            ? I18n.t("loc.ui.menuViewMultiUnitLocomotives")
            : loc.hasLinkedLocomotives() ? I18n.t("loc.ui.menuEditMultiUnitLocomotives") : I18n.t("loc.ui.menuSetAsMultiUnit");

        JMenuItem item = new JMenuItem(text);

        item.setName("menu.multiUnit");
        item.addActionListener(event -> ui.openLocomotiveSettings(loc, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null));

        return item;
    }
}
