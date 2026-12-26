package ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.Display;
import support.FrozenEditor;
import support.MainWindow;
import support.Menus;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.Settle;
import support.SourceOf;
import static support.StandingTrain.squareNamed;
import support.StationDoors;

/**
 * Where a train on the frozen copy of Adam's railway may be sent, read where the steps read it: the track diagram's
 * right-click list of destinations, and the autonomy editor's Why Not Moving?
 *
 * MT-517 is a train that cannot reverse and a terminus; MT-584 a square closed while a train stands on the one it
 * watches, set through the editor's own Closed While Occupied window; MT-495 a train turned at Tunnel and
 * another's tail across its way out.  His own trains, from the run's copy of his locomotive data.
 *
 * @author Adam
 */
public class testWhereHisTrainsMayBeSent
{
    private static final String HIS_TRAIN = "75 407 DB";
    private static final String CANNOT_REVERSE = "EN57-947";

    private static final String TUNNEL_SOUTHBOUND = "Tunnel (southbound)";

    private static Railway window;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;

    /** The setup as the window opened it. */
    private static JSONObject asOpened;

    /** The length each train had that a claim made longer or shorter. */
    private static final Map<Locomotive, Integer> lengths = new LinkedHashMap<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the diagram's doors belong to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        window = Railway.open("live-snapshot");

        model = window.model;
        ui = window.ui;
        session = window.session();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        assertNotNull(railway(), "the frozen railway built no autonomy layout");

        asOpened = Components.onTheEventThread(() -> session.edits().snapshotSetup());

