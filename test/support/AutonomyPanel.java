package support;

import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;

/** The autonomy editor's panel, in an editor or alone: opened, clicked and read, and the only class that names its private members. */
public final class AutonomyPanel
{
    private AutonomyPanel()
    {
    }

    /** The panel of an editor's window; fails when that edits the diagram alone. */
    public static AutonomyEditorPanel in(Window editor)
    {
        final AutonomyEditorPanel panel = AutonomyEditorPanel.of((LayoutEditor) editor);

        assertNotNull(panel, "precondition: the editor has no autonomy tools");

        return panel;
    }

    /** The value of a private field of the panel. */
    @SuppressWarnings("unchecked")
    public static <T> T part(AutonomyEditorPanel panel, String name)
    {
        try
        {
            return (T) Reflect.get(AutonomyEditorPanel.class, panel, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the autonomy editor's panel: " + missing, missing);
        }
    }

    private static void set(AutonomyEditorPanel panel, String name, Object value)
    {
        try
        {
            Reflect.set(AutonomyEditorPanel.class, panel, name, value);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the autonomy editor's panel: " + missing, missing);
        }
    }

    /** Calls a private method of the panel on this thread, as {@link Reflect#call}. */
    public static <T> T call(AutonomyEditorPanel panel, String name, Object... args)
    {
        return Reflect.call(AutonomyEditorPanel.class, panel, name, args);
    }

    /** The menu a right-click on this square opens, built and not shown, so a panel in a hidden window has it too. */
    public static JPopupMenu menuOn(AutonomyEditorPanel panel, TileKey square)
    {
        return Components.onTheEventThread(() -> panel.buildTileMenu(square, null));
    }

    /** A left click on a square with no tool armed, as the autonomy editor takes it (`EditorClicks.cycle`). */
    public static void click(final AutonomyEditorPanel panel, final TileKey square)
    {
        final Object clicks = part(panel, "clicks");

        Components.run(() -> Reflect.method(clicks.getClass(), "cycle", TileKey.class).invoke(clicks, square));
    }

    /** The button of a tool of its two or three clicks: Test a Path, Why Not Moving? or Make One Way. */
    public static JToggleButton toolButton(AutonomyEditorPanel panel, AutonomyEditorPanel.Tool tool)
    {
        switch (tool)
        {
            case TEST: return part(panel, "testButton");
            case WHY: return part(panel, "whyButton");
            case ONE_WAY: return part(panel, "oneWayButton");
            default: throw new AssertionError("precondition: " + tool + " has no button of its own");
        }
    }

    /** A click of Test a Path on this square: the first names the start, the second draws the test. */
    public static void testClick(AutonomyEditorPanel panel, TileKey square)
    {
        final Object answers = part(panel, "whyAnswers");

        Components.run(() -> Reflect.call(answers.getClass(), answers, "applyTest", square, componentAt(panel, square)));
    }

    /** Lets go of a tool or a half-made pick, as a right-click does before its menu opens. */
    public static void letGo(AutonomyEditorPanel panel)
    {
        Components.run(() -> call(panel, "cancelPendingGesture"));
    }

    /** Picks a station's guard signal, as "click it on the diagram" does; with null, picks none. */
    public static void pickAGuardFor(AutonomyEditorPanel panel, TileKey station)
    {
        Components.run(() -> set(panel, "signalFor", station));
    }

    /** Picks the squares this station is closed for while a train stands there, as its pencil does. */
    public static void pickABlockerFor(AutonomyEditorPanel panel, TileKey station)
    {
        Components.run(() -> call(panel, "armBlockerPick", station));
    }

    /** Picks where the tail of the train on this square lies. */
    public static void pickATailFor(AutonomyEditorPanel panel, TileKey square)
    {
        Components.run(() -> set(panel, "tailFor", square));
    }

    /** Ends the pick of a guard or a blocker, and nothing else: no prompt or notice goes with it. */
    public static void endThePick(AutonomyEditorPanel panel)
    {
        Components.run(() ->
        {
            set(panel, "signalFor", null);
            set(panel, "blockingFor", null);
        });
    }

    /** Whether Why Not Moving?'s worker finished its answer in this time; what it paints may still be queued. */
    public static boolean awaitWhy(AutonomyEditorPanel panel, long millis)
    {
        final Object answers = part(panel, "whyAnswers");

        return Reflect.<Boolean>call(answers.getClass(), answers, "awaitWhy", millis);
    }

    /** The routes drawn on the diagram now, square by square. */
    public static Map<TileKey, List<TileAnnotation.Trace>> routesDrawn(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() ->
        {
            Map<TileKey, List<TileAnnotation.Trace>> out = new LinkedHashMap<>();

            AutonomyPanel.<Map<TileKey, List<TileAnnotation.Trace>>>part(panel, "traces")
                .forEach((square, lines) -> out.put(square, new ArrayList<>(lines)));

            return out;
        });
    }

