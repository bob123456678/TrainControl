package org.traincontrol.gui.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import javax.swing.JFileChooser;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.SaveFileChooser;
import org.traincontrol.util.I18n;

/**
 * File &gt; Export Log (FR-051): saves the log as it shows, stamps included, to a text file.  Event thread only.
 */
public final class LogExport
{
    private LogExport()
    {
    }

    public static void save(TrainControlUI ui)
    {
        String text = ui.logView.text().replace("\n", System.lineSeparator());

        String name = "TrainControl-log-" + new SimpleDateFormat("yyyy-MM-dd-HHmm").format(new Date()) + ".txt";

        File saved = SaveFileChooser.save(ui, ui.getFileChooser(JFileChooser.SAVE_DIALOG, "txt"), ui.getModel(),
            text.getBytes(StandardCharsets.UTF_8), "txt", name,
            (file, e) -> I18n.f("ui.errorLogNotSaved", file.getAbsolutePath(), SaveFileChooser.reason(file, e)));

        if (saved != null) ui.log(I18n.f("ui.infoLogSaved", saved.getAbsolutePath()));
    }
}
