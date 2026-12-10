package ui;

import java.awt.Component;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import support.AskingWindows;
import support.Components;
import support.Reflect;
import support.Settle;
import support.WindowField;

/**
 * The autonomy editor opened on a page (FR-334): on the page the main window shows, the main window's diagram is left
 * as it was; on another page, the main window turns to it first.  On a copy of the frozen railway.
 */
public class testTheAutonomyEditorOpensOnItsPage
{
    private static final String PAGE = "1 - Main";
    private static final String OTHER_PAGE = "2 - Bottom";

    private static support.LayoutSandbox sandbox;
    private static TrainControlUI ui;
    private static boolean opensAutonomy;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        AskingWindows.Railway opened = AskingWindows.openRailway("live-snapshot", null);

        sandbox = opened.sandbox;
        ui = opened.ui;
        // The menu's door remembers the editor chosen; put back after
        opensAutonomy = TrainControlUI.getPrefs().getBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
        Components.settle();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, opensAutonomy);
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        AskingWindows.cancelTheEditor(editorOpen());

        Components.waitFor(() -> !Components.onTheEventThread(ui.editorWindows()::isLayoutEditorOpen), 30000);
        Settle.theDiagram(ui);
        Components.settle();
    }

    /**
     * Opened from the Autonomy menu on the page the main window shows, the editor edits that page in autonomy mode, and
     * the main window's diagram stays mounted as it was: selecting the page again would only draw it again.
     *
     * MUTATION: in `EditorWindows.openLayoutEditor`, select the page whenever one is given, and this fails.
     */
    @Test(timeOut = 120000)
    public void testOpeningOnTheShownPageLeavesTheMainDiagramAsItWas() throws Exception
    {
        showInTheMainWindow(PAGE);

        final JPanel diagram = (JPanel) WindowField.of(ui, "InnerLayoutPanel");
        final AtomicInteger changes = new AtomicInteger();
        final ContainerListener counting = new ContainerAdapter()
        {
            @Override
            public void componentAdded(ContainerEvent e)
            {
                changes.incrementAndGet();
            }

            @Override
            public void componentRemoved(ContainerEvent e)
            {
                changes.incrementAndGet();
            }
        };
        final Component shown = Components.onTheEventThread(() ->
        {
            diagram.addContainerListener(counting);
            return diagram.getComponent(0);
        });

        try
        {
            LayoutEditor editor = openedOn(PAGE);

            assertEquals(pageOf(editor), PAGE, "the editor edits another page");
            assertTrue(Components.onTheEventThread(editor::isAutonomyMode), "the editor opened as the track editor");
            assertEquals(changes.get(), 0, "the main window's diagram was taken down and put up again");
            assertSame(Components.onTheEventThread(() -> diagram.getComponent(0)), shown,
                "the main window's diagram was replaced");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                diagram.removeContainerListener(counting);
                return null;
            });
        }
    }

    /**
     * Opened from the Autonomy menu on a page the main window does not show, the main window turns to that page and
     * the editor edits it.
     *
     * MUTATION: in `EditorWindows.openLayoutEditor`, never select the page, and this fails.
     */
    @Test(timeOut = 120000)
    public void testOpeningOnAnotherPageTurnsTheMainWindowToIt() throws Exception
    {
        showInTheMainWindow(OTHER_PAGE);

        LayoutEditor editor = openedOn(PAGE);

        assertEquals(Components.onTheEventThread(() -> String.valueOf(pages().getSelectedItem())), PAGE,
            "the main window stayed on " + OTHER_PAGE);
        assertEquals(pageOf(editor), PAGE, "the editor edits another page");
    }

    /**
     * Opened on a square of a page the main window does not show, as a finding or the track diagram's Open in Editor
     * does, the main window turns to that page and the editor edits it.
     *
     * MUTATION: in `EditorWindows.openLayoutEditor`, select the page only when no square is to be revealed, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testOpeningOnASquareOfAnotherPageTurnsTheMainWindowToIt() throws Exception
    {
        showInTheMainWindow(OTHER_PAGE);

        TileKey square = Components.onTheEventThread(() ->
        {
            for (TileKey each : ui.getAutonomySession().getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage())) return each;
            }

            throw new AssertionError("precondition: no point on " + PAGE);
        });

        LayoutEditor editor = openedBy(() -> ui.editorWindows().openAutonomyEditor(square));

        assertEquals(Components.onTheEventThread(() -> String.valueOf(pages().getSelectedItem())), PAGE,
            "the main window stayed on " + OTHER_PAGE);
        assertEquals(pageOf(editor), PAGE, "the editor edits another page");
    }

    private static void showInTheMainWindow(String page) throws Exception
    {
        Components.select(pages(), page);
        Settle.theDiagram(ui);
        Components.settle();
    }

    /** The Autonomy menu's Edit > page item, which runs this; waits for the editor to show and the diagrams to settle. */
    private static LayoutEditor openedOn(String page) throws Exception
    {
        return openedBy(() -> ui.editorWindows().openAutonomyEditorOnPage(page));
    }

    /** Opens the editor through a door, on the event thread; waits for it to show and the diagrams to settle. */
    private static LayoutEditor openedBy(Runnable door) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            door.run();
            return null;
        });

        Components.waitFor(() ->
        {
            LayoutEditor editor = editorOpen();
            return editor != null && Components.onTheEventThread(editor::isShowing);
        }, 30000);
        Settle.theDiagram(ui);
        Components.settle();

        return editorOpen();
    }

    private static String pageOf(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> ((LayoutDiagram) Reflect.get(LayoutEditor.class, editor, "layout")).getName());
    }

    private static JComboBox<?> pages()
    {
        return (JComboBox<?>) WindowField.of(ui, "LayoutList");
    }

    /** The main window's editor while it is open, or null. */
    private static LayoutEditor editorOpen()
    {
        LayoutEditor open = (LayoutEditor) WindowField.of(ui, "openEditor");

        return open != null && Components.onTheEventThread(open::isDisplayable) ? open : null;
    }
}