    /** The squares Why Not Moving?'s answer colors, and how. */
    public static Map<TileKey, TileAnnotation.ToolMark> whyMarks(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() -> new LinkedHashMap<>(
            AutonomyPanel.<Map<TileKey, TileAnnotation.ToolMark>>part(panel, "whyMarks")));
    }

    /** How a square is marked for the tool in hand, or null. */
    public static TileAnnotation.ToolMark toolMark(AutonomyEditorPanel panel, TileKey square)
    {
        return Components.onTheEventThread(() -> panel.annotationFor(square).getToolMark());
    }

    /** Whether Why Not Moving? outlines this square as somewhere to click. */
    public static boolean whyWaitsOn(AutonomyEditorPanel panel, TileKey square)
    {
        return askTheMarks(panel, "whyWaitsOn", square);
    }

    /** The square that stands for this one where one mark is drawn for several, or null. */
    public static TileKey leaderOf(AutonomyEditorPanel panel, TileKey square)
    {
        return askTheMarks(panel, "leaderOf", square);
    }

    private static <T> T askTheMarks(AutonomyEditorPanel panel, String question, TileKey square)
    {
        final Object marks = part(panel, "annotations");

        return Reflect.call(marks.getClass(), marks, question, square);
    }

    /** What is drawn on this square of the diagram, or null. */
    public static LayoutDiagramComponent componentAt(AutonomyEditorPanel panel, TileKey square)
    {
        return call(panel, "componentAt", square);
    }

    /** A signal's address, as the panel's sentences give it. */
    public static String addressOf(AutonomyEditorPanel panel, TileKey signal)
    {
        return call(panel, "addressOf", signal);
    }

    /** A square as the panel's sentences name it. */
    public static String nameOf(AutonomyEditorPanel panel, TileKey square)
    {
        return call(panel, "describeTile", square);
    }

    /** The squares selected for the bulk tools: the panel's own set, for the event thread. */
    public static Set<TileKey> selection(AutonomyEditorPanel panel)
    {
        return part(panel, "selection");
    }

    /** Says on the strip what a pick waits for. */
    public static void waitFor(AutonomyEditorPanel panel, String text)
    {
        Components.run(() -> call(panel, "waitFor", text));
    }

    /** What the strip across the editor says, as it was given it, or null; it keeps that after it has gone. */
    public static String strip(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() -> stripPart(panel, "saying"));
    }

    /** The clock that takes the strip's message off. */
    public static Timer stripClock(AutonomyEditorPanel panel)
    {
        return stripPart(panel, "clear");
    }

    /** The text the strip shows. */
    public static JEditorPane stripText(AutonomyEditorPanel panel)
    {
        return stripPart(panel, "message");
    }

    @SuppressWarnings("unchecked")
    private static <T> T stripPart(AutonomyEditorPanel panel, String name)
    {
        assertNotNull(panel.notice(), "precondition: the editor has no strip");

        try
        {
            return (T) Reflect.get(AutonomyBanner.class, panel.notice(), name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the editor's strip: " + missing, missing);
        }
    }

    /** Its message line as it was given, mark-up included; null when it says nothing. */
    public static String hintMarkup(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() -> AutonomyPanel.<JLabel>part(panel, "hint").getText());
    }

    /** The words of its message line, without the HTML. */
    public static String hint(AutonomyEditorPanel panel)
    {
        return String.valueOf(hintMarkup(panel)).replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&");
    }

    /** Its list of notices. */
    public static JList<String> findingsList(AutonomyEditorPanel panel)
    {
        return part(panel, "findings");
    }

    /** Sends the user to a square of another page, as a notice's click in the list does. */
    public static void jumpToPage(AutonomyEditorPanel panel, TileKey square)
    {
        Components.run(() -> AutonomyPanel.<Consumer<TileKey>>part(panel, "onJumpToPage").accept(square));
    }

    /** Sends the user to a square of another page and outlines the ones it is about, as a notice of the setup does. */
    public static void jumpToNotice(AutonomyEditorPanel panel, TileKey square, List<TileKey> related)
    {
        Components.run(() -> AutonomyPanel.<BiConsumer<TileKey, List<TileKey>>>part(panel, "onJumpToNotice")
            .accept(square, related));
    }

    /** The lines of its list of notices, top to bottom. */
    public static List<String> findings(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() ->
        {
            JList<String> list = findingsList(panel);
            List<String> out = new ArrayList<>();

            for (int i = 0; i < list.getModel().getSize(); i++) out.add(list.getModel().getElementAt(i));

            return out;
        });
    }

    /** The item of its Bulk Tools menu that says this; fails when there is none. */
    public static AbstractButton bulkItem(AutonomyEditorPanel panel, String text)
    {
        final AbstractButton item = Components.withText(Components.onTheEventThread(panel::buildBulkMenuForTest), text);

        assertNotNull(item, "precondition: Bulk Tools has no \"" + text + "\"");

        return item;
    }

    /** Opens the autonomy editor at a square, as a finding's click does, and waits for it to settle. */
    public static AutonomyEditorPanel openTheEditorFor(TrainControlUI ui, TileKey at,
        List<TileKey> related) throws Exception
    {
        Answering.answeringYes(() -> ui.editorWindows().openAutonomyEditor(at, related));

        LayoutEditor editor = null;

        long until = System.currentTimeMillis() + 20000;

        while (System.currentTimeMillis() < until)
        {
            SwingUtilities.invokeAndWait(() -> { });

            editor = MainWindow.openEditor(ui);

            if (editor != null && AutonomyEditorPanel.of(editor) != null) break;

            Thread.sleep(100);
        }

        assertTrue(editor != null && AutonomyEditorPanel.of(editor) != null, "precondition: the autonomy editor did not open");

        // The reveal and the outline are posted twice over behind the editor's own build.
        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        Thread.sleep(500);

        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        return AutonomyEditorPanel.of(editor);
    }

    /** Closes the editor `openTheEditorFor` opened. */
    public static void closeTheEditor(TrainControlUI ui) throws Exception
    {
        final LayoutEditor editor = MainWindow.openEditor(ui);

        if (editor == null) return;

        Answering.answeringYes(() ->
        {
            editor.dispose();

            ui.editorWindows().autonomyEditorClosed();
        });

        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        MainWindow.set(ui, "openEditor", null);
    }

    /** Puts a train on a square from a press in this window, as its Train tab's list does. */
    public static void placeFromAPress(AutonomyEditorPanel panel, Window window, TileKey square, String train)
    {
        Components.run(() -> call(panel, "pressedFrom", window, (Runnable) () -> call(panel, "placeLocomotive", square, train)));
    }

    /** Whether a press of the panel's is still under way, as one waiting on a question is. */
    public static boolean inGesture(AutonomyEditorPanel panel)
    {
        return part(panel, "inGesture");
    }

    /** What a mass-assign walk's prompt calls a station or a stretch's end. */
    public static String nameInAWalk(AutonomyEditorPanel panel, TileKey square)
    {
        final Object walks = part(panel, "massAssignment");

        return Reflect.call(walks.getClass(), walks, "nameForPrompt", square);
    }

    /** Tells the panel the setup has changed, as each edit made on the diagram ends. */
    public static void setupChanged(AutonomyEditorPanel panel)
    {
        Components.run(() -> call(panel, "setupChanged"));
    }
}
