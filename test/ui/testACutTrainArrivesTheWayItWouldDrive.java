package ui;

import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Railway;
import static support.StandingTrain.squareNamed;

/**
 * A cut train is pasted facing the way it would arrive if it drove there, and stands on that copy (Adam, OB-270;
 * MT-368).
 *
 * On the frozen railway with BottomMainA's east bar lifted: the claim needs two copies facing opposite ways, and a
 * square with one placeable copy has one answer however the paste reasons.
 *
 * Driven through the window's own key door: a real Control+X over BottomSecondary, then Control+V over BottomMainA.
 *
 * @author Adam
 */
public class testACutTrainArrivesTheWayItWouldDrive
{
    private static final String OUR_TRAIN = "cut and paste probe";

    private static Railway railway;
    private static AutonomySession session;
    private static Layout layout;

    private static TileKey mainA;
    private static TileKey secondary;

    private static Locomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the paste door belongs to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        railway = Railway.open("live-snapshot");

        session = railway.session();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        mainA = squareNamed(session, "BottomMainA");
        secondary = squareNamed(session, "BottomSecondary");

        // BOTTOMMAINA WITH BOTH PLAIN COPIES PLACEABLE AGAIN - see the class comment.
        Components.run(() -> session.stations().setBarredArrivals(mainA, java.util.Collections.<Side>emptySet()));

        // NOTHING OF HIS STANDING ABOUT, so the walk and the landing are about this class's train alone.
        layout = LayoutSandbox.builtWithNoTrains(railway.model, session);

        train = railway.model.newMM2Locomotive(OUR_TRAIN, 2395);

        assertNotNull(train, "could not create this class's train");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);

        if (railway == null) return;

        try
        {
            railway.model.deleteLoc(OUR_TRAIN);
        }
        finally
        {
            railway.close();
        }
    }

    /**
     * The fixture: BottomMainA has two copies a train may stand on, facing opposite ways.
     */
    @Test
    public void testBottomMainAHoldsBothHeadings()
    {
        Map<String, Side> placeable = placeableCopiesOf(mainA);

        assertTrue(placeable.containsValue(Side.E) && placeable.containsValue(Side.W),
            "BottomMainA's copies a train may stand on are " + placeable + " - with one heading there, the paste has"
            + " one answer whatever it reasons, and this class cannot fail");
    }

    /**
     * Cut going west at BottomSecondary, pasted on BottomMainA: it stands facing east, and the setup says east.
     *
     * MUTATION: dropping the walk from the cut square - the paste keeping the heading it was cut with - lands it
     * facing west; dropping the copy choice leaves it on whichever copy came first while the record says east.
     */
    @Test(dependsOnMethods = "testBottomMainAHoldsBothHeadings")
    public void testACutTrainGoingWestLandsFacingEast() throws Exception
    {
        final Point from = theWestboundCopyOfBottomSecondary();

        Components.run(() -> layout.moveLocomotive(OUR_TRAIN, from.getName(), false));

        assertTrue(layout.getLocomotiveLocation(train) != null, "the train could not be put on BottomSecondary");

        // CONTROL+X, through the door.
        assertEquals(gesture(secondary, KeyEvent.VK_X), Boolean.TRUE, "Control+X over BottomSecondary was not taken");

        assertNull(layout.getLocomotiveLocation(train), "Control+X left the train on the railway, so this is not a cut");

        // GOING WEST, as he described it: the heading the cut remembered.  Set here rather than read, because what
        // the claim is about is a train cut facing west - and west is also the heading BottomMainA's westbound copy
        // holds, which is exactly what let the cut heading through.
        MainWindow.setCutFacing(railway.ui, Side.W);

        // CONTROL+V, with every question answered so nothing waits for a person.
        List<Side> sides = session.stations().unbarredArrivalSides(mainA);

        MainWindow.answerThePlacement(sides == null || sides.isEmpty() ? null : sides.get(0).name(), null,
            TailCrossedPrompt.DISMISSED);

        assertEquals(gesture(mainA, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainA was not taken");

        Point standing = layout.getLocomotiveLocation(train);

        assertNotNull(standing, "the paste put the train nowhere");

        assertEquals(session.stations().facingsFor(mainA).get(standing.getName()), Side.E,
            "a train cut going west at BottomSecondary stands on " + standing.getName() + " at BottomMainA.  Adam:"
            + " \"a loc going west from bottomsecondary should always face east when pasted on bottommaina\" - the route"
            + " loops round, and the heading it was cut with is not the one it would arrive with");

        assertEquals(session.trains().getFacing(mainA), Side.E,
            "the setup records BottomMainA's facing as " + session.trains().getFacing(mainA) + " while the train stands on "
            + standing.getName() + " - the record and the copy it stands on disagree");
    }

    /**
     * The journey he described is a train going west, and on a split square the copy IS the heading, so the copy cut from
     * has to be the westbound one.  BottomSecondary is one Point on his railway, and then it is that one.
     */
    private static Point theWestboundCopyOfBottomSecondary()
    {
        Point from = null;

        Map<String, Side> copies = session.stations().facingsFor(secondary);

        for (Map.Entry<String, Side> copy : copies.entrySet())
        {
            Point point = layout.getPoint(copy.getKey());

            if (point == null || !point.isDestination()) continue;

            if (copies.size() == 1 || copy.getValue() == Side.W) from = point;
        }

        assertNotNull(from, "no copy of BottomSecondary a train may stand on facing west: " + copies);

        return from;
    }

    /** Presses a key with Control held over a square, through the diagram's own gesture door. */
    private static Object gesture(TileKey over, int key) throws Exception
    {
        Object handled = MainWindow.keyOver(railway.ui, over, key, true);

        Components.drain(1);

        return handled;
    }

    /** The copies of a square a train may stand on, with the way each faces. */
    private static Map<String, Side> placeableCopiesOf(TileKey square)
    {
        Map<String, Side> out = new LinkedHashMap<>();

        for (Map.Entry<String, Side> copy : session.stations().facingsFor(square).entrySet())
        {
            Point point = layout.getPoint(copy.getKey());

            if (point != null && point.isDestination()) out.put(copy.getKey(), copy.getValue());
        }

        return out;
    }
}
