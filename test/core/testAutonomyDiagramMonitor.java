package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import static support.AutoPages.*;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.DiagramMonitor;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.GraphReducer.ReducedEdge;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TileOverlay.State;
import org.traincontrol.automationui.TilePorts.Side;
import support.ProgramConstants;
import support.Reflect;

/**
 * Turning what the railway is doing into what each tile shows: a tile lit after its train has gone reads as a train
 * still there, and a monitor that computes on the firing thread holds up the trains.  No Swing, no hardware.
 *
 * @author Adam
 */
public class testAutonomyDiagramMonitor
{

    /**
     * A tile that qualifies twice shows the more urgent claim: reached beats active (the train has been there), active
     * beats locked (a claimed path says more than something being held clear).
     */
    @Test
    public void testTheMoreUrgentClaimWins()
    {
        assertEquals(merge(State.ACTIVE, State.REACHED).getState(), State.REACHED);
        assertEquals(merge(State.LOCKED, State.ACTIVE).getState(), State.ACTIVE);
        assertEquals(merge(State.IDLE, State.LOCKED).getState(), State.LOCKED);

        // and merging is not order dependent, or two tiles of the same edge could disagree
        assertEquals(merge(State.REACHED, State.ACTIVE).getState(),
                     merge(State.ACTIVE, State.REACHED).getState());
    }

    /** A train mark survives any merge: it says where the train is on the claim, not which track is claimed. */
    @Test
    public void testATrainMarkIsNotLostWhenClaimsMerge()
    {
        TileOverlay train = new TileOverlay(State.IDLE, true);
        TileOverlay claimed = new TileOverlay(State.ACTIVE, false);

        assertTrue(train.merge(claimed).hasTrain());
        assertTrue(claimed.merge(train).hasTrain());
        assertEquals(train.merge(claimed).getState(), State.ACTIVE);
    }

    /** An idle tile with no train paints nothing: the common case must cost nothing. */
    @Test
    public void testAnIdleTilePaintsNothing()
    {
        assertTrue(new TileOverlay(State.IDLE, false).isBlank());
        assertFalse(new TileOverlay(State.IDLE, true).isBlank());
        assertFalse(new TileOverlay(State.LOCKED, false).isBlank());
    }

    /**
     * A run of squares becomes a line along the track, one segment per square.  Entry and exit sides are read off the
     * neighbors, so the two ends stop mid-square: the train comes from nowhere before the start and goes nowhere past
     * the destination.
     */
    @Test
    public void testARunBecomesALineThroughEachSquare()
    {
        Map<TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        DiagramMonitor.lay(overlays,
            Arrays.asList(tile(0, 0), tile(1, 0), tile(2, 0)),
            Arrays.asList(State.REACHED, State.ACTIVE, State.ACTIVE));

        assertEquals(segment(overlays, tile(1, 0)).getFrom(), Side.W,
            "the middle of a run has to know where the line came from");

        assertEquals(segment(overlays, tile(1, 0)).getTo(), Side.E,
            "and where it goes, or there is no line and no arrow");

        assertNull(segment(overlays, tile(0, 0)).getFrom(),
            "a line running off the first square claims track ahead of the train");

        assertEquals(segment(overlays, tile(0, 0)).getTo(), Side.E);

        assertEquals(segment(overlays, tile(2, 0)).getFrom(), Side.W);

        assertNull(segment(overlays, tile(2, 0)).getTo(),
            "the destination is where the path stops");
    }

    /** The color changes where the train is, not where the edge is: green behind, red ahead, told apart at a glance. */
    @Test
    public void testTheLineIsColouredSquareBySquare()
    {
        Map<TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        DiagramMonitor.lay(overlays,
            Arrays.asList(tile(0, 0), tile(1, 0), tile(2, 0)),
            Arrays.asList(State.REACHED, State.REACHED, State.ACTIVE));

        assertEquals(segment(overlays, tile(1, 0)).getState(), State.REACHED,
            "track the train has covered");

        assertEquals(segment(overlays, tile(2, 0)).getState(), State.ACTIVE,
            "and track it has not - the same line, in two colours");
    }

    /**
     * The line follows the track round a corner, read off the neighbors so this never needs to know what a curve is.
     */
    @Test
    public void testTheLineTurnsWithTheTrack()
    {
        Map<TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        // west to east, then south
        DiagramMonitor.lay(overlays,
            Arrays.asList(tile(0, 0), tile(1, 0), tile(1, 1)),
            Arrays.asList(State.ACTIVE, State.ACTIVE, State.ACTIVE));

        assertEquals(segment(overlays, tile(1, 0)).getFrom(), Side.W);

        assertEquals(segment(overlays, tile(1, 0)).getTo(), Side.S,
            "the corner leaves by the side the next square is on, not by the one it came in on");
    }

    /**
     * A square the path crosses twice keeps both passes: keeping only the winning claim would stop the route
     * mid-switch.
     */
    @Test
    public void testASquareCrossedTwiceKeepsBothPasses()
    {
        Map<TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        DiagramMonitor.lay(overlays, Arrays.asList(tile(0, 0), tile(1, 0), tile(2, 0)),
            Arrays.asList(State.REACHED, State.REACHED, State.REACHED));

        // and again, the other way round, over the same switch
        DiagramMonitor.lay(overlays, Arrays.asList(tile(1, 1), tile(1, 0), tile(0, 0)),
            Arrays.asList(State.ACTIVE, State.ACTIVE, State.ACTIVE));

        assertEquals(overlays.get(tile(1, 0)).getSegments().size(), 2,
            "one of the two passes was drawn and the other lost");

        // identical passes are not two passes - two claims over the same track through the same sides
        DiagramMonitor.lay(overlays, Arrays.asList(tile(0, 0), tile(1, 0), tile(2, 0)),
            Arrays.asList(State.REACHED, State.REACHED, State.REACHED));

        assertEquals(overlays.get(tile(1, 0)).getSegments().size(), 2,
            "the same pass drawn twice is one line, not two");
    }

    /** Edges meeting at a Point do not name that square twice: a doubled square draws a blob where two edges join. */
    @Test
    public void testTheSquareWhereTwoEdgesMeetIsListedOnce()
    {
        java.util.List<TileKey> run = new java.util.ArrayList<>();
        java.util.List<State> states = new java.util.ArrayList<>();

        DiagramMonitor.append(run, states, tile(0, 0), State.ACTIVE);
        DiagramMonitor.append(run, states, tile(1, 0), State.ACTIVE);
        DiagramMonitor.append(run, states, tile(1, 0), State.ACTIVE);
        DiagramMonitor.append(run, states, tile(2, 0), State.ACTIVE);

        assertEquals(run.size(), 3, "the shared Point was counted once per edge that touches it");

        assertEquals(states.size(), run.size(), "a square with no state is a line with no colour");
    }

    /**
     * A jump between pages has no side to be drawn as (a link is a hole in one page out on another), so the line stops.
     */
    @Test
    public void testAJumpBetweenPagesHasNoSide()
    {
        assertNull(org.traincontrol.automationui.TileGraph.gridSideTowards(
            tile(0, 0), new TileKey("other", 1, 0)),
            "two pages were treated as one grid");

        assertNull(org.traincontrol.automationui.TileGraph.gridSideTowards(tile(0, 0), tile(1, 1)),
            "a diagonal is not a side");

        assertNull(org.traincontrol.automationui.TileGraph.gridSideTowards(tile(0, 0), tile(0, 0)),
            "a square is not beside itself");
    }

    /** A square carrying a line is not blank however it was reached; isBlank keeps the common case free. */
    @Test
    public void testASquareWithALinePaints()
    {
        Map<TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        DiagramMonitor.lay(overlays, Arrays.asList(tile(0, 0), tile(1, 0)),
            Arrays.asList(State.ACTIVE, State.ACTIVE));

        assertFalse(overlays.get(tile(0, 0)).isBlank());

        // The same square with a line but no STATE.  On an ACTIVE overlay alone the check could not fail: a state
        // that is not IDLE already paints, with or without segments.
        TileOverlay quiet = new TileOverlay(State.IDLE, false,
            Arrays.asList(new TileOverlay.Segment(Side.W, Side.E, State.IDLE)));

        assertFalse(quiet.isBlank(),
            "a square carrying a line reported itself blank, so paint() returned before drawing it - "
            + "while equals() counted the segments and forced the repaint anyway");
    }

    private static TileKey tile(int x, int y)
    {
        return new TileKey("main", x, y);
    }

    private static TileOverlay.Segment segment(Map<TileKey, TileOverlay> overlays, TileKey tile)
    {
        TileOverlay overlay = overlays.get(tile);

        assertNotNull(overlay, "nothing was drawn on " + tile);

        assertEquals(overlay.getSegments().size(), 1, "expected one pass through " + tile);

        return overlay.getSegments().get(0);
    }

    /**
     * Firing only sets a flag; nothing is published until something asks, so a slow repaint cannot hold up the railway.
     * Built with a real claimed path so there is a picture markDirty() must NOT have published.
     */
    @Test
    public void testFiringOnlyMarksDirtyAndPublishesNothing() throws Exception
    {
        WestToEast r = westToEast();

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = new DiagramMonitor(source(r.layout), r.edges, r.tiles,
            overlays -> published.add(overlays));

        for (int i = 0; i < 50; i++)
        {
            monitor.markDirty();
        }

        // MUTATION this catches: `public void markDirty() { dirty.set(true); refresh(); }` - computing
        // on the firing thread, which may be holding the layout's own monitor.
        assertTrue(published.isEmpty(), "firing must not publish, however many times it fires");

        // and a burst collapses into ONE recompute rather than fifty: the flag says something moved,
        // not how often, so the first call does the work and the second finds nothing to do
        assertTrue(monitor.refreshIfDirty(), "fifty firings should leave exactly one recompute owed");
        assertFalse(monitor.refreshIfDirty(), "and nothing owed after it");

        assertEquals(published.size(), 1,
            "the deferred recompute should have published the claimed path exactly once");
    }

    /**
     * Publishing is skipped when nothing changed: an identical picture every tick would make a still layout cost as
     * much as a moving one.
     */
    @Test
    public void testAnUnchangedPictureIsNotRepublished()
    {
        final int[] publishes = {0};

        DiagramMonitor monitor = new DiagramMonitor(source(null), new LinkedHashMap<String, ReducedEdge>(),
            new LinkedHashMap<String, TileKey>(), overlays -> publishes[0]++);

        monitor.refresh();
        monitor.refresh();
        monitor.refresh();

        assertEquals(publishes[0], 0,
            "an empty picture matches the empty starting state, so nothing is published");
    }

    /**
     * A rebuilt view has lost what it showed and the layout will not fire about that, so the picture can be asked for
     * again.
     */
    @Test
    public void testThePictureCanBeAskedForAgainAfterAViewIsRebuilt()
    {
        DiagramMonitor monitor = new DiagramMonitor(source(null), new LinkedHashMap<String, ReducedEdge>(),
            new LinkedHashMap<String, TileKey>(), null);

        assertNotNull(monitor.getPublished(), "there is always a picture, even if it is empty");
        assertTrue(monitor.getPublished().isEmpty());
    }

    /**
     * invalidate() forgets the last published picture, so the next refresh() republishes even an unchanged one, and so
     * does the timer's next tick when an earlier tick already took the dirty mark (OB-498).
     *
     * MUTATION: make invalidate() a no-op, or leave out its markDirty().  A wiped diagram would stay blank until the
     * next train moves.
     */
    @Test
    public void testInvalidateForcesTheNextRefreshToRepublish() throws Exception
    {
        WestToEast r = westToEast();

        final int[] publishes = { 0 };

        DiagramMonitor monitor = new DiagramMonitor(source(r.layout), r.edges, r.tiles, overlays -> publishes[0]++);

        monitor.refresh();

        assertEquals(publishes[0], 1, "precondition: the claimed path is published once");

        // The control: refresh() alone does not republish an unchanged picture, so the count is not just incrementing.
        monitor.refresh();

        assertEquals(publishes[0], 1, "precondition: an unchanged picture must not be republished");

        // The view was rebuilt behind the monitor's back and lost the picture the monitor still holds as published.
        monitor.invalidate();

        monitor.refresh();

        assertEquals(publishes[0], 2,
            "invalidate() should force the next refresh to republish, even though nothing about the "
            + "railway changed - to a freshly rebuilt view the same picture is news");

        // The timer's path: a tick finds the picture unchanged and takes the mark, then the screen is wiped
        monitor.markDirty();
        monitor.refreshIfDirty();
        monitor.invalidate();

        assertTrue(monitor.refreshIfDirty(), "the tick after an invalidate did nothing: a tick before it had taken the"
            + " dirty mark, so the wiped diagram stays blank until a train moves");
        assertEquals(publishes[0], 3, "the tick after an invalidate did not republish the picture");
    }

    /**
     * A refresh that throws is owed again, so the next tick retries it: a railway at rest fires nothing more, and its
     * last picture would stay on screen.
     *
     * MUTATION: in `DiagramMonitor.refreshIfDirty`, leave out the `markDirty()` in the catch, and this fails.
     */
    @Test
    public void testARefreshThatThrowsIsRetriedOnTheNextTick()
    {
        final int[] asked = {0};

        DiagramMonitor monitor = new DiagramMonitor(() ->
        {
            if (asked[0]++ == 0) throw new IllegalStateException("the layout is being replaced");

            return null;
        }, new LinkedHashMap<String, ReducedEdge>(), new LinkedHashMap<String, TileKey>(), null);

        monitor.markDirty();

        assertThrows(IllegalStateException.class, monitor::refreshIfDirty);

        assertTrue(monitor.refreshIfDirty(), "a refresh that threw was not tried again on the next tick");
        assertEquals(asked[0], 2, "the retry did not ask the railway again");
    }

    // The monitor actually running: a train on real track, and a picture published about it

    /**
     * A train on a claimed path is published as a lit line of squares that moves as the train does: (1) path claimed:
     * five squares ACTIVE, train mark on its square; (2) first Point reached: that square REACHED; (3) far Point
     * reached: the whole line REACHED, mark at the far end (the mark follows the LAST milestone, not
     * `getLocomotiveLocation`).
     *
     * MUTATION: delete the publish in `DiagramMonitor.refresh`; ignore milestones in `compute` (`boolean reached =
     * false`).
     */
    @Test
    public void testATrainOnAClaimedPathIsPublishedAndFollowedAsItMoves() throws Exception
    {
        WestToEast r = westToEast();

        assertEquals(r.west.getPath().size(), 3,
            "the three plain squares should be inside the edge - they are what the line is drawn "
            + "along, and an edge with no path lights only its endpoints");

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(r.layout, r.edges, r.tiles, published);

        // 1. the path is claimed and the train has reached nothing yet
        monitor.refresh();

        assertEquals(published.size(), 1,
            "the monitor published nothing about a train standing on a claimed path.  Nothing on the "
            + "diagram moves until it does");

        Map<TileKey, TileOverlay> claimed = published.get(published.size() - 1);

        assertEquals(claimed.keySet(),
            new LinkedHashSet<>(Arrays.asList(key("main", 1, 1), key("main", 2, 1),
                key("main", 3, 1), key("main", 4, 1), key("main", 5, 1))),
            "the whole run, endpoints included, should be lit - not the endpoints alone and not the "
            + "track in between alone");

        for (TileKey tile : claimed.keySet())
        {
            assertEquals(claimed.get(tile).getState(), State.ACTIVE,
                tile + " should be claimed-but-not-reached until the train gets there");
        }

        assertTrue(claimed.get(key("main", 1, 1)).hasTrain(),
            "the square the train is standing on carries no train mark");

        assertFalse(claimed.get(key("main", 5, 1)).hasTrain(),
            "a train mark appeared on a square the train has not got to");

        // 2. the same picture again publishes nothing - every publish repaints
        monitor.refresh();

        assertEquals(published.size(), 1,
            "an identical picture was published twice, so a still layout repaints as often as a "
            + "moving one");

        // 3. the train reaches the near Point
        r.layout.milestones.add(r.west88);

        monitor.refresh();

        assertEquals(published.size(), 2, "the train moved and the diagram was not told");

        Map<TileKey, TileOverlay> partway = published.get(published.size() - 1);

        assertEquals(partway.get(key("main", 1, 1)).getState(), State.REACHED,
            "the square the train has passed should show as reached");

        assertEquals(partway.get(key("main", 3, 1)).getState(), State.ACTIVE,
            "the track ahead of the train is claimed, not reached");

        // 4. and the far Point.  The mark follows the LAST milestone: getLocomotiveLocation answers an arbitrary one of
        // the several Points a running train reserves and would leave the mark behind
        r.layout.milestones.add(r.east88);

        monitor.refresh();

        assertEquals(published.size(), 3, "the train reached its destination and nothing was drawn");

        Map<TileKey, TileOverlay> arrived = published.get(published.size() - 1);

        assertEquals(arrived.get(key("main", 5, 1)).getState(), State.REACHED,
            "the far end of a completed run should show as reached");

        assertTrue(arrived.get(key("main", 5, 1)).hasTrain(),
            "the train mark did not follow the train to the end of its run");

        assertFalse(arrived.get(key("main", 1, 1)).hasTrain(),
            "the train mark was left behind on the square the train started from");
    }

