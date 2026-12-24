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
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any locomotive button is right-clicked
 * @author Adam
 */
public class LocomotiveButtonContextMenu extends PopupMenuTrigger
{    
    /** What the keyboard's buttons, their menu and their drag and drop reach of the main window. */
    public interface Main extends LocomotiveMenuItems.Main
    {
        org.traincontrol.model.ViewListener getModel();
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
        JMenuItem item = new JMenuItem(I18n.t("loc.ui.menuChangeLocomotive"));
        item.addActionListener(event -> ui.selectLocomotiveActivated(source));
        keyed(item, "choose a locomotive");
        menu.add(item);
        if (loc == null) return;

        menu.addSeparator();
        item = LocomotiveMenuItems.settings(ui, loc, I18n.t("loc.ui.menuEditLocomotive"));
        keyed(item, "locomotive settings");
        menu.add(item);
        if (!ownItems) return;

        item = new JMenuItem(I18n.t("loc.ui.menuEditFunctions"));
        item.addActionListener(event -> ui.openLocomotiveSettings(loc, LocomotiveSettingsWindow.Tab.FUNCTIONS,
            function == null ? Integer.valueOf(0) : function));
        menu.add(item);
        menu.addSeparator();
        // With the power off only (OB-392), also when chosen, and the grayed item says why
        item = new JMenuItem(I18n.t("loc.ui.menuChangeIcon"));
        item.addActionListener(event -> { if (ui.offersTheIconTools()) ui.locIconActions().setLocIcon(loc, null); });
        item.setEnabled(ui.offersTheIconTools());
        if (!item.isEnabled()) item.setToolTipText(I18n.t("loc.ui.tooltip.powerOffToManageIcon"));
        menu.add(item);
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
                menuItem = new JMenuItem(
                    I18n.f("loc.ui.menuCopyLocomotiveNamed", ui.getButtonLocomotive(source).getName())
                );
                menuItem.addActionListener(event -> ui.setCopyTarget(source, false));
                keyed(menuItem, "copy the button");
            }
            else
            {
                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuCopyLocomotive")
                );
                menuItem.setEnabled(false);
            }
            add(menuItem);

            // Option to paste
            if (ui.hasCopyTarget())
            {
                menuItem = new JMenuItem(
                    I18n.f("loc.ui.menuPasteLocomotiveNamed", ui.getCopyTarget().getName())
                );
                menuItem.addActionListener(event -> ui.doPaste(source, false, false));
                keyed(menuItem, "paste onto the button");
                add(menuItem);

                menuItem = new JMenuItem(
                    I18n.f("loc.ui.menuMoveLocomotive", ui.getCopyTarget().getName())
                );
                menuItem.addActionListener(event -> ui.doPaste(source, false, true));
                keyed(menuItem, "move onto the button");
                add(menuItem);

                if (canSwap(ui, source))
                {
                    menuItem = new JMenuItem(
                        I18n.f("loc.ui.menuSwapLocomotive", ui.getSwapTarget().getName())
                    );
                    menuItem.addActionListener(event -> ui.doPaste(source, true, false));
                    keyed(menuItem, "swap with the button");
                    add(menuItem);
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

                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuApplySavedFunctionPreset")
                );
                menuItem.addActionListener(event -> ui.applyPreferredFunctions(ui.getButtonLocomotive(source)));
                keyed(menuItem, "apply preferred functions");
                add(menuItem);

                menuItem = new JMenuItem(
                    I18n.f("loc.ui.menuApplySavedSpeedPreset", ui.getButtonLocomotive(source).getPreferredSpeed())
                );
                menuItem.addActionListener(event -> ui.applyPreferredSpeed(ui.getButtonLocomotive(source)));
                keyed(menuItem, "apply preferred speed");

                if (!hasSpeedPreset(ui.getButtonLocomotive(source)))
                {
                    menuItem.setEnabled(false);
                    menuItem.setToolTipText(I18n.t("loc.ui.tooltip.noSpeedPreset"));
                }

                add(menuItem);

                addSeparator();

                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuSaveFunctionsAsPreset")
                );
                menuItem.addActionListener(event -> ui.savePreferredFunctions(ui.getButtonLocomotive(source)));
                keyed(menuItem, "save preferred functions");
                add(menuItem);

                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuSaveSpeedAsPreset")
                );
                menuItem.addActionListener(event -> ui.savePreferredSpeed(ui.getButtonLocomotive(source)));
                keyed(menuItem, "save preferred speed");
                add(menuItem);

                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuTurnOffFunctions")
                );
                menuItem.addActionListener(event -> ui.locFunctionsOff(ui.getButtonLocomotive(source)));
                keyed(menuItem, "functions off");
                add(menuItem);

                addSeparator();

                // Shared with the locomotive database's menu; the key belongs to this menu
                menuItem = LocomotiveMenuItems.multiUnit(ui, ui.getButtonLocomotive(source));

                keyed(menuItem, "linked locomotives");

                add(menuItem);

                addSeparator();

                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuClearButtonCut")
                );
                menuItem.addActionListener(event -> ui.setCopyTarget(source, true));
                keyed(menuItem, "cut the button");
                add(menuItem);
                
                menuItem = new JMenuItem(
                    I18n.t("loc.ui.menuClearButton")
                );
                keyed(menuItem, "clear the button");
                // Doing this twice effectively clears the clipboard
                menuItem.addActionListener(event -> { 
                    ui.setCopyTarget(source, true); 
                    ui.setCopyTarget(source, true); 
                });
                add(menuItem);
            }
        }
    }
}
   