package regression;

import java.awt.Container;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.RepaintManager;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.StationCaption;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Components;
import support.CoveredMarks;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.RepaintRecorder;
import support.TileLengths;

/**
 * MT-334's shape, asked of the gray wash that came back (OB-180): the diagram is not rebuilt, and only what changed
 * is redrawn.
 *
 * - **No rebuild.**  The page's tiles are compared by identity before and after the gesture.
 *
 * - **Only what changed is redrawn.**  A counting `RepaintManager` records which components were made dirty, and each
 *   must be a tile of a square whose state changed.  The changed squares come from the railway
 *   not the window, which would agree with itself.
 *
 * The gesture is a TRAIN LENGTH through `TrainControlUI.applyTrainLength`, in BOTH directions.
 *
 * MUTATION: make `repaintTheWashWhereItChanged` repaint every registered tile and
 * `testMeasuringTheTrainRedrawsOnlyTheSquaresThatChanged` fails.  Drop the blocked set from the comparison it makes and
 * `testUnmeasuringTheTrainTakesTheWashOffAgain` fails.  Take `blockedTrackChanged()` out of `applyTrainLength` and both
 * fail with nothing redrawn.
 *
 * @author Adam
 */
public class testTheGreyDoesNotRebuildTheDiagram
{
    private static Railway railway;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Layout layout;

    private static LayoutDiagram page;

    private static final JPanel HOST = new JPanel();

    private static Locomotive train;
    private static Integer trainLengthWas;

    /** What the fixture measures the train at - the "wash on" half of the gesture. */
    private static final int MEASURED = 4;

    /** The tiles of the page, as objects, before the gesture and after each half of it. */
    private static List<LayoutLabel> tilesBefore;
    private static List<LayoutLabel> tilesAfterStart;
    private static List<LayoutLabel> tilesAfterStop;

    /** The squares the railway blocks while the train stands where it does. */
    private static Set<TileKey> blocked;

    /** And the squares it is drawn on, which a length change moves as well. */
    private static Set<TileKey> covered;

    /** Which tiles were made dirty by measuring the train, and by unmeasuring it again. */
    private static Set<JComponent> onStart;
    private static Set<JComponent> onStop;

    /** Why the set-up found no fixture, or null; each claim asks it, so it fails rather than skips. */
    private static String unbuilt;

    /** Fails the claim when the set-up found no fixture: a skip or an assert in `setUpClass` reads as skipped tests. */
    private static void assertBuilt()
    {
        if (unbuilt != null) throw new AssertionError(unbuilt);
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = Railway.open("live-snapshot");
        ui = railway.ui;
        session = railway.session();

        if (session == null)
        {
            unbuilt = "no autonomy setup on this railway";
            return;
        }

        Components.run(() -> TileLengths.measureEveryTileAs(session, 1));

        railway.model.parseAuto(session.buildConfiguration());

        layout = railway.model.getAutoLayout();

        train = CoveredMarks.leaveOneTrainThatCovers(layout, MEASURED);

        if (train == null)
        {
            unbuilt = "no standing train covers any track here";
            return;
        }

        trainLengthWas = train.getTrainLength();

        train.setTrainLength(MEASURED);

        assertFalse(layout.isRunning(),
            "the frozen railway came up with autonomy running, and this class is about the gesture"
            + " rather than about a run");

        CoveredMarks.refresh(ui);

        Components.drain(1);

        blocked = CoveredMarks.tilesOfTheCoveredEdges(session, layout);
        covered = coveredSquares();

        if (blocked.isEmpty())
        {
            unbuilt = "the standing train blocks no square, so there is no wash to add";
            return;
        }

        page = railway.model.getLayout(blocked.iterator().next().getPage());

        if (page == null)
        {
            unbuilt = "the blocked squares are on no page this model has";
            return;
        }

        Rendered.grid(page, Rendered.TILE, HOST, null, ui);

        settle();

        tilesBefore = tilesOf(HOST);

        if (tilesBefore.size() < 10)
        {
            unbuilt = "the page drew " + tilesBefore.size() + " tiles - too few to say"
                + " anything about a full-page redraw";
            return;
        }

        try (RepaintRecorder asked = RepaintRecorder.install())
        {
            // THE TRAIN IS UNMEASURED TO BEGIN WITH, so the gesture below is what puts the wash on (zero is how this
            // railway says "not set", and an unmeasured train covers nothing).
            measureTheTrainAs(0);

            asked.clear();

            // THE GESTURE, THROUGH THE DOOR: nothing here asks for a refresh.
            measureTheTrainAs(MEASURED);

            onStart = tilesAmong(asked.dirtied());
            tilesAfterStart = tilesOf(HOST);

            // AND THE OTHER HALF - the wash has to come off again.
            asked.clear();

            measureTheTrainAs(0);

            onStop = tilesAmong(asked.dirtied());
            tilesAfterStop = tilesOf(HOST);

            measureTheTrainAs(MEASURED);
        }
    }

