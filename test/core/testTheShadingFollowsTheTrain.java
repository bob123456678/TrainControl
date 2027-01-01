package core;

import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JComponent;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.CoveredMarks;
import support.Railway;
import support.Rendered;
import support.RepaintRecorder;
import support.Settle;
import support.TileLengths;

/**
 * A train runs to the next station and back, and the diagram's gray wash follows it (OB-180).  A test asserting only
 * on the model passes with the defect present or repaired, so this one goes all the way to the ICONS: every tile is
 * PAINTED and looked at (MT-309), and the redraw itself is asked about (`support.RepaintRecorder`).
 *
 * The fixture is Adam's own railway in a sandbox copy (OB-111), never the folder itself.  The train is driven by
 * `executePath`, not `runLocomotives`, whose threads pick their own destinations and raced with the test.
 *
 * @author Adam
 */
public class testTheShadingFollowsTheTrain
{
    /** Every tile measured the same; one, so a four-unit train covers its own square and three behind it (OB-278). */
    private static final int TILE_LENGTH = 1;

    /** Short, so the tail reaches a segment or two back; set here, as the operator may edit the database's value. */
    private static final int TRAIN_LENGTH = 4;

    /** How long a leg may take before it is called wedged rather than waited for. */
    private static final long LEG_MS = 90000;

    private static Railway window;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Layout layout;

    private static boolean simulatingWas;

