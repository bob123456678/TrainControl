package ui;

import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.AxisRuler;
import org.traincontrol.gui.layout.DiagramExport;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutMenus;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Pixels;
import support.ProgramConstants;
import support.Questions;
import support.Reflect;
import support.Rendered;
import support.SandboxedWindow;
import support.Settle;
import support.Teardown;
import support.TestStation;

/**
 * Saving a track diagram to a picture.
 *
 * The failure this is really about is a BLANK image.  Painting a Swing component that has never been
 * shown paints nothing at all - it has no size, its children have no size, and printAll happily writes
 * a rectangle of white.  It does not throw, no error appears, and the user gets a file that opens
 * perfectly well and contains their layout drawn in white on white.
 *
 * So the assertion that matters is not "a file was produced" but "the file is not all one colour".
 *
 * Needs the real application, because a tile draws itself through it - the image cache and the decode
 * pool both live on TrainControlUI.  Disposed rather than closed at the end: the window-closing
 * handler saves state, which would write the operator's own locomotive database.
 */
public class testDiagramExport
{
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    /**
     * The operator's railway is not this test's to open (OB-111): constructing the window opens whatever the saved
     * layout preference names, so the sandbox points it at a copy of the fixture and puts it back afterwards.
     */
    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("drawing tiles needs a display");

        // BEFORE THE MODEL, not just before the window (OB-111): MarklinControlStation.init reads the layout preference
        // too, so opening the sandbox after it left the model on the operator's real railway.
        sandbox = LayoutSandbox.open();

        model = TestStation.simulatedInDebug();

        model.stop();

        Components.run(() -> ui = new TrainControlUI());

