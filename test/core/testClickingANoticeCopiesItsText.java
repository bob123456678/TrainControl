package core;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.util.Arrays;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import support.Reflect;

/**
 * Clicking a guard notice in the autonomy editor copies its text to the clipboard.  Split from
 * `testASignalGuardsItsStationAndTheNoticeNamesIt`.
 *
 * @author Adam
 */
public class testClickingANoticeCopiesItsText extends AutonomySessionFixture
{
    /**
     * Clicking a notice copies its text to the clipboard as plain text (MT-767).  Read back after a sentinel is put
     * there, so a copy that never happens fails.  The copy goes to a clipboard of the test's own, put where the program
     * copies to: the desktop's is shared with every program, which may hold it open for as long as it likes.
     *
     * MUTATION: take the copy out of the list's selection listener.
     */
    @Test
    public void testClickingANoticeCopiesItsTextToTheClipboard() throws Exception
    {
        openTheGuardedLine(pageWithAGuardOffTheLine());

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 3);

        session.setEntrySignals(station, Arrays.asList(signal));

        final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel =
            new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel(session, "main", () -> { });

        java.lang.reflect.Field field =
            Reflect.field(org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.class, "findings");

        final javax.swing.JList<?> list = (javax.swing.JList<?>) field.get(panel);

        String expected = null;

        for (int i = 0; i < list.getModel().getSize(); i++)
        {
            String shown = String.valueOf(list.getModel().getElementAt(i));

            if (shown.contains("but no way into")) expected = shown.trim();
        }

        assertNotNull(expected, "precondition: the editor's list has no guard notice");

        final Clipboard clipboard = new Clipboard("the test's own");

        Reflect.setStatic(AutonomyConfigurationsPanel.class, "clipboard", clipboard);

        try
        {
            clipboard.setContents(new StringSelection("nothing copied yet"), null);
            javax.swing.SwingUtilities.invokeAndWait(list::clearSelection);
            clickTheGuardNotice(panel);

            String copied = (String) clipboard.getData(DataFlavor.stringFlavor);

            assertEquals(copied, expected, "a click on a notice did not copy its text to the clipboard (MT-767)");

            assertFalse(copied.contains("<"), "the copied notice carries markup, which is not plain text: " + copied);

            // And a heading is not a notice: clicking "Warnings" or a page's name leaves the clipboard alone
            java.lang.reflect.Field severities =
                Reflect.field(org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.class, "findingSeverity");

            final java.util.List<?> severity = (java.util.List<?>) severities.get(panel);

            int heading = -1;

            for (int i = 0; i < severity.size() && heading < 0; i++) if (severity.get(i) == null) heading = i;

            assertTrue(heading >= 0, "precondition: the editor's list has no heading row");

            clipboard.setContents(new StringSelection("left alone"), null);

            final int row = heading;

            javax.swing.SwingUtilities.invokeAndWait(() -> list.setSelectedIndex(row));
            javax.swing.SwingUtilities.invokeAndWait(() -> { });

            assertEquals(clipboard.getData(DataFlavor.stringFlavor), "left alone",
                "a click on the heading " + list.getModel().getElementAt(row) + " was copied over the clipboard");
        }
        finally
        {
            Reflect.setStatic(AutonomyConfigurationsPanel.class, "clipboard", null);
        }
    }
}