        MainWindow.answerThePlacement(null, null, TailCrossedPrompt.DISMISSED);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);

        if (window != null) window.close();
    }

    /** The setup and the trains' lengths as they opened, nothing standing on the railway, and no question left up. */
    @BeforeMethod
    public void clearTheRailway() throws Exception
    {
        Questions.closeAll();

        lengths.forEach(Locomotive::setTrainLength);
        lengths.clear();

        FrozenEditor.putBack(ui, session, asOpened);

        Components.run(() ->
        {
            for (Point point : railway().getPoints())
            {
                if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), true);
            }
        });
    }

    /**
     * A send the right-click refuses says why in a message that belongs to the main window: with the power off, "-> a
     * station" asks to turn the power on.  A refusal parented on the popup menu belongs to Swing's hidden frame
     * and opens beneath the main window (Window Always on Top is the default).
     *
     * MUTATION: parent the refusal on the menu again, and this fails.
     */
    @Test
    public void testARefusedSendSaysSoInFrontOfTheWindow() throws Exception
    {
        TileKey secondary = squareNamed(session, "BottomSecondary");

        standOn(train(HIS_TRAIN), secondary, null);

        List<String> offered = offered(secondary);

        assertFalse(offered.isEmpty(), "precondition: " + HIS_TRAIN + " at BottomSecondary is offered nowhere");

        final boolean powerWas = model.getPowerState();

        try
        {
            // THE POWER OFF, as the model reads it: a stop is not echoed here, where nothing is on the other end.
            model.stop();

            setThePower(false);

            assertFalse(model.getPowerState(), "precondition: the power did not go off");

            Components.press(destination(secondary, offered.get(0)));

            String refusal = I18n.t("autolayout.ui.confirmPowerOnToStart");

            JOptionPane said = Questions.awaitPane(null, 10000);

            assertTrue(said != null && refusal.equals(String.valueOf(said.getMessage())), "with the power off, the send to "
                + offered.get(0) + " was not refused with \"" + refusal + "\": " + aQuestionShowing());

            assertEquals(SwingUtilities.getWindowAncestor(said).getOwner(), ui, "the refusal of a send does not belong to the"
                + " main window, so with Window Always on Top it can open beneath it and hold every window (RLU-B2)");
        }
        finally
        {
            setThePower(powerWas);
        }
    }

    /** Sets what the model reads as the power, telling nobody. */
    private static void setThePower(boolean on) throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "powerState", on);
    }

    /**
     * No message on either right-click menu (the diagram's autonomy menu, the track-diagram editor's) belongs to the
     * menu itself, none on the autonomy viewer panel to the panel, and the setup's tidy report is a message too.  The
     * claim above drives one refusal; the rest are read here.
     *
     * MUTATION: put `this` back as any one of their owners, a tidy report's included, and this fails naming the line.
     */
    @Test
    public void testNoMessageOnARightClickMenuBelongsToTheMenu() throws Exception
    {
        List<String> onAMenu = new ArrayList<>();
        int messages = 0;

        // The panel is built and never shown, so a message parented on it belongs to the hidden frame as a menu's does
        for (String path : new String[] {"final class DiagramAutonomyContextMenu extends JPopupMenu",
            "final class LayoutEditorContextMenu extends JPopupMenu", "public class AutonomyConfigurationsPanel extends JPanel"})
        {
            // Each class, found by its declaration
            String[] lines = SourceOf.fileDeclaring(path).split("\n");

            for (int i = 0; i < lines.length; i++)
            {
                // A message, through Dialogs too (OB-452), or the setup's tidy report, which is one
                Matcher helper = Pattern.compile("\\bDialogs\\.\\w+\\s*\\(").matcher(lines[i]);
                String shows = lines[i].contains("JOptionPane.show") ? "JOptionPane.show"
                    : helper.find() ? helper.group()
                    : lines[i].contains("AutonomyReport.show(") ? "AutonomyReport.show(" : null;

                if (shows == null) continue;

                messages++;

                // The owner is the first argument: on this line, or the next where the call breaks after its bracket.
                String call = lines[i].substring(lines[i].indexOf(shows))
                    + (i + 1 < lines.length ? " " + lines[i + 1].trim() : "");

                // A Dialogs call names it twice, `asked` and `main`
                String[] owner = call.substring(call.indexOf('(') + 1).trim().split("\\s*,\\s*", 3);

                if (owner[0].equals("this")
                    || shows.startsWith("Dialogs") && owner.length > 1 && owner[1].equals("this"))
                {
                    onAMenu.add(path + ":" + (i + 1));
                }
            }
        }

        assertTrue(messages > 10, "precondition: the two menus show only " + messages + " messages");

        // AND THE SETUP'S TIDY REPORT: the viewer panel is built and never shown, so a report
        // parented on it belonged to the hidden frame too.
        assertTrue(SourceOf.allCode().contains("AutonomyReport.show(ui.frame(), report)"), "the setup's tidy report is not parented on"
            + " the main window (IND9X-C4, RLU3-C3)");

        assertTrue(onAMenu.isEmpty(), "a message on a right-click menu belongs to the menu, which has left its window by"
            + " the time it shows - with Window Always on Top it opens beneath the window it holds: " + onAMenu);
    }

    /**
     * EN57-947, which cannot reverse, at BottomSecondary: Why Not Moving? shows BottomMainC as a station it cannot go
     * to right now, saying a terminus is not allowed because it is not reversible, and the right-click list does not
     * offer BottomMainC (MT-517).
     *
     * MUTATION: offer a terminus to a train that cannot reverse, or drop its reason from the hand send's answer.
     */
    @Test
    public void testATerminusIsRefusedToATrainThatCannotReverse() throws Exception
    {
        final Locomotive en57 = train(CANNOT_REVERSE);
        final TileKey secondary = squareNamed(session, "BottomSecondary");

        // THE ENTRY'S PREMISE, MADE TRUE: his locomotive data marks EN57-947 able to reverse, so it is marked unable
        // here, as the locomotive window marks it, and put back after.
        final boolean couldReverse = en57.isReversible();

        en57.setReversible(false);

        try
        {
            assertFalse(en57.isReversible(), "precondition: " + CANNOT_REVERSE + " can reverse");

            // STEP 1.
            standOn(en57, secondary, null);

            // STEP 2: Why Not Moving?, and a click on it.
            String said = whyNotMoving(secondary);

            String reason = I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc", CANNOT_REVERSE);

            // The table's row, read as text: the station, its answer, then its reason
            Matcher row = Pattern.compile(Pattern.quote("BottomMainC") + "( \\(Page [^)]*\\))? "
                + Pattern.quote(I18n.t("autolayout.ui.whyNotRightNow")) + " " + Pattern.quote(reason)).matcher(said);

            assertTrue(row.find(), "Why Not Moving? does not show BottomMainC as a station " + CANNOT_REVERSE + " cannot go"
                + " to right now, a terminus it cannot reverse at (MT-517): " + said);

            // STEP 3.
            assertFalse(offered(secondary).contains("BottomMainC"), "the right-click menu offers BottomMainC to "
                + CANNOT_REVERSE + ", which cannot reverse there (MT-517): " + offered(secondary));
        }
        finally
        {
            en57.setReversible(couldReverse);
        }
    }

    /**
     * BottomMainAPre, set Closed While Occupied watching TunnelLeftPark in the editor's own window: with a train
     * standing on TunnelLeftPark, 75 407 DB at Tunnel facing BottomMainA is not offered BottomMainA and Why Not Moving?
     * says BottomMainAPre is closed while TunnelLeftPark is occupied; with the train gone, it is offered again
     * (MT-584).
     *
     * MUTATION: let a train standing on the watched square hold nothing back, and this fails.
     */
    @Test
    public void testATrainOnTheWatchedSquareClosesBottomMainAPre() throws Exception
    {
        TileKey pre = squareNamed(session, "BottomMainAPre");
        TileKey leftPark = squareNamed(session, "TunnelLeftPark");
        TileKey tunnel = squareNamed(session, "Tunnel");

        Locomotive his = train(HIS_TRAIN);
        Locomotive other = anotherTrain(HIS_TRAIN, CANNOT_REVERSE);

        // STEP 2: Advanced > Closed While Occupied, TunnelLeftPark ticked, OK; the editor closed
        // saving it.
        watch(pre, leftPark);

        assertTrue(session.getStore().getBlockingPoints(pre).contains(leftPark), "precondition: the Closed While Occupied"
            + " window did not record TunnelLeftPark for BottomMainAPre");

        // STEP 3.
        standOn(other, leftPark, null);

        standOn(his, tunnel, session.stations().facingsFor(tunnel).get(TUNNEL_SOUTHBOUND));

        // STEP 4.
        String blocked = I18n.f("autolayout.errorDestinationBlockedByPoint", "BottomMainAPre", "TunnelLeftPark");

        assertFalse(offered(tunnel).contains("BottomMainA"), "with a train standing on TunnelLeftPark, the right-click"
            + " menu offers " + HIS_TRAIN + " BottomMainA through BottomMainAPre (MT-584): " + offered(tunnel));

        String said = whyNotMoving(tunnel);

        assertTrue(said.contains(blocked.replaceAll("\\s+", " ")), "Why Not Moving? does not say \"" + blocked
            + "\" (MT-584): " + said);

        // STEP 5: the train taken off TunnelLeftPark.
        takeOff(other);

        Components.drain(1);

        List<String> again = offered(tunnel);

        assertTrue(again.contains("BottomMainA"), "with TunnelLeftPark clear, BottomMainA is not offered again"
            + " (MT-584): " + again + "; Why Not Moving? says: " + whyNotMoving(tunnel));
    }

    /**
     * A train turned at Tunnel (come in from the south, facing south) is not offered any way south through the points a
     * three-unit train in TunnelRightPark lies across; with that train one unit long, it is (MT-495).  Read off the
     * right-click's own list of routes (menu and More item), since BottomMainAPre is no station and names no
     * destination.
     *
     * MUTATION: stop the turned train's way out at its own tail, and this fails.
     */
    @Test
    public void testATurnedTrainIsNotOfferedTheWayAcrossAParkedTail() throws Exception
    {
        Locomotive turned = anotherTrain(HIS_TRAIN, CANNOT_REVERSE);
        Locomotive parked = anotherTrain(turned.getName(), HIS_TRAIN, CANNOT_REVERSE);

        TileKey tunnel = squareNamed(session, "Tunnel");

        final Point atTunnel = railway().getPoint(TUNNEL_SOUTHBOUND);

        assertNotNull(atTunnel, "precondition: the frozen railway has no southbound copy of Tunnel");

        // STEP 2: came in from the south and reversed, so it faces south with its tail on its way out.
        makeItThisLong(turned, 1);

        Components.run(() ->
        {
            atTunnel.setLocomotive(turned);
            atTunnel.setArrivedFrom("S");
        });

        // STEP 1: a train in TunnelRightPark, come in over the points at column 7.
        Edge wayIn = theWayIntoTheParkOverThePoints(atTunnel);

        // THE CONTROL (STEP 4): one unit, clear of the points - the way south is offered.
        parkATrainOf(parked, wayIn, 1);

        assertTrue(anOfferedPathGoesThrough(tunnel, "BottomMainAPre"), "control: with the train in TunnelRightPark one"
            + " unit long, no way south through BottomMainAPre is offered to the turned train, so the claim below is not"
            + " about a tail: " + offered(tunnel));

        // STEP 3: three units, lying back across the points.
        parkATrainOf(parked, wayIn, 3);

        assertFalse(anOfferedPathGoesThrough(tunnel, "BottomMainAPre"), "the right-click offers the train turned at"
            + " Tunnel a way south through the points a three-unit train in TunnelRightPark lies across (MT-495): "
            + offered(tunnel));
    }

    /**
     * On 1 - Main with three of his trains standing on it, Why Not Moving? outlines every square with a train on it and
     * no other while it waits; a click on one answers, and the outlines that marked where to click go (MT-570).  Asked
     * of every square of the page, from the running railway, which is where the outlines are read.
     *
     * MUTATION: outline a square without a train, miss one with a train, or keep the waiting outlines after the click.
     */
    @Test
    public void testWhyNotMovingOutlinesHisTrainsWhileItWaits() throws Exception
    {
        final String page = "1 - Main";

        final Set<TileKey> withTrains = standThreeTrainsOn(page);

        // STEP 1.
        final AutonomyEditorPanel panel = whyPressedOn(page);

        List<TileKey> squares = session.getGraph().getTiles().keySet().stream().filter(tile -> page.equals(tile.getPage()))
            .collect(Collectors.toList());

        List<String> wrong = new ArrayList<>();

        Components.run(() ->
        {
            for (TileKey tile : squares)
            {
                TileAnnotation annotation = panel.annotationFor(tile);

                // Marked in blue (FR-159)
                boolean outlined = annotation != null && annotation.getToolMark() == TileAnnotation.ToolMark.CLICKABLE;

                if (outlined != withTrains.contains(tile)) wrong.add(tile + (outlined ? " outlined" : " not outlined"));
            }
        });

        assertTrue(squares.size() > withTrains.size(), "precondition: " + page + " has no squares without a train to ask"
            + " about");

        assertTrue(wrong.isEmpty(), "while Why Not Moving? waits, the outlines are not exactly the squares with trains on"
            + " them (MT-570 step 1) - trains on " + withTrains + ": " + wrong);

        // STEP 2: a click on one.
        click(panel, withTrains.iterator().next(), false);

        Object marks = AutonomyPanel.part(panel, "annotations");

        for (TileKey tile : withTrains)
        {
            assertFalse(Reflect.<Boolean>call(marks.getClass(), marks, "whyWaitsOn", tile), "after a click, " + tile
                + " is still outlined as somewhere to click (MT-570 step 2)");
        }

        String said = answerOf(panel);

        assertTrue(said != null && !said.contains(I18n.t("autolayout.ui.whyWorking"))
            && !said.equals(I18n.t("autosetup.ui.promptWhy").trim()),
            "after the click no answer was drawn (MT-570 step 2): " + said);
    }

    /** Stands three trains on the first three stations of the page that take one; the squares. */
    private static Set<TileKey> standThreeTrainsOn(String page) throws Exception
    {
        List<TileKey> stations = session.getStore().getNamedTiles().stream()
            .filter(key -> page.equals(key.getPage()) && session.getStore().isStation(key))
            .filter(key -> session.stations().facingsFor(key).keySet().stream().map(railway()::getPoint)
                .anyMatch(copy -> copy != null && copy.isDestination()))
            .sorted(Comparator.comparing(TileKey::toString)).limit(3).collect(Collectors.toList());

        assertEquals(stations.size(), 3, "precondition: three trains could not be stood on " + page);

        List<String> used = new ArrayList<>();

        for (TileKey station : stations)
        {
            Locomotive loc = anotherTrain(used.toArray(new String[0]));

            used.add(loc.getName());

            standOn(loc, station, null);
        }

        return new LinkedHashSet<>(stations);
    }

    /**
     * With the stretch between BottomSecondary and TunnelPre answered 0 in the editor, 75 407 DB (5 long) placed at
     * RampDown facing south is offered Tunnel and goes there; standing there, the track held behind it reaches back
     * past TunnelPre and BottomSecondary onto the track towards RampDown (MT-586).  The 0 is given as the steps give it
     * (Shift-click the stretch on 1 - Main, Segment Length..., 0, OK) and the running railway is rebuilt.
     *
     * MUTATION: stop the measured way in at the stretch answered 0, and this fails.
     */
    @Test
    public void testAStretchAnsweredZeroLetsHisTrainIntoTunnel() throws Exception
    {
        final Locomotive his = train(HIS_TRAIN);
        final TileKey rampDown = squareNamed(session, "RampDown");

        // STEP 2: Shift-click every square of the stretch in the editor on 1 - Main; Segment Length..., 0, OK.
        answerZero(squaresOf(theStretch()));

        assertTrue(theStretch().getLength() == 0 && theStretch().isMeasured(), "precondition: the stretch"
            + " BottomSecondary -> TunnelPre is not answered 0 end to end after Segment Length... 0");

        final int speedWas = his.getPreferredSpeed();

        try
        {
            // STEP 3: a length of 5, at RampDown facing south - as the right-click Place and the Facing menu leave it.
            makeItThisLong(his, 5);

            if (his.getPreferredSpeed() < 1) his.setPreferredSpeed(30);

            // THE PLAIN SOUTHBOUND COPY: RampDown also has a copy for trains that turn there, which is no station.
            Components.run(() -> railway().moveLocomotive(HIS_TRAIN, "RampDown (southbound)", false));

            Components.drain(1);

            assertTrue(railway().getLocomotiveLocation(his) != null
                && "RampDown (southbound)".equals(railway().getLocomotiveLocation(his).getName()), "precondition: 75 407 DB"
                + " could not be stood on RampDown facing south");

            // STEP 4: offered Tunnel, and sent there.
            assertTrue(offered(rampDown).contains("Tunnel"), "with the stretch answered 0, 75 407 DB at RampDown is not"
                + " offered Tunnel (MT-586): " + offered(rampDown));

            railway().setSimulate(true);

            model.go();

            assertTrue(model.waitForPowerState(true, 15000), "precondition: the power did not come on");

            Components.press(destination(rampDown, "Tunnel"));

            Settle.until(() -> hasArrivedAtTunnel(his) || aQuestionShowing() != null, 180000);

            assertNull(aQuestionShowing(), "the send to Tunnel asked something the steps do not answer: " + aQuestionShowing());

            assertTrue(hasArrivedAtTunnel(his), "75 407 DB, sent to Tunnel, did not arrive (MT-586): it stands at "
                + railway().getLocomotiveLocation(his));

            assertItHoldsTheTrackBackToRampDown(his);
        }
        finally
        {
            Settle.until(() -> railway().getActiveLocomotives().isEmpty(), 5000);

            his.setPreferredSpeed(speedWas);
        }
    }

    /** The track from BottomSecondary to TunnelPre, on the railway running now. */
    private static Edge theStretch()
    {
        Edge hop = railway().getEdge("BottomSecondary", "TunnelPre");

        assertNotNull(hop, "precondition: the frozen railway no longer runs BottomSecondary -> TunnelPre");

        return hop;
    }

    private static List<TileKey> squaresOf(Edge track)
    {
        return track.getPlaceIds().stream().map(id -> squareOfPlace(id)).collect(Collectors.toList());
    }

    /** Shift-clicks every square in the autonomy editor and answers Segment Length... 0 for them. */
    private static void answerZero(List<TileKey> stretch) throws Exception
    {
        final AutonomyEditorPanel panel = panelOn(stretch.get(0).getPage());

        for (TileKey square : stretch) click(panel, square, true);

        final JPopupMenu menu = AutonomyPanel.menuOn(panel, stretch.get(0));

        // The item says how long the stretch is, past these words
        final String says = Menus.texts(menu).stream().filter(text -> text != null
            && text.startsWith(I18n.t("autosetup.ui.menuSetLength"))).findFirst().orElse(null);

        assertNotNull(says, "the editor's right-click on the stretch has no Segment Length... item");

        List<String> asked = StationDoors.pressAndAnswer(Menus.item(menu, says), message -> Answering.type("0"));

        assertEquals(asked.size(), 1, "precondition: Segment Length... did not ask for the length alone: " + asked);

        closeTheEditorSaving();
    }

    /** The train stands at Tunnel, its journey over. */
    private static boolean hasArrivedAtTunnel(Locomotive loc)
    {
        Point at = railway().getLocomotiveLocation(loc);

        return at != null && at.getName().startsWith("Tunnel (") && !railway().getActiveLocomotives().containsKey(loc);
    }

    /** The gray behind a train at Tunnel reaches past TunnelPre and BottomSecondary onto the track towards RampDown. */
    private static void assertItHoldsTheTrackBackToRampDown(Locomotive his)
    {
        Map<String, Locomotive> held = railway().placesCoveredByStandingTrains();

        for (String place : theStretch().getPlaceIds())
        {
            assertTrue(held.get(place) == his, "standing at Tunnel, 75 407 DB does not hold " + place + " on the"
                + " stretch answered 0 (MT-586)");
        }

        Edge behind = null;

        for (Edge in : railway().getNeighborsAndIncoming(railway().getPoint("BottomSecondary")))
        {
            if (in.getEnd().getName().equals("BottomSecondary") && in.getStart().getName().startsWith("RampDown")) behind = in;
        }

        assertNotNull(behind, "precondition: no track from RampDown into BottomSecondary");

        List<String> towardsRampDown = behind.getPlaceIds();

        assertTrue(held.get(towardsRampDown.get(towardsRampDown.size() - 1)) == his, "standing at Tunnel, 75 407 DB's"
            + " held track stops at BottomSecondary instead of reaching onto the track towards RampDown (MT-586): "
            + held.keySet());
    }

    /** The square a place id names: its page, and its column and row. */
    private static TileKey squareOfPlace(String id)
    {
        String square = id.indexOf('/') >= 0 ? id.substring(0, id.indexOf('/')) : id;

        int colon = square.lastIndexOf(':');
        int comma = square.lastIndexOf(',');

        return new TileKey(square.substring(0, colon), Integer.parseInt(square.substring(colon + 1, comma)),
            Integer.parseInt(square.substring(comma + 1)));
    }

    // ---------------------------------------------------------------- the doors

    /** The right-click's "-> X" item on this square; "-> Tunnel" is not "-> TunnelLeftPark". */
    private static JMenuItem destination(TileKey square, String to) throws Exception
    {
        JMenuItem item = Menus.find(StationDoors.diagramMenu(ui, square), "-> " + to);

        assertNotNull(item, "the right-click on " + name(square) + " offers no -> " + to);

        return item;
    }

    /** The destinations the right-click menu on this square offers, by name, as its items read. */
    private static List<String> offered(TileKey square) throws Exception
    {
        return Menus.texts(StationDoors.diagramMenu(ui, square)).stream().filter(text -> text != null
            && text.startsWith("-> ")).map(text -> text.substring(3).trim()).collect(Collectors.toList());
    }

    /** The paths the right-click menu on this square offers, those behind its More item too. */
    private static List<List<Edge>> offeredPaths(TileKey square) throws Exception
    {
        final Point standing = Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(square));

        final Object options = Reflect.call(DiagramAutonomyContextMenu.class, null, "gatherPathOptions", ui, standing);

        List<List<Edge>> out = new ArrayList<>();

        if (options == null) return out;

        for (String field : new String[] {"shown", "other"})
        {
            List<List<Edge>> paths = (List<List<Edge>>) Reflect.get(options.getClass(), options, field);

            if (paths != null) out.addAll(paths);
        }

        return out;
    }

    private static boolean anOfferedPathGoesThrough(TileKey square, String through) throws Exception
    {
        return offeredPaths(square).stream().flatMap(List::stream).anyMatch(edge -> edge.getEnd().getName().startsWith(through)
            || edge.getStart().getName().startsWith(through));
    }

    /** What the question on screen says, or null when none is. */
    private static String aQuestionShowing()
    {
        JOptionPane pane = Questions.awaitPane(null, 0);

        return pane == null ? null : String.valueOf(pane.getMessage());
    }

    /** The editor's Closed While Occupied window on this square, with one square ticked and OK; then saved. */
    private static void watch(TileKey square, TileKey watched) throws Exception
    {
        final StationSettingsWindow settings = StationDoors.open(StationDoors.inAWindow(session, square.getPage()), square);

        Components.press(StationDoors.part(settings, "station.unavailableChoose", AbstractButton.class));

        final String title = I18n.t("autosetup.ui.menuBlockedByPointsTitle");

        final JDialog dialog = Questions.awaitTitled(title, null, "no dialog titled \"" + title + "\" appeared");

        final JCheckBox box = Components.find(dialog, JCheckBox.class, each -> name(watched).equals(each.getText()));

        assertNotNull(box, "the Closed While Occupied window lists no " + name(watched));

        Components.run(() ->
        {
            box.setSelected(true);

            Questions.pane(dialog).setValue(UIManager.getString("OptionPane.okButtonText"));
        });

        Questions.awaitGone(title, "the dialog titled \"" + title + "\" did not close");

        Components.drain(1);

        StationDoors.close(settings);

        closeTheEditorSaving();
    }

    /** What closing the editor saving the change does here: the running railway rebuilt from the setup. */
    private static void closeTheEditorSaving() throws Exception
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        Components.drain(1);
    }

    /** Presses Why Not Moving? in the autonomy editor on this square's page, and clicks it. */
    private static String whyNotMoving(TileKey square) throws Exception
    {
        final AutonomyEditorPanel panel = whyPressedOn(square.getPage());

        click(panel, square, false);

        return String.valueOf(answerOf(panel));
    }

    /** An autonomy editor on this page with Why Not Moving? pressed. */
    private static AutonomyEditorPanel whyPressedOn(String page)
    {
        final AutonomyEditorPanel panel = panelOn(page);

        Components.run(() -> AutonomyPanel.<AbstractButton>part(panel, "whyButton").doClick());

        return panel;
    }

    /** An autonomy editor on this page, reading the running railway. */
    private static AutonomyEditorPanel panelOn(String page)
    {
        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, page, () -> { });

        panel.setRunningLayoutSource(() -> model.getAutoLayout());
        panel.setLayoutSource(() -> model.getAutoLayout());

        return panel;
    }

    /** A click on a square of the autonomy editor, with Shift held or not. */
    private static void click(AutonomyEditorPanel panel, TileKey square, boolean shift)
    {
        Components.run(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), shift));
    }

    /** What the panel says once it is no longer working the answer out, waiting up to half a minute. */
    private static String answerOf(AutonomyEditorPanel panel)
    {
        String working = I18n.t("autolayout.ui.whyWorking");

        Settle.until(() -> !hintOf(panel).contains(working), 30000);

        return hintOf(panel);
    }

    /** The panel's message line as text, the cells of a table in it a space apart. */
    private static String hintOf(AutonomyEditorPanel panel)
    {
        String text = Components.onTheEventThread(() -> AutonomyPanel.<JLabel>part(panel, "hint").getText());

        return String.valueOf(text).replaceAll("<[^>]*>", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&").replace("&quot;", "\"").replaceAll("\\s+", " ").trim();
    }

    // ---------------------------------------------------------------- the railway

    // ---------------------------------------------------------------- the railway

    /** Stands this train on a copy of the square - facing this way, where one is given - as a hand drive leaves it. */
    private static void standOn(Locomotive loc, TileKey square, Side heading) throws Exception
    {
        final Map<String, Side> copies = session.stations().facingsFor(square);

        final String onto = copies.keySet().stream().filter(copy -> railway().getPoint(copy) != null && (heading == null
            ? railway().getPoint(copy).isDestination() : copies.get(copy) == heading)).findFirst().orElse(null);

        assertNotNull(onto, "precondition: " + name(square) + " has no copy to stand " + loc.getName() + " on facing "
            + heading + ": " + copies);

        takeOff(loc);

        Components.run(() -> railway().moveLocomotive(loc.getName(), onto, false, true));

        Components.drain(1);

        Point at = railway().getLocomotiveLocation(loc);

        assertTrue(at != null && copies.containsKey(at.getName()), "precondition: " + loc.getName()
            + " could not be stood on " + onto);
    }

    private static void takeOff(Locomotive loc)
    {
        Components.run(() ->
        {
            Point at = railway().getLocomotiveLocation(loc);

            if (at != null) railway().moveLocomotive(null, at.getName(), false);
        });
    }

    /** The way into TunnelRightPark, to a copy a train may stand on, over the track Tunnel's way south runs over. */
    private static Edge theWayIntoTheParkOverThePoints(Point atTunnel)
    {
        for (String name : session.getStationIndex().pointNamesAt(squareNamed(session, "TunnelRightPark")))
        {
            Point copy = railway().getPoint(name);

            if (copy == null || !copy.isDestination()) continue;

            for (Edge in : railway().getNeighborsAndIncoming(copy))
            {
                if (in.getEnd() != copy) continue;

                for (Edge out : railway().getNeighbors(atTunnel))
                {
                    if (out.getEnd().getName().startsWith("BottomMainAPre")
                        && !Collections.disjoint(in.getPlaceIds(), out.getPlaceIds())) return in;
                }
            }
        }

        throw new AssertionError("precondition: no copy of TunnelRightPark is come into over the track Tunnel's way south"
            + " runs over");
    }

    /** The train in TunnelRightPark, come in this way, as long as given. */
    private static void parkATrainOf(Locomotive parked, Edge wayIn, int length) throws Exception
    {
        final Point copy = wayIn.getEnd();

        makeItThisLong(parked, length);

        Components.run(() ->
        {
            copy.setLocomotive(parked);
            copy.setArrivedFrom(railway().standingTrains().entrySideOf(wayIn, copy));
            copy.setArrivedAlong(Arrays.asList(wayIn));
        });

        Components.drain(1);
    }

    /** Gives a train a length for this claim; the next one starts with its own. */
    private static void makeItThisLong(Locomotive loc, int length)
    {
        lengths.putIfAbsent(loc, loc.getTrainLength());

        loc.setTrainLength(length);
    }

    private static Locomotive train(String name)
    {
        Locomotive loc = model.getLocByName(name);

        assertNotNull(loc, "precondition: this data has no " + name + ", the train the steps use");

        return loc;
    }

    /** A train of his that is none of these, by name, the first in his list. */
    private static Locomotive anotherTrain(String... not)
    {
        List<String> skip = Arrays.asList(not);

        for (String name : model.getLocList())
        {
            if (!skip.contains(name)) return model.getLocByName(name);
        }

        throw new AssertionError("this data has too few trains");
    }

    /** The railway as the model has it NOW; a rebuild replaces it. */
    private static Layout railway()
    {
        return model.getAutoLayout();
    }

    private static String name(TileKey square)
    {
        return session.getStore().getPointName(square);
    }
}
