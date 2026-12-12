package org.traincontrol.gui.autonomy;

import javax.swing.JMenuItem;
import javax.swing.JComponent;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;

/**
 * The "Return Locomotives Home" menu item.
 *
 * The editor for assigning and clearing homes lives in `AutonomyEditorPanel` (see `homeChoices`, tested by
 * `test/regression/testHomeAssignmentRules.java`); only `addReturnHomeItem` is here, with its one caller in
 * `DiagramAutonomyContextMenu`.
 *
 * @author Adam
 */
public final class ReturnHomeMenuItem
{
    private ReturnHomeMenuItem()
    {
    }
    /** What the item asks of the main window, besides Return Home's own sentence (FR-259). */
    public interface Main
    {
        boolean isAutonomyBusy();
        boolean isReturnHomeOffered();
        void requestReturnToHome();
        ReturnHomeController returnHomeController();
        javax.swing.KeyStroke shortcutKeys(String row);
        String whyReturnHomeIsNotOffered();
    }

    /**
     * Adds the item that sends every locomotive back where it belongs (OB-192).
     *
     * Shown always, grayed when there is nothing to do or the setup cannot be used, with the setup's own sentence.
     * It reads the button `refreshReturnHomeButton` maintains and never asks `Layout.triageReturnToHome`: a popup is
     * built on the event thread, and that call takes the Layout monitor.  `broken` is why the setup refuses a hand send
     * (`whyAHandSendIsRefused`), or null where it does not.
     */
    static void addReturnHomeItem(JComponent menu, Main ui, String broken)
    {
        boolean offered = broken == null && !ui.isAutonomyBusy() && ui.isReturnHomeOffered();

        JMenuItem menuItem = new JMenuItem(I18n.t("autolayout.ui.menuReturnToHome"));

        // Shown, though the item does not ask first as the key does (FR-200)
        ControlHints.showShortcut(menuItem, ui.shortcutKeys("return locomotives home"));

        menuItem.addActionListener(event -> ui.requestReturnToHome());
        menuItem.setEnabled(offered);

        if (!offered)
        {
            // WRAPPED, as Start's item beside it is: the setup's sentence runs to two hundred characters.
            menuItem.setToolTipText(broken != null ? TooltipText.wrapped(broken) : ui.isAutonomyBusy()
                ? ui.returnHomeController().describeStagingOutcome(HomeStaging.Outcome.LOCOMOTIVES_RUNNING, null)
                : ui.whyReturnHomeIsNotOffered());
        }

        menu.add(menuItem);
    }
}
