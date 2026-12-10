package org.traincontrol.gui.accessory;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import org.traincontrol.gui.widgets.SaveFileChooser;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/**
 * The keyboard tab's Export Counts button (FR-178), which saves every accessory's actuation count as a CSV file, and
 * Reset Counts (FR-289).  Event thread only.
 */
public final class AccessoryCountsExport
{
    /** What the counts ask of the main window. */
    public interface Main
    {
        org.traincontrol.model.ViewListener getModel();
        java.awt.Frame frame();
        JFileChooser getFileChooser(int type, String extension);
        void repaintSwitches();
    }

    private AccessoryCountsExport()
    {
    }

    public static void save(Main ui)
    {
        String csv = ui.getModel().exportAccessoryActuationsToCSV();

        SaveFileChooser.save(ui.frame(), ui.getFileChooser(JFileChooser.SAVE_DIALOG, "csv"), ui.getModel(),
            csv.getBytes(StandardCharsets.UTF_8), "csv",
            "TC_actuations_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date()) + ".csv",
            (file, e) -> I18n.t("error.writingToFile"));
    }

    /** Asks, then sets every count back to 0 and repaints the keys. */
    public static void reset(Main ui)
    {
        if (JOptionPane.showOptionDialog(ui.frame(), I18n.t("acc.ui.confirmResetActuations"),
            I18n.t("ui.dialogConfirm"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) != 0) return;
        ui.getModel().resetAccessoryActuations();
        ui.repaintSwitches();
    }
}