    /**
     * Track held clear for somebody else's path gets a different wash from the path.
     *
     * MUTATION: delete the publish in `refresh`; or return from `compute` before the lock-wash loop at its end.
     */
    @Test
    public void testTrackHeldClearForARunIsWashedRatherThanClaimed() throws Exception
    {
        LayoutDiagram page = page("main", 8, 6);
        feedback(page, 1, 1, 22);
        straight(page, 2, 1);
        straight(page, 3, 1);
        feedback(page, 4, 1, 24);

        // A second line, not touching the first
        feedback(page, 1, 3, 26);
        straight(page, 2, 3);
        straight(page, 3, 3);
        feedback(page, 4, 3, 28);

        GraphReducer reducer = reduce(graph(page));

        ReducedEdge taken = edgeBetween(reducer, key("main", 1, 1), key("main", 4, 1));
        ReducedEdge held = edgeBetween(reducer, key("main", 1, 3), key("main", 4, 3));

        assertNotNull(taken, "the claimed line did not reduce to an edge");
        assertNotNull(held, "the held line did not reduce to an edge, so there is nothing to wash");

        Point a = new Point("A", false, null);
        Point b = new Point("B", false, null);
        Point c = new Point("C", false, null);
        Point d = new Point("D", false, null);

        Edge claimed = new Edge(a, b);
        Edge conflicting = new Edge(c, d);

        claimed.addLockEdge(conflicting);

        Map<String, ReducedEdge> edges = new LinkedHashMap<>();
        edges.put(claimed.getName(), taken);
        edges.put(conflicting.getName(), held);

        Map<String, TileKey> tiles = new LinkedHashMap<>();
        tiles.put("A", key("main", 1, 1));
        tiles.put("B", key("main", 4, 1));
        tiles.put("C", key("main", 1, 3));
        tiles.put("D", key("main", 4, 3));

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        StubLayout layout = new StubLayout();

        layout.active.put(locomotive(), Arrays.asList(claimed));
        layout.standingAt = a;

        DiagramMonitor monitor = monitorOf(layout, edges, tiles, published);

        monitor.refresh();

        assertEquals(published.size(), 1, "nothing was published for a train with a locked path");

        Map<TileKey, TileOverlay> picture = published.get(0);

        for (TileKey tile : Arrays.asList(key("main", 1, 1), key("main", 2, 1), key("main", 3, 1),
            key("main", 4, 1)))
        {
            assertEquals(picture.get(tile).getState(), State.ACTIVE,
                tile + " is on the train's own path and should be claimed, not merely held clear");
        }

        for (TileKey tile : Arrays.asList(key("main", 1, 3), key("main", 2, 3), key("main", 3, 3),
            key("main", 4, 3)))
        {
            assertNotNull(picture.get(tile), tile + " is being held clear for a running train and "
                + "nothing was drawn on it, so the operator cannot see why it is unavailable");

            assertEquals(picture.get(tile).getState(), State.LOCKED,
                tile + " is held clear for somebody else's path, which is a different thing from "
                + "being on it");
        }
    }

    /**
     * A run is drawn in `DiagramColours` (FR-106): blue path ahead, dark gray driven, orange tail, white arrowheads.
     *
     * MUTATION: draw the path ahead in its old red, driven track in its old green, or the arrowheads black.
     */
    @Test
    public void testTheRunIsDrawnInTheDiagramsColours()
    {
        assertEquals(org.traincontrol.automationui.DiagramColours.PATH_AHEAD,
            org.traincontrol.automationui.DiagramColours.STATION, "the path ahead is not the stations' blue (FR-106)");

        int size = 60;

        for (State state : new State[] {State.ACTIVE, State.REACHED})
        {
            TileOverlay overlay = new TileOverlay(state, false,
                Arrays.asList(new TileOverlay.Segment(Side.W, Side.E, state)));

            java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

            java.awt.Graphics2D g = image.createGraphics();

            overlay.paint(g, size, size, null);

            g.dispose();

            java.awt.Color expected = state == State.ACTIVE ? org.traincontrol.automationui.DiagramColours.PATH_AHEAD
                : org.traincontrol.automationui.DiagramColours.PATH_DRIVEN;

            // on the line near the tile's west edge, clear of the arrowhead
            java.awt.Color drawn = new java.awt.Color(image.getRGB(4, size / 2), true);

            assertTrue(drawn.getAlpha() > 200 && Math.abs(drawn.getRed() - expected.getRed()) < 12
                && Math.abs(drawn.getGreen() - expected.getGreen()) < 12
                && Math.abs(drawn.getBlue() - expected.getBlue()) < 12, state + " is drawn in " + drawn + ", not "
                + expected + " (FR-106)");

            int white = support.Pixels.count(image, argb ->
            {
                java.awt.Color p = new java.awt.Color(argb, true);

                return p.getAlpha() > 200 && p.getRed() > 230 && p.getGreen() > 230 && p.getBlue() > 230;
            });

            assertTrue(white > 0, "the arrowhead on a " + state + " run is not white, so it does not read on its line"
                + " (FR-106)");

            int edged = support.Pixels.count(image, argb ->
            {
                java.awt.Color p = new java.awt.Color(argb, true);

                return p.getAlpha() > 200 && p.getRed() < 70 && p.getGreen() < 70 && p.getBlue() < 70;
            });

            assertTrue(edged > 0, "the white arrowhead on a " + state + " run has no dark edge, so on a sensor's white"
                + " contact it disappears (RSA25-C4)");
        }
    }

    /**
     * The railway answers the edges a run's tail has released early under non-atomic routes (FR-106), as a copy.
     *
     * MUTATION: answer nothing, or the railway's own set.
     */
    @Test
    public void testTheRailwaySaysWhatARunHasGivenBack() throws Exception
    {
        org.traincontrol.automation.Layout railway = new org.traincontrol.automation.Layout(null);

        org.traincontrol.base.Locomotive train = locomotive();

        Edge behind = new Edge(new Point("Behind", false, null), new Point("Here", false, null));

        assertTrue(railway.releasedBehind(train).isEmpty(), "precondition: a train with no run has given something back");

        java.lang.reflect.Field released = Reflect.field(org.traincontrol.automation.Layout.class, "releasedEarly");

        @SuppressWarnings("unchecked")
        Map<org.traincontrol.base.Locomotive, java.util.Set<Edge>> early =
            (Map<org.traincontrol.base.Locomotive, java.util.Set<Edge>>) released.get(railway);

        java.util.Set<Edge> given = java.util.concurrent.ConcurrentHashMap.newKeySet();

        given.add(behind);

        early.put(train, given);

        java.util.Set<Edge> asked = railway.releasedBehind(train);

        assertEquals(asked, given, "the railway does not say what the run has given back behind the train (FR-106)");

        asked.clear();

        assertEquals(given.size(), 1, "the answer is the railway's own set, which the diagram could then empty");
    }

    /**
     * Driven track is drawn only while the run holds it (FR-106): under non-atomic routes the track behind a train is
     * given back as its tail clears it; under atomic routes nothing is given back until the run ends.
     *
     * MUTATION: draw every driven edge, given back or not.
     */
    @Test
    public void testDrivenTrackIsDrawnOnlyWhileItIsHeld() throws Exception
    {
        LayoutDiagram page = page("main", 8, 5);
        feedback(page, 1, 1, 22);
        straight(page, 2, 1);
        feedback(page, 3, 1, 23);
        straight(page, 4, 1);
        feedback(page, 5, 1, 24);

        // AND A TRACK BESIDE IT THAT THE FIRST EDGE HOLDS CLEAR
        feedback(page, 1, 3, 25);
        straight(page, 2, 3);
        feedback(page, 3, 3, 26);

        GraphReducer reducer = reduce(graph(page));

        ReducedEdge first = edgeBetween(reducer, key("main", 1, 1), key("main", 3, 1));
        ReducedEdge second = edgeBetween(reducer, key("main", 3, 1), key("main", 5, 1));
        ReducedEdge beside = edgeBetween(reducer, key("main", 1, 3), key("main", 3, 3));

        assertNotNull(first, "precondition: no edge from the first sensor to the second");
        assertNotNull(second, "precondition: no edge from the second sensor to the third");
        assertNotNull(beside, "precondition: no edge along the track beside it");

        Map<String, ReducedEdge> edges = new LinkedHashMap<>();
        Map<String, TileKey> tiles = new LinkedHashMap<>();

        Point a = new Point("A", false, null);
        Point b = new Point("B", false, null);
        Point c = new Point("C", false, null);

        Edge ab = new Edge(a, b);
        Edge bc = new Edge(b, c);

        Edge xy = new Edge(new Point("X", false, null), new Point("Y", false, null));

        ab.addLockEdge(xy);

        edges.put(ab.getName(), first);
        edges.put(bc.getName(), second);
        edges.put(xy.getName(), beside);
        tiles.put("A", key("main", 1, 1));
        tiles.put("B", key("main", 3, 1));
        tiles.put("C", key("main", 5, 1));

        StubLayout layout = new StubLayout();

        // THE TRAIN AT B, half way: A to B driven, B to C ahead
        layout.active.put(locomotive(), Arrays.asList(ab, bc));
        layout.milestones.add(a);
        layout.milestones.add(b);
        layout.standingAt = b;

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(layout, edges, tiles, published);

        // ATOMIC: nothing given back
        monitor.refresh();

        Map<TileKey, TileOverlay> held = published.get(published.size() - 1);

        assertTrue(held.containsKey(key("main", 2, 1)) && held.get(key("main", 2, 1)).getState() == State.REACHED,
            "precondition: the driven edge is not drawn as driven while the run holds it: " + held.get(key("main", 2, 1)));

        assertTrue(held.containsKey(key("main", 2, 3)) && held.get(key("main", 2, 3)).getState() == State.LOCKED,
            "precondition: the track the driven edge holds clear is not washed as held: " + held.get(key("main", 2, 3)));

        // NON-ATOMIC: A to B given back as the tail cleared it
        layout.released.add(ab);

        monitor.refresh();

        Map<TileKey, TileOverlay> givenBack = published.get(published.size() - 1);

        TileOverlay behind = givenBack.get(key("main", 2, 1));

        assertTrue(behind == null || behind.isBlank(), "track a non-atomic run has given back behind the train is still"
            + " drawn as driven (FR-106): " + behind);

        TileOverlay clear = givenBack.get(key("main", 2, 3));

        assertTrue(clear == null || clear.isBlank(), "the track a given-back edge held clear is still washed as held, though"
            + " the railway released it with the edge (RSA25-C2): " + clear);

        assertEquals(givenBack.get(key("main", 4, 1)).getState(), State.ACTIVE, "the track ahead of the train is not drawn"
            + " as ahead once the track behind is given back");

        assertTrue(givenBack.get(key("main", 3, 1)).hasTrain(), "the train is not drawn where it stands once the track"
            + " behind it is given back");
    }

    /** A train standing at West on a claimed run of five squares to East along row 1, its indexes built by hand. */
    private static final class WestToEast
    {
        ReducedEdge west;
        final Map<String, ReducedEdge> edges = new LinkedHashMap<>();
        final Map<String, TileKey> tiles = new LinkedHashMap<>();
        Point west88;
        Point east88;
        final StubLayout layout = new StubLayout();
    }

    private WestToEast westToEast() throws Exception
    {
        LayoutDiagram page = page("main", 8, 5);
        feedback(page, 1, 1, 22);
        straight(page, 2, 1);
        straight(page, 3, 1);
        straight(page, 4, 1);
        feedback(page, 5, 1, 24);

        WestToEast r = new WestToEast();

        r.west = edgeBetween(reduce(graph(page)), key("main", 1, 1), key("main", 5, 1));

        assertNotNull(r.west, "the fixture did not reduce to an edge, so there is nothing to light");

        r.west88 = new Point("West", false, null);
        r.east88 = new Point("East", false, null);

        Edge run = new Edge(r.west88, r.east88);

        r.edges.put(run.getName(), r.west);
        r.tiles.put("West", key("main", 1, 1));
        r.tiles.put("East", key("main", 5, 1));
        r.layout.active.put(locomotive(), Arrays.asList(run));
        r.layout.standingAt = r.west88;

        return r;
    }

    /**
     * A running Layout stubbed to the three questions `compute` asks it: `getActiveLocomotives`,
     * `getReachedMilestones` and `getLocomotiveLocation`.  A real one needs a train physically moving over sensors.
     */
    private static final class StubLayout extends org.traincontrol.automation.Layout
    {
        final Map<org.traincontrol.base.Locomotive, List<Edge>> active = new LinkedHashMap<>();

        final List<Point> milestones = new ArrayList<>();

        Point standingAt;

        final List<Point> points = new ArrayList<>();

        final java.util.Set<org.traincontrol.base.Locomotive> claiming = new java.util.HashSet<>();

        StubLayout()
        {
            super(null);
        }

        @Override
        public boolean holdsAPath(org.traincontrol.base.Locomotive loc)
        {
            return claiming.contains(loc);
        }

        @Override
        public java.util.Collection<Point> getPoints()
        {
            return points;
        }

        @Override
        public Map<org.traincontrol.base.Locomotive, List<Edge>> getActiveLocomotives()
        {
            return active;
        }

        @Override
        public List<Point> getReachedMilestones(org.traincontrol.base.Locomotive loc)
        {
            return milestones;
        }

        @Override
        public Point getLocomotiveLocation(org.traincontrol.base.Locomotive loc)
        {
            return standingAt;
        }

        final java.util.Set<Edge> released = new java.util.HashSet<>();

        @Override
        public java.util.Set<Edge> releasedBehind(org.traincontrol.base.Locomotive loc)
        {
            return released;
        }
    }

    /** A monitor of the layout that keeps a copy of each picture it publishes in the list. */
    private static DiagramMonitor monitorOf(StubLayout layout, Map<String, ReducedEdge> edges,
        Map<String, TileKey> tiles, List<Map<TileKey, TileOverlay>> published)
    {
        return new DiagramMonitor(source(layout), edges, tiles, overlays -> published.add(new LinkedHashMap<>(overlays)));
    }

    private static DiagramMonitor.LayoutSource source(final org.traincontrol.automation.Layout layout)
    {
        return new DiagramMonitor.LayoutSource()
        {
            @Override
            public org.traincontrol.automation.Layout get()
            {
                return layout;
            }
        };
    }

    /** A locomotive with no control station: the monitor only uses it as a map key and hands it back to the layout. */
    private static org.traincontrol.base.Locomotive locomotive()
    {
        return new org.traincontrol.marklin.MarklinLocomotive(null, 3,
            org.traincontrol.marklin.MarklinLocomotive.decoderType.MFX, "BR 89");
    }

    // track, built the way testAutonomyDiagramReducer builds it

    private GraphReducer reduce(TileGraph graph)
    {
        GraphReducer reducer = new GraphReducer(graph, null);
        reducer.reduce();
        return reducer;
    }

    private ReducedEdge edgeBetween(GraphReducer reducer, TileKey start, TileKey end)
    {
        for (ReducedEdge edge : reducer.getEdges())
        {
            if (edge.getStart().equals(start) && edge.getEnd().equals(end)) return edge;
        }

        return null;
    }

    private TileOverlay merge(State a, State b)
    {
        return new TileOverlay(a, false).merge(new TileOverlay(b, false));
    }
    /**
     * The line at the END of a run stops on the rail, not mid-square (OB-026): painted on a tile entering at the TOP
     * and leaving at the EAST, whose rail midpoint is (45,15), well clear of the center.
     */
    @Test
    public void testTheStubAtTheEndOfARunStopsOnTheRail()
    {
        int size = 60;

        TileOverlay overlay = new TileOverlay(State.ACTIVE, false,
            Arrays.asList(new TileOverlay.Segment(Side.N, null, State.ACTIVE)));

        // The rail's own midpoint, which is what the label knows and the overlay did not.
        java.awt.image.BufferedImage image = paintedOnTheRail(overlay, size);

        assertTrue(painted(image, 45, 15), "nothing was drawn where the rail actually runs");

        // The stroke is a seventh of the tile with a round cap, so it reaches a few pixels past where
        // the line ends.  Anything as far down as the tile center is the old straight-down stub.
        int lowest = -1;

        for (int y = 0; y < size; y++)
        {
            for (int x = 0; x < size; x++)
            {
                if (painted(image, x, y)) lowest = y;
            }
        }

        assertTrue(lowest < 26,
            "the line runs down to y=" + lowest + ", past the rail and towards the tile centre at "
            + "(30,30) - which is the straight chord across a curve that OB-026 reported");
    }