    /**
     * Gives the train this length through the window's own door, and WAITS for the marks it asked for without asking for
     * them: calling the window's own recompute after the door would prove that the recompute works, which is not the claim.
     */
    private static void measureTheTrainAs(int length) throws Exception
    {
        Components.run(() -> ui.applyTrainLength(train, length));

        CoveredMarks.settle(ui);

        Components.drain(1);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (layout != null) layout.stopLocomotives();

            // PUT BACK: init() opens Adam's own locomotive database.
            if (train != null) train.setTrainLength(trainLengthWas == null ? 0 : trainLengthWas);
        }
        finally
        {
            if (railway != null) railway.close();
        }
    }

    // ---------------------------------------------------------------- the claims

    /**
     * Measuring the train leaves every tile of the page where it was.
     */
    @Test
    public void testMeasuringTheTrainDoesNotRebuildThePage()
    {
        assertBuilt();

        assertEquals(tilesAfterStart.size(), tilesBefore.size(),
            "the page has a different number of tiles after the train was measured");

        assertEquals(replaced(tilesBefore, tilesAfterStart), 0,
            replaced(tilesBefore, tilesAfterStart) + " of the page's " + tilesBefore.size()
            + " tiles were destroyed and built again when the train was measured. That is the whole"
            + " diagram being redrawn - MT-334 - and greying blocked track changes no tile art at all");
    }

    /**
     * And only the squares whose state changed were told to redraw.
     */
    @Test
    public void testMeasuringTheTrainRedrawsOnlyTheSquaresThatChanged()
    {
        assertBuilt();

        Set<JComponent> allowed = tilesOfTheChangedSquares();

        assertFalse(onStart.isEmpty(),
            "measuring the train redrew nothing at all, so the " + blocked.size() + " squares the"
            + " railway now refuses stay drawn as free track until something unrelated repaints them");

        List<JComponent> strays = new ArrayList<>();

        for (JComponent dirty : onStart)
        {
            if (!allowed.contains(dirty)) strays.add(dirty);
        }

        assertEquals(strays.size(), 0,
            strays.size() + " tiles were redrawn that no train covers or blocks, out of "
            + onStart.size() + " redrawn and " + tilesBefore.size() + " on the page. The refresh is"
            + " repainting more than it changed, which on a railway where this runs every time a"
            + " train moves is the flicker MT-334 was about. They are " + nameThem(strays)
            + "; the squares that did change are " + blocked + " blocked and " + covered
            + " covered");
    }

    /**
     * Unmeasuring the train takes the wash off - the same squares, redrawn, and no rebuild.
     */
    @Test
    public void testUnmeasuringTheTrainTakesTheWashOffAgain()
    {
        assertBuilt();

        assertEquals(replaced(tilesBefore, tilesAfterStop), 0,
            "the page was rebuilt when the train was unmeasured");

        assertFalse(onStop.isEmpty(),
            "unmeasuring the train redrew nothing, so every square its tail had greyed stays grey"
            + " after the train that greyed it has no length at all - which is OB-180's half of this:"
            + " taking a mark off is as much work as putting it on");

        Set<JComponent> allowed = tilesOfTheChangedSquares();

        for (JComponent dirty : onStop)
        {
            assertTrue(allowed.contains(dirty),
                "a tile no train covers or blocks was redrawn when the train was unmeasured, out of "
                + onStop.size() + " redrawn and " + tilesBefore.size() + " on the page");
        }
    }

    // ---------------------------------------------------------------- counting the repaints

    /**
     * A tile whose picture changes - a switch thrown, a sensor occupied - redraws its own neighborhood, not the whole
     * window it sits in (OB-172, MT-642).
     *
     * MUTATION: repaint the parent again, and this fails.
     */
    @Test
    public void testATileThatChangesRedrawsItsNeighbourhoodOnly() throws Exception
    {
        assertBuilt();

        // A PAGE UNDER A TAB, as the main window builds one: the grid's master is what a tile calls its parent
        final JPanel tab = new JPanel();

        final JPanel host = new JPanel();

        final LayoutGrid built = Rendered.grid(page, Rendered.TILE, host, tab, ui);

        settle();

        LayoutLabel tile = null;

        // A TILE WITH A PICTURE - track, a switch, a sensor - in the diagram's own panel
        for (LayoutLabel t : tilesOf(host))
        {
            if (!t.isSpacer() && t.getComponent() != null && !t.getComponent().isText()
                && t.getParent() != null && t.getParent() != host) tile = t;
        }

        assertNotNull(tile, "precondition: no tile of the page with a picture sits in a panel of its own");

        assertSame(Reflect.get(LayoutLabel.class, tile, "parent"), tab, "precondition: the tile does not call the"
            + " tab its parent, so this asks nothing");

        final LayoutLabel changing = tile;

        try (RepaintRecorder asked = RepaintRecorder.install())
        {
            Components.run(() -> Reflect.call(LayoutLabel.class, changing, "setImageOnEDT", true));

            // POSTED, so the work it posts is waited for
            settle();

            Set<JComponent> dirty = asked.dirtied();

            assertFalse(dirty.isEmpty(), "precondition: the tile's update redrew nothing at all");

            assertFalse(dirty.contains(tab), "a tile whose picture changed redrew the whole panel the diagram sits in -"
                + " the main window's tab, or the editor's window - on every switch, signal and sensor event: " + dirty);
        }
        finally
        {
            Components.run(built::discard);
        }
    }

    /**
     * A refresh of the station captions that changes nothing lays nothing out again: `updateStationLabels` revalidated
     * the whole page on every publish of the running diagram (up to five times a second); a caption that changes
     * revalidates itself.
     *
     * MUTATION: revalidate the captions' parent again, and this fails.
     */
    @Test
    public void testACaptionRefreshThatChangesNothingLaysNothingOut() throws Exception
    {
        assertBuilt();

        try (WhatWasAsked asked = new WhatWasAsked())
        {
            // ONCE, so the captions say what they say now; then again, with nothing changed
            ui.updateVisiblePoints();

            settle();

            asked.clear();

            ui.updateVisiblePoints();

            settle();

            // The captions the pass wrote to, asked of the window: an unchanged one is not repainted at all.
            Set<JComponent> captions = new LinkedHashSet<>();

            for (TileKey square : everySquare())
            {
                for (JLabel c : ui.getLayoutStations(square))
                {
                    if (c instanceof StationCaption) captions.add(c);
                }
            }

            if (captions.isEmpty()) throw new AssertionError("no station caption is drawn on the window's page");

            Set<Container> pages = new LinkedHashSet<>();

            for (JComponent c : captions) if (c.getParent() != null) pages.add(c.getParent());

            for (Container laidOut : asked.laidOut())
            {
                assertFalse(pages.contains(laidOut), "a refresh of the station captions that changed nothing laid the"
                    + " whole page out again - on every publish of the running diagram");
            }

            for (JComponent c : asked.repainted())
            {
                assertFalse(pages.contains(c), "a refresh of the station captions that changed nothing redrew the whole"
                    + " page - on every publish of the running diagram");
            }
        }
    }

    /**
     * Refreshing the static autonomy layer with nothing changed redraws no square: it clears only the squares that
     * dropped out.  LAST IN THE CLASS: it shows the main window's static layer, whose squares would be counted by the
     * tests about the gray.
     *
     * MUTATION: clear every mark first again, and this fails.
     */
    @Test(priority = 1)
    public void testAStaticLayerThatChangesNothingRedrawsNothing() throws Exception
    {
        assertBuilt();

        try (RepaintRecorder asked = RepaintRecorder.install())
        {
            Components.run(() -> ui.showStaticAutonomyLayer(true));

            settle();

            // PRECONDITION: squares of the window's page wear a mark, so a clear would redraw them
            long marked = Rendered.registered(ui).stream().filter(tile -> Rendered.annotation(tile) != null).count();

            if (marked == 0) throw new AssertionError("no square of the window's page wears a mark of the static layer");

            asked.clear();

            Components.run(() -> ui.showStaticAutonomyLayer(true));

            settle();

            Set<JComponent> redrawn = tilesAmong(asked.dirtied());

            assertTrue(redrawn.isEmpty(), "the static layer, refreshed with nothing changed, redrew " + redrawn.size()
                + " of the " + marked + " marked squares - each cleared and set again");
        }
    }

    /** What was asked to repaint, and to lay out again, which `RepaintRecorder` does not write down; closed, Swing's is back. */
    private static final class WhatWasAsked extends RepaintManager implements AutoCloseable
    {
        private final RepaintManager was = RepaintManager.currentManager(HOST);

        private final Set<JComponent> repainted = new LinkedHashSet<>();

        private final Set<Container> laidOut = new LinkedHashSet<>();

        WhatWasAsked()
        {
            Components.run(() -> RepaintManager.setCurrentManager(this));
        }

        @Override
        public synchronized void addInvalidComponent(JComponent c)
        {
            if (c != null) laidOut.add(c);

            super.addInvalidComponent(c);
        }

        @Override
        public synchronized void addDirtyRegion(JComponent c, int x, int y, int w, int h)
        {
            if (c != null) repainted.add(c);

            super.addDirtyRegion(c, x, y, w, h);
        }

        synchronized void clear()
        {
            repainted.clear();
            laidOut.clear();
        }

        synchronized Set<JComponent> repainted()
        {
            return new LinkedHashSet<>(repainted);
        }

        synchronized Set<Container> laidOut()
        {
            return new LinkedHashSet<>(laidOut);
        }

        @Override
        public void close()
        {
            Components.run(() -> RepaintManager.setCurrentManager(was));
        }
    }

    /**
     * The DIAGRAM SQUARES among these, which is what this class is about: `applyTrainLength` also refreshes the autonomy
     * findings (FR-046), which dirties the strip at the top of the window, and that belongs to no square.
     *
     * KNOWN LIMIT: a full-page repaint asked for by repainting the CONTAINER dirties the container, not its children,
     * and is invisible here; the identity comparison catches the rebuild.
     */
    private static Set<JComponent> tilesAmong(Set<JComponent> asked)
    {
        Set<JComponent> tiles = new LinkedHashSet<>(asked);

        tiles.removeIf(each -> !(each instanceof LayoutLabel));

        return tiles;
    }

    /**
     * Which SQUARES a set of redrawn tiles belong to, for an assertion message that can be acted on.  A `LayoutLabel`
     * has no square getter, so this asks the registry the other way round; a tile that belongs to no square of the
     * graph is reported as unknown.
     */
    private static String nameThem(Collection<JComponent> tiles)
    {
        Set<String> named = new LinkedHashSet<>();

        for (JComponent tile : tiles)
        {
            String where = "an unkeyed tile";

            for (TileKey square : everySquare())
            {
                if (ui.getDiagramTileRegistry().labelsFor(square).contains(tile))
                {
                    where = square.toString();

                    break;
                }
            }

            named.add(where);
        }

        return named.toString();
    }

    /** Every square the reduction knows, for `nameThem`. */
    private static Set<TileKey> everySquare()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey tile : session.getReducer().getPoints().keySet()) out.add(tile);

        for (GraphReducer.ReducedEdge edge : session.getReducer().getEdges())
        {
            out.add(edge.getStart());
            out.add(edge.getEnd());

            for (GraphReducer.TileStep step : edge.getPath())
            {
                if (step.getTile() != null) out.add(step.getTile());
            }
        }

        out.remove(null);

        return out;
    }

    /**
     * Every on-screen tile of every square whose covered or blocked state the gesture changed.  BOTH marks: a train
     * LENGTH moves the line as well as the wash, so a covered square losing its line is legitimately redrawn.  Asks the
     * registry rather than the grid, since a square can be on screen more than once.
     */
    private static Set<JComponent> tilesOfTheChangedSquares()
    {
        Set<TileKey> changed = new LinkedHashSet<>(blocked);

        changed.addAll(covered);

        Set<JComponent> out = new LinkedHashSet<>();

        for (TileKey square : changed)
        {
            out.addAll(ui.getDiagramTileRegistry().labelsFor(square));
        }

        return out;
    }

    /**
     * The squares the train is DRAWN on while it is measured, worked out from the railway: the same source as
     * `CoveredMarks.tilesOfTheCoveredEdges`, endpoints kept because a train standing at a sensor is drawn there.
     */
    private static Set<TileKey> coveredSquares()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (Edge edge : layout.edgesCoveredByStandingTrains().keySet())
        {
            if (edge == null || edge.getStart() == null || edge.getEnd() == null) continue;

            TileKey from = session.getStationIndex().squareOf(edge.getStart().getName());
            TileKey to = session.getStationIndex().squareOf(edge.getEnd().getName());

            if (from != null) out.add(from);
            if (to != null) out.add(to);

            if (from == null || to == null) continue;

            for (GraphReducer.ReducedEdge reduced : session.getReducer().getEdges())
            {
                boolean sameWay = from.equals(reduced.getStart()) && to.equals(reduced.getEnd());
                boolean otherWay = to.equals(reduced.getStart()) && from.equals(reduced.getEnd());

                if (!sameWay && !otherWay) continue;

                for (GraphReducer.TileStep step : reduced.getPath())
                {
                    if (step.getTile() != null) out.add(step.getTile());
                }

                break;
            }
        }

        return out;
    }

    private static int replaced(List<LayoutLabel> before, List<LayoutLabel> after)
    {
        int found = 0;

        for (int at = 0; at < Math.min(before.size(), after.size()); at++)
        {
            if (before.get(at) != after.get(at)) found++;
        }

        return found;
    }

    private static List<LayoutLabel> tilesOf(Container container)
    {
        return Components.all(container, LayoutLabel.class, null);
    }

    // ---------------------------------------------------------------- the fixture

    private static void settle() throws Exception
    {
        Rendered.tilesSettled(ui, 60000);

        Components.drain(1);
    }
}
