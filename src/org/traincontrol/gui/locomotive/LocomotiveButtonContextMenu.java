package org.traincontrol.gui.locomotive;

import java.awt.Color;
import java.awt.event.MouseEvent;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any locomotive button is right-clicked
 * @author Adam
 */
public class LocomotiveButtonContextMenu extends PopupMenuTrigger
{    
    /** What the keyboard's buttons, their menu and their drag and drop reach of the main window. */
    public interface Main extends LocomotiveMenuItems.Main, org.traincontrol.gui.util.FeatureMain
    {
        int getLocMappingNumber();
        void selectLocomotiveActivated(JButton button);
        boolean offersTheIconTools();
        LocomotiveIconActions locIconActions();
        Locomotive getButtonLocomotive(JButton b);
        boolean buttonHasLocomotive(JButton b);
        void setCopyTarget(JButton button, boolean cut);
        boolean hasCopyTarget();
        Locomotive getCopyTarget();
        Locomotive getSwapTarget();
        void doPaste(JButton b, boolean swap, boolean move);
        void applyPreferredFunctions(Locomotive l);
        void applyPreferredSpeed(Locomotive l);
        void savePreferredFunctions(Locomotive l);
        void savePreferredSpeed(Locomotive l);
        void locFunctionsOff(Locomotive l);
        /** The key the window's shortcut table gives this row. */
        javax.swing.KeyStroke shortcutKeys(String row);
    }

    protected Main ui;
    protected JButton source;
    
    /** Whether the locomotive has a saved speed preset: what Apply Saved Speed Preset needs, in the menu and on Alt+V. */
    public static boolean hasSpeedPreset(Locomotive l)
    {
        return l != null && l.getPreferredSpeed() > 0;
    }

    /** Whether Swap has two locomotives to exchange, the source key's and the one on `b`: for the menu and Control+S. */
    public static boolean canSwap(Main ui, JButton b)
    {
        return ui.hasCopyTarget() && ui.getSwapTarget() != null && ui.getButtonLocomotive(b) != null
            && !ui.getButtonLocomotive(b).getName().equals(ui.getSwapTarget().getName());
    }

    public LocomotiveButtonContextMenu(Main u, JButton source)
    {
        this.ui = u;
        this.source = source;
    }
    
    @Override
    protected void showPopup(MouseEvent e)
    {
        RightClickMenu menu = new RightClickMenu(ui);
        TooltipText.wrapTheTooltips(menu);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }
    
    /**
     * The main window's locomotive menu, the same from every door on the active locomotive (FR-281).
     *
     * @param loc the locomotive shown
     * @param function the function button it was opened from, or null; Edit Functions... opens on it, else on F0
     * @return the menu
     */
    public JPopupMenu locomotiveMenu(Locomotive loc, Integer function)
    {
        JPopupMenu menu = new JPopupMenu();
        addTop(menu, loc, function, true);
        return menu;
    }

    /** The top both locomotive menus share, in one order (FR-281); the locomotive menu adds its own two items. */
    private void addTop(JPopupMenu menu, Locomotive loc, Integer function, boolean ownItems)
    {
        keyed(menu.add(UiStyle.item(I18n.t("loc.ui.menuChangeLocomotive"),
            () -> ui.selectLocomotiveActivated(source))), "choose a locomotive");
        if (loc == null) return;

        menu.addSeparator();
        JMenuItem item = LocomotiveMenuItems.settings(ui, loc, I18n.t("loc.ui.menuEditLocomotive"));
        keyed(item, "locomotive settings");
        menu.add(item);
        if (!ownItems) return;

        menu.add(UiStyle.item(I18n.t("loc.ui.menuEditFunctions"), () -> ui.openLocomotiveSettings(loc,
            LocomotiveSettingsWindow.Tab.FUNCTIONS, function == null ? Integer.valueOf(0) : function)));
        menu.addSeparator();
        // With the power off only (OB-392), also when chosen, and the grayed item says why
        item = menu.add(UiStyle.item(I18n.t("loc.ui.menuChangeIcon"),
            () -> { if (ui.offersTheIconTools()) ui.locIconActions().setLocIcon(loc, null); }));
        item.setEnabled(ui.offersTheIconTools());
        if (!item.isEnabled()) item.setToolTipText(I18n.t("loc.ui.tooltip.powerOffToManageIcon"));
    }