    /**
     * The locomotive icon on a curve and a double curve runs along the train's own road, front towards its heading,
     * roof never down, a straight's size, not cut off at its tile (MT-642).  Painted through
     * `LayoutLabel.paintTrainOverCaptions` on a canvas three tiles wide, every movement, sizes 30 and 60.
     *
     * MUTATION: draw the icon square to the tile on a curve, clip it, mirror it, or point an arriving train backwards.
     */
    @Test
    public void testTheIconRunsAlongEveryCurveAndDoubleCurveOnItsOwnRoad() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            iconsOnEveryRoad(size);
        }
    }

    /** The claim above, on one tile size. */
    private static void iconsOnEveryRoad(final int size) throws Exception
    {

        java.awt.image.BufferedImage icon = javax.imageio.ImageIO.read(
            TileOverlay.class.getResource("/org/traincontrol/gui/resources/running_train.png"));

        assertNotNull(icon, "precondition: the locomotive icon cannot be read");

        Side[] round = {Side.N, Side.E, Side.S, Side.W};

        List<String> wrong = new ArrayList<>();

        int cases = 0;

        for (int turn = 0; turn < 4; turn++)
        {
            Side a = round[turn];
            Side b = round[(turn + 1) % 4];

            // THE CURVE: one road, a to b
            List<Side[]> curve = new ArrayList<>();
            curve.add(new Side[] {a, b});

            // THE DOUBLE CURVE: that road and the one at the opposite corner, the station on the first
            Side c = round[(turn + 2) % 4];
            Side d = round[(turn + 3) % 4];

            List<Side[]> doubleCurve = new ArrayList<>();
            doubleCurve.add(new Side[] {a, b});
            doubleCurve.add(new Side[] {c, d});

            for (List<Side[]> roads : Arrays.asList(curve, doubleCurve))
            {
                for (Side[] road : roads)
                {
                    for (int way = 0; way < 2; way++)
                    {
                        Side from = road[way];
                        Side heading = road[1 - way];

                        String name = (roads.size() == 1 ? "curve " : "double curve ") + roads.get(0)[0]
                            + "-" + roads.get(0)[1] + (roads.size() == 1 ? "" : " / " + roads.get(1)[0] + "-"
                            + roads.get(1)[1]) + ", on " + road[0] + "-" + road[1] + " heading " + heading;

                        for (Map.Entry<String, TileOverlay> train : everyMovement(from, heading).entrySet())
                        {
                            for (String arrows : ARROWS)
                            {
                                cases++;

                                String why = compareTheIcon(size, icon, roads, train.getValue(), road, heading, arrows);

                                if (why != null) wrong.add(name + ", " + train.getKey() + ", " + arrows + ": " + why);
                            }
                        }
                    }
                }
            }
        }

        // AND A STRAIGHT, as before: centered on the tile, square to it
        for (Side[] road : new Side[][] {{Side.W, Side.E}, {Side.N, Side.S}})
        {
            for (int way = 0; way < 2; way++)
            {
                Side from = road[way];
                Side heading = road[1 - way];

                for (Map.Entry<String, TileOverlay> train : everyMovement(from, heading).entrySet())
                {
                    for (String arrows : ARROWS)
                    {
                        cases++;

                        String why = compareTheIcon(size, icon, java.util.Collections.singletonList(road),
                            train.getValue(), road, heading, arrows);

                        if (why != null)
                        {
                            wrong.add("straight " + road[0] + "-" + road[1] + " heading " + heading + ", "
                                + train.getKey() + ", " + arrows + ": " + why);
                        }
                    }
                }
            }
        }

        // 4 orientations x (curve: 1 road + double curve: 2 roads) x 2 ways x 4 movements, and 2 straights x 2 x 4 - each
        // with the restriction arrows on, off, and off on a station
        assertEquals(cases, (4 * 3 * 2 * 4 + 2 * 2 * 4) * ARROWS.length, "precondition: not every case was drawn");

        assertTrue(wrong.isEmpty(), "the locomotive icon is not where and how it should be on a " + size + "-pixel tile"
            + " (MT-642):\n  " + String.join("\n  ", wrong));
    }

    /**
     * What the square's annotation says: with the restriction arrows shown, every road and the station's badge; with
     * them off, nothing on a sensor that is no station and a station's badge on its first road alone.
     */
    private static final String[] ARROWS = {"arrows on", "arrows off", "arrows off, a station"};

    /** A sensor square of the shape these roads make, in the orientation that gives exactly these roads. */
    private static org.traincontrol.base.LayoutDiagramComponent squareOf(List<Side[]> roads) throws Exception
    {
        java.util.Set<java.util.Set<Side>> wanted = new java.util.HashSet<>();

        for (Side[] road : roads) wanted.add(java.util.EnumSet.of(road[0], road[1]));

        boolean curve = Math.abs(roads.get(0)[0].ordinal() - roads.get(0)[1].ordinal()) != 2;

        componentType type = roads.size() == 2 ? componentType.FEEDBACK_DOUBLE_CURVE
            : curve ? componentType.FEEDBACK_CURVE : componentType.FEEDBACK;

        for (int orientation = 0; orientation < 4; orientation++)
        {
            java.util.Set<java.util.Set<Side>> made = new java.util.HashSet<>();

            for (org.traincontrol.automationui.TilePorts.Route route
                : org.traincontrol.automationui.TilePorts.ports(type, orientation, 0))
            {
                made.add(java.util.EnumSet.of(route.getA(), route.getB()));
            }

            if (!made.equals(wanted)) continue;

            LayoutDiagram page = new LayoutDiagram("arrows", 3, 3, null, null);

            page.addComponent(type, 1, 1, orientation, 0, 64, 64,
                org.traincontrol.base.Accessory.accessoryDecoderType.MM2, null);

            return page.getComponent(1, 1);
        }

        throw new IllegalStateException("no orientation of " + type + " has the roads " + wanted);
    }

    /** Every movement over a square, one side towards the other: parked, running through, arriving, departing. */
    private static Map<String, TileOverlay> everyMovement(Side from, Side heading)
    {
        Map<String, TileOverlay> trains = new LinkedHashMap<>();

        trains.put("parked", TileOverlay.parked(heading));

        trains.put("running through", new TileOverlay(State.ACTIVE, true, true,
            Arrays.asList(new TileOverlay.Segment(from, heading, State.ACTIVE))));

        trains.put("arriving", new TileOverlay(State.ACTIVE, true, true,
            Arrays.asList(new TileOverlay.Segment(from, null, State.ACTIVE))));

        trains.put("departing", new TileOverlay(State.ACTIVE, true, true,
            Arrays.asList(new TileOverlay.Segment(null, heading, State.ACTIVE))));

        return trains;
    }

    /**
     * Paints one train through the tile and compares it with the icon drawn from first principles.
     *
     * @return why they differ, or null where they agree
     */
    private static String compareTheIcon(int size, java.awt.image.BufferedImage icon, List<Side[]> roads,
        TileOverlay train, Side[] road, Side heading, String arrows) throws Exception
    {
        List<TileAnnotation.Mark> marks = new ArrayList<>();

        for (Side[] each : roads) marks.add(new TileAnnotation.Mark(each[0], each[1], null));

        // the station, and so the badge, on the first road
        TileAnnotation.Badge badge =
            new TileAnnotation.Badge(true, false, false, false, true, roads.get(0)[0], roads.get(0)[1]);

        TileAnnotation annotation = "arrows on".equals(arrows) ? new TileAnnotation(marks, 0, false, badge, false)
            : "arrows off".equals(arrows) ? null
            : new TileAnnotation(new ArrayList<TileAnnotation.Mark>(), 0, false, badge, false);

        org.traincontrol.gui.layout.LayoutLabel tile = new org.traincontrol.gui.layout.LayoutLabel(null, null, size, null, false);

        // WITH THE ARROWS OFF, A SQUARE OF ITS OWN: the road from its ports, as the diagram's tiles have.  Set after the
        // build, which would otherwise decode its picture through the window this test does not open
        if (!"arrows on".equals(arrows))
        {
            Reflect.set(org.traincontrol.gui.layout.LayoutLabel.class, tile, "component", squareOf(roads));
        }

        tile.setBounds(size, size, size, size);
        tile.setAutonomyAnnotation(annotation);
        tile.setAutonomyOverlay(train);

        java.awt.image.BufferedImage drawn =
            new java.awt.image.BufferedImage(3 * size, 3 * size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = drawn.createGraphics();

        tile.paintTrainOverCaptions(g);

        g.dispose();

        // THE EXPECTED ICON, from first principles
        int[] ma = TileAnnotation.midpoint(road[0], size, size);
        int[] mb = TileAnnotation.midpoint(road[1], size, size);
        int[] to = TileAnnotation.midpoint(heading, size, size);

        int cx = (ma[0] + mb[0]) / 2;
        int cy = (ma[1] + mb[1]) / 2;

        // the direction exactly, the middle unrounded: on a 30-pixel tile the drawn middle is (22,22), the line's (22.5,22.5)
        double fx = to[0] - (ma[0] + mb[0]) / 2.0;
        double fy = to[1] - (ma[1] + mb[1]) / 2.0;
        double length = Math.hypot(fx, fy);

        fx /= length;
        fy /= length;

        // the roof: the perpendicular pointing up the screen; on a straight running up or down the page, the quarter
        // turn the diagram has always used - its roof to the west going north, to the east going south
        double ux, uy;

        if (Math.abs(fx) < 1e-9)
        {
            ux = fy < 0 ? -1 : 1;
            uy = 0;
        }
        else
        {
            ux = fy;
            uy = -fx;

            if (uy > 0 || (uy == 0 && ux > 0))
            {
                ux = -ux;
                uy = -uy;
            }
        }

        // ON A STRAIGHT HEADING WEST, mirrored: the roof stays up
        if (Math.abs(fy) < 1e-9 && fx < 0)
        {
            ux = 0;
            uy = -1;
        }

        int side = iconSideOn(size);

        java.awt.image.BufferedImage expected =
            new java.awt.image.BufferedImage(3 * size, 3 * size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D e = expected.createGraphics();

        e.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        e.translate(size + cx, size + cy);
        e.transform(new java.awt.geom.AffineTransform(fx, fy, -ux, -uy, 0, 0));
        e.drawImage(icon, -side / 2, -side / 2, side, side, null);
        e.dispose();

        int both = 0, either = 0, outside = 0, expectedOutside = 0;

        for (int y = 0; y < 3 * size; y++)
        {
            for (int x = 0; x < 3 * size; x++)
            {
                // THE ICON'S BODY, not its white rim or the halo round it: the halo draws white past the icon by
                // design, and the body is where the placement is
                boolean p = body(drawn.getRGB(x, y));
                boolean q = body(expected.getRGB(x, y));

                if (p && q) both++;
                if (p || q) either++;

                boolean beyond = x < size || y < size || x >= 2 * size || y >= 2 * size;

                if (p && beyond) outside++;
                if (q && beyond) expectedOutside++;
            }
        }

        if (either == 0) return "nothing was drawn";

        double overlap = both / (double) either;

        // THE SAME DRAWING, but for the smoothing at its edges: one turned four degrees off the rail - the rounded middle of
        // a curve on a 30-pixel tile - is a different one, and a looser bar let it through
        if (overlap >= 0.98) return null;

        return String.format("%.0f%% the same as expected (centred on (%d,%d), front towards %s, %d px); %d pixels drawn"
            + " past the tile where %d belong", overlap * 100, cx, cy, heading, side, outside, expectedOutside);
    }

    /** Whether a pixel is the icon's dark body: painted, and darker than half way. */
    private static boolean body(int argb)
    {
        return (argb >>> 24) >= 128 && (((argb >> 16) & 0xFF) + ((argb >> 8) & 0xFF) + (argb & 0xFF)) / 3 < 128;
    }

    /**
     * A train coming to or leaving a curve repaints the tiles around it (MT-642): its icon reaches onto neighbors.
     *
     * MUTATION: repaint only the tile itself.
     */
    @Test
    public void testATrainLeavingACurveRepaintsWhereItsIconReached()
    {
        final int size = 60;

        javax.swing.JPanel grid = new javax.swing.JPanel(null);

        grid.setSize(3 * size, 3 * size);

        org.traincontrol.gui.layout.LayoutLabel tile = new org.traincontrol.gui.layout.LayoutLabel(null, null, size, null, false);

        tile.setBounds(size, size, size, size);
        tile.setAutonomyAnnotation(new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(Side.N, Side.E, null)), 0,
            false, new TileAnnotation.Badge(true, false, false, false, true, Side.N, Side.E), false));

        grid.add(tile);

        final List<java.awt.Rectangle> dirty = new ArrayList<>();

        javax.swing.RepaintManager was = javax.swing.RepaintManager.currentManager(grid);

        javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager()
        {
            @Override
            public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h)
            {
                dirty.add(javax.swing.SwingUtilities.convertRectangle(c, new java.awt.Rectangle(x, y, w, h), grid));

                super.addDirtyRegion(c, x, y, w, h);
            }
        });

        try
        {
            for (TileOverlay comesOrGoes : new TileOverlay[] {TileOverlay.parked(Side.E), null})
            {
                dirty.clear();

                tile.setAutonomyOverlay(comesOrGoes);

                // the tile and the half of each neighbor an icon on a curve can reach
                boolean covered = reachIsDirty(dirty, size);

                assertTrue(covered, "a train " + (comesOrGoes == null ? "leaving" : "coming to") + " a curve repainted"
                    + " only " + dirty + ", not the neighbours its icon reaches onto (MT-642)");
            }

            // AND THE ANNOTATION CHANGED UNDER A TRAIN STANDING THERE: the restriction arrows turned off, then on
            tile.setAutonomyOverlay(TileOverlay.parked(Side.E));

            for (TileAnnotation changed : new TileAnnotation[] {null, new TileAnnotation(Arrays.asList(
                new TileAnnotation.Mark(Side.N, Side.E, null)), 0, false, null, false)})
            {
                dirty.clear();

                tile.setAutonomyAnnotation(changed);

                boolean covered = reachIsDirty(dirty, size);

                assertTrue(covered, "the annotation of a curve with a train on it changed and repainted only " + dirty
                    + ", not the neighbours the train's icon reaches onto (RSA23-C1)");
            }
        }
        finally
        {
            javax.swing.RepaintManager.setCurrentManager(was);
        }
    }

    /**
     * The overlay painted on a transparent square with the rail's midpoint at 45,15, both passes (OB-159).
     */
    private static java.awt.image.BufferedImage paintedOnTheRail(TileOverlay overlay, int size)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        overlay.paint(g, size, size, new int[] {45, 15});
        overlay.paintTrain(g, size, size, new int[] {45, 15});

        g.dispose();

        return image;
    }

    /** Whether one dirty region holds the tile and the half of each neighbor an icon on a curve can reach. */
    private static boolean reachIsDirty(List<java.awt.Rectangle> dirty, int size)
    {
        java.awt.Rectangle reach = new java.awt.Rectangle(size / 2, size / 2, 2 * size, 2 * size);

        boolean covered = false;

        for (java.awt.Rectangle r : dirty) covered |= r.contains(reach);

        return covered;
    }

    /** Whether the overlay drew anything at this pixel. */
    private boolean painted(java.awt.image.BufferedImage image, int x, int y)
    {
        return (image.getRGB(x, y) >>> 24) > 0;
    }


    /**
     * The dot marking where the train is sits on the rail too: the star is centered on `trackCentre` (MT-057) and so is
     * the RUNNING overlay's dot (MT-117).  On a curve a dot mid-square would be a mark beside its own station.
     */
    @Test
    public void testTheTrainDotSitsOnTheRail()
    {
        int size = 60;

        // No segments: the dot and the claim outline, nothing else to confuse the pixels
        TileOverlay overlay = new TileOverlay(State.ACTIVE, true, new ArrayList<TileOverlay.Segment>());

        java.awt.image.BufferedImage image = paintedOnTheRail(overlay, size);

        assertTrue(painted(image, 45, 15), "the train dot is not on the rail");

        assertFalse(painted(image, 30, 30),
            "the train dot is still in the middle of the square, which on a curve is off the track "
            + "and away from the badge it is meant to mark");
    }

    /**
     * Computes where the rail is (OB-026): `LayoutLabel`'s `annotation.trackCentre` returns the midpoint of the badge's
     * two sides, else the middle of the square (60-pixel tile N to E: (45,15)).
     */
    @Test
    public void testTheAnnotationPutsTheTrackCentreOnTheRailOfACurve()
    {
        int size = 60;

        TileAnnotation curve = new TileAnnotation(
            Arrays.asList(new TileAnnotation.Mark(Side.N, Side.E, null)), 0, false,
            new TileAnnotation.Badge(true, false, false, false, true, Side.N, Side.E), false);

        int[] centre = curve.trackCentre(size, size);

        assertEquals(centre[0], 45,
            "the track centre of an N-E curve is not on the rail. This is the number LayoutLabel hands "
            + "the overlay, so a run ending here draws its stub across the tile instead of along it "
            + "(OB-026, NR-9)");

        assertEquals(centre[1], 15, "the track centre of an N-E curve is not on the rail");
    }

    /**
     * A square nothing can pass (X) is orange, a parking berth gray (FR-103).  Asked for a switched-off square and for
     * shut alone.
     *
     * MUTATION: let parking decide the color first, or draw the X gray.
     */
    @Test
    public void testASquareNothingCanPassIsOrange() throws Exception
    {
        final int size = 40;

        // THE CROSS'S OWN COLOR: a station's cross is drawn over its closed icon, which outweighs it
        java.awt.Color shut = crossColour(plainBadge(true, true), size);
        java.awt.Color shutAlone = crossColour(plainBadge(false, true), size);
        java.awt.Color parking = markColour(plainBadge(true, false), size);
        java.awt.Color working = markColour(plainBadge(false, false), size);

        assertTrue(shut.getRed() > 200 && shut.getGreen() > 60 && shut.getGreen() < 150 && shut.getBlue() < 60,
            "a square nothing can pass is not drawn orange - Adam: \"make the nothing can pass (X stations) be orange"
            + " again\": " + shut);

        assertEquals(shutAlone, shut, "a square nothing can pass takes another colour when it is not also parking");

        assertNotEquals(shut, parking, "a square nothing can pass is drawn in the parking berth's grey");

        assertNotEquals(shut, working, "a square nothing can pass is drawn in the colour of one in use");
    }

    /**
     * A parking berth is a medium dark gray, not orange (FR-103); switched off is orange again (MT-492).
     *
     * MUTATION: put the orange back.
     */
    @Test
    public void testASquareAutonomyWillNotChooseIsGrey() throws Exception
    {
        java.awt.Color parking = markColour(plainBadge(true, false), 40);

        int spread = Math.max(parking.getRed(), Math.max(parking.getGreen(), parking.getBlue()))
            - Math.min(parking.getRed(), Math.min(parking.getGreen(), parking.getBlue()));

        assertTrue(spread <= 16, "a square autonomy will not choose is not drawn grey (FR-103): " + parking);

        int label = org.traincontrol.gui.layout.StationCaption.PILL_GREY.getRed();

        assertTrue(parking.getRed() < label && parking.getRed() >= label - 90, "a square autonomy will not choose is not"
            + " a medium dark grey just darker than the grey station labels (" + label + ") (FR-103): " + parking);
    }

    /**
     * The cross gets heavier with the tile: stroked at a seventh of its size, ink goes with the SQUARE of the size.
     * Measured by how the mark grows, not a pixel width.
     *
     * MUTATION: putting back the flat 2f gives a ratio near two.
     */
    @Test
    public void testTheCrossKeepsItsWeightAsTheTileGrows() throws Exception
    {
        // A PASSING POINT'S, the cross alone: a station's sits on its closed icon, whose ink grows with the
        // square of the tile whatever the cross does
        int small = inkOf(badgeAt(false, true, true, 40));
        int large = inkOf(badgeAt(false, true, true, 80));

        assertTrue(small > 0, "the cross drew nothing at all at the smaller size");

        assertTrue(large > small * 3,
            "doubling the tile did not thicken the cross with it - its arms grew and its stroke did "
            + "not, so it thins out as the diagram gets bigger.  Ink " + small + " then " + large);
    }

    // The station icons

    /** The art turned a quarter turn at a time until its track runs along the road; "which" names it in the failure. */
    private static java.awt.image.BufferedImage turnedToRun(java.awt.image.BufferedImage art, Side[] road, String which)
    {
        for (int k = 0; k < 4; k++)
        {
            java.awt.image.BufferedImage image = turned(art, k);

            if (runs(image, road)) return image;
        }

        throw new AssertionError("precondition: no quarter turn of " + which + " runs " + road[0] + "-" + road[1]);
    }

    /**
     * Every station icon covers the sensor's contact (14 at 30, 28 at 60) with white, the black band redrawn across it:
     * no gray ring above and below the band.
     *
     * MUTATION: drop the cover.
     */
    @Test
    public void testAStationCoversTheSensorsContact() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            for (TileAnnotation.Badge badge : new TileAnnotation.Badge[] {
                station(Side.W, Side.E, false, false, false, false, null), station(Side.W, Side.E, true, false, false, false, null),
                station(Side.W, Side.E, true, true, false, false, null)})
            {
                java.awt.image.BufferedImage image = onItsSensor(badge, size);

                int c = contact(size), from = (size - c) / 2, band = size * 4 / 30;

                for (int x = from; x < from + c; x++)
                {
                    for (int y = from; y < from + c; y++)
                    {
                        if (Math.abs(y + 0.5 - size / 2.0) < band) continue;

                        int rgb = image.getRGB(x, y), r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;

                        assertFalse(Math.max(r, Math.max(g, b)) < 215 && Math.max(r, Math.max(g, b))
                            - Math.min(r, Math.min(g, b)) < 40, "the s88's contact shows at " + x + "," + y + " round "
                            + badge + " at " + size + " pixels: " + new java.awt.Color(rgb) + " - Adam: \"make sure the"
                            + " white would cover an s88 circle\"");
                    }
                }
            }
        }
    }

    /**
     * A station's icon on a curve lies wholly inside its square, every kind, both sizes (MT-710): painted on a canvas
     * three squares across so nothing cuts it.  Also straight track.
     *
     * MUTATION: let the square's own paint of a curve's icon run past its edges; clamp a classic mark a pixel from the
     * edge again.
     */
    @Test
    public void testAStationOnACurveIsWhollyInsideItsSquare()
    {
        Side[][] roads = {{Side.E, Side.S}, {Side.S, Side.W}, {Side.W, Side.N}, {Side.N, Side.E}, {Side.W, Side.E},
            {Side.N, Side.S}};

        for (int size : new int[] {30, 60})
        {
            for (Side[] road : roads)
            {
                TileAnnotation.Badge[] kinds = {
                    station(road[0], road[1], false, false, false, false, null),
                    station(road[0], road[1], true, true, false, false, null),
                    station(road[0], road[1], true, false, false, false, null),
                    station(road[0], road[1], false, false, false, false, road[0]),
                    station(road[0], road[1], false, false, false, false, road[1]),
                    station(road[0], road[1], false, false, true, true, null)};

                for (TileAnnotation.Badge badge : kinds)
                {
                    java.awt.image.BufferedImage canvas = new java.awt.image.BufferedImage(size * 3, size * 3,
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);

                    java.awt.Graphics2D g = canvas.createGraphics();

                    try
                    {
                        g.translate(size, size);

                        TileAnnotation annotation = new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(road[0],
                            road[1], null)), 0, false, badge, false, false, false, null, true, null);

                        annotation.paintBadgeOverRun(g, size, size);
                    }
                    finally
                    {
                        g.dispose();
                    }

                    int outside = 0;

                    for (int x = 0; x < canvas.getWidth(); x++)
                    {
                        for (int y = 0; y < canvas.getHeight(); y++)
                        {
                            boolean in = x >= size && x < 2 * size && y >= size && y < 2 * size;

                            if (!in && (canvas.getRGB(x, y) >>> 24) > 40) outside++;
                        }
                    }

                    assertEquals(outside, 0, badge + " on a road " + road[0] + "-" + road[1] + " at " + size
                        + " pixels puts " + outside + " pixels outside its"
                        + " square, where the diagram cuts it off - Adam: \"On curves, regular stations are now cut"
                        + " off in the corners\"");
                }
            }
        }
    }

    /**
     * The sensor's contact under a curve icon is covered, as on straight track: no dark ring pixel off the
     * rails.
     *
     * MUTATION: cover the contact on straight track only.
     */
    @Test
    public void testTheContactIsCoveredOnACurve() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            for (Side[] road : CURVES)
            {
                List<int[]> ring = ringOffItsRails(curvedSensorArt(size, road), road, size);

                assertFalse(ring.isEmpty(), "precondition: the curved sensor's art at " + size + " pixels has no ring off"
                    + " its rails to cover");

                for (TileAnnotation.Badge badge : everyKind(road[0], road[1]))
                {
                    java.awt.image.BufferedImage image = overTheArt(badge, road, size);

                    int showing = ringShowing(ring, image);

                    assertEquals(showing, 0, badge + " on a curve " + road[0] + "-" + road[1] + " at " + size
                        + " pixels leaves " + showing + " of the sensor's ring's " + ring.size() + " pixels showing round"
                        + " it - Adam: \"make sure the white would cover an s88 circle\"");
                }
            }
        }
    }

    /** The four ways a curve turns. */
    private static final Side[][] CURVES = {{Side.E, Side.S}, {Side.S, Side.W}, {Side.W, Side.N}, {Side.N, Side.E}};

    /**
     * The pixels of a sensor's art that are dark near its contact and off the rails along the road from one side to
     * the other: the contact's ring, which an icon has to cover.
     */
    private static List<int[]> ringOffItsRails(java.awt.image.BufferedImage art, Side[] road, int size)
    {
        double cx = (midpointOf(road[0], size)[0] + midpointOf(road[1], size)[0]) / 2.0;
        double cy = (midpointOf(road[0], size)[1] + midpointOf(road[1], size)[1]) / 2.0;

        List<int[]> ring = new ArrayList<>();

        for (int x = 0; x < size; x++)
        {
            for (int y = 0; y < size; y++)
            {
                if (BLACK.test(art.getRGB(x, y)) && Math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= size * 0.3
                    && acrossTheChord(new double[] {x + 0.5, y + 0.5}, road, size) > size * 4 / 30.0 + 1)
                {
                    ring.add(new int[] {x, y});
                }
            }
        }

        return ring;
    }

    /** How many of the ring's pixels are dark in the image. */
    private static int ringShowing(List<int[]> ring, java.awt.image.BufferedImage image)
    {
        int showing = 0;

        for (int[] at : ring)
        {
            if (BLACK.test(image.getRGB(at[0], at[1]))) showing++;
        }

        return showing;
    }

    /** Every kind of station on a road from a to b: plain, may turn, must turn, a terminus each way, parking, shut. */
    private static TileAnnotation.Badge[] everyKind(Side a, Side b)
    {
        return new TileAnnotation.Badge[] {
            station(a, b, false, false, false, false, null),
            station(a, b, true, true, false, false, null),
            station(a, b, true, false, false, false, null),
            station(a, b, false, false, false, false, a),
            station(a, b, false, false, false, false, b),
            station(a, b, false, false, true, false, null),
            station(a, b, false, false, true, true, null)};
    }

    /**
     * The classic icons: a circle where trains do not turn, a diamond where they may, a square where they must (or the
     * track runs out), on station and sensor alike.  Drawn at 150 pixels so the shape reads off the picture.
     *
     * MUTATION: draw a classic station where trains may turn as a square.
     */
    @Test
    public void testTheClassicIconsAreTheGridAgain()
    {
        Side[] road = {Side.W, Side.E};

        for (boolean isStation : new boolean[] {true, false})
        {
            String what = isStation ? "a station" : "a sensor that is no station";

            assertEquals(classicShape(new TileAnnotation.Badge(isStation, false, false, false, true, road[0], road[1], false,
                false, null)), "circle", what + " where trains do not turn - Adam: \"large circles for normal stations\"");

            assertEquals(classicShape(new TileAnnotation.Badge(isStation, true, false, false, true, road[0], road[1], true,
                false, null)), "diamond", what + " where trains may turn - Adam: \"diamond for reversing\"");

            assertEquals(classicShape(new TileAnnotation.Badge(isStation, true, false, false, true, road[0], road[1], false,
                false, null)), "square", what + " where trains must turn - Adam: \"square for terminus\"");
        }

        for (boolean may : new boolean[] {false, true})
        {
            assertEquals(classicShape(new TileAnnotation.Badge(true, may, false, false, true, road[0], road[1], may, false,
                Side.W)), "square", "a station whose track runs out" + (may ? ", where trains may turn," : "") + " is not"
                + " the terminus's square (a station with one way out is a terminus)");
        }
    }

    /** The classic shape a named badge is drawn as, read off a square 150 pixels across. */
    private static String classicShape(TileAnnotation.Badge badge)
    {
        int size = 150;

        java.awt.image.BufferedImage image = paintedOn(badge, size);

        java.awt.Rectangle fill = extent(image, BLUE);

        assertNotNull(fill, "precondition: " + badge + " drew none of its colour");

        double cx = fill.x + (fill.width - 1) / 2.0, cy = fill.y + (fill.height - 1) / 2.0, r = fill.width / 2.0;

        boolean inside = BLUE.test(image.getRGB((int) Math.round(cx - 0.6 * r), (int) Math.round(cy - 0.6 * r)));
        boolean corner = BLUE.test(image.getRGB((int) Math.round(cx - 0.9 * r), (int) Math.round(cy - 0.9 * r)));

        return corner ? "square" : inside ? "circle" : "diamond";
    }

    /**
     * A classic station's diamond on a curve sits on its rails, a little smaller: its middle within 1.5 pixels of the
     * chord's middle (clamped inside its square it would sit 3 in at 30, 5 at 60), still bigger than a sensor's.
     *
     * MUTATION: let it be clamped like any other mark again.
     */
    @Test
    public void testAClassicStationsDiamondOnACurveIsOnItsRails()
    {
        for (int size : new int[] {30, 60})
        {
            for (Side[] road : CURVES)
            {
                TileAnnotation.Badge station = new TileAnnotation.Badge(true, true, false, false, true, road[0], road[1],
                    true, false, null);
                TileAnnotation.Badge sensor = new TileAnnotation.Badge(false, true, false, false, true, road[0], road[1],
                    true, false, null);

                java.awt.Rectangle fill = extent(paintedOn(station, size), BLUE);

                assertNotNull(fill, "precondition: a may-turn station on " + road[0] + "-" + road[1] + " at " + size
                    + " pixels drew none of its colour");

                double[] chord = {(midpointOf(road[0], size)[0] + midpointOf(road[1], size)[0]) / 2.0,
                    (midpointOf(road[0], size)[1] + midpointOf(road[1], size)[1]) / 2.0};

                double cx = fill.x + (fill.width - 1) / 2.0, cy = fill.y + (fill.height - 1) / 2.0;

                assertTrue(Math.abs(cx - chord[0]) <= 1.5 && Math.abs(cy - chord[1]) <= 1.5, "a may-turn station on "
                    + road[0] + "-" + road[1] + " at " + size + " pixels has its diamond's middle at " + cx + "," + cy
                    + ", off its rails, whose middle is " + chord[0] + "," + chord[1] + " - Adam: \"make sure that the"
                    + " diamonds are correctly aligned on curves\"");

                java.awt.Rectangle small = extent(paintedOn(sensor, size), BLUE);

                assertNotNull(small, "precondition: a may-turn sensor on " + road[0] + "-" + road[1] + " at " + size
                    + " pixels drew none of its colour");

                assertTrue(fill.width > small.width, "a may-turn station's diamond on " + road[0] + "-" + road[1] + " at "
                    + size + " pixels is " + fill.width + " across, no bigger than a sensor's, " + small.width + " - Adam:"
                    + " \"larger if station, smaller if not\"");
            }
        }
    }

    /**
     * Classic icon sizes: a station's mark 14 at 30 and 28 at 60; a sensor's 10 and 20, the
     * inside of its contact's ring.  A diamond is bigger than the circle beside it, a station's bigger than a sensor's.
     *
     * MUTATION: draw a classic station's mark a pixel smaller again.
     */
    @Test
    public void testTheClassicIconsAreTheSizesAdamAskedFor()
    {
        for (int size : new int[] {30, 60})
        {
            int big = size == 30 ? 15 : 29, small = size == 30 ? 11 : 21;

            for (boolean isStation : new boolean[] {true, false})
            {
                int expected = isStation ? big : small;

                String what = (isStation ? "a station's" : "a sensor's") + " classic mark at " + size + " pixels";

                assertEquals(ringAcross(isStation, false, false, size), expected, what + ", a circle, is drawn this wide -"
                    + " Adam: " + (isStation ? "\"same as before, just ever slightly smaller\""
                    : "\"match radius of s88, so 2px more diameter\""));

                assertEquals(ringAcross(isStation, true, false, size), expected, what + ", a square, is not the circle's"
                    + " width");

                assertTrue(ringAcross(isStation, true, true, size) > expected, what + ", a diamond, is no bigger than the"
                    + " circle beside it");
            }

            assertTrue(ringAcross(true, true, true, size) > ringAcross(false, true, true, size), "a station's diamond at "
                + size + " pixels is no bigger than a sensor's - Adam: \"larger if station, smaller if not\"");
        }
    }

    /** How wide an unnamed classic mark's ring is drawn on straight track, in solid blue. */
    private static int ringAcross(boolean isStation, boolean turns, boolean may, int size)
    {
        TileAnnotation.Badge badge = new TileAnnotation.Badge(isStation, turns, false, false, false, Side.W, Side.E,
            turns && may, false, null);

        java.awt.Rectangle ring = extent(paintedOn(badge, size), BLUE);

        assertNotNull(ring, "precondition: " + badge + " at " + size + " pixels drew none of its colour");

        assertEquals(ring.width, ring.height, "precondition: " + badge + " at " + size + " pixels is not as tall as it is"
            + " wide");

        return ring.width;
    }

    /** A badge painted alone on a square of white, on straight track. */
    private static java.awt.image.BufferedImage paintedOn(TileAnnotation.Badge badge, int size)
    {
        return onWhite(size, size, g -> new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(badge.getA(),
            badge.getB(), null)), -1, false, badge, false, false, false, null, true, null).paint(g, size, size));
    }

    /** A new white image, width by height, with the step painting on its graphics, which are disposed afterwards. */
    private static java.awt.image.BufferedImage onWhite(int width, int height,
        java.util.function.Consumer<java.awt.Graphics2D> painting)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, width, height);

            painting.accept(g);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /** A new transparent image, width by height, with the step painting on its graphics, disposed afterwards. */
    private static java.awt.image.BufferedImage onNothing(int width, int height,
        java.util.function.Consumer<java.awt.Graphics2D> painting)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            painting.accept(g);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /**
     * With the classic icons a square out of service is an orange sign: 14 at 30 and 28 at 60 on a station (solid
     * orange, white X), 12 and 24 on a sensor (white circle, orange ring, orange X).
     *
     * MUTATION: draw every classic square out of service at one size, or a station's white again.
     */
    @Test
    public void testTheClassicOutOfServiceSignIsAStationsOrASensors()
    {
        for (int size : new int[] {30, 60})
        {
            for (boolean isStation : new boolean[] {true, false})
            {
                TileAnnotation.Badge badge = new TileAnnotation.Badge(isStation, false, false, true, false, Side.W, Side.E,
                    false, true, null);

                java.awt.Rectangle sign = extent(paintedOn(badge, size), ORANGE);

                assertNotNull(sign, "precondition: a " + (isStation ? "station" : "sensor") + " out of service at " + size
                    + " pixels drew no orange");

                int expected = isStation ? (size == 30 ? 14 : 28) : (size == 30 ? 12 : 24);

                String what = "a " + (isStation ? "station" : "sensor that is no station") + " out of service at " + size
                    + " pixels";

                assertEquals(sign.width, expected, what + " has its sign this wide - Adam: " + (isStation
                    ? "\"larger (same size a normal station) if a station\""
                    : "\"1px more radius on the non station out of service\""));

                // between the X's arms, on the level with its middle: orange on a station's, white inside a sensor's ring
                java.awt.image.BufferedImage image = paintedOn(badge, size);

                double cx = sign.x + (sign.width - 1) / 2.0, cy = sign.y + (sign.height - 1) / 2.0;

                int between = image.getRGB((int) Math.round(cx + 0.3 * sign.width), (int) Math.round(cy));
                int middle = image.getRGB((int) Math.round(cx), (int) Math.round(cy));

                java.util.function.IntPredicate whitish = rgb -> channel(rgb, 16) > 200 && channel(rgb, 8) > 200
                    && channel(rgb, 0) > 200;

                if (isStation)
                {
                    assertTrue(ORANGE.test(between), what + " is " + new java.awt.Color(between) + " between its X's"
                        + " arms, not solid orange - Adam: \"give the station out of service a solid orange fill\"");

                    assertTrue(whitish.test(middle), what + " has an X that is " + new java.awt.Color(middle) + ", not"
                        + " white - Adam: \"with a white X inside instead\"");
                }
                else
                {
                    assertTrue(PURE_WHITE.test(between), what + " is " + new java.awt.Color(between) + " between its X's"
                        + " arms, not the white inside its orange ring");

                    assertTrue(ORANGE.test(middle), what + " has an X that is " + new java.awt.Color(middle) + ", not"
                        + " orange");
                }
            }
        }
    }

    /**
     * A station trains must stop at wears a dot at the middle of its icon, a third of the icon's height across (never under
     * 3 pixels); one trains run through wears none (MT-1017, Adam: "white dot if they have to stop, no dot if they behave
     * as today").  White on a filled icon, the icon's own color on a white one (unnamed), every classic shape, 30 and 60 pixels.
     *
     * MUTATION: drop the `stopDot` call from `paintBadge`, or draw the dot white whatever the icon's fill, and this fails.
     */
    @Test
    public void testAStopOnlyStationWearsADotWithTheClassicIcons()
    {
        stopDotsDrawn();
    }

    /** Each kind of station drawn with and without the stop-only flag: the dot, its size, place and color. */
    private static void stopDotsDrawn()
    {
        for (int size : new int[] {30, 60})
        {
            for (int kind = 0; kind < 4; kind++)
            {
                for (boolean named : new boolean[] {true, false})
                {
                    for (boolean parking : new boolean[] {false, true})
                    {
                        boolean turns = kind > 0, may = kind == 2;
                        Side deadEnd = kind == 3 ? Side.W : null;

                        TileAnnotation.Badge through = new TileAnnotation.Badge(true, turns, false, parking, named,
                            Side.W, Side.E, turns && may, false, deadEnd, false);
                        TileAnnotation.Badge stops = new TileAnnotation.Badge(true, turns, false, parking, named,
                            Side.W, Side.E, turns && may, false, deadEnd, true);

                        String what = stops + " at " + size;

                        java.awt.image.BufferedImage without = onTrack(through, size);
                        java.awt.image.BufferedImage with = onTrack(stops, size);

                        java.awt.Rectangle dot = changed(without, with);

                        assertNotNull(dot, what + " wears no dot");

                        int most = Math.round(size * 0.2f) + 2;

                        assertTrue(dot.width >= 3 && dot.height >= 3 && dot.width <= most && dot.height <= most,
                            what + ": the dot is " + dot.width + "x" + dot.height + ", not 3 to " + most + " across");

                        // A terminus's flat end moves its icon off the middle
                        if (deadEnd == null)
                        {
                            assertTrue(Math.abs(dot.getCenterX() - size / 2.0) <= 1.5
                                && Math.abs(dot.getCenterY() - size / 2.0) <= 1.5,
                                what + ": the dot is at " + dot.getCenterX() + "," + dot.getCenterY() + ", not the middle");
                        }

                        boolean filled = named;

                        java.util.function.IntPredicate dotColour = filled ? PURE_WHITE : parking ? GREY : BLUE;

                        int cx = (int) dot.getCenterX(), cy = (int) dot.getCenterY();

                        assertTrue(dotColour.test(with.getRGB(cx, cy)), what + ": the dot is "
                            + new java.awt.Color(with.getRGB(cx, cy)) + ", not " + (filled ? "white" : "the icon's color"));

                        assertFalse(dotColour.test(without.getRGB(cx, cy)), what + ": a station trains run through"
                            + " is already that color there, so the dot cannot be told from it");
                    }
                }
            }
        }
    }

    /**
     * The stop-only dot sits at the middle of the icon it marks, straight, upright or on a bend, plain, terminus or may
     * turn, at any size and at Windows' display scales: within a quarter of a screen pixel of the icon's own middle
     * (MT-1040, Adam: "the dot does not appear centered over the station icon").
     *
     * MUTATION: draw the dot with pure strokes again while the icon keeps the default stroke control, or move it by a
     * fixed half pixel whatever the scale, and this fails.
     */
    @Test
    public void testTheStopDotSitsAtTheIconsMiddle()
    {
        Side[][] roads = {{Side.W, Side.E}, {Side.N, Side.S}, {Side.N, Side.E}, {Side.S, Side.W}};

        for (double scale : new double[] {1, 1.25, 1.5, 1.75, 2})
        {
            for (int size : new int[] {24, 30, 36, 45, 60})
            {
                for (Side[] road : roads)
                {
                    for (int kind = 0; kind < 3; kind++)
                    {
                        boolean turns = kind > 0, may = kind == 2;

                        TileAnnotation.Badge through = new TileAnnotation.Badge(true, turns, false, false, true,
                            road[0], road[1], may, false, null, false);
                        TileAnnotation.Badge stops = new TileAnnotation.Badge(true, turns, false, false, true,
                            road[0], road[1], may, false, null, true);

                        java.awt.image.BufferedImage without = onTrack(through, size, scale);

                        double[] icon = middleOf(without, null), dot = middleOf(onTrack(stops, size, scale), without);

                        String what = stops + " from " + road[0] + " to " + road[1] + " at " + size + " by " + scale;

                        assertTrue(Math.abs(dot[0] - icon[0]) <= 0.25 && Math.abs(dot[1] - icon[1]) <= 0.25, what
                            + ": the dot's middle is " + dot[0] + "," + dot[1] + ", the icon's " + icon[0] + ","
                            + icon[1]);
                    }
                }
            }
        }
    }

    private static java.awt.image.BufferedImage onTrack(TileAnnotation.Badge badge, int size)
    {
        return onTrack(badge, size, 1);
    }

    /** The middle of a picture's blue, weighed by how blue each pixel is; or, given `base`, of what differs from it. */
    private static double[] middleOf(java.awt.image.BufferedImage image, java.awt.image.BufferedImage base)
    {
        double x = 0, y = 0, sum = 0;

        for (int i = 0; i < image.getWidth(); i++)
        {
            for (int j = 0; j < image.getHeight(); j++)
            {
                int rgb = image.getRGB(i, j), was = base == null ? 0 : base.getRGB(i, j);
                double weight = base == null
                    ? Math.max(0, channel(rgb, 0) - Math.max(channel(rgb, 16), channel(rgb, 8)))
                    : Math.abs(channel(rgb, 16) - channel(was, 16)) + Math.abs(channel(rgb, 8) - channel(was, 8))
                    + Math.abs(channel(rgb, 0) - channel(was, 0));

                x += weight * (i + 0.5);
                y += weight * (j + 0.5);
                sum += weight;
            }
        }

        assertTrue(sum > 0, base == null ? "no blue icon is drawn" : "no dot is drawn");

        return new double[] {x / sum, y / sum};
    }

    /** A station on its badge's own road, over dark track, drawn at a display scale as Java 9 and later draw it. */
    private static java.awt.image.BufferedImage onTrack(TileAnnotation.Badge badge, int size, double scale)
    {
        int pixels = (int) Math.ceil(size * scale);

        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(pixels, pixels, java.awt.image.BufferedImage.TYPE_INT_RGB);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setColor(new java.awt.Color(64, 64, 64));
            g.fillRect(0, 0, pixels, pixels);
            g.scale(scale, scale);

            TileAnnotation annotation = new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(badge.getA(), badge.getB(), null)),
                -1, false, badge, false, false, false, null, true, null);

            annotation.paint(g, size, size);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /** The box round every pixel that differs between two pictures of one size, or null where none does. */
    private static java.awt.Rectangle changed(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b)
    {
        java.awt.Rectangle box = null;

        for (int x = 0; x < a.getWidth(); x++)
        {
            for (int y = 0; y < a.getHeight(); y++)
            {
                if (a.getRGB(x, y) == b.getRGB(x, y)) continue;

                if (box == null) box = new java.awt.Rectangle(x, y, 1, 1);
                else box.add(new java.awt.Rectangle(x, y, 1, 1));
            }
        }

        return box;
    }

    /**
     * A square out of service carries no arrows and no arrival marks; its directions stay as set and
     * return with it.  Station and sensor, straight and curve: none of the arrows' red or green, none of the arrival
     * marks' yellow.
     *
     * MUTATION: draw the arrows on a square out of service again.
     */
    @Test
    public void testASquareOutOfServiceHasNoArrows()
    {
        Side[][] roads = {{Side.W, Side.E}, {Side.E, Side.S}};

        for (int size : new int[] {30, 60})
        {
            for (Side[] road : roads)
            {
                for (TileAnnotation.Badge shut : new TileAnnotation.Badge[] {
                    station(road[0], road[1], false, false, true, true, null),
                    new TileAnnotation.Badge(false, false, false, true, false, road[0], road[1], false, true, null)})
                {
                    int[] ink = arrowAndArrivalInk(shut, road, size);

                    int arrows = ink[0], arrivals = ink[1];

                    // The control, which these zeroes are worthless without: the same square in service shows
                    // both, so the matchers can see what they are asserted to be missing.
                    int[] open = arrowAndArrivalInk(null, road, size);

                    assertTrue(open[0] > 0 && open[1] > 0, "precondition: the same square in service draws "
                        + open[0] + " pixels of arrows and " + open[1] + " of an arrival mark at " + size
                        + " pixels, so a zero for the square out of service says nothing");

                    String what = shut + " on " + road[0] + "-" + road[1] + " at " + size + " pixels";

                    assertEquals(arrows, 0, what + " drew " + arrows + " pixels of arrows - nothing can pass it (Adam:"
                        + " \"For ones out of service, should arrows be drawn at all, since no trains can pass?\")");

                    assertEquals(arrivals, 0, what + " drew " + arrivals + " pixels of an arrival mark");
                }
            }
        }
    }

    /**
     * Counts a square's arrow pixels (red or green) and arrival-mark pixels (yellow), painted on a road one way with an arrival at each end.
     *
     * @return the arrows' pixels, then the arrival marks'
     */
    private static int[] arrowAndArrivalInk(TileAnnotation.Badge badge, Side[] road, int size)
    {
        java.awt.image.BufferedImage image = onWhite(size, size, g ->
        {
            TileAnnotation annotation = new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(road[0],
                road[1], org.traincontrol.automationui.TileGraph.Direction.TOWARD_B)), -1, false, badge,
                false, road[0] != Side.W, false, null, false, Arrays.asList(
                    new TileAnnotation.Arrival(road[0], true), new TileAnnotation.Arrival(road[1], false)));


            annotation.paint(g, size, size);
        });

        return new int[] {
            support.Pixels.count(image, rgb -> isArrowInk(channel(rgb, 16), channel(rgb, 8), channel(rgb, 0))),
            support.Pixels.count(image, rgb -> isArrivalInk(channel(rgb, 16), channel(rgb, 8), channel(rgb, 0)))};
    }

    /** How many pixels of a color an image has. */
    private static int inkOf(java.awt.image.BufferedImage image, java.util.function.IntPredicate colour)
    {
        return support.Pixels.count(image, colour);
    }

    /** A badge painted as the diagram paints it over its sensor's art (curved or straight), on white. */
    private static java.awt.image.BufferedImage overTheArt(TileAnnotation.Badge badge, Side[] road, int size)
        throws Exception
    {
        boolean curve = !(road[0] == Side.W && road[1] == Side.E);

        java.awt.image.BufferedImage image = curve ? curvedSensorArt(size, road) : turned(sensorArt("s88.gif", size), 0);

        if (!curve && !runs(image, road)) image = turned(image, 1);

        assertTrue(runs(image, road), "precondition: no quarter turn of the sensor's art runs " + road[0] + "-" + road[1]);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setClip(0, 0, size, size);

            new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(road[0], road[1], null)), -1, false, badge, false,
                false, false, null, true, null).paint(g, size, size);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /** The curved sensor's art, turned until its track runs from one side of the road to the other, on white. */
    private static java.awt.image.BufferedImage curvedSensorArt(int size, Side[] road) throws Exception
    {
        return turnedToRun(sensorArt("s88_curve.gif", size), road, "the curved sensor's art");
    }

    private static java.awt.image.BufferedImage sensorArt(String name, int size) throws Exception
    {
        java.awt.image.BufferedImage art = javax.imageio.ImageIO.read(org.traincontrol.gui.TrainControlUI.class
            .getResource("/org/traincontrol/gui/resources/icons" + size + "/" + name));

        return onWhite(size, size, g -> g.drawImage(art, 0, 0, null));
    }

    /** The image turned k quarter turns clockwise. */
    private static java.awt.image.BufferedImage turned(java.awt.image.BufferedImage image, int k)
    {
        int size = image.getWidth();

        java.awt.image.BufferedImage out =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB);

        java.awt.Graphics2D g = out.createGraphics();

        try
        {
            g.rotate(k * Math.PI / 2, size / 2.0, size / 2.0);
            g.drawImage(image, 0, 0, null);
        }
        finally
        {
            g.dispose();
        }

        return out;
    }

    /** Whether the art's track meets the square's edges at the road's two sides and no other. */
    private static boolean runs(java.awt.image.BufferedImage image, Side[] road)
    {
        for (Side side : Side.values())
        {
            int[] at = midpointOf(side, image.getWidth());

            int x = Math.max(1, Math.min(image.getWidth() - 2, at[0])), y = Math.max(1, Math.min(image.getHeight() - 2, at[1]));

            if (BLACK.test(image.getRGB(x, y)) != (side == road[0] || side == road[1])) return false;
        }

        return true;
    }

    /** The middle of a side of a square. */
    private static int[] midpointOf(Side side, int size)
    {
        switch (side)
        {
            case N: return new int[] {size / 2, 0};
            case E: return new int[] {size, size / 2};
            case S: return new int[] {size / 2, size};
            default: return new int[] {0, size / 2};
        }
    }

    /** How far a point is across the chord a road's curve is drawn as - the line between its two sides' middles. */
    private static double acrossTheChord(double[] point, Side[] road, int size)
    {
        int[] a = midpointOf(road[0], size), b = midpointOf(road[1], size);

        double dx = b[0] - a[0], dy = b[1] - a[1], length = Math.hypot(dx, dy);

        return Math.abs((point[0] - a[0]) * dy - (point[1] - a[1]) * dx) / length;
    }

    /**
     * The red and green arrows on a station's square are drawn over its icon, and over
     * the icon drawn again above a running train's line (MT-710).  Each kind with a one-way road, with and without its
     * icon: the arrows' pixels are all still there.
     *
     * MUTATION: paint the icon after the arrows again, or leave them out of the icon drawn over the run.
     */
    @Test
    public void testTheArrowsAreDrawnOverAStationsIcon()
    {
        for (int size : new int[] {30, 60})
        {
            for (TileAnnotation.Badge badge : new TileAnnotation.Badge[] {
                station(Side.W, Side.E, false, false, false, false, null), station(Side.W, Side.E, true, true, false, false, null),
                station(Side.W, Side.E, true, false, false, false, null), station(Side.W, Side.E, false, false, false, false, Side.W)})
            {
                // the square alone, at rest, and then with the icon drawn again over a run
                for (boolean overRun : new boolean[] {false, true})
                {
                    int bare = arrowInk(null, size, overRun), over = arrowInk(badge, size, overRun);

                    assertTrue(bare > 0, "precondition: no arrows drawn at " + size + " pixels");

                    assertTrue(over >= bare * 0.95, badge + " at " + size + " pixels"
                        + (overRun ? " over a run" : "") + " leaves " + over + " of the arrows' " + bare + " pixels"
                        + " showing - Adam: \"render red arrows on top of stations\"");
                }
            }
        }
    }

    /**
     * And on a curve, where the icon is full size across the chord the arrows sit on: every kind, curve, size, at rest
     * and over a run.
     *
     * MUTATION: paint a station's icon over its square's arrows again.
     */
    @Test
    public void testTheArrowsAreDrawnOverAStationsIconOnACurve()
    {
        for (int size : new int[] {30, 60})
        {
            for (Side[] road : CURVES)
            {
                for (TileAnnotation.Badge badge : everyKind(road[0], road[1]))
                {
                    // not a square out of service, which carries no arrows (`testASquareOutOfServiceHasNoArrows`)
                    if (badge.isImpassable()) continue;

                    for (boolean overRun : new boolean[] {false, true})
                    {
                        int bare = arrowInk(null, road, size, overRun);
                        int over = arrowInk(badge, road, size, overRun);

                        assertTrue(bare > 0, "precondition: no arrows drawn on a curve " + road[0] + "-" + road[1]
                            + " at " + size + " pixels");

                        assertTrue(over >= bare * 0.95, badge + " on a curve " + road[0] + "-" + road[1] + " at " + size
                            + " pixels" + (overRun ? " over a run" : "") + " leaves "
                            + over + " of the arrows' " + bare + " pixels showing - Adam: \"make sure that the optional"
                            + " ingress/egress arrows remain visible, especially on curves\"");
                    }
                }
            }
        }
    }

    /** `arrowInk` on a W-E road. */
    private static int arrowInk(TileAnnotation.Badge badge, int size, boolean overRun)
    {
        return arrowInk(badge, new Side[] {Side.W, Side.E}, size, overRun);
    }

    /**
     * How many of a square's pixels are its arrows' red or green, painted as the diagram paints it (with `overRun` the
     * icon again over a running train's line), with a road one way from its first side to its second.
     */
    private static int arrowInk(TileAnnotation.Badge badge, Side[] road, int size, boolean overRun)
    {
        java.awt.image.BufferedImage image = onWhite(size, size, g ->
        {
            TileAnnotation annotation = new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(road[0], road[1],
                org.traincontrol.automationui.TileGraph.Direction.TOWARD_B)), -1, false, badge, false, false, false, null,
                false, null);


            annotation.paint(g, size, size);

            if (overRun) annotation.paintBadgeOverRun(g, size, size);
        });

        // the arrows' own red and green, solid: an antialiased edge takes the color of what it is drawn over
        return support.Pixels.count(image, rgb -> isArrowInk(channel(rgb, 16), channel(rgb, 8), channel(rgb, 0)));
    }

    /** How many pixels of a color lie on one line across the track: a column (`along`), or a row. */
    private static int count(java.awt.image.BufferedImage image, int line, boolean along, java.util.function.IntPredicate colour)
    {
        int n = 0;

        for (int i = 0; i < (along ? image.getHeight() : image.getWidth()); i++)
        {
            if (colour.test(along ? image.getRGB(line, i) : image.getRGB(i, line))) n++;
        }

        return n;
    }

    /** What the pixels of a color cover, or null for none. */
    private static java.awt.Rectangle extent(java.awt.image.BufferedImage image, java.util.function.IntPredicate colour)
    {
        java.awt.Rectangle out = null;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                if (!colour.test(image.getRGB(x, y))) continue;

                if (out == null) out = new java.awt.Rectangle(x, y, 1, 1);
                else out.add(new java.awt.Rectangle(x, y, 1, 1));
            }
        }

        return out;
    }

    /** The s88 tile's contact, across, in pixels: 14 at 30 and 26 at 60. */
    private static int contact(int size)
    {
        return size < 60 ? 14 : 26;
    }

    private static int channel(int rgb, int shift)
    {
        return (rgb >> shift) & 0xFF;
    }

    /** The stations' blue, solid - not where it blends into its white outline. */
    private static final java.util.function.IntPredicate BLUE =
        rgb -> channel(rgb, 0) > 150 && channel(rgb, 16) < 90 && channel(rgb, 8) < 90;

    /**
     * The gray of a berth autonomy does not choose, the program's own `POINT_INACTIVE`, asked rather than restated: a
     * stale matcher would make every "no grey" claim below pass on nothing.
     */
    private static final java.awt.Color INACTIVE = ProgramConstants.colour(TileAnnotation.class, "POINT_INACTIVE");

    private static final java.util.function.IntPredicate GREY =
        rgb -> Math.abs(channel(rgb, 16) - INACTIVE.getRed()) < 10
        && Math.abs(channel(rgb, 8) - INACTIVE.getGreen()) < 10 && Math.abs(channel(rgb, 0) - INACTIVE.getBlue()) < 10
        && channel(rgb, 0) - channel(rgb, 16) >= INACTIVE.getBlue() - INACTIVE.getRed() - 3;

    /** The one-way arrows' red (a road shut one way, `CLOSED`) and green (`ONE_WAY`), and the arrival marks' yellow. */
    private static final java.awt.Color ARROW_RED = ProgramConstants.colour(TileAnnotation.class, "CLOSED");

    private static final java.awt.Color ARROW_GREEN = ProgramConstants.colour(TileAnnotation.class, "ONE_WAY");

    private static final java.awt.Color ARRIVAL_YELLOW = ProgramConstants.colour(TileAnnotation.class, "ARRIVAL");

    /**
     * Whether a pixel is one of the arrows' own red or green, solid.  The colors are the program's, so a stale matcher
     * cannot make the "none of it" claims pass on nothing.
     */
    private static boolean isArrowInk(int r, int gr, int b)
    {
        return (Math.abs(r - ARROW_RED.getRed()) < 30 && gr < ARROW_RED.getGreen() + 40 && b < ARROW_RED.getBlue() + 40)
            || (Math.abs(r - ARROW_GREEN.getRed()) < 30 && Math.abs(gr - ARROW_GREEN.getGreen()) < 30
                && Math.abs(b - ARROW_GREEN.getBlue()) < 30);
    }

    /** Whether a pixel is the arrival marks' yellow. */
    private static boolean isArrivalInk(int r, int gr, int b)
    {
        return r > ARRIVAL_YELLOW.getRed() - 25 && Math.abs(gr - ARRIVAL_YELLOW.getGreen()) < 25
            && b < ARRIVAL_YELLOW.getBlue() + 40;
    }

    /** How wide the program draws the train's icon on a square this size: `TileOverlay.iconSide`. */
    private static int iconSideOn(int size)
    {
        return sizeOfTrainMark("iconSide", size);
    }

    /** How wide the program draws the train's dot on a square this size: `TileOverlay.dotDiameter`. */
    private static int dotOn(int size)
    {
        return sizeOfTrainMark("dotDiameter", size);
    }

    private static int sizeOfTrainMark(String method, int size)
    {
        try
        {
            return (Integer) Reflect.method(TileOverlay.class, method, int.class, int.class).invoke(null, size, size);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("TileOverlay." + method + " is not there to be asked: " + e, e);
        }
    }

    private static final java.util.function.IntPredicate ORANGE =
        rgb -> channel(rgb, 16) > 200 && channel(rgb, 8) > 60 && channel(rgb, 8) < 160 && channel(rgb, 0) < 70;

    private static final java.util.function.IntPredicate PURE_WHITE =
        rgb -> channel(rgb, 16) >= 245 && channel(rgb, 8) >= 245 && channel(rgb, 0) >= 245;

    private static final java.util.function.IntPredicate BLACK =
        rgb -> channel(rgb, 16) < 70 && channel(rgb, 8) < 70 && channel(rgb, 0) < 70;

    /**
     * A named station on a road from a to b, as the diagram and the editor build one; `deadEnd` is the side its track
     * runs out, or null.
     */
    private static TileAnnotation.Badge station(Side a, Side b, boolean turns, boolean may, boolean parking, boolean shut,
        Side deadEnd)
    {
        return new TileAnnotation.Badge(true, turns, false, parking || shut, true, a, b, turns && may, shut, deadEnd);
    }

    /**
     * A badge painted as the diagram paints it on its sensor's square: over the s88 tile's own art (turned a quarter
     * for a road from N to S), on white.  `size` is 30 or 60, the sizes the art is drawn at.
     */
    private static java.awt.image.BufferedImage onItsSensor(TileAnnotation.Badge badge, int size) throws Exception
    {
        java.awt.image.BufferedImage art = javax.imageio.ImageIO.read(org.traincontrol.gui.TrainControlUI.class
            .getResource("/org/traincontrol/gui/resources/icons" + size + "/s88.gif"));

        return onWhite(size, size, g ->
        {
            java.awt.Graphics2D tile = (java.awt.Graphics2D) g.create();

            if (badge.getA() == Side.N || badge.getA() == Side.S) tile.rotate(Math.PI / 2, size / 2.0, size / 2.0);

            tile.drawImage(art, 0, 0, size, size, null);
            tile.dispose();

            new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(badge.getA(), badge.getB(), null)), 0, false, badge,
                false, false, false, null, true, null).paintBadgeOverRun(g, size, size);
        });
    }

    /**
     * The color a cross is drawn in, read off the cross alone: the commonest solid color where the badge differs from
     * a gray parking station's icon, which is what a station's cross is drawn over.
     */
    private static java.awt.Color crossColour(TileAnnotation.Badge b, int size) throws Exception
    {
        java.awt.image.BufferedImage with = painted(b, size), without = painted(plainBadge(true, false), size);

        java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();

        for (int x = 0; x < size; x++)
        {
            for (int y = 0; y < size; y++)
            {
                int argb = with.getRGB(x, y);

                if (argb == without.getRGB(x, y) || (argb >>> 24) < 200) continue;

                // not the white inside the circle, which says nothing about the color chosen
                if (PURE_WHITE.test(argb)) continue;

                counts.merge(argb & 0xFFFFFF, 1, Integer::sum);
            }
        }

        int best = -1, most = 0;

        for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet())
        {
            if (e.getValue() > most)
            {
                most = e.getValue();
                best = e.getKey();
            }
        }

        assertTrue(best >= 0, "the cross drew nothing apart from the block");

        return new java.awt.Color(best);
    }

    /** One badge on a road from W to E, painted over the run as the diagram does, on nothing. */
    private static java.awt.image.BufferedImage painted(TileAnnotation.Badge b, int size)
    {
        return onNothing(size, size, g -> new TileAnnotation(Arrays.asList(new TileAnnotation.Mark(Side.W, Side.E,
            null)), 0, false, b, false, false, false, null, true, null).paintBadgeOverRun(g, size, size));
    }

    /** An ordinary station badge, where only the two flags that decide its color vary. */
    private static TileAnnotation.Badge plainBadge(boolean parking, boolean shut)
    {
        return new TileAnnotation.Badge(true, false, false, parking, true, Side.W, Side.E, false, shut);
    }

    /** The color the mark is drawn in: the commonest solid pixel that is not the white the badge is lined with. */
    private static java.awt.Color markColour(TileAnnotation.Badge b, int size) throws Exception
    {
        // as the running diagram builds one: its road for the badge, and only restricted roads' arrows (`blockedOnly`),
        // which an open road has none of - the arrows are drawn over the badge (MT-710)
        java.awt.image.BufferedImage image = painted(b, size);

        java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();

        for (int x = 0; x < size; x++)
        {
            for (int y = 0; y < size; y++)
            {
                int argb = image.getRGB(x, y);

                // Solid pixels only: the antialiased fringe of a stroke is every shade between the
                // color and nothing, and counting it would make the answer depend on the shape.
                if ((argb >>> 24) < 200) continue;

                int rgb = argb & 0xFFFFFF;

                if (rgb == 0xFFFFFF) continue;

                counts.put(rgb, counts.containsKey(rgb) ? counts.get(rgb) + 1 : 1);
            }
        }

        int best = -1;
        int most = 0;

        for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet())
        {
            if (e.getValue() > most)
            {
                most = e.getValue();
                best = e.getKey();
            }
        }

        assertTrue(best >= 0, "the badge drew no solid colour at all, so there is nothing to compare");

        return new java.awt.Color(best);
    }

    /** One badge, painted on its own, for counting; `size` is the tile's edge in pixels. */
    private static java.awt.image.BufferedImage badgeAt(boolean station, boolean turns, boolean shut,
        int size) throws Exception
    {
        return badgeAt(station, turns, false, shut, size);
    }

    /**
     * The same, with parking said separately from shut: tests that vary only `shut` would otherwise pass just as well
     * against `isImpassable() { return parking; }`.  They share a color, so separating them changes no ink here.
     */
    private static java.awt.image.BufferedImage badgeAt(boolean station, boolean turns,
        boolean parking, boolean shut, int size) throws Exception
    {
        return painted(new TileAnnotation.Badge(station, station && turns, !station && turns, parking, true,
            Side.W, Side.E, false, shut), size);
    }

    /** How much of the tile the mark actually covers. */
    private static int inkOf(java.awt.image.BufferedImage image)
    {
        return support.Pixels.count(image, rgb -> (rgb >>> 24) > 8);
    }

    /** And a straight is still the middle of the square, which is the case that must not move. */
    @Test
    public void testAStraightKeepsTheMiddleOfTheSquare()
    {
        int size = 60;

        TileAnnotation straight = new TileAnnotation(
            Arrays.asList(new TileAnnotation.Mark(Side.W, Side.E, null)), 0, false,
            new TileAnnotation.Badge(true, false, false, false, true, Side.W, Side.E), false);

        int[] centre = straight.trackCentre(size, size);

        assertEquals(centre[0], 30, "a straight's track centre moved off the middle of the square");
        assertEquals(centre[1], 30, "a straight's track centre moved off the middle of the square");
    }

    /** A square with nothing known about its track falls back to the middle, rather than to a corner. */
    @Test
    public void testASquareWithNoRouteFallsBackToTheCentre()
    {
        TileAnnotation blank = new TileAnnotation(
            java.util.Collections.<TileAnnotation.Mark>emptyList(), 0, false, null, false);

        int[] centre = blank.trackCentre(60, 60);

        assertEquals(centre[0], 30, "a square with no route known should answer the middle");
        assertEquals(centre[1], 30, "a square with no route known should answer the middle");
    }

    /**
     * The EDITOR's traced path stops on the rail too (OB-026): `paintTraces` must start from `trackCentre`, not from
     * `{width / 2, height / 2}`.  Isolated by DIFFERENCE: the badge and arrows are also drawn near the rail.
     */
    @Test
    public void testTheEditorsTracedPathStopsOnTheRailOfABend()
    {
        int size = 60;

        java.awt.image.BufferedImage without = painted(bend(null), size);
        java.awt.image.BufferedImage with =
            painted(bend(Arrays.asList(new TileAnnotation.Trace(Side.N, null, true))), size);

        assertTrue(addedNear(with, without, 45, 15),
            "the traced path does not reach the rail. The editor's own line for a tested run still "
            + "stops at the tile centre on a bend, which is the defect OB-026 fixed in the run "
            + "overlay and left in its sibling (TD-4)");
    }

    /** A square whose track bends from N to E, with or without a traced run ending on it. */
    private TileAnnotation bend(java.util.List<TileAnnotation.Trace> traces)
    {
        return new TileAnnotation(
            Arrays.asList(new TileAnnotation.Mark(Side.N, Side.E, null)), 0, false,
            new TileAnnotation.Badge(true, false, false, false, true, Side.N, Side.E), false, true,
            false, traces, false, null);
    }

    /**
     * A running train is drawn as a locomotive, a standing one keeps the dot (FR-027).  Asserts ink in a ring the dot
     * cannot reach, not a pixel color (the artwork is a replaceable FILE); also proves the resource is on the
     * classpath.
     *
     * MUTATION: ICON_ONLY_WHILE_MOVING false fails the standing half; renaming running_train.png fails the moving half;
     * painting the icon for both fails the standing half.
     */
    @Test
    public void testAMovingTrainIsDrawnAsALocomotive()
    {
        int size = 40;

        java.awt.image.BufferedImage moving =
            painted(new TileOverlay(State.IDLE, true, true, null), size);

        java.awt.image.BufferedImage standing =
            painted(new TileOverlay(State.IDLE, true, false, null), size);

        // The dot is the program's dot across, so nothing it draws reaches a little more than its radius. The
        // icon is the program's icon across, so it fills most of the way to its own.
        int near = dotOn(size) / 2 + 3;
        int far = iconSideOn(size) / 2 - 1;

        int onMoving = inkInRing(moving, near, far);
        int onStanding = inkInRing(standing, near, far);

        assertTrue(onMoving > 0,
            "nothing is drawn outside the dot for a train that is running, so either the locomotive "
            + "icon was not painted or running_train.png is not on the classpath - TileOverlay falls "
            + "back to the dot without saying so, which makes a missing resource look like a feature "
            + "that was never switched on");

        assertEquals(onStanding, 0,
            "a train standing still was drawn with something bigger than the dot. Adam asked for the "
            + "locomotive while autonomy is running and NOT while stationary, and a marker that looks "
            + "the same either way answers the question it was added to answer with 'both'");
    }

    /**
     * How many pixels carry ink between two radii of the tile's center.  A ring rather than a point, so this asks "is
     * anything drawn out here" rather than betting on where a piece of a replaceable icon lands.
     */
    private int inkInRing(java.awt.image.BufferedImage image, int from, int to)
    {
        int centre = image.getWidth() / 2;
        int count = 0;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                double away = Math.hypot(x - centre, y - centre);

                if (away < from || away > to) continue;

                // Anything at all, transparent included: the images start empty, so a non-zero alpha
                // is ink somebody put there.
                if (((image.getRGB(x, y) >>> 24) & 0xFF) != 0) count++;
            }
        }

        return count;
    }

    /**
     * A square with a train running on it leaves its labels in front of it (OB-259): the panel paints every train after
     * all components (OB-159), and lifting the square would paint the address out, a tile being opaque.
     *
     * MUTATION: lift the square of a running train again.
     */
    @Test
    public void testASquareWithARunningTrainLeavesItsLabelsInFront() throws Exception
    {
        javax.swing.JPanel grid = new javax.swing.JPanel();

        org.traincontrol.gui.layout.LayoutLabel tile =
            new org.traincontrol.gui.layout.LayoutLabel(null, null, 30, null, false);

        javax.swing.JLabel address = new javax.swing.JLabel("16");

        grid.add(tile);
        grid.add(address);

        // What LayoutGrid does with an address label: to index 0, which is painted LAST and therefore on top.
        grid.setComponentZOrder(address, 0);

        assertTrue(grid.getComponentZOrder(tile) > grid.getComponentZOrder(address),
            "precondition: the tile does not start behind the address label");

        tile.setAutonomyOverlay(new TileOverlay(State.IDLE, true, true, null));

        settle();

        assertTrue(grid.getComponentZOrder(tile) > grid.getComponentZOrder(address), "a square with a train running on"
            + " it came in front of its address label and, being opaque, painted the number out - the train itself is"
            + " drawn above every component by the diagram's panel (OB-159), so nothing has to move (OB-259)");

        tile.setAutonomyOverlay(new TileOverlay(State.IDLE, true, false, null));

        settle();

        assertTrue(grid.getComponentZOrder(tile) > grid.getComponentZOrder(address),
            "the square is in front of its address label after its train stopped");
    }

    /**
     * Waits for anything already queued on the event thread.  The lift is posted, because the monitor publishes from
     * its own worker and container order is not thread-safe; an empty task run to completion says "everything before
     * me has happened".
     */
    private void settle() throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    /**
     * The locomotive is turned to face the way the train is going.  An overlay with a heading also draws the LINE, so
     * each heading is rendered moving and standing and the DIFFERENCE compared.  East and west must differ, and all
     * four carry about the same ink (a transform moves a picture rather than replacing it).
     *
     * MUTATION: ICON_FOLLOWS_TRAVEL false makes every heading identical.
     */
    @Test
    public void testTheLocomotiveFacesTheWayTheTrainIsGoing()
    {
        int size = 40;

        boolean[] east = iconOnly(Side.E, size);
        boolean[] west = iconOnly(Side.W, size);
        boolean[] north = iconOnly(Side.N, size);
        boolean[] south = iconOnly(Side.S, size);

        assertFalse(java.util.Arrays.equals(east, west),
            "a train going east and one going west are drawn with the locomotive pointing the same "
            + "way, so it is not being turned at all - half the trains on the layout face backwards");

        assertFalse(java.util.Arrays.equals(east, north),
            "a train going north is drawn exactly as one going east");

        assertFalse(java.util.Arrays.equals(north, south),
            "a train going north and one going south are drawn the same way, which is the pair a "
            + "reader is most likely to be trying to tell apart on a vertical run");

        int e = count(east);

        assertTrue(e > 0, "nothing distinguishes a moving train from a standing one at all");

        for (boolean[] other : new boolean[][] { west, north, south })
        {
            int n = count(other);

            // A tenth, which is room for what antialiasing does to a rotated shape and not room for a
            // different picture.
            assertTrue(Math.abs(n - e) * 10 <= e,
                "one heading draws " + n + " pixels where east draws " + e + ". That is not the same "
                + "locomotive turned around, which is what rotating and flipping means - it is a "
                + "different picture per direction, and it will not survive somebody replacing the "
                + "icon file");
        }
    }

    /**
     * Which pixels a MOVING train adds to a square, for a train heading a given way: the same overlay twice, moving and
     * standing, differenced.  Both draw the same line, so what is left is the locomotive rather than its path.
     */
    private boolean[] iconOnly(Side to, int size)
    {
        java.util.List<TileOverlay.Segment> along =
            Arrays.asList(new TileOverlay.Segment(null, to, State.ACTIVE));

        java.awt.image.BufferedImage moving =
            painted(new TileOverlay(State.ACTIVE, true, true, along), size);

        java.awt.image.BufferedImage standing =
            painted(new TileOverlay(State.ACTIVE, true, false, along), size);

        boolean[] differs = new boolean[size * size];

        for (int x = 0; x < size; x++)
        {
            for (int y = 0; y < size; y++)
            {
                differs[y * size + x] = moving.getRGB(x, y) != standing.getRGB(x, y);
            }
        }

        return differs;
    }

    private int count(boolean[] mask)
    {
        int total = 0;

        for (boolean one : mask)
        {
            if (one) total++;
        }

        return total;
    }

    private java.awt.image.BufferedImage painted(TileAnnotation annotation, int size)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        annotation.paint(g, size, size);

        g.dispose();

        return image;
    }

    /**
     * The same, for an overlay: TileAnnotation and TileOverlay share no interface, so this is the idea's second half.
     */
    private java.awt.image.BufferedImage painted(TileOverlay overlay, int size)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        // BOTH passes, because the diagram draws both (OB-159): the train is drawn in paintTrain() above the station
        // captions, so rendering only the first pass asks about half a square.
        overlay.paint(g, size, size);
        overlay.paintTrain(g, size, size, null);

        g.dispose();

        return image;
    }

    /**
     * Whether the second rendering added ink near a point that the first did not have, within three pixels: a stroked
     * line has width, and where its pixels fall depends on the join and the antialiasing.  The question is where the
     * line WENT.
     */
    private boolean addedNear(java.awt.image.BufferedImage with, java.awt.image.BufferedImage without,
        int x, int y)
    {
        for (int dx = -3; dx <= 3; dx++)
        {
            for (int dy = -3; dy <= 3; dy++)
            {
                int at = x + dx, down = y + dy;

                if (at < 0 || down < 0 || at >= with.getWidth() || down >= with.getHeight()) continue;

                if (with.getRGB(at, down) != without.getRGB(at, down)) return true;
            }
        }

        return false;
    }

    /**
     * A parked train is drawn as the locomotive a run draws, facing the way it stands, on top of its station in the
     * viewer: ink in the ring the dot cannot reach, and two facings drawn differently.
     *
     * MUTATION: leave a parked train out of the icon in `paintTrain`, or ignore its facing.
     */
    @Test
    public void testAParkedTrainIsDrawnAsALocomotiveFacingTheWayItStands()
    {
        int size = 40;

        java.awt.image.BufferedImage east = painted(TileOverlay.parked(Side.E), size);
        java.awt.image.BufferedImage west = painted(TileOverlay.parked(Side.W), size);

        assertTrue(inkInRing(east, dotOn(size) / 2 + 3, iconSideOn(size) / 2 - 1) > 0, "a parked train is drawn with nothing bigger than the dot, not as the"
            + " locomotive a run draws (Adam, 2026-10-01)");

        assertFalse(java.util.Arrays.equals(pixels(east), pixels(west)), "a parked train facing east and one facing"
            + " west are drawn the same way, so the icon does not face the way the train stands");
    }

    /**
     * A paused train is drawn gray (FR-117): none of the icon's black body is left black, and as much again is mid
     * gray.
     *
     * MUTATION: draw a paused train's icon as any other's.
     */
    @Test
    public void testAPausedTrainIsDrawnGrey()
    {
        int size = 60;

        java.awt.image.BufferedImage running = painted(TileOverlay.parked(Side.E), size);
        java.awt.image.BufferedImage paused = painted(TileOverlay.parked(Side.E).withPaused(true), size);

        int black = 0, blackPaused = 0, greyPaused = 0;

        for (int y = 0; y < size; y++)
        {
            for (int x = 0; x < size; x++)
            {
                if (isBlack(running.getRGB(x, y))) black++;
                if (isBlack(paused.getRGB(x, y))) blackPaused++;
                if (isMidGrey(paused.getRGB(x, y))) greyPaused++;
            }
        }

        assertTrue(black > 50, "precondition: a train that runs is drawn with " + black + " black pixels, too few to tell"
            + " its icon by");

        assertEquals(blackPaused, 0, "a paused train is drawn with " + blackPaused + " of the " + black + " black pixels a"
            + " train that runs has - its icon is not grey");

        assertTrue(greyPaused >= black / 2, "a paused train's icon has " + greyPaused + " mid-grey pixels where one that"
            + " runs has " + black + " black ones");
    }

    private static boolean isBlack(int argb)
    {
        int a = (argb >>> 24) & 0xFF, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;

        return a >= 200 && Math.max(r, Math.max(g, b)) < 70;
    }

    private static boolean isMidGrey(int argb)
    {
        int a = (argb >>> 24) & 0xFF, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;

        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));

        int paused = ProgramConstants.integer(TileOverlay.class, "PAUSED_GREY");

        return a >= 200 && min >= paused - 40 && max <= paused + 40 && max - min <= 20;
    }

    /**
     * A train parked with no path is published on the square it stands on, facing the way its Point faces; one holding
     * a path is left to the run's own mark (FR-027).
     *
     * MUTATION: drop the parked trains from `compute`.
     */
    @Test
    public void testAParkedTrainIsPublishedWhereItStands() throws Exception
    {
        Map<String, TileKey> tiles = new LinkedHashMap<>();

        tiles.put("West", key("main", 1, 1));
        tiles.put("East", key("main", 5, 1));

        Point west88 = new Point("West", false, null);
        Point east88 = new Point("East", false, null);

        org.traincontrol.base.Locomotive train = locomotive();

        west88.setLocomotive(train);

        StubLayout layout = new StubLayout();

        layout.points.add(west88);
        layout.points.add(east88);

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(layout, new LinkedHashMap<String, ReducedEdge>(), tiles, published);

        Map<String, Side> facings = new LinkedHashMap<>();

        facings.put("West", Side.W);

        monitor.setFacings(facings);

        // NOTHING RUNNING: the parked train is still marked
        monitor.refresh();

        assertEquals(published.size(), 1, "nothing was published about a train parked on the railway, so the diagram"
            + " shows no locomotive on its station (Adam, 2026-10-01)");

        TileOverlay parked = published.get(0).get(key("main", 1, 1));

        assertTrue(parked != null && parked.hasTrain() && parked.isParked(), "the square a train is parked on is not"
            + " marked as a parked train: " + published.get(0));

        assertEquals(parked.getFacing(), Side.W, "the parked train's mark does not face the way its Point faces");

        assertNull(published.get(0).get(key("main", 5, 1)), "an empty station was marked");

        // HOLDING A PATH, standing still: the locomotive where it stands, facing its way, not the dot (OB-317)
        layout.active.put(train, new ArrayList<Edge>());
        layout.standingAt = west88;

        monitor.refresh();

        TileOverlay held = published.get(published.size() - 1).get(key("main", 1, 1));

        assertTrue(held != null && held.hasTrain() && held.isParked() && !held.isMoving(), "a train holding a path,"
            + " standing still at its start, is not drawn as the locomotive standing there - the icon gave way to the dot"
            + " (OB-317): " + held);

        assertEquals(held.getFacing(), Side.W, "the train standing at its start does not face the way its Point faces");
    }

    /** Every pixel of an image, to compare two. */
    private static int[] pixels(java.awt.image.BufferedImage image)
    {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /**
     * A train setting its route up (every Point reserved, not yet under way) is not drawn parked on each of them.
     *
     * MUTATION: mark a train that holds a path as parked.
     */
    @Test
    public void testATrainSettingItsRouteUpIsNotDrawnParked() throws Exception
    {
        Map<String, TileKey> tiles = new LinkedHashMap<>();

        tiles.put("West", key("main", 1, 1));
        tiles.put("East", key("main", 5, 1));

        Point west88 = new Point("West", false, null);
        Point east88 = new Point("East", false, null);

        org.traincontrol.base.Locomotive train = locomotive();

        // RESERVED, both: the route being set up
        west88.setLocomotive(train);
        east88.setLocomotive(train);

        StubLayout layout = new StubLayout();

        layout.points.add(west88);
        layout.points.add(east88);
        layout.claiming.add(train);
        layout.standingAt = west88;

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(layout, new LinkedHashMap<String, ReducedEdge>(), tiles, published);

        monitor.refresh();

        Map<TileKey, TileOverlay> picture = published.isEmpty() ? new LinkedHashMap<TileKey, TileOverlay>()
            : published.get(published.size() - 1);

        // NOT ON THE FAR POINT OF THE ROUTE IT HAS RESERVED - asserted below, with the far tile drawn nothing

        // AND DRAWN ONCE, WHERE IT STANDS: as the locomotive standing there, not the dot (OB-317)
        TileOverlay where = picture.get(key("main", 1, 1));

        assertTrue(where != null && where.hasTrain() && where.isParked() && !where.isMoving(), "a train setting its route"
            + " up is not drawn as the locomotive standing where it stands (RSA18-C2, OB-317): " + picture);

        TileOverlay far = picture.get(key("main", 5, 1));

        assertFalse(far != null && far.hasTrain(), "a train setting its route up is drawn at the far end of it too: "
            + picture);
    }

    /**
     * A train the setup records on no Point is drawn parked there, facing its way: the error says it stands there, and
     * a diagram that drew nothing read the square free.
     *
     * MUTATION: leave the trains on no Point out of the picture.
     */
    @Test
    public void testATrainOnNoPointIsDrawnWhereItStands()
    {
        StubLayout layout = new StubLayout();

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(layout, new LinkedHashMap<String, ReducedEdge>(),
            new LinkedHashMap<String, TileKey>(), published);

        Map<TileKey, Side> nowhere = new LinkedHashMap<>();

        nowhere.put(key("main", 3, 1), Side.W);

        monitor.setTrainsOnNoPoint(nowhere);

        monitor.refresh();

        TileOverlay drawn = published.isEmpty() ? null : published.get(published.size() - 1).get(key("main", 3, 1));

        assertTrue(drawn != null && drawn.isParked() && drawn.getFacing() == Side.W, "a train on no Point is not drawn"
            + " parked, facing west, where the setup records it: " + drawn);
    }

    /**
     * A train's icon is drawn with a white halo so it reads as on top of the caption and badge; size unchanged.  The
     * icon has its own thin white rim, so read in from the edge the third layer is still white with the halo, dark
     * without.
     *
     * MUTATION: drop the halo.
     */
    @Test
    public void testATrainsIconHasAHalo()
    {
        int size = 60;

        org.traincontrol.automationui.TileOverlay overlay =
            org.traincontrol.automationui.TileOverlay.parked(org.traincontrol.automationui.TilePorts.Side.E);

        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        overlay.paintTrain(g, size, size, null);

        g.dispose();

        // How deep each painted pixel lies: 1 at the edge, counting in from the nearest unpainted one
        int[][] depth = new int[size][size];
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();

        for (int y = 0; y < size; y++)
        {
            for (int x = 0; x < size; x++)
            {
                if (((image.getRGB(x, y) >>> 24) & 0xFF) <= 128)
                {
                    depth[y][x] = 0;
                    queue.add(new int[] {x, y});
                }
                else
                {
                    depth[y][x] = Integer.MAX_VALUE;
                }
            }
        }

        while (!queue.isEmpty())
        {
            int[] at = queue.poll();

            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
            {
                int nx = at[0] + d[0], ny = at[1] + d[1];

                if (nx < 0 || ny < 0 || nx >= size || ny >= size) continue;

                if (depth[ny][nx] > depth[at[1]][at[0]] + 1)
                {
                    depth[ny][nx] = depth[at[1]][at[0]] + 1;
                    queue.add(new int[] {nx, ny});
                }
            }
        }

        int third = 0, white = 0;

        for (int y = 0; y < size; y++)
        {
            for (int x = 0; x < size; x++)
            {
                if (depth[y][x] != 3) continue;

                third++;

                java.awt.Color c = new java.awt.Color(image.getRGB(x, y), true);

                if (c.getRed() > 200 && c.getGreen() > 200 && c.getBlue() > 200) white++;
            }
        }

        assertTrue(third > 20, "precondition: no icon was drawn");

        assertTrue(white >= third * 0.8, "only " + white + " of the " + third + " pixels three in from the edge of a"
            + " train's icon are white - it has only the icon's own thin rim, no halo, and runs into the caption and the"
            + " badge under it");
    }

    /**
     * The halo is a little narrower at the large size than its share of the icon would make it (OB-329, MT-707): from
     * the edge in to the dark body, no more than 4 pixels at 60 and still 3 at 30.
     *
     * MUTATION: let the halo grow with the icon at the large size.
     */
    @Test
    public void testTheHaloIsNarrowerAtTheLargeSize()
    {
        int large = whiteBeforeTheBody(60);
        int small = whiteBeforeTheBody(30);

        assertTrue(large <= 4, "at 60 pixels the halo and rim reach " + large + " pixels past the icon's body, where Adam"
            + " asked for them a little narrower than the 5 they were (OB-329)");

        assertTrue(small >= 3, "at 30 pixels the halo and rim reach only " + small + " pixels past the icon's body - the"
            + " small size was to stay as it was (OB-329)");
    }

    /** From the left edge of a parked train's paint to its dark body, the median over the rows through its middle third. */
    private static int whiteBeforeTheBody(int size)
    {
        java.awt.image.BufferedImage image =
            new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        org.traincontrol.automationui.TileOverlay.parked(org.traincontrol.automationui.TilePorts.Side.E)
            .paintTrain(g, size, size, null);

        g.dispose();

        java.util.List<Integer> gaps = new java.util.ArrayList<>();

        for (int y = size / 3; y < size * 2 / 3; y++)
        {
            int painted = -1, body = -1;

            for (int x = 0; x < size && body < 0; x++)
            {
                int argb = image.getRGB(x, y);

                if (((argb >>> 24) & 0xFF) <= 128) continue;

                if (painted < 0) painted = x;

                int r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, b = argb & 0xFF;

                if (Math.max(r, Math.max(gr, b)) < 100) body = x;
            }

            if (painted >= 0 && body >= 0) gaps.add(body - painted);
        }

        assertFalse(gaps.isEmpty(), "precondition: no icon was drawn at " + size + " pixels");

        java.util.Collections.sort(gaps);

        return gaps.get(gaps.size() / 2);
    }

    /**
     * A paused train the railway stands on no Point is drawn gray there, as every other paused train is.
     *
     * MUTATION: draw the trains on no Point without asking whether they are paused, and this fails.
     */
    @Test
    public void testAPausedTrainOnNoPointIsDrawnGrey()
    {
        StubLayout layout = new StubLayout();

        final List<Map<TileKey, TileOverlay>> published = new ArrayList<>();

        DiagramMonitor monitor = monitorOf(layout, new LinkedHashMap<String, ReducedEdge>(),
            new LinkedHashMap<String, TileKey>(), published);

        Map<TileKey, Side> nowhere = new LinkedHashMap<>();

        nowhere.put(key("main", 3, 1), Side.W);
        nowhere.put(key("main", 6, 1), Side.E);

        monitor.setTrainsOnNoPoint(nowhere, java.util.Collections.singleton(key("main", 3, 1)));

        monitor.refresh();

        Map<TileKey, TileOverlay> picture = published.get(published.size() - 1);

        assertTrue(picture.get(key("main", 3, 1)) != null && picture.get(key("main", 3, 1)).isPaused(), "a paused train on"
            + " no Point is drawn as one that runs: " + picture.get(key("main", 3, 1)));

        assertFalse(picture.get(key("main", 6, 1)).isPaused(), "a train on no Point that is not paused is drawn paused");
    }

    /**
     * No frame draws a paused train on no Point as one that runs while the monitor is told which are paused (OB-343):
     * trains and paused set must be written together.  A race: a pass proves nothing by itself.
     *
     * MUTATION: write the trains, then empty the paused set before filling it.
     */
    @Test
    public void testNoFrameDrawsAPausedTrainOnNoPointWithoutItsGrey() throws Exception
    {
        StubLayout layout = new StubLayout();

        final java.util.concurrent.atomic.AtomicInteger bare = new java.util.concurrent.atomic.AtomicInteger();

        final TileKey greyed = key("main", 3, 1);

        final DiagramMonitor monitor = new DiagramMonitor(source(layout), new LinkedHashMap<String, ReducedEdge>(),
            new LinkedHashMap<String, TileKey>(), overlays ->
            {
                TileOverlay mark = overlays.get(greyed);

                if (mark != null && !mark.isPaused()) bare.incrementAndGet();
            });

        final Map<TileKey, Side> nowhere = new LinkedHashMap<>();

        nowhere.put(greyed, Side.W);
        nowhere.put(key("main", 6, 1), Side.E);

        final java.util.Set<TileKey> paused = java.util.Collections.singleton(greyed);

        monitor.setTrainsOnNoPoint(nowhere, paused);

        monitor.refresh();

        assertEquals(bare.get(), 0, "precondition: the first picture draws the paused train without its grey");

        final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);

        Thread frames = new Thread(() ->
        {
            while (going.get()) monitor.refresh();
        });

        frames.setDaemon(true);
        frames.start();

        try
        {
            for (long end = System.currentTimeMillis() + 10000, told = 0; bare.get() == 0 && told < 2000000
                && System.currentTimeMillis() < end; told++)
            {
                monitor.setTrainsOnNoPoint(nowhere, paused);
            }
        }
        finally
        {
            going.set(false);

            frames.join(5000);
        }

        assertEquals(bare.get(), 0, "a frame drew the paused train on no Point without its grey while the monitor was told"
            + " which trains are paused");
    }

    /**
     * A double-curve sensor's arrival chevrons keep off its direction arrows and each other (MT-714): each is pushed
     * away from its OWN curve.  Its ways in are its contact curve's two ends (D487 A), open, barred or mixed.
     *
     * MUTATION: push the chevrons the fixed way round again, and this fails.
     */
    @Test
    public void testADoubleCurvesArrivalArrowsKeepOffItsArrowsAndEachOther()
    {
        for (int size : new int[] {30, 60})
        {
            for (int orientation = 0; orientation < 4; orientation++)
            {
                List<org.traincontrol.automationui.TilePorts.Route> roads = org.traincontrol.automationui.TilePorts.ports(
                    componentType.FEEDBACK_DOUBLE_CURVE, orientation, 0);

                org.traincontrol.automationui.TilePorts.Route contact = org.traincontrol.automationui.TilePorts.contactRoad(
                    componentType.FEEDBACK_DOUBLE_CURVE, orientation);

                for (int open = 0; open < 4; open++)
                {
                    List<TileAnnotation.Arrival> every = Arrays.asList(new TileAnnotation.Arrival(contact.getA(),
                        (open & 1) == 1), new TileAnnotation.Arrival(contact.getB(), (open & 2) == 2));

                    // the arrows: every side's, both ways shown; the chevrons: drawn over roads that say nothing
                    boolean[][] arrows = ink(new TileAnnotation(marksOf(roads, TileGraph.Direction.TOWARD_A), -1, false,
                        null, false, true, false, null, false, null), size);

                    boolean[][] chevrons = ink(chevronsOn(roads, every), size);

                    int over = 0, chevronInk = 0;

                    for (int x = 0; x < size; x++)
                    {
                        for (int y = 0; y < size; y++)
                        {
                            if (!chevrons[x][y]) continue;

                            chevronInk++;

                            if (arrows[x][y]) over++;
                        }
                    }

                    assertTrue(chevronInk > 0, "precondition: no chevrons drawn at " + size + " pixels");

                    assertTrue(over <= chevronInk / 50, "the double curve's arrival chevrons, turned " + orientation + ", "
                        + every + ", at " + size + " pixels lie over its direction arrows: " + over + " of their "
                        + chevronInk + " pixels (D487 A: its station is its contact curve only) - Adam: \"when a double"
                        + " curve with a s88 has arrival directions set, the arrow icons may overlap\"");

                    int alone = 0;

                    for (TileAnnotation.Arrival one : every)
                    {
                        boolean[][] single = ink(chevronsOn(roads, Arrays.asList(one)), size);

                        for (boolean[] column : single) for (boolean on : column) if (on) alone++;
                    }

                    assertTrue(chevronInk >= alone * 0.97, "the double curve's two arrival chevrons, turned " + orientation
                        + ", " + every + ", at " + size + " pixels lie over each other: " + chevronInk + " pixels drawn"
                        + " together against " + alone + " one at a time (D487 A: its station is its contact curve only)");
                }
            }
        }
    }

    /** These roads, each one-way or both ways. */
    private static List<TileAnnotation.Mark> marksOf(List<org.traincontrol.automationui.TilePorts.Route> roads,
        TileGraph.Direction direction)
    {
        List<TileAnnotation.Mark> marks = new ArrayList<>();

        for (org.traincontrol.automationui.TilePorts.Route road : roads)
        {
            marks.add(new TileAnnotation.Mark(road.getA(), road.getB(), direction));
        }

        return marks;
    }

    /** Only these arrivals' chevrons: the roads open both ways, which the track diagram draws no arrow for. */
    private static TileAnnotation chevronsOn(List<org.traincontrol.automationui.TilePorts.Route> roads,
        List<TileAnnotation.Arrival> arrivals)
    {
        return new TileAnnotation(marksOf(roads, TileGraph.Direction.BOTH), -1, false, null, false, true, false, null, true,
            arrivals);
    }

    /** Which pixels of a white square this annotation draws on. */
    private static boolean[][] ink(TileAnnotation annotation, int size)
    {
        java.awt.image.BufferedImage shot = onWhite(size, size, g -> annotation.paint(g, size, size));

        boolean[][] on = new boolean[size][size];

        for (int x = 0; x < size; x++)
        {
            for (int y = 0; y < size; y++)
            {
                on[x][y] = (shot.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF;
            }
        }

        return on;
    }

    /**
     * A side trains may arrive by is marked as large as one they may not (OB-607): the yellow triangle reaches as far
     * as the gray chevron's stroke, on a diagram square and in the station picture, at every size and at 150%.  Strokes
     * are left unsnapped (`STROKE_PURE`), so the renderer's rounding of the gray stroke is not what is measured.
     *
     * MUTATION: in `TileAnnotation.paintArrival`, fill and edge the bare triangle again and this fails.
     */
    @Test
    public void testAnAllowedArrivalIsAsLargeAsABarredOne()
    {
        for (double scale : new double[] {1, 1.5})
        {
            for (int size = 20; size <= 60; size += 4)
            {
                final int span = size;

                for (Side side : Side.values())
                {
                    double[][] marks = new double[2][];

                    for (int i = 0; i < 2; i++)
                    {
                        TileAnnotation square = new TileAnnotation(null, -1, false, null, false, false, false, null, false,
                            Arrays.asList(new TileAnnotation.Arrival(side, i == 0)));

                        marks[i] = extent(scale, span, g -> square.paint(g, span, span));
                    }

                    assertSameSize(marks, "on a " + size + "-pixel square at " + scale + "x, side " + side);

                    double[] heading = {side == Side.W ? 1 : side == Side.E ? -1 : 0,
                        side == Side.N ? 1 : side == Side.S ? -1 : 0};

                    for (int i = 0; i < 2; i++)
                    {
                        boolean allowed = i == 0;

                        marks[i] = extent(scale, span, g -> TileAnnotation.paintArrival(g,
                            TileAnnotation.arrivalShape(span / 2.0, span / 2.0, heading,
                                new double[] {-heading[1], heading[0]}, span), allowed, span));
                    }

                    assertSameSize(marks, "in the station picture at " + size + " at " + scale + "x, from " + side);
                }
            }
        }
    }

    /** Allowed (first) and barred arrival marks' widths and heights agree within a pixel. */
    private static void assertSameSize(double[][] marks, String where)
    {
        assertTrue(marks[1][0] > 0, "precondition: no barred arrival mark drawn " + where);

        assertTrue(Math.abs(marks[0][0] - marks[1][0]) <= 1 && Math.abs(marks[0][1] - marks[1][1]) <= 1,
            String.format("the allowed arrival is %.1f x %.1f pixels and the barred one %.1f x %.1f %s - Adam: \"can we"
            + " make the yellow (incoming trains allowed) arrow be the same size as the gray one?\"", marks[0][0],
            marks[0][1], marks[1][0], marks[1][1], where));
    }

    /**
     * How wide and high a painting on a clear square is, to a fraction of a pixel: each column's (row's) most covered
     * pixel counts its coverage.
     */
    private static double[] extent(double scale, int size, java.util.function.Consumer<java.awt.Graphics2D> painting)
    {
        int side = (int) Math.ceil(size * scale);

        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(side, side,
            java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);
            g.scale(scale, scale);

            painting.accept(g);
        }
        finally
        {
            g.dispose();
        }

        double[] extent = new double[2];

        for (int a = 0; a < side; a++)
        {
            int column = 0, row = 0;

            for (int b = 0; b < side; b++)
            {
                column = Math.max(column, image.getRGB(a, b) >>> 24);
                row = Math.max(row, image.getRGB(b, a) >>> 24);
            }

            extent[0] += column / 255.0;
            extent[1] += row / 255.0;
        }

        return extent;
    }

    /**
     * Each way into a station is marked at its own end of the track (OB-607, Adam on D487: "can we rearrange arrows so
     * that the confusing view of G and H isn't possible?"): in a quarter of the square on that side, no two in one
     * quarter or over each other, and none over the station's mark.  Every station shape and turn (a double curve's
     * station is its contact curve, D487 A), every way in open or barred alone and both, at 30 and 60 pixels, with no
     * direction arrows (the editor's Arrivals and None views), every road's arrows (Show All) and the track diagram's.
     *
     * MUTATION: in `TileAnnotation.offsetCollidesWithTrack`, know the track from the arrows alone again, and this fails.
     */
    @Test
    public void testEachWayInIsMarkedAtItsOwnEnd() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (StationSquare square : StationSquare.every())
        {
            boolean[][] badge = square.badgeInk();

            for (int view = 0; view < 3; view++)
            {
                for (List<TileAnnotation.Arrival> ways : square.waysIn())
                {
                    int alone = 0, over = 0;
                    List<String> quarters = new ArrayList<>();

                    for (TileAnnotation.Arrival way : ways)
                    {
                        double[] middle = new double[3];
                        boolean[][] ink = square.ink(view, Arrays.asList(way));

                        for (int x = 0; x < square.size; x++)
                        {
                            for (int y = 0; y < square.size; y++)
                            {
                                if (!ink[x][y]) continue;

                                middle[0] += x;
                                middle[1] += y;
                                middle[2]++;

                                if (badge[x][y]) over++;
                            }
                        }

                        alone += (int) middle[2];

                        String quarter = (middle[1] / middle[2] < square.size / 2.0 ? "N" : "S")
                            + (middle[0] / middle[2] < square.size / 2.0 ? "W" : "E");

                        if (!quarter.contains(way.getSide().name()) || quarters.contains(quarter))
                        {
                            wrong.add(square + ", view " + view + ", " + ways + ": " + way + " in the " + quarter
                                + " quarter, after " + quarters);
                        }

                        quarters.add(quarter);
                    }

                    int together = count(square.ink(view, ways));

                    if (over > 0) wrong.add(square + ", view " + view + ", " + ways + ": " + over + " pixels over the badge");

                    if (together < alone * 0.97)
                    {
                        wrong.add(square + ", view " + view + ", " + ways + ": " + together + " pixels together against "
                            + alone + " one at a time");
                    }
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a way in is not marked at its own end of the track, apart from the others and the"
            + " station's mark - Adam: \"can we rearrange arrows so that the confusing view of G and H isn't possible?\"\n  "
            + String.join("\n  ", wrong.subList(0, Math.min(8, wrong.size()))) + "\n  (" + wrong.size() + " in all)");
    }

    /**
     * No way into a station lies on its rail (OB-607, D490 A: arrows step off the rail in every view), on the same
     * squares, ways in and views as `testEachWayInIsMarkedAtItsOwnEnd`: none visibly changes a pixel inside the track
     * art (one whose neighbors are all track too), so touching the rail's edge is allowed and lying on it is not.
     *
     * MUTATION: put a straight's way in a quarter of the square from its middle again, and this fails.
     */
    @Test
    public void testNoWayInLiesOnItsRail() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (StationSquare square : StationSquare.every())
        {
            for (int view = 0; view < 3; view++)
            {
                for (List<TileAnnotation.Arrival> ways : square.waysIn())
                {
                    boolean[][] ink = square.ink(view, ways);
                    int on = 0;

                    for (int x = 0; x < square.size; x++)
                    {
                        for (int y = 0; y < square.size; y++) if (ink[x][y] && square.insideTheRail(x, y)) on++;
                    }

                    if (on > 0) wrong.add(square + ", view " + view + ", " + ways + ": " + on + " pixels");
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a way in lies on its station's rail - Adam's ruling D490 A: arrows step off the"
            + " rail in every view\n  " + String.join("\n  ", wrong.subList(0, Math.min(8, wrong.size()))) + "\n  ("
            + wrong.size() + " in all)");
    }

    private static int count(boolean[][] pixels)
    {
        int n = 0;

        for (boolean[] column : pixels) for (boolean on : column) if (on) n++;

        return n;
    }

    /** A station square drawn over its own track art, as a station of its contact road (D487 A). */
    private static final class StationSquare
    {
        final int size;
        final String name;
        final List<org.traincontrol.automationui.TilePorts.Route> roads;
        final org.traincontrol.automationui.TilePorts.Route road;
        final TileAnnotation.Badge badge;
        final boolean curved;
        final java.awt.image.BufferedImage art;

        StationSquare(componentType type, int orientation, int size) throws java.io.IOException
        {
            this.size = size;
            this.name = type + " turned " + orientation + " at " + size;
            this.roads = org.traincontrol.automationui.TilePorts.ports(type, orientation, 0);
            this.road = type == componentType.FEEDBACK_DOUBLE_CURVE
                ? org.traincontrol.automationui.TilePorts.contactRoad(type, orientation) : roads.get(0);
            this.badge = new TileAnnotation.Badge(true, false, false, false, true, road.getA(), road.getB());
            this.curved = type != componentType.FEEDBACK;
            this.art = org.traincontrol.base.LayoutDiagramComponent.toBufferedImage(
                new org.traincontrol.base.LayoutDiagramComponent(type, 2, 3, orientation, 0, 12, 11,
                    org.traincontrol.base.Accessory.accessoryDecoderType.MM2).getImage(size, true));
        }

        /** Straight, curve and double curve, each turned every way, at 30 and 60 pixels. */
        static List<StationSquare> every() throws java.io.IOException
        {
            List<StationSquare> all = new ArrayList<>();

            for (componentType type : new componentType[] {componentType.FEEDBACK, componentType.FEEDBACK_CURVE,
                componentType.FEEDBACK_DOUBLE_CURVE})
            {
                for (int orientation = 0; orientation < 4; orientation++)
                {
                    for (int size : new int[] {30, 60}) all.add(new StationSquare(type, orientation, size));
                }
            }

            return all;
        }

        /** Each end of the road alone, open and barred, and both together, open, barred and mixed. */
        List<List<TileAnnotation.Arrival>> waysIn()
        {
            List<List<TileAnnotation.Arrival>> all = new ArrayList<>();

            for (int open = 0; open < 4; open++)
            {
                TileAnnotation.Arrival a = new TileAnnotation.Arrival(road.getA(), (open & 1) == 1);
                TileAnnotation.Arrival b = new TileAnnotation.Arrival(road.getB(), (open & 2) == 2);

                all.add(Arrays.asList(a, b));

                // each end alone: A open and barred, then B
                all.add(Arrays.asList(new TileAnnotation.Arrival(open < 2 ? road.getA() : road.getB(), open % 2 == 1)));
            }

            return all;
        }

        /**
         * The square as a view draws it: 0 with no arrows (the editor's Arrivals and None views), 1 every road's
         * arrows (Show All), 2 the track diagram's, which draws only what is restricted.
         */
        java.awt.image.BufferedImage drawn(int view, List<TileAnnotation.Arrival> ways)
        {
            TileAnnotation annotation = new TileAnnotation(view == 0 ? null : marksOf(roads, view == 1
                ? TileGraph.Direction.TOWARD_A : TileGraph.Direction.BOTH), -1, false, badge, false, curved, false, null,
                view == 2, ways);

            return onWhite(size, size, g ->
            {
                g.drawImage(art, 0, 0, null);
                annotation.paint(g, size, size);
            });
        }

        /** The pixels these ways in visibly change, by more than a quarter in a color. */
        boolean[][] ink(int view, List<TileAnnotation.Arrival> ways)
        {
            java.awt.image.BufferedImage with = drawn(view, ways), without = drawn(view, null);
            boolean[][] on = new boolean[size][size];

            for (int x = 0; x < size; x++)
            {
                for (int y = 0; y < size; y++)
                {
                    int a = with.getRGB(x, y), b = without.getRGB(x, y);

                    for (int shift = 0; shift < 24; shift += 8)
                    {
                        on[x][y] |= Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)) > 64;
                    }
                }
            }

            return on;
        }

        /** The station's own mark: its blue pixels, drawn alone. */
        boolean[][] badgeInk()
        {
            java.awt.image.BufferedImage drawn = onWhite(size, size, g -> new TileAnnotation(null, -1, false, badge,
                false, curved, false, null, false, null).paint(g, size, size));
            boolean[][] on = new boolean[size][size];

            for (int x = 0; x < size; x++)
            {
                for (int y = 0; y < size; y++)
                {
                    java.awt.Color c = new java.awt.Color(drawn.getRGB(x, y));

                    on[x][y] = c.getBlue() > c.getRed() + 60;
                }
            }

            return on;
        }

        /** Whether this pixel and the eight round it are track: dark and solid in the art. */
        boolean insideTheRail(int x, int y)
        {
            for (int i = x - 1; i <= x + 1; i++)
            {
                for (int j = y - 1; j <= y + 1; j++)
                {
                    if (i < 0 || j < 0 || i >= size || j >= size) continue;

                    int rgb = art.getRGB(i, j);

                    if (rgb >>> 24 < 128 || Math.max(rgb >> 16 & 0xFF, Math.max(rgb >> 8 & 0xFF, rgb & 0xFF)) >= 200)
                    {
                        return false;
                    }
                }
            }

            return true;
        }

        @Override
        public String toString()
        {
            return name;
        }
    }
}
