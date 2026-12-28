package regression;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import java.util.Arrays;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.Diagrams;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LayoutSandbox;
import support.Reflect;
import support.SourceOf;

/**
 * In autonomy mode the editor knows which square the pointer is over, and the naming shortcut asks it (MT-258).
 *
 * `getLastHoveredLabel()` reads `lastHoveredX/Y`, which `receiveMoveEvent` deliberately does not set in autonomy mode
 * (they are where a paste would land).  Autonomy mode now records the square in a field of its own, which makes the
 * third test the important one: a fix that fed the placement variables would pass the first two and break dragging.
 */
public class testTheAutonomyEditorKnowsWhichSquare extends FrozenWindowTest
{
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("single-switch"));
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = null;
    }

    /** Opens the editor over a small page of its own, a run with a sensor in it, in autonomy mode or in track mode. */
    private static void openTheEditor(boolean autonomy) throws Exception
    {
        final LayoutDiagram diagram = new LayoutDiagram("Naming Page", 12, 8, null, null);

        for (int x = 2; x <= 6; x++) Diagrams.straight(diagram, x, 2);

        Diagrams.feedback(diagram, 4, 2, 9, 21);

        diagram.setEdit(true);
        diagram.checkBounds();

        final AutonomySession itsSetup = LayoutSandbox.sessionOn(Files.createTempDirectory("tc-which-square").toFile(),
            Arrays.asList(diagram));

        Reflect.setRun(ui, "autonomySession", itsSetup);

        editor = Components.onTheEventThread(() -> new LayoutEditor(diagram, 30, ui, 0));

        Components.run(() ->
        {
            if (autonomy) editor.setAutonomyMode(itsSetup);

            EditorWindow.drawNow(editor);
        });
    }

    /**
     * Moves the pointer over a square and hands back the label it moved over, or null where there is none.  The grid is
     * read in the turn of the move: the editor redraws it after the constructor returns, and compares labels by identity.
     */
    private static LayoutLabel hover(int x, int y)
    {
        return Components.onTheEventThread(() ->
        {
            LayoutLabel square = EditorWindow.square(editor, x, y);

            if (square != null) EditorWindow.hover(editor, square);

            return square;
        });
    }

    /**
     * Moving the pointer over a square in autonomy mode is remembered: the state Control+S was missing.
     *
     * MUTATION this catches: delete `autonomyHover = label;` from `receiveMoveEvent`'s autonomy branch.
     */
    @Test(timeOut = 300000)
    public void testTheEditorRemembersTheSquareUnderThePointer() throws Exception
    {
        openTheEditor(true);

        assertTrue(editor.isAutonomyMode(),
            "precondition: the editor is not in autonomy mode, so this says nothing about the "
            + "mode the shortcut was broken in");

        assertNull(EditorWindow.part(editor, "autonomyHover"),
            "precondition: the editor already thinks the pointer is somewhere, before it has "
            + "been moved anywhere");

        LayoutLabel square = hover(4, 2);

        assertNotNull(square, "the fixture has no square at 4,2");

        assertSame(EditorWindow.part(editor, "autonomyHover"), square,
            "after moving the pointer over a square in autonomy mode the editor still does not "
            + "know which square that was - which is why Control+S 'did not fire': it fired, "
            + "asked which square, and was told none");
    }

    /**
     * And the naming shortcut asks that, not the placement variables.
     *
     * Read out of the source because the caller asked the wrong question, which a behavioral test cannot see when it
     * can only reach the caller through a modal dialog (`promptName` would hang the battery).
     *
     * MUTATION this catches: put `getLastHoveredLabel()` back in the Control+S branch.  The test above still passes
     * - the field is still being set - and the shortcut is broken again.
     */
    @Test
    public void testTheNamingShortcutAsksTheSquareAutonomyModeTracks() throws Exception
    {
        // Without its comments: the branch's own comment names the field and the method, and was read as the defect.
        // formKeyPressed is every window's key handler, so it is cut out of the editor's own file.
        String body = SourceOf.withoutComments(SourceOf.declarationIn(
            SourceOf.fileDeclaring("public class LayoutEditor extends"),
            "private void formKeyPressed(java.awt.event.KeyEvent evt)"));

        int at = body.indexOf("evt.getKeyCode() == KeyEvent.VK_S");

        assertTrue(at > 0, "the Control+S branch is gone from the editor altogether");

        // The branch's own body: from the test down to the next `return;`.
        int ends = body.indexOf("return;", at);

        assertTrue(ends > at, "the Control+S branch never returns, so its body cannot be read");

        String branch = body.substring(at, ends);

        // FR-185 sends the shortcuts through `onTheHoveredSquare`; read that door's body as part of the branch.
        if (branch.contains("onTheHoveredSquare("))
        {
            branch += SourceOf.withoutComments(SourceOf.declarationIn(
                SourceOf.fileDeclaring("public class LayoutEditor extends"),
                "private void onTheHoveredSquare("));
        }

        // `hoveredSquare()` since OB-198: one question that forgets a label not on the grid it is asked about.
        // `regression.testTheHoveredSquareIsForgotten` asserts the behavior; this checks which door the key goes
        // through.
        assertTrue(branch.contains("hoveredSquare()"),
            "the Control+S branch does not ask the square autonomy mode tracks.  What it does ask:\n"
            + branch);

        assertFalse(branch.contains("autonomyHover"),
            "the Control+S branch reads `autonomyHover` itself again. Nothing clears that field on a"
            + " page change, so the key would name a square on the page before - which is OB-198,"
            + " and `hoveredSquare()` is the one door that refuses it:\n" + branch);

        assertFalse(branch.contains("getLastHoveredLabel"),
            "the Control+S branch asks getLastHoveredLabel(), which autonomy mode deliberately never "
            + "sets - so the key fires, finds nothing, and does nothing, which is exactly what Adam "
            + "reported");
    }

    /**
     * And track mode still feeds the placement variables, which are not this fix's to touch.  The wrong fix is one line
     * and passes both tests above: set `lastHoveredX/Y` in the autonomy branch too.  In track mode they are still set,
     * in autonomy mode still left alone.
     *
     * MUTATION this catches: adding `lastHoveredX = getX(label);` to the autonomy branch.
     */
    @Test(timeOut = 300000)
    public void testTrackModeStillFeedsThePlacementVariables() throws Exception
    {
        openTheEditor(false);

        assertFalse(editor.isAutonomyMode(),
            "precondition: this half of the rule is about track mode");

        assertNotNull(hover(4, 2), "the fixture has no square at 4,2");

        assertEquals(EditorWindow.lastHovered(editor).x, 4,
            "hovering in TRACK mode no longer records where a paste would land - which is what "
            + "drags and pastes read, and nothing to do with the shortcut this was fixing");

        assertEquals(EditorWindow.lastHovered(editor).y, 2,
            "hovering in TRACK mode no longer records where a paste would land");

        closeTheEditor();
        openTheEditor(true);

        hover(4, 2);

        assertEquals(EditorWindow.lastHovered(editor).x, -1,
            "hovering in AUTONOMY mode now teaches the placement code a position, which is what "
            + "receiveMoveEvent's own comment says not to do: 'they are where a paste would "
            + "land, and nothing is pasted here'");
    }

    /**
     * A square a click changes shows a hand and says so, and one it does not shows neither (FR-112).
     *
     * Three cases: track in the run, which a click turns; a blank square, which it does not; and that track again once
     * the Test tool is armed, with the pointer held still, so the hand goes when the button is pressed rather than at
     * the next move.
     *
     * MUTATION: leave the hand or the line off, or stop the refresh asking again, and this fails.
     */
    @Test(timeOut = 300000)
    public void testAClickableSquareShowsAHandAndSaysSo() throws Exception
    {
        openTheEditor(true);

        LayoutLabel track = hover(3, 2);

        assertNotNull(track, "the fixture has no square at 3,2");

        assertTrue(showsHand(track), "the pointer over track a click turns is not a"
            + " hand, so nothing says the square can be clicked (FR-112)");

        assertTrue(saysAClickChangesDirections(track), "track a click turns does not say so: "
            + track.getToolTipText());

        LayoutLabel blank = hover(3, 5);

        assertNotNull(blank, "the fixture has no square at 3,5");

        assertFalse(showsHand(blank), "a blank square shows a hand, and a click there"
            + " does nothing");

        assertFalse(saysAClickChangesDirections(blank), "a blank square says a click changes its"
            + " directions: " + blank.getToolTipText());

        // The test tool armed, with the pointer back on the track and held still
        LayoutLabel again = hover(3, 2);
        AutonomyEditorPanel panel = AutonomyPanel.in(editor);

        Components.press(AutonomyPanel.toolButton(panel, AutonomyEditorPanel.Tool.TEST));
        Components.settle();

        assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.TEST,
            "precondition: pressing Test did not arm it");

        assertFalse(showsHand(again), "with Test armed a click tests a path, and the"
            + " track still shows the hand for changing its directions");

        assertFalse(saysAClickChangesDirections(again), "with Test armed the track still says a"
            + " click changes its directions: " + again.getToolTipText());
    }

    /**
     * The click's line goes once a square has been clicked, and comes back with the next opening; the hand stays
     * (MT-697).  The editor window remembers: closed and opened again, the line is back.  Any square counts; a blank
     * one is clicked here, which changes nothing.
     *
     * MUTATION: let a click leave the line to be said, say it whatever was clicked, or remember the click past the
     * window, and this fails.
     */
    @Test(timeOut = 300000)
    public void testTheClickLineGoesOnceASquareIsClicked() throws Exception
    {
        openTheEditor(true);

        assertTrue(saysAClickChangesDirections(hover(3, 2)), "precondition: the track"
            + " does not say a click changes its directions, so there is no line to go");

        // Any square clicked - a blank one
        EditorWindow.click(editor, hover(3, 5), MouseEvent.BUTTON1, InputEvent.BUTTON1_DOWN_MASK);

        Components.settle();

        LayoutLabel track = hover(3, 2);

        assertFalse(saysAClickChangesDirections(track), "after a square was clicked the track still"
            + " says a click changes its directions (MT-697's note): " + track.getToolTipText());

        assertTrue(showsHand(track), "the hand went with the line - it is the line that"
            + " was asked to go");

        // Closed, and opened again: the line is back
        closeTheEditor();
        openTheEditor(true);

        assertTrue(saysAClickChangesDirections(hover(3, 2)), "an editor opened after"
            + " the one a square was clicked in does not say what a click does - Adam: \"have that tooltip tracking state"
            + " reset after the editor is closed\"");
    }

    /** Whether a square shows the hand pointer, read on the event thread. */
    private static boolean showsHand(LayoutLabel square)
    {
        return Components.onTheEventThread(() -> HandPointer.isHand(square.getCursor()));
    }

    private static boolean saysAClickChangesDirections(LayoutLabel square)
    {
        return String.valueOf(square.getToolTipText()).contains(I18n.t("autosetup.ui.tooltipClickToChangeDirections"));
    }
}
