package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import support.Components;

/**
 * `EditorBulkTools` on a fixture session, its panel never shown: what the Bulk Tools menu counts, grays and says.  Its
 * integration claims are `core.testMassAssignLengths`' and `regression.testTheBulkClearSaysWhatCancelDoes`'.
 */
public class testEditorBulkTools
{
    private static final TileKey WEST = new TileKey("main", 1, 1), EAST = new TileKey("main", 5, 1);

    private File folder;
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("tc-editor-bulk").toFile();
        session = testEditorClicks.aStationRun(folder, "Bulk", 3);
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        testEditorClicks.deleteAll(folder);
    }

    /**
     * Clear All Track Lengths counts the squares it would clear and grays at none, saying why; its tip counts in the
     * form the number takes, "1 square", not "1 squares".
     *
     * MUTATION: in `EditorBulkTools.bulkItem`, `made.setEnabled(true)`, and this fails.
     */
    @Test
    public void testAClearIsCountedAndGraysAtNone()
    {
        JMenuItem none = item(bulkMenu("main"), I18n.f("autolayout.ui.menuClearAllTrackLengths", 0));

        assertFalse(none.isEnabled(), "Clear All Track Lengths is live with no length to clear");
        assertEquals(none.getToolTipText(), TooltipText.wrapped(I18n.t("autosetup.ui.infoNoTrackLengthsToClear")),
            "the grayed Clear All Track Lengths does not say there is nothing to clear");

        session.lengths().setTileLength(new TileKey("main", 3, 1), 4);

        JMenuItem one = item(bulkMenu("main"), I18n.f("autolayout.ui.menuClearAllTrackLengths", 1));

        assertTrue(one.isEnabled(), "Clear All Track Lengths is grayed with a length to clear");
        assertEquals(one.getToolTipText(),
            TooltipText.wrapped(I18n.f("autosetup.ui.tipClearAllTrackLengths" + I18n.countForm(1), 1)),
            "Clear All Track Lengths' tip is not the one-square sentence");
    }

    /**
     * Place All Trains at Their Homes counts the homes it would fill and grays at none; Clear All Homes counts them too.
     *
     * MUTATION: in `EditorBulkTools.bulkTools`, count `placed` for Place All instead of `homesToPlace()`, and this fails.
     */
    @Test
    public void testTheHomesAreCountedForPlaceAll()
    {
        JMenuItem none = item(bulkMenu("main"), I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", 0));

        assertFalse(none.isEnabled(), "Place All Trains at Their Homes is live with no home to fill");

        session.trains().setHome(WEST, "Alpha");
        session.trains().setHome(EAST, "Bravo");

        JMenu menu = bulkMenu("main");

        assertTrue(item(menu, I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", 2)).isEnabled(),
            "Place All Trains at Their Homes does not count the two homes, or is grayed");
        assertTrue(item(menu, I18n.f("autolayout.ui.menuClearAllHomeLocomotives", 2)).isEnabled(),
            "Clear All Homes does not count the two homes, or is grayed");
    }

    /**
     * The clear of every locomotive names each one it takes off, and says on the track diagram's menu that it is saved
     * at once where the editor's Cancel puts them back.
     *
     * MUTATION: in `EditorBulkTools.clearLocomotivesWarning`, drop the `page == null` branch, and this fails.
     */
    @Test
    public void testClearAllLocomotivesNamesThemOnEachSurface()
    {
        session.trains().placeLocomotive(WEST, "Alpha");
        session.trains().placeLocomotive(EAST, "Bravo");

        String editor = Components.onTheEventThread(() -> panel("main").bulk.clearLocomotivesWarning());
        String diagram = Components.onTheEventThread(() -> panel(null).bulk.clearLocomotivesWarning());

        for (String said : new String[] {editor, diagram})
        {
            assertTrue(said.contains("Alpha") && said.contains("Bravo"), "the clear does not name both trains: " + said);
        }

        assertNotEquals(editor, diagram, "the track diagram's clear says what the editor's does, though it saves at once");
    }

    private AutonomyEditorPanel panel(String page)
    {
        return new AutonomyEditorPanel(session, page, () -> { });
    }

    private JMenu bulkMenu(String page)
    {
        return Components.onTheEventThread(() -> panel(page).bulk.bulkTools());
    }

    private static JMenuItem item(JMenu menu, String text)
    {
        for (int i = 0; i < menu.getItemCount(); i++)
        {
            JMenuItem each = menu.getItem(i);

            if (each != null && text.equals(each.getText())) return each;
        }

        throw new AssertionError("no item \"" + text + "\" in the Bulk Tools menu");
    }
}
