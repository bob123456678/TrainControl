package regression;

import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyReport;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.EditorWindow;
import support.LayoutSandbox;
import support.MainWindow;
import support.Menus;
import support.ProgramConstants;
import support.Questions;
import support.SandboxedWindow;
import support.Scenario;
import support.TestStation;

/**
 * His setup, exported from the frozen copy of his railway, imported onto the one-page layout MT-380 ships - through the
 * Autonomy menu and the autonomy editor, as MT-512, MT-513 and MT-514 do it in one sitting.
 *
 * The one-page layout is copied into a sandbox first: the steps point TrainControl at the folder in the repository
 * itself, and the import then saves a setup into it, after which the shipped layout is no longer one with nothing set
 * up (`testTheSuppliedManualTestFilesAreWhatTheySay` says so).
 *
 * @author Adam
 */
public class testASetupMovesToAOnePageLayout
{
    /** The one page of the layout MT-380's files ship. */
    private static final String PAGE = "1 - Main";

    /**
     * MT-512: on the one-page layout with nothing set up, the Autonomy menu offers Import... live.  MT-513: importing his
     * export gives ONE warning, naming the four pages this layout does not have.  MT-514: after it, opening the autonomy
     * editor, closing it and opening it again says nothing about the setup being left alone.
     *
     * MUTATION: gray Import on a layout with nothing set up, warn once per page, or let the save after the import be
     * declined, and this fails.
     */
    @Test
    public void testHisSetupGoesOntoTheOnePageLayout() throws Exception
    {
        Display.needed("the window needs a display");

        assertTrue(new File(Scenario.folderFor("one-page"), "config/gleisbild.cs2").isFile(), "precondition: MT-380's"
            + " one-page layout is not in test/layouts");

        final File exported = File.createTempFile("tc-his-setup", ".json");

        try
        {
            final List<String> hisPages = exportHisSetup(exported);

            assertTrue(hisPages.contains(PAGE) && hisPages.size() == 5, "precondition: the frozen railway does not"
                + " have the five pages the steps assume: " + hisPages);

            // Every question gets its first button, the configuration's name as suggested, and the file is his
            SandboxedWindow.with("one-page", ui ->
            {
                try (Answering answering = Answering.start(message -> null).choosing(exported))
                {
                    importFromTheMenu(ui, answering);

                    assertWarnedOnceOf(hisPages, answering);

                    openTheEditorTwice(ui, answering);
                }
            });
        }
        finally
        {
            if (!exported.delete()) exported.deleteOnExit();
        }
    }

    /** His configuration in use, written to the file as Autonomy > Export writes it; the names of his pages. */
    private static List<String> exportHisSetup(File file) throws Exception
    {
        final LayoutSandbox sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));

        try
        {
            MarklinControlStation his = TestStation.simulated();

            try
            {
                AutonomySession session = new AutonomySession(sandbox.getFolder());

                session.open(LayoutSandbox.wiredPages(his));

                org.json.JSONObject bundle = session.getStore().bundles().exportBundle(session.getStore().getActiveConfiguration());

                assertNotNull(bundle, "precondition: the frozen railway's configuration in use could not be exported");

                Files.write(file.toPath(), bundle.toString(4).getBytes(StandardCharsets.UTF_8));

                return session.getPages().stream().map(LayoutDiagram::getName).collect(Collectors.toList());
            }
            finally
            {
                his.stop();
            }
        }
        finally
        {
            sandbox.close();
        }
    }

    /** MT-512 and the import of MT-513: Import... is there and live on the Autonomy menu, and says it has imported. */
    private static void importFromTheMenu(TrainControlUI ui, Answering answering)
    {
        final JMenu menu = MainWindow.openMenu(ui, "autosetup.ui.menuAutonomy");
        final JMenuItem importing = Menus.direct(menu, I18n.t("autosetup.ui.btnImportConfiguration"));

        assertNotNull(importing, "on a layout with nothing set up, the Autonomy menu has no Import... (MT-512): "
            + Menus.texts(menu));

        assertTrue(importing.isEnabled(), "on a layout with nothing set up, the Autonomy menu's Import... is greyed"
            + " (MT-512)");

        Components.press(importing);

        final String imported = Questions.before(I18n.t("autosetup.ui.infoImported"), "{");

        final boolean said = Components.waitFor(() -> answering.asked().stream().anyMatch(each -> each.startsWith(imported)),
            180000);

        Components.settle();

        assertTrue(!answering.choosers().isEmpty() && answering.asked().contains(I18n.t("autosetup.ui.promptImportName")),
            "precondition: the import did not show the file chooser and ask for a name");

        assertTrue(said, "the import never said it had imported: " + described(answering));
    }

    /** MT-513: one warning, naming each of his pages this layout does not have and not the one it has. */
    private static void assertWarnedOnceOf(List<String> hisPages, Answering answering)
    {
        final List<String> warnings = titled(answering, "autosetup.ui.titleImportPagesNotHere");

        assertEquals(warnings.size(), 1, "importing his five-page setup onto the one-page layout did not warn exactly"
            + " once (MT-513): " + described(answering));

        for (String page : hisPages)
        {
            if (page.equals(PAGE)) continue;

            assertTrue(warnings.get(0).contains(page), "the warning does not name " + page + ", a page this layout"
                + " does not have (MT-513): " + warnings.get(0));
        }

        assertFalse(warnings.get(0).contains(PAGE), "the warning names " + PAGE + ", the page this layout has"
            + " (MT-513): " + warnings.get(0));

        assertTrue(leftAlone(answering).isEmpty(), "the import said the setup was left alone: " + described(answering));
    }

    /**
     * MT-514: the autonomy editor opened, closed and opened again, with what has been said forgotten first, so a warning
     * already given once in this run cannot be what stays quiet.
     */
    @SuppressWarnings("unchecked")
    private static void openTheEditorTwice(TrainControlUI ui, Answering answering)
    {
        ((Set<String>) ProgramConstants.get(AutonomyReport.class, "ALREADY_SAID")).clear();

        for (int opening = 1; opening <= 2; opening++)
        {
            SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(PAGE));

            assertTrue(Components.waitFor(() -> EditorWindow.editorOn(PAGE) != null, 60000),
                "the autonomy editor did not open on " + PAGE);

            // What opening it says comes within half a second
            Components.waitFor(() -> !leftAlone(answering).isEmpty(), 500);

            final LayoutEditor editor = EditorWindow.editorOn(PAGE);

            Components.run(() -> editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING)));

            assertTrue(Components.waitFor(() -> !editor.isShowing(), 30000), "the autonomy editor did not close");

            Components.settle();

            assertTrue(leftAlone(answering).isEmpty(), "opening the autonomy editor after the import (time "
                + opening + ") said the setup was left alone (MT-514): " + described(answering));
        }
    }

    /** What was said under "left alone", which the import and the editor must not say. */
    private static List<String> leftAlone(Answering answering)
    {
        return titled(answering, "autosetup.ui.titleSetupNotTidied");
    }

    /** What was said so far in the dialogs of this title. */
    private static List<String> titled(Answering answering, String title)
    {
        return answering.questions().stream().filter(each -> I18n.t(title).equals(each.title))
            .map(each -> each.message).collect(Collectors.toList());
    }

    /** Every dialog so far, for a failure to show. */
    private static List<String> described(Answering answering)
    {
        return answering.questions().stream().map(each -> each.title + ": " + each.message).collect(Collectors.toList());
    }
}