    private static Locomotive train;
    private static Integer trainLengthWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        simulatingWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111), in a window, because the defect is in the drawing.
        window = Railway.open("live-snapshot");

        // The station echoes back the accessory commands a path configuration waits for.
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        ui = window.ui;

        // The window's OWN session, over the model's own pages: a second parse leaves every switch without an accessory
        // and the railway in fragments (`LayoutSandbox.wiredPages`).
        session = window.session();

        assertNotNull(session, "the sandbox copy holds no autonomy setup, so there is no railway to run");

        // ON THE EVENT THREAD, because the window rebuilds this same session from there and `AutonomySession.rebuild`
        // is not safe against two of them at once.
        Components.run(() ->
        {
            // Every tile: almost nothing here carries a length, and the tail walk stops at the first without one.
            TileLengths.measureEveryTileAs(session, TILE_LENGTH);

            // AND NO STATION'S SIZE: the round trip was refused by BottomInner's maximum, a rule about the number typed.
            session.lengths().clearEveryMaxTrainLength();
        });

        window.model.parseAuto(session.buildConfiguration());

        layout = window.model.getAutoLayout();

        assertNotNull(layout, "the setup did not build, so there is no railway to run a train on");

        // AT A STATION AUTONOMY MAY CHOOSE: one it does not choose is drawn gray (MT-492), which a test of the shading
        // cannot tell from shading.
        train = CoveredMarks.leaveOneTrainThatCovers(layout, TRAIN_LENGTH, Point::isAutoDestination);

        assertNotNull(train, "no locomotive is standing on this railway, so nothing can be shaded");

        trainLengthWas = train.getTrainLength();

        train.setTrainLength(TRAIN_LENGTH);

        layout.setSimulate(true);
        Settle.simulate(layout);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = simulatingWas;

        if (layout != null) layout.stopLocomotives();

        // PUT BACK: a length this test chose is not a measurement of his train.
        if (train != null) train.setTrainLength(trainLengthWas == null ? 0 : trainLengthWas);

        if (window != null) window.close();
    }

    /**
     * The whole journey: standing, away, and home again, with the icons checked at each stop.  One method, since these
     * are stages of one run and TestNG does not promise the order.  Stage 4 compares two returns rather than the start,
     * because the tail is on DIFFERENT track the second time.
     *
     * MUTATIONS: deleting the `repaintTheWashWhereItChanged(...)` call from `CoveredTrackView.workOutCoveredTrack`
     * fails stage 2's screen assertion while every model-level assertion still passes (the defect exactly); making it
     * take the intersection of the COVERED sets rather than their symmetric difference leaves this green (the blocked
     * half's own difference redraws the square); making `Layout.edgesCoveredByStandingTrains` keep the departed train's
     * edges fails stage 2's model assertion; leaving `arrivedFrom` set on the square a train drove away from fails
     * stage 4.
     */
    @Test
    public void testTheWashLeavesTheOldStationAndComesBackWithTheTrain() throws Exception
    {
        // ---------------------------------------------------------------- 1. standing at home

        Point home = layout.getLocomotiveLocation(train);

        Set<TileKey> atHome = washAsDrawn();

        assertFalse(atHome.isEmpty(),
            "nothing at all is shaded with " + train.getName() + " standing at " + home.getName()
            + " and every tile measured at " + TILE_LENGTH + ". The tail walk is not reaching any"
            + " measured segment, so every assertion below would be about an empty set and this test"
            + " would prove nothing");

        Map<TileKey, LayoutLabel> homeTiles = CoveredMarks.tilesOn(ui, atHome);

        assertFalse(homeTiles.isEmpty(),
            "none of the shaded squares " + atHome + " has a tile on the diagram, so there is nothing"
            + " the operator could have seen greyed and nothing this test can check");

        assertWashed(homeTiles, "covered with " + train.getName() + " at " + home.getName() + ", and nothing below can"
            + " tell the wash being TAKEN OFF from its never having been put on");

        // ---------------------------------------------------------------- 2. away to the next station

        // FROM HERE THE TILES ARE ASKED WHAT THE SCREEN SHOWS (issue 19): every one of them was just drawn with the wash, and
        // a window on screen draws one again only when something asks it to.  `showsTheTrainMark` paints the label afresh,
        // which answers right whether or not anything asked - so the repaints asked for are written down from here.
        List<Edge> outward;

        Set<TileKey> atNext;

        Set<JComponent> redrawn;

        try (RepaintRecorder screen = RepaintRecorder.install())
        {
            outward = Settle.driveToTheNextStation(layout, train, LEG_MS);

            assertNotNull(outward, "the train never left " + home.getName());

            atNext = washAsDrawn();

            redrawn = screen.dirtied();
        }

        Point next = layout.getLocomotiveLocation(train);

        // THE MODEL: the old squares are no longer covered.
        for (TileKey wasCovered : atHome)
        {
            assertFalse(CoveredMarks.covers(ui, wasCovered),
                "the square " + wasCovered + " is still reported as covered although " + train.getName()
                + " has driven from " + home.getName() + " to " + next.getName() + ". The tail is being"
                + " left behind on the track it used to lie across");
        }

        // AND THE SCREEN, WHICH IS THE DEFECT (OB-180): the model was right before the fix as well as after, and the
        // icons were stale either way, because a tile is only redrawn when its own accessory, feedback or route
        // changes.  AS THE SCREEN SHOWS IT (issue 19): a tile nothing asked to repaint still shows the wash it was
        // drawn with in stage 1.
        for (TileKey square : homeTiles.keySet())
        {
            boolean asked = redrawn.contains(homeTiles.get(square));

            assertTrue(asked && !Rendered.showsTheTrainMark(homeTiles.get(square)),
                "the square " + square + " (covered roads now " + ui.coveredRoutesAt(square)
                + ", home " + home.getName() + ", covered at home " + atHome + ", "
                + (asked ? "redrawn" : "never asked to redraw") + ")"
                + " behind where " + train.getName() + " used to stand is still drawn greyed"
                + " after it has run to " + next.getName() + ". The railway knows the track is clear"
                + " and the diagram is still telling the operator it is blocked - which is OB-180"
                + " itself: \"its former shaded icons are not reset\"");
        }

        // AND THE WASH WENT SOMEWHERE, so the assertion above is not passing because nothing is ever
        // shaded any more.
        assertFalse(atNext.isEmpty(),
            "the train is standing at " + next.getName() + " and shading nothing at all, so the"
            + " assertions above are satisfied by the feature having stopped working rather than by"
            + " the wash having moved with the train");

        assertWashed(CoveredMarks.tilesOn(ui, atNext), "one the train is now lying across, so the redraw takes"
            + " the wash off and never puts it on - one half of the symmetric difference");

        // ---------------------------------------------------------------- 3. home again, the baseline

        // THE SAME TWO PATHS FROM HERE ON: `bfs` asks about the graph, which does not change, so anything different about
        // the second circuit is the running.
        List<Edge> back = layout.bfs(next, home, null);

        assertDriven(back, home, "first return");

        Set<TileKey> afterOneCircuit = washAsDrawn();

        assertFalse(afterOneCircuit.isEmpty(),
            "the train is home from " + next.getName() + " and shading nothing at all, so the round"
            + " trip below would be comparing one empty set with another");

        assertNotNull(home.getArrivedFrom(),
            "the arrival did not record which way the train came in, so its tail is on track nothing"
            + " can name and the second circuit has nothing stable to reproduce");

        Map<TileKey, LayoutLabel> baseline = CoveredMarks.tilesOn(ui, afterOneCircuit);

        // ---------------------------------------------------------------- 4. the same circuit again

        assertDriven(outward, next, "second outward");

        // AND THE WASH LEFT HOME AGAIN, as in stage 2: a second circuit that never moved the shading would satisfy the
        // comparison below by nothing ever changing.
        assertNotEquals(washAsDrawn(), afterOneCircuit,
            "the shading did not change when the train left " + home.getName() + " for the second"
            + " time, so the comparison below is between two identical do-nothings");

        assertDriven(back, home, "second return");

        Set<TileKey> afterTwoCircuits = washAsDrawn();

        assertEquals(afterTwoCircuits, afterOneCircuit,
            "the same train has driven the same circuit twice and come to rest in the same place both"
            + " times, and the shading is different. The wash has to be a function of where trains are"
            + " STANDING - if driving a lap can leave it changed then part of what is on the screen is"
            + " a residue of where the train has been, which is the family OB-180 belongs to."
            + " After one lap: " + afterOneCircuit + " after two: " + afterTwoCircuits);

        assertWashed(baseline, "covered again now the train has returned, so the covered set came back to what it was and"
            + " the tiles did not: they are drawn clear while the railway holds them blocked");
    }

    /** Every one of these tiles is drawn with the wash; `each` says what the railway says of its square. */
    private static void assertWashed(Map<TileKey, LayoutLabel> tiles, String each) throws Exception
    {
        for (TileKey square : tiles.keySet())
        {
            assertTrue(Rendered.showsTheTrainMark(tiles.get(square)), "the square " + square + " (covered roads "
                + ui.coveredRoutesAt(square) + ") is drawn without the wash, and it is " + each);
        }
    }

    /** Drives this leg, and it ends where it should. */
    private static void assertDriven(List<Edge> leg, Point to, String which) throws Exception
    {
        assertTrue(Settle.drive(layout, train, leg, LEG_MS), "the train would not run the " + which + " leg, to "
            + to.getName() + ". Layout says: " + Layout.getLastError());

        assertEquals(layout.getLocomotiveLocation(train), to,
            "the " + which + " leg reported success and the train is not at " + to.getName());
    }

    /**
     * Recomputes the wash the way the window does (`refreshCoveredTrack`, whose `finally` holds the redraw this test
     * exists for), waits for the tiles to catch up, and returns the squares the railway says are covered.
     */
    private static Set<TileKey> washAsDrawn() throws Exception
    {
        CoveredMarks.refresh(ui);

        // The labels repaint themselves through invokeLater
        Components.drain(1);

        return session.covered().routesCoveredByStandingTrains(layout).keySet();
    }
}
