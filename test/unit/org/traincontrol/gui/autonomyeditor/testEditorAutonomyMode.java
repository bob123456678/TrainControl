package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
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
import support.Reflect;

/**
 * `EditorAutonomyMode` on a fake window and a fake editor side, its panel never shown: where the panel's jumps, the
 * notice's squares, the carried filter and the pointer's tooltip go.  Its integration claims are MT-406's in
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
     * A finding's jump to another page reopens the editor there; a notice's jump asks about unsaved work first and goes
     * nowhere when the user keeps it.
     *
     * MUTATION: drop `if (!host.settleUnsavedWork()) return;` from the mode's notice jump, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testANoticeJumpAsksFirstAndAPageJumpReopens() throws Exception
    {
        EditorAutonomyMode mode = mode("");
        TileKey at = new TileKey("main", 3, 4);
        List<TileKey> named = Arrays.asList(new TileKey("main", 5, 4));

        BiConsumer<TileKey, List<TileKey>> notice =
            (BiConsumer<TileKey, List<TileKey>>) Reflect.get(AutonomyEditorPanel.class, mode.panel, "onJumpToNotice");

        notice.accept(at, named);
        assertEquals(asked, Arrays.asList("settle"),
            "a notice's jump to another page closed the editor although the user kept the unsaved work");

        asked.clear();
        settles = true;
        notice.accept(at, named);
        assertEquals(asked, Arrays.asList("settle", "reopen", "open " + at + " " + named),
            "a settled notice jump did not reopen the editor on the notice's square and the squares it names");

        asked.clear();
        ((Consumer<TileKey>) Reflect.get(AutonomyEditorPanel.class, mode.panel, "onJumpToPage")).accept(at);
        assertEquals(asked, Arrays.asList("reopen", "open " + at),
            "a finding on another page did not reopen the editor there, or asked first");
    }

    /**
     * The filter typed in the editor this one replaces is the new panel's from the start, and the squares a pick waits
     * for are scrolled into view by the editor.
     *
     * MUTATION: drop `panel.setFindingFilter(findingFilter)` from the mode's constructor, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testTheFilterIsCarriedAndTheNoticeSquaresShown() throws Exception
    {
        EditorAutonomyMode mode = mode("Hill");

        assertEquals(mode.panel.getFindingFilter(), "Hill", "the findings filter did not carry across a page change");

        List<TileKey> squares = Arrays.asList(new TileKey("main", 1, 1));

        ((Consumer<Collection<TileKey>>) Reflect.get(AutonomyEditorPanel.class, mode.panel, "onShowAboveTheNotice"))
            .accept(squares);
        assertEquals(asked, Arrays.asList("above " + squares), "the notice's squares were not shown above it");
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

            return method.getName().equals("autonomyStationNameAt") ? "Hill Station" : null;
        });

        LayoutEditor.ModeHost host = fake(LayoutEditor.ModeHost.class, (method, args) ->
        {
            switch (method.getName())
            {
                case "squareOf": return square;
                case "settleUnsavedWork": asked.add("settle"); return settles;
                case "reopenInAutonomyEditor": asked.add("reopen"); ((Runnable) args[0]).run(); return null;
                case "showAboveTheNotice": asked.add("above " + args[0]); return null;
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