    /** Shows on the item the key the window's shortcut table gives this row, display only. */
    private void keyed(JMenuItem item, String row)
    {
        ControlHints.showShortcut(item, ui.shortcutKeys(row));
    }

    final class RightClickMenu extends JPopupMenu
    {
        JMenuItem menuItem;

        public RightClickMenu(Main ui)
        {
            addTop(this, ui.getButtonLocomotive(source), null, false);
            addSeparator();

            // Option to copy
            if (ui.buttonHasLocomotive(source))
            {
                keyed(add(UiStyle.item(I18n.f("loc.ui.menuCopyLocomotiveNamed", ui.getButtonLocomotive(source).getName()),
                    () -> ui.setCopyTarget(source, false))), "copy the button");
            }
            else
            {
                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuCopyLocomotive")
                );
                menuItem.setEnabled(false);
                add(menuItem);
            }

            // Option to paste
            if (ui.hasCopyTarget())
            {
                keyed(add(UiStyle.item(I18n.f("loc.ui.menuPasteLocomotiveNamed", ui.getCopyTarget().getName()),
                    () -> ui.doPaste(source, false, false))), "paste onto the button");

                keyed(add(UiStyle.item(I18n.f("loc.ui.menuMoveLocomotive", ui.getCopyTarget().getName()),
                    () -> ui.doPaste(source, false, true))), "move onto the button");

                if (canSwap(ui, source))
                {
                    keyed(add(UiStyle.item(I18n.f("loc.ui.menuSwapLocomotive", ui.getSwapTarget().getName()),
                        () -> ui.doPaste(source, true, false))), "swap with the button");
                }
            }
            else
            {
                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuPasteLocomotive")
                );
                menuItem.setEnabled(false);
                add(menuItem);
            }

            if (ui.buttonHasLocomotive(source))
            {
                addSeparator();

                keyed(add(UiStyle.item(I18n.t("loc.ui.menuApplySavedFunctionPreset"),
                    () -> ui.applyPreferredFunctions(ui.getButtonLocomotive(source)))), "apply preferred functions");

                menuItem = add(UiStyle.item(
                    I18n.f("loc.ui.menuApplySavedSpeedPreset", ui.getButtonLocomotive(source).getPreferredSpeed()),
                    () -> ui.applyPreferredSpeed(ui.getButtonLocomotive(source))));
                keyed(menuItem, "apply preferred speed");

                if (!hasSpeedPreset(ui.getButtonLocomotive(source)))
                {
                    menuItem.setEnabled(false);
                    menuItem.setToolTipText(I18n.t("loc.ui.tooltip.noSpeedPreset"));
                }

                addSeparator();

                keyed(add(UiStyle.item(I18n.t("loc.ui.menuSaveFunctionsAsPreset"),
                    () -> ui.savePreferredFunctions(ui.getButtonLocomotive(source)))), "save preferred functions");

                keyed(add(UiStyle.item(I18n.t("loc.ui.menuSaveSpeedAsPreset"),
                    () -> ui.savePreferredSpeed(ui.getButtonLocomotive(source)))), "save preferred speed");

                keyed(add(UiStyle.item(I18n.t("loc.ui.menuTurnOffFunctions"),
                    () -> ui.locFunctionsOff(ui.getButtonLocomotive(source)))), "functions off");

                addSeparator();

                // Shared with the locomotive database's menu; the key belongs to this menu
                menuItem = LocomotiveMenuItems.multiUnit(ui, ui.getButtonLocomotive(source));

                keyed(menuItem, "linked locomotives");

                add(menuItem);

                addSeparator();

                keyed(add(UiStyle.item(I18n.t("loc.ui.menuClearButtonCut"),
                    () -> ui.setCopyTarget(source, true))), "cut the button");
                
                // Doing this twice effectively clears the clipboard
                keyed(add(UiStyle.item(I18n.t("loc.ui.menuClearButton"), () ->
                {
                    ui.setCopyTarget(source, true);
                    ui.setCopyTarget(source, true);
                })), "clear the button");
            }
        }
    }
}
   