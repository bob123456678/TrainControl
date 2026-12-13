package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JPanel;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import support.Components;

/**
 * `EditorAutonomyMode` on a fake window and a fake editor side, its panel never shown: where a notice's jump, the
 * carried filter and the pointer's tooltip go.  Its integration claims are MT-406's in
 * `regression.testCancelUndoesAutonomyEdits`, `regression.testTheAutonomyEditorKnowsWhichSquare` and the findings rows
 * and click line of `regression.testTheVisibleElementsHeadingIsSpacedLikeTheOthers`.
 */
public class testEditorAutonomyMode
{
    /** The main window as the mode is given it: both editors' window. */
    public interface Window extends AutonomyEditorPanel.Main, LayoutEditor.Main
    {
    }

    private File folder;
    private AutonomySession session;

    /** What the fake window and editor side were asked, in order. */
    private final List<String> asked = new ArrayList<>();

    /** The editor side's answers: the square under the pointer, and whether unsaved work is settled. */
    private TileKey square;
    private boolean settles;

    @BeforeMethod
    public void setUp() throws Exception
    {
        asked.clear();
        square = null;
        settles = false;
        folder = Files.createTempDirectory("tc-editor-mode").toFile();
        session = new AutonomySession(folder);

        LayoutDiagram page = new LayoutDiagram("main", 12, 12, null, null);

        page.setPageId("1");
        session.open(Arrays.asList(page));
        session.initialize("Mode");
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        testEditorClicks.deleteAll(folder);
    }

    /**
     * A notice's jump to another page asks about unsaved work first, goes nowhere while the user keeps it, and once it
     * is settled reopens the editor on the notice's square and the squares it names.
     *
     * MUTATION: drop `if (!host.settleUnsavedWork()) return;` from the mode's notice jump, and this fails.
     */
    @Test
    public void testANoticeJumpAsksFirst() throws Exception
    {
        EditorAutonomyMode mode = mode("");
        TileKey at = new TileKey("elsewhere", 3, 4);
        List<TileKey> named = Arrays.asList(new TileKey("elsewhere", 5, 4));

        Components.onTheEventThread(() ->
        {
            mode.panel.goToNotice(at, named);
            return null;
        });
        assertEquals(asked, Arrays.asList("settle"),
            "a notice's jump to another page closed the editor although the user kept the unsaved work");

        asked.clear();
        settles = true;
        Components.onTheEventThread(() ->
        {
            mode.panel.goToNotice(at, named);
            return null;
        });
        assertEquals(asked, Arrays.asList("settle", "reopen", "open " + at + " " + named),
            "a settled notice jump did not reopen the editor on the notice's square and the squares it names");
    }

    /**
     * The filter typed in the editor this one replaces is the new panel's from the start (FR-073).
     *
     * MUTATION: drop `panel.setFindingFilter(findingFilter)` from the mode's constructor, and this fails.
     */
    @Test
    public void testTheFilterIsCarried() throws Exception
    {
        assertEquals(mode("Hill").panel.getFindingFilter(), "Hill",
            "the findings filter did not carry across a page change");
    }

    /**
     * The square under the pointer is named by its station; a palette square, which is on no page, says nothing.
     *
     * MUTATION: in `EditorAutonomyMode.stationNameOn`, drop the palette's `square == null` return, and this fails.
     */
    @Test
    public void testTheSquareUnderThePointerSaysItsStation() throws Exception
    {
        EditorAutonomyMode mode = mode("");
        LayoutLabel label = new LayoutLabel(null, new JPanel(), 30, null, false);

        Components.onTheEventThread(() ->
        {
            mode.showWhatAClickDoes(label);
            return null;
        });
        assertNull(label.getToolTipText(), "a palette square said something on hover");

        square = new TileKey("main", 3, 4);

        Components.onTheEventThread(() ->
        {
            mode.showWhatAClickDoes(label);
            return null;
        });
        assertEquals(label.getToolTipText(), "Hill Station", "the square under the pointer did not name its station");
        assertFalse(label.isCursorSet(), "a square whose click changes nothing shows the hand");
    }

    private EditorAutonomyMode mode(String filter)
    {
        Window window = fake(Window.class, (method, args) ->
        {
            if (method.getName().equals("openAutonomyEditor"))
            {
                asked.add("open " + args[0] + (args.length > 1 ? " " + args[1] : ""));
            }

            if (!method.getName().equals("autonomyStationNameAt")) return null;

            return args[0].equals(square) ? "Hill Station" : "Elsewhere";
        });

        LayoutEditor.ModeHost host = fake(LayoutEditor.ModeHost.class, (method, args) ->
        {
            switch (method.getName())
            {
                case "squareOf": return square;
                case "settleUnsavedWork": asked.add("settle"); return settles;
                case "reopenInAutonomyEditor": asked.add("reopen"); ((Runnable) args[0]).run(); return null;
                default: return null;
            }
        });

        // No editor: a window cannot be built here, and none of these claims reaches its public members.
        return Components.onTheEventThread(() -> new EditorAutonomyMode(window, null, host, session, "main", filter));
    }

    /** What a fake answers: the handler's answer, or false or zero where the method returns a primitive. */
    private interface Answers
    {
        Object answer(Method method, Object[] args);
    }

    private static <T> T fake(Class<T> type, Answers answers)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
        {
            Object out = answers.answer(method, args == null ? new Object[0] : args);

            if (out != null || !method.getReturnType().isPrimitive()) return out;

            return method.getReturnType() == boolean.class ? (Object) false : (Object) 0;
        }));
    }
}