        SandboxedWindow.wire(ui, model);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, null, ui);
    }

    /**
     * A diagram with track on it comes out with something drawn on it.
     */
    @Test
    public void testAnExportedDiagramIsNotBlank() throws Exception
    {
        BufferedImage image = render(40);

        assertNotNull(image, "no picture was produced at all");

        assertTrue(image.getWidth() > 40 && image.getHeight() > 40,
            "the picture is smaller than a single tile, so the grid was never laid out: "
            + image.getWidth() + "x" + image.getHeight());

        assertTrue(Pixels.colors(image, rgb -> true).size() > 1,
            "every pixel of the exported diagram is the same colour.  Painting a component that has "
            + "never been shown paints nothing, and the result is a file that opens fine and holds an "
            + "empty white rectangle - which is the whole reason this test exists");
    }

    /**
     * A bigger tile size gives a bigger picture.
     *
     * The point of the export is a diagram larger than the screen could show, so the size has to
     * actually do something.
     */
    @Test
    public void testTheSizeAskedForIsTheSizeDrawn() throws Exception
    {
        BufferedImage small = render(20);
        BufferedImage large = render(60);

        assertTrue(large.getWidth() > small.getWidth(),
            "asking for three times the tile size gave a picture " + large.getWidth() + " wide "
            + "against " + small.getWidth() + " - so the size asked for is being ignored, and an "
            + "export can never be bigger than the screen already showed");
    }

    /**
     * A size beyond the maximum is brought back to the documented ceiling, not to some other size.
     *
     * Comparing render(100000) against a second render(MAX_TILE_SIZE) call proves only that both are clamped to the
     * SAME size; a clamp mistakenly written as MAX_TILE_SIZE / 4 would move both calls together.
     */
    @Test
    public void testAnAbsurdSizeIsCapped() throws Exception
    {
        // THREE RENDERS, no arithmetic, no tolerance: scaling a small render fails because a diagram is tiles PLUS
        // drawing that does not scale with them.  What settles it is the SHAPE of the clamp: an absurd size must land
        // on the same width as the ceiling, and the ceiling must be bigger than a quarter of it (min(size, MAX / 4)
        // fails that).
        int quarter = Math.max(1, DiagramExport.MAX_TILE_SIZE / 4);

        int absurd = render(100000).getWidth();
        int ceiling = render(DiagramExport.MAX_TILE_SIZE).getWidth();
        int smaller = render(quarter).getWidth();

        assertEquals(absurd, ceiling,
            "a size beyond the maximum did not come back the same width as the maximum itself, so the "
            + "clamp let it through - an image no program can open, and an OutOfMemoryError on the "
            + "way there");

        assertTrue(ceiling > smaller,
            "rendering at the ceiling and at a quarter of it produced the same width (" + ceiling
            + "), so the clamp is landing on something smaller than MAX_TILE_SIZE - every export is "
            + "quietly coarser than it should be");
    }

    /**
     * Renders OFF the event thread, which is where an export has to run.
     *
     * It waits for tile images to be decoded, and those are applied ON the event thread - so a render
     * that held the event thread would be waiting for work that cannot happen until it lets go.  That
     * is what produced a blank picture, and what this test caught.
     */
    private static BufferedImage render(final int tileSize) throws Exception
    {
        assertFalse(SwingUtilities.isEventDispatchThread(),
            "the test itself must not be on the event thread here");

        return DiagramExport.render(withSomeTrack(), tileSize, ui);
    }

    /**
     * A small diagram with a few tiles on it, laid out the way the parser leaves one.
     */
    private static LayoutDiagram withSomeTrack()
    {
        try
        {
            LayoutDiagram diagram = new LayoutDiagram("export test", 5, 4, null, null);

            for (int x = 0; x < 4; x++)
            {
                diagram.addComponent(new LayoutDiagramComponent(
                    LayoutDiagramComponent.componentType.STRAIGHT, x, 1, 0, 0, 0, 0,
                    Accessory.accessoryDecoderType.MM2), x, 1);
            }

            diagram.checkBounds();

            return diagram;
        }
        catch (Exception e)
        {
            throw new RuntimeException(e);
        }
    }

    /**
     * Exporting the page on screen produces the same picture as choosing it by name.
     *
     * The active-page item exists so that "a picture of what I am looking at" is one click rather than
     * a question with a visible answer.  What has to hold is that the shortcut and the long way round
     * draw the same thing - a shortcut that quietly exported a different page would be worse than the
     * question it removes.
     *
     * Reaching the active-page path goes through `activeLayoutPage()` itself, by reflection (it is private), after
     * pointing the real selector at a page the way the toolbar does.
     *
     * Mutation this must fail: swap the endpoints so the shortcut asks for a DIFFERENT page than the selector shows,
     * or revert `activeLayoutPage()` to always answer the same page regardless of the selector.
     */
    @Test
    public void testTheActivePageDrawsTheSamePictureAsChoosingIt() throws Exception
    {
        List<String> pages = model.getLayoutList();

        assertTrue(pages.size() >= 2, "the sample layout has fewer than two pages, so choosing the "
            + "wrong one as \"active\" would draw the same picture by accident and this test would "
            + "prove nothing");

        String onScreen = pages.get(pages.size() - 1);
        String somethingElse = pages.get(0);

        assertNotEquals(onScreen, somethingElse,
            "picked the same page twice by accident, so this test would prove nothing");

        final JComboBox<?> list = MainWindow.part(ui, "LayoutList");
        final Object wasSelected = Components.onTheEventThread(list::getSelectedItem);

        try
        {
            // The real selector, pointed at the page the shortcut is supposed to notice, so activeLayoutPage() itself
            // is exercised.
            Components.select(list, onScreen);

            // The exact private call the active-page menu item makes, on the window's Layouts menu (LayoutMenus).
            String reportedActive = Reflect.call(LayoutMenus.class, ui.layoutMenus(), "activeLayoutPage");

            assertEquals(reportedActive, onScreen,
                "activeLayoutPage() reported " + reportedActive + " while the selector was showing "
                + onScreen + " - the shortcut would export the wrong page");

            // ONE OBJECT, COMPARED WITH ITSELF FROM HERE ON: a determinism check on `render`, since a non-deterministic
            // rendering would make every picture comparison in this class meaningless.
            LayoutDiagram chosenByName = model.getLayout(onScreen);
            LayoutDiagram viaShortcut = model.getLayout(reportedActive);
            LayoutDiagram different = model.getLayout(somethingElse);

            assertNotNull(chosenByName, "no page found for " + onScreen);
            assertNotNull(different, "no page found for " + somethingElse);

            BufferedImage byName = DiagramExport.render(chosenByName, 60, ui);
            BufferedImage asActive = DiagramExport.render(viaShortcut, 60, ui);
            BufferedImage otherPage = DiagramExport.render(different, 60, ui);

            // CONTROL: the two source pages really do draw differently, or the assertion below would
            // pass no matter which page the shortcut actually picked.
            assertTrue(imagesDiffer(byName, otherPage),
                "the page chosen by name and a different page on the same sample layout drew "
                + "identical pictures, so nothing below can tell a right page from a wrong one");

            assertFalse(imagesDiffer(byName, asActive),
                "the page chosen by name and the picture the active-page shortcut rendered are "
                + "different, so the shortcut is not exporting what is on screen");
        }
        finally
        {
            Components.select(list, wasSelected);
        }
    }

    /**
     * Whether two renders differ anywhere on a coarse grid - enough to tell two real pages apart
     * without demanding pixel-perfect determinism from the renderer.
     */
    private static boolean imagesDiffer(BufferedImage a, BufferedImage b)
    {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return true;

        for (int x = 0; x < a.getWidth(); x += 7)
        {
            for (int y = 0; y < a.getHeight(); y += 7)
            {
                if (a.getRGB(x, y) != b.getRGB(x, y)) return true;
            }
        }

        return false;
    }

    /**
     * The preference key the column and row numbers once had (OB-179).  A literal, because nothing in the application
     * names it any more; a stored `false` under it still sits in operators' preferences and must not hide the numbers,
     * so the test writes it.
     */
    private static final String RETIRED_COORDINATES_PREF = "ShowCoordinates";

    /**
     * The column and row numbers are part of the grid: on with it, off without (OB-179), in BOTH WINDOWS and both
     * directions of the switch.  `testTheDiagramPrintsItsCoordinates` covers what `AxisRuler` DRAWS; this covers
     * whether anybody put one on the diagram.  THE RETIRED KEY IS SET TO FALSE THROUGHOUT.
     *
     * MUTATION: removing the `setBorder` from `LayoutGrid`, restoring the retired preference as a second term of
     * `coordinatesVisible`, dropping the `org.traincontrol.gui.layout.LayoutGrid.showGrid()` term, or dropping the `master instanceof
     * LayoutEditor` term (which put a ruler on the running diagram).
     */
    @Test
    public void testTheCoordinateRulerIsPartOfTheGrid() throws Exception
    {
        final LayoutDiagram page = theFirstPage();

        // WHETHER IT WAS STORED, not what the accessor answers: writing the accessor's default back materializes a
        // preference on a machine that never set one, which a later change of default could not reach.  Both keys,
        // because this test writes both: the grid's, which decides, and the retired one, which must not.
        Runnable putTheGridBack = puttingBack(Preference.EDITOR_GRID.key);
        Runnable putTheRetiredBack = puttingBack(RETIRED_COORDINATES_PREF);

        final LayoutEditor[] editor = new LayoutEditor[1];

        try
        {
            Components.run(() -> editor[0] = new LayoutEditor(page, 30, ui, 0));

            TrainControlUI.getPrefs().putBoolean(RETIRED_COORDINATES_PREF, false);

            for (final boolean on : new boolean[] { true, false })
            {
                TrainControlUI.getPrefs().putBoolean(Preference.EDITOR_GRID.key, on);

                // THE EDITOR, which is one of the two windows that should carry it.
                Border border = borderOf(page, editor[0]);

                if (on)
                {
                    assertTrue(border instanceof AxisRuler,
                        "the grid is on and the editor's diagram carries " + border + ", so the "
                        + "numbers are drawn nowhere.  Adam: \"coordinates should always be on with "
                        + "the grid\" - and the only other setting in play here is the retired "
                        + "\"" + RETIRED_COORDINATES_PREF + "\", stored false, which nothing should "
                        + "still be reading");
                }
                else
                {
                    assertFalse(border instanceof AxisRuler,
                        "the grid is off and the editor's diagram still carries a ruler, so the "
                        + "numbers outlived the thing they number");
                }

                // AND THE VIEWER, which should carry it in neither state.
                assertFalse(borderOf(page, null) instanceof AxisRuler,
                    "the running diagram carries the coordinate ruler with the grid " + on + " - "
                    + "Adam: \"they are visible in the track diagram viewer when they shouldn't be\"");
            }

            // AND ON A MACHINE THAT HAS NEVER SET EITHER (Adam: "make coordinates on be default"): both keys come out
            // and the defaults are asked, since the loop above proves only that the numbers follow a STORED grid
            // setting.
            TrainControlUI.getPrefs().remove(RETIRED_COORDINATES_PREF);
            TrainControlUI.getPrefs().remove(Preference.EDITOR_GRID.key);

            assertTrue(borderOf(page, editor[0]) instanceof AxisRuler,
                "with nothing stored for either setting the editor's diagram carries no ruler, so the "
                + "numbers are off out of the box - and the grid, whose default is on, is what they "
                + "are supposed to follow");
        }
        finally
        {
            putTheGridBack.run();
            putTheRetiredBack.run();

            Teardown.close(null, null, editor[0]);
        }
    }

    /** What puts a setting back as it is now, unset included. */
    private static Runnable puttingBack(String key)
    {
        String was = TrainControlUI.getPrefs().get(key, null);

        return () ->
        {
            if (was == null) TrainControlUI.getPrefs().remove(key);
            else TrainControlUI.getPrefs().put(key, was);
        };
    }

    /** The border of a page's grid as this editor draws it, or as the running diagram does (null). */
    private static Border borderOf(LayoutDiagram page, LayoutEditor editor)
    {
        return Rendered.grid(page, 30, new JPanel(), editor, ui).getContainer().getBorder();
    }

    private static LayoutDiagram theFirstPage()
    {
        LayoutDiagram page = model.getLayout(model.getLayoutList().get(0));

        assertNotNull(page, "no page to draw");

        return page;
    }

    /** Builds the page's grid over whatever the panel holds, as a page turn does. */
    private static LayoutGrid gridOver(JPanel panel, LayoutDiagram page)
    {
        return Components.onTheEventThread(() ->
        {
            panel.removeAll();

            return Rendered.grid(page, 30, panel, null, ui);
        });
    }

    /** Collects garbage until this many of the grids are left, or a while has passed; how many are. */
    private static int leftOf(List<WeakReference<LayoutGrid>> grids, int wanted)
    {
        int[] left = new int[1];

        Components.waitFor(() ->
        {
            System.gc();

            left[0] = 0;

            for (WeakReference<LayoutGrid> grid : grids) if (grid.get() != null) left[0]++;

            return left[0] <= wanted;
        }, 10000);

        return left[0];
    }

    /**
     * Building a grid over a panel retires the grid that was there: a grid that is not `discard()`ed keeps two timers
     * armed, firing into a panel that now belongs to somebody else (a spinner on the page the NEW grid drew, a short
     * last row).  The rule lives in the constructor, and this checks it is there.
     */
    @Test
    public void testANewGridRetiresTheOneItReplaces() throws Exception
    {
        final LayoutDiagram page = theFirstPage();

        final JPanel panel = new JPanel();
        final LayoutGrid outgoing = gridOver(panel, page);

        assertFalse(outgoing.isDiscarded(), "a grid retired itself as it was built");

        final LayoutGrid incoming = gridOver(panel, page);

        assertTrue(outgoing.isDiscarded(),
            "the outgoing grid was left armed when a new one was built over its panel. Its timers fire "
            + "into a panel that is no longer its own, which is a spinner dropped into the middle of "
            + "the page the new grid just drew (DD-B3)");

        assertFalse(incoming.isDiscarded(), "the incoming grid was retired instead of the outgoing one");
    }

    /**
     * A replaced grid is not kept alive by the table that retires it (MT-134): a WeakHashMap entry is collected only
     * when nothing reaches the KEY, and a LayoutGrid reaches its own panel.  The collection is asked for again and
     * again, since a garbage collector may take its time.
     */
    @Test
    public void testAReplacedGridIsNotRetained() throws Exception
    {
        final LayoutDiagram page = theFirstPage();

        final JPanel panel = new JPanel();
        WeakReference<LayoutGrid> outgoing = new WeakReference<>(gridOver(panel, page));

        // A second grid over the same panel: the first is retired and should now be reachable from
        // nothing at all.
        gridOver(panel, page);

        leftOf(Collections.singletonList(outgoing), 0);

        assertNull(outgoing.get(),
            "a grid that has been replaced is still reachable. The table that retires it is keyed by "
            + "the panel and a grid holds its own panel, so a strong value there keeps its own key "
            + "alive and nothing is ever collected - one page retained per editor, popup or export "
            + "(MT-134, NR-3)");
    }

    /**
     * A dozen editors opened and closed leave nothing behind (FR-012): after a dozen cycles, ELEVEN of the twelve grids
     * must be reachable from nothing (a heap measurement is noise).  Repeated, since the leak retained one page per
     * cycle.  The collection is asked for in a bounded loop, as above.
     */
    @Test
    public void testADozenEditorCyclesRetainNothing() throws Exception
    {
        final LayoutDiagram page = theFirstPage();

        final JPanel panel = new JPanel();

        List<WeakReference<LayoutGrid>> built = new ArrayList<>();

        for (int cycle = 0; cycle < 12; cycle++) built.add(new WeakReference<>(gridOver(panel, page)));

        // Everything but the one currently on the panel, which is alive on purpose
        WeakReference<LayoutGrid> current = built.get(built.size() - 1);

        int alive = leftOf(built, 1);

        assertNotNull(current.get(),
            "the grid still on the panel was collected, so this test is measuring the wrong thing");

        assertEquals(alive, 1,
            alive + " of twelve grids are still reachable after being replaced. Each one holds a page "
            + "of tiles, their icons and their listeners, so this is a page of diagram retained per "
            + "editor opened - the shape of leak nobody notices until the day they do (FR-012)");
    }

    /**
     * The Layout menu's picture export asks for Small, Medium or Large, in that order, with no pixel counts (OB-374),
     * opened through the menu item's own action and read off the screen as the user sees it.
     *
     * MUTATION: build the dialog's choices from the two sizes the export used to offer (with their pixel counts), or
     * leave Medium out of `layoutSizes`.
     */
    @Test
    public void testTheScreenshotMenuOffersSmallMediumAndLarge() throws Exception
    {
        final JMenuItem item = (JMenuItem) Reflect.get(LayoutMenus.class, ui.layoutMenus(), "exportDiagramItem");

        assertNotNull(item, "the Layout menu has no picture export item");

        final List<String> offered = new CopyOnWriteArrayList<>();

        String question = I18n.t("layout.ui.promptDiagramSizeChoice");

        try (Answering answering = Answering.start(message ->
            {
                if (!question.equals(message)) return null;

                JOptionPane asking = Questions.awaitPane(null, 0);

                if (asking == null || asking.getSelectionValues() == null) return null;

                for (Object size : asking.getSelectionValues()) offered.add(String.valueOf(size));

                return offered.isEmpty() ? null : Answering.type(offered.get(0));
            }))
        {
            SwingUtilities.invokeLater(() -> item.getActionListeners()[0].actionPerformed(
                new ActionEvent(item, ActionEvent.ACTION_PERFORMED, "")));

            assertTrue(answering.awaitAsked(1, 15000), "choosing the export asked nothing: " + answering.asked());
            assertTrue(answering.asked().get(0).equals(question), "the export's first question was "
                + answering.asked().get(0) + ", not the size");

            // The save dialog that follows is canceled by the answerer; wait for it to go.
            assertTrue(Settle.until(() ->
            {
                for (Window w : Window.getWindows())
                {
                    if (w instanceof JDialog && w.isShowing()) return false;
                }

                return true;
            }, 15000), "a dialog is still open after the size was answered");
        }

        assertEquals(offered, Arrays.asList(I18n.t("layout.ui.small"),
            I18n.t("layout.ui.medium"), I18n.t("layout.ui.large")),
            "the export should offer the pop-out window's Small, Medium and Large, in that order");

        for (String size : offered)
        {
            assertFalse(size.matches(".*\\d.*"), "\"" + size + "\" spells out a pixel count; users know what they use");
        }
    }

    /**
     * Medium draws at the pop-out window's Medium tile size, between Small's and Large's, and the picture follows.
     *
     * MUTATION: answer the pop-out's Large size for Medium in `diagramTileSizeFor`.
     */
    @Test
    public void testMediumExportsBetweenSmallAndLarge() throws Exception
    {
        int[] tile = new int[3];
        int[] wide = new int[3];
        String[] keys = {"layout.ui.small", "layout.ui.medium", "layout.ui.large"};

        for (int i = 0; i < 3; i++)
        {
            tile[i] = Reflect.<Integer>call(LayoutMenus.class, ui.layoutMenus(), "diagramTileSizeFor", I18n.t(keys[i]));
            wide[i] = render(tile[i]).getWidth();
        }

        assertEquals(tile[1], ProgramConstants.integer(TrainControlUI.class, "MEDIUM_TILE_SIZE"),
            "Medium is not the pop-out window's Medium size");
        assertTrue(tile[0] < tile[1] && tile[1] < tile[2],
            "Medium is not between Small and Large: " + Arrays.toString(tile));
        assertTrue(wide[0] < wide[1] && wide[1] < wide[2],
            "the pictures do not grow with the size: " + Arrays.toString(wide));
    }
}
