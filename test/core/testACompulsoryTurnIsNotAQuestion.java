package core;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ManualReversalPrompt;
import org.traincontrol.marklin.MarklinControlStation;
import support.FastSimulation;
import support.LayoutSandbox;
import support.Scenario;
import support.Settle;
import support.SourceOf;
import support.TrackRun;
import support.Trees;
import support.Trips;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * A square the railway turns every train at is never put to the operator.
 *
 * **This one could have derailed a train, so it is worth being exact about.**  The prompt's
 * `asksAbout` used to begin `if (at.isReversing()) return true;`.  For a MUST-reverse square,
 * `AutonomyBuilder` emits only turning copies and flags every one of them `reversing` - so that clause
 * could not tell a square Adam marked "trains may turn here" from one the railway turns every train
 * at.  The very next clause excludes `mandatoryTurnTiles()` with some care; the first one put them
 * straight back.
 *
 * What made it dangerous rather than untidy is the default.  A turning copy's only outgoing edges
 * leave by the side the train arrived from.  "Keep direction" is the default button, the Escape
 * answer, and the answer used when the dialog cannot be shown at all - so the likeliest reply to a
 * question that should never have been asked sends a train forward onto track its path does not hold.
 *
 * The repair is that the SETUP is the only source. That is also the right answer for an unrelated
 * reason: `canReverse` is never emitted to `parseAuto`, so nothing in the running layout can answer
 * "may trains turn here", and anything there that appears to is answering a different question.
 *
 * MUTATION, confirmed: put `if (at.isReversing()) return true;` back at the top of `asksAbout` and
 * `testAMustTurnSquareIsNotAskedAbout` goes red.
 */
public class testACompulsoryTurnIsNotAQuestion
{
    /** The first of the three sensors of a built line. */
    private static final int FIRST_SENSOR = 1931;

    private static Scenario scenario;
    private static MarklinControlStation model;

    /** Adam's railway, frozen, and its setup as it was found. */
    private static AutonomySession session;
    private static JSONObject pristine;

    private static Locomotive train;

    /** The built line of a claim (`aLine`): its setup, the folder that is kept in, and its railway. */
    private AutonomySession line;
    private File folder;
    private Layout rail;

    /** The lengths a claim has changed on trains that are not the test's, and what they were. */
    private final Map<Locomotive, Integer> lengthsWere = new LinkedHashMap<>();

    private static long stuckWas;

    @BeforeClass
    public static void setUp() throws Exception
    {
        // The frozen copy, not the railway he is operating: where his trains stand, how long they are and which side they
        // came in by are not what this class is about.
        scenario = Scenario.openSimulated("live-snapshot");
        model = scenario.getModel();
        session = scenario.getSession();
        pristine = session.edits().snapshotSetup();

        train = scenario.newTrain("Turned train", 2210);

        stuckWas = Layout.TIMETABLE_STUCK_MS;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDown() throws Exception
    {
        Layout.TIMETABLE_STUCK_MS = stuckWas;

        if (scenario != null) scenario.close();
    }

    @BeforeMethod
    public void asItWasFound()
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));

        train.setSpeed(0);
        train.setTrainLength(1);
        train.setPreferredSpeed(30);

        Layout.TIMETABLE_STUCK_MS = 8000;
    }

    @AfterMethod(alwaysRun = true)
    public void theLineIsGone() throws Exception
    {
        if (rail != null) rail.stopLocomotives();

        if (folder != null) Trees.delete(folder);

        rail = null;
        folder = null;

        lengthsWere.forEach(Locomotive::setTrainLength);
        lengthsWere.clear();
    }

    /**
     * One square's may-turn answer is the set's, on every square of the railway, with a square marked both may and must
     * turn among them: the prompt asks `isMayTurn`, the path search `mayTurnTiles`.
     *
     * MUTATION: leave `!isMustTurnAround` out of `isMayTurn`, and this fails.
     */
    @Test
    public void testOneSquaresMayTurnAnswerIsTheSets() throws Exception
    {
        TileKey square = anOrdinaryStation();

        session.stations().setPointProperty(square, "canReverse", true);
        session.stations().setPointProperty(square, "mustReverse", true);

        Set<TileKey> mayTurn = session.stations().mayTurnTiles();

        assertFalse(mayTurn.isEmpty(), "the railway has no may-turn square, so this compares nothing");
        assertTrue(session.stations().reversibleTiles().contains(square), "the marked square turns no trains");

        for (TileKey each : session.getGraph().getTiles().keySet())
        {
            assertTrue(session.stations().isMayTurn(each) == mayTurn.contains(each), "isMayTurn and mayTurnTiles disagree at "
                + each);
        }
    }

    /**
     * Marked must-reverse, and the operator is not consulted about it.
     */
    @Test
    public void testAMustTurnSquareIsNotAskedAbout() throws Exception
    {
        TileKey square = anOrdinaryStation();

        // "Trains must turn here" - the instruction the builder DOES emit, as `reversing`.
        session.stations().setPointProperty(square, "mustReverse", true);

        model.parseAuto(session.buildConfiguration());

        Layout built = model.getAutoLayout();

        assertNotNull(built, "the configuration did not build, so nothing was asked of anything");

        assertTrue(session.stations().mandatoryTurnTiles().contains(square),
            "the square did not become a compulsory turn, so this test is not about one and proves"
            + " nothing about REG6-A1");

        Point copy = copyOf(built, square);

        assertNotNull(copy, "the must-turn square built to no Point at all");

        // On this layout the copy does NOT carry the flag: every named square builds to one copy the builder cannot split,
        // so the shape the defect needs - a `reversing` copy that is a MUST-turn - is not here, and the clause itself is
        // checked as source below.
        boolean thisLayoutCanBuildTheShape = copy.isReversing();

        assertFalse(ManualReversalPrompt.forOperator(session, null).asksAbout(copy),
            "REG6-A1: the operator is asked whether to turn a train at a square the railway turns"
            + " EVERY train at. A turning copy leaves only by the side the train came in at, so"
            + " 'keep direction' - the default button, the Escape answer and the cannot-ask answer -"
            + " drives the train forward off its reserved path.");

        // AND THE CLAUSE THAT CAUSED IT IS GONE from the policy both manual doors hand over, which this layout cannot show
        // by running.
        String forOperator = SourceOf.declaration("public static org.traincontrol.automation.Layout.ReversalPolicy"
            + " forOperator(");

        String code = SourceOf.withoutComments(SourceOf.declarationIn(forOperator, "public boolean asksAbout(Point at)"));

        assertFalse(code.contains("isReversing()"),
            "REG6-A1 is back: asksAbout consults isReversing(), which is true for every copy of a"
            + " COMPULSORY turn as well as for a may-reverse one. The setup is the only thing that"
            + " can tell them apart, because canReverse is never emitted to parseAuto at all."
            + (thisLayoutCanBuildTheShape ? "" : " (This layout cannot build a reversing copy, so"
            + " the assertion above could not catch it.)"));
    }

    /**
     * And the control: a square Adam DID mark may-reverse is still asked about.
     *
     * Without this, deleting `asksAbout` entirely passes the test above.
     */
    @Test
    public void testAMayReverseSquareIsStillAskedAbout() throws Exception
    {
        TileKey square = anOrdinaryStation();

        session.stations().setPointProperty(square, "canReverse", true);

        model.parseAuto(session.buildConfiguration());

        assertTrue(session.stations().mayTurnTiles().contains(square),
            "the square did not become a may-turn one, so the control cannot run");

        Point copy = copyOf(model.getAutoLayout(), square);

        assertNotNull(copy, "the may-reverse square built to no Point");

        assertTrue(ManualReversalPrompt.forOperator(session, null).asksAbout(copy),
            "a square marked may-reverse is no longer put to the operator, which is Adam's ruling"
            + " undone: \"may reverse should always prompt in manual mode\"");
    }

    /**
     * The covered track reaches the diagram as squares, so it can be grayed out.
     *
     * Adam: **"locked tiles in this way should be greyed out until the train blocking it moves."**
     *
     * The rule itself lives in `Layout` and is tested there over random railways; this checks the
     * JOIN - that the runtime edges it returns actually resolve to squares the diagram draws.  A
     * mapping that silently resolves nothing returns an empty set, which grays nothing, and looks
     * exactly like a railway with no trains protruding.
     *
     * @throws Exception on a failure to build
     */
    @Test
    public void testCoveredTrackResolvesToSquaresTheDiagramDraws() throws Exception
    {
        model.parseAuto(session.buildConfiguration());

        Layout built = model.getAutoLayout();

        // Long enough that every train on the layout is lying across whatever is behind it.
        for (Point point : built.getPoints())
        {
            if (point.getCurrentLocomotive() == null) continue;

            lengthsWere.put(point.getCurrentLocomotive(), point.getCurrentLocomotive().getTrainLength());

            point.getCurrentLocomotive().setTrainLength(50);
        }

        assertFalse(lengthsWere.isEmpty(),
            "no train is standing anywhere on the sample layout, so nothing can be covered and this"
            + " asserts nothing");

        Map<Edge, Locomotive> edges =
            built.edgesCoveredByStandingTrains();

        Set<TileKey> squares =
            session.covered().routesCoveredByStandingTrains(built).keySet();

        // MEASURED: on the snapshot three edges are covered by the standing trains (FR-136 1b, H0004), so the join
        // below runs for real.  The empty branch stays for a layout with no recorded lengths, where nothing can be covered.
        if (edges.isEmpty())
        {
            assertTrue(squares.isEmpty(),
                "no edge is covered, yet squares are being greyed out - the mapping is inventing"
                + " blocked track from nothing");

            return;
        }

        assertFalse(squares.isEmpty(),
            "the covered edges (" + edges.size() + " of them) resolve to no diagram squares at all, so"
            + " nothing would be greyed out however much track is blocked. The join from runtime Edge"
            + " to TileKey is not finding the reduced edges");
    }

    // Fixtures

    /**
     * A named station that is not already a terminus or a turn, so the marks below mean something.
     */
    private TileKey anOrdinaryStation() throws Exception
    {
        model.parseAuto(session.buildConfiguration());

        for (Point point : model.getAutoLayout().getPoints())
        {
            if (!point.isDestination() || point.isTerminus() || point.isReversing()) continue;

            TileKey square = session.getStationIndex().squareOf(point.getName());

            if (square != null
                && !session.stations().mandatoryTurnTiles().contains(square)
                && !session.stations().mayTurnTiles().contains(square))
            {
                return square;
            }
        }

        throw new AssertionError("no ordinary station on the sample layout to mark, so neither this"
            + " test nor its control can run");
    }

    private Point copyOf(Layout built, TileKey square)
    {
        return built.getPoints().stream()
            .filter(point -> square.equals(session.getStationIndex().squareOf(point.getName()))).findFirst().orElse(null);
    }

    // Built lines

    /**
     * Builds `line`: three stations - Alpha, Beta, Gamma - set up as an operator would and built into the running layout by
     * the setup's own builder.  Alpha is a compulsory turn; Gamma is one too, or a may-turn square; Beta may be a
     * may-turn square.  Built unpaced, since each turn waited out the builder's 1 to 5 s.
     */
    private void aLine(boolean gammaMay, boolean betaMay) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 7, 3, null, null);

        for (int i = 0; i < 3; i++)
        {
            int sensor = FIRST_SENSOR + i;

            model.newFeedback(sensor, null);
            page.addComponent(componentType.FEEDBACK, 1 + 2 * i, 1, 0, 0, sensor, sensor, accessoryDecoderType.MM2, null);
        }

        for (int x : new int[] {2, 4}) page.addComponent(componentType.STRAIGHT, x, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);

        page.setPageId("1");

        folder = Files.createTempDirectory("tc-built-line").toFile();

        line = LayoutSandbox.sessionOn(folder, Arrays.asList(page));
        line.initialize("built line");

        TileKey alpha = new TileKey("main", 1, 1);
        TileKey beta = new TileKey("main", 3, 1);
        TileKey gamma = new TileKey("main", 5, 1);

        for (TileKey t : new TileKey[] {alpha, beta, gamma}) line.stations().setStation(t, true);

        line.stations().setPointName(alpha, "Alpha");
        line.stations().setPointName(beta, "Beta");
        line.stations().setPointName(gamma, "Gamma");

        line.stations().setPointProperty(alpha, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);

        if (gammaMay) markMay(gamma);
        else line.stations().setPointProperty(gamma, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);

        if (betaMay) markMay(beta);

        buildTheLine();

        FastSimulation.unpace(rail);

        // The test reports the sensors itself, which a simulation would otherwise do (FR-267)
        rail.setSimulate(false);
    }

    private void markMay(TileKey square)
    {
        line.stations().setPointFlag(square, AutonomyBuilder.CAN_REVERSE, true);
        line.stations().setPointProperty(square, AutonomyBuilder.MUST_REVERSE, null);
    }

    private void buildTheLine()
    {
        line.rebuild();

        model.parseAuto(line.buildConfiguration());

        rail = model.getAutoLayout();

        assertNotNull(rail, "precondition: the line did not build");
    }

    /** The edge from a copy of one station onto a copy of another, one that turns trains or one that does not. */
    private Edge into(String station, boolean turning, String from)
    {
        return rail.getEdges().stream().filter(edge -> edge.getEnd().getName().startsWith(station)
            && turns(edge.getEnd()) == turning && edge.getStart().getName().startsWith(from)).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: no edge from " + from + " onto a "
                + (turning ? "turning" : "plain") + " copy of " + station));
    }

    private static boolean turns(Point copy)
    {
        return copy.isTerminus() || copy.isReversing();
    }

    private Edge backToAlpha(Point from)
    {
        return rail.getEdges().stream().filter(edge -> edge.getStart() == from && edge.getEnd().getName().startsWith("Alpha"))
            .findFirst().orElseThrow(() -> new AssertionError("precondition: " + from + " has no way back to Alpha"));
    }

    /** The other copies of a point's square. */
    private List<Point> otherCopiesOf(Point copy)
    {
        return rail.getPoints().stream().filter(p -> p != copy && p.isSamePlaceAs(copy)).collect(Collectors.toList());
    }

    /** The copy the train stands on. */
    private Point standing()
    {
        return rail.getLocomotiveLocation(train);
    }

    /** Sends the train by hand through the hand door's own entry to the railway, and plays its arrival sensor. */
    private void sendByHand(Edge way, Layout.ReversalPolicy answer) throws Exception
    {
        arriveAt(setOffByHand(way, answer), way.getEnd());
    }

    /** Starts a hand send on a thread of its own and waits for the train to set off; the thread. */
    private Thread setOffByHand(Edge way, Layout.ReversalPolicy answer)
    {
        Thread journey = onAThreadOfItsOwn(() -> rail.journeys().executePathByHand(Arrays.asList(way), train, 30, answer, -1));

        assertTrue(setsOff(), "precondition: the hand send did not start: " + Layout.getLastError());

        return journey;
    }

    private static Thread onAThreadOfItsOwn(Runnable run)
    {
        Thread thread = new Thread(run, "built-line-claim");

        thread.setDaemon(true);
        thread.start();

        return thread;
    }

    /** Plays the arrival sensor of a send's end and waits for the send to finish. */
    private static void arriveAt(Thread journey, Point end) throws Exception
    {
        model.setFeedbackState(end.getS88(), true);

        journey.join(20000);

        model.setFeedbackState(end.getS88(), false);

        assertFalse(journey.isAlive(), "precondition: the send did not end");
    }

    /** Whether the train comes to move as one of the railway's active trains. */
    private boolean setsOff()
    {
        return Settle.until(() -> train.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(train), 10000);
    }

    /** Plays this sensor for a train under way, and says whether its trip ends. */
    private boolean endsAt(Point end)
    {
        model.setFeedbackState(end.getS88(), true);

        boolean ended = Settle.until(() -> !rail.getActiveLocomotives().containsKey(train), 15000);

        model.setFeedbackState(end.getS88(), false);

        return ended;
    }

    /** An entry of the running timetable: the train sets off, its end sensor is played, the entry ends. */
    private void anEntryRuns(Point end, String which)
    {
        assertTrue(setsOff(), "precondition: the " + which + " did not start: " + Layout.getLastError());

        assertTrue(endsAt(end), "precondition: the " + which + " did not end");
    }

    /** Makes the timetable this one entry. */
    private TimetablePath theTimetableIs(Edge way)
    {
        TimetablePath entry = new TimetablePath(train, Arrays.asList(way), 0);

        rail.setTimetable(Arrays.asList(entry));

        return entry;
    }

    /** What the window does with the railway's record of a turn once the railway is idle (`writeTheTurns`). */
    private void theIdleDrain()
    {
        Map<String, String> turned = rail.journeys().takeReversalsOnArrival();

        try
        {
            turned.entrySet().removeIf(t -> line.trains().faceTheWayItCameIn(t.getKey(), rail.getPoint(t.getValue()), rail) != null);
        }
        finally
        {
            rail.journeys().restoreReversalsOnArrival(turned);
        }
    }

    /**
     * The end of a line marked "Trains May Change Direction Here", as the build makes it - one copy, no block - turns a
     * train sent there by hand without asking the operator.
     *
     * MUTATION: leave a copy with no block out of `Journeys.noCopyFacesOnFrom` again, and this fails.
     */
    @Test
    public void testTheEndOfALineMarkedMayTurnsATrainNobodyIsAskedAbout() throws Exception
    {
        aLine(true, false);

        Point gamma = rail.getPoint("Gamma");

        assertNotNull(gamma, "precondition: the end of the line built to no Point of its own name");

        assertTrue(gamma.isTerminus() && gamma.getBlock() == null, "precondition: the build no longer makes the end of"
            + " a line marked may one turning copy with no block - the shape RSA50-A1 is about");

        Layout.ReversalPolicy asking = ManualReversalPrompt.forOperator(line, null);

        assertTrue(asking.asksAbout(gamma), "precondition: the setup no longer counts the end of the line as a square"
            + " the operator has a say over");

        Edge way = into("Gamma", true, "Beta");

        assertTrue(ManualReversalPrompt.destinationAskedAbout(asking, rail, Arrays.asList(way)) == null, "the operator is asked"
            + " whether to keep the direction at the end of a line, where keeping it leaves the train facing the end"
            + " and its next journey driving it there (RSA50-A1)");

        way.getStart().setLocomotive(train);

        boolean forward = train.goingForward();

        sendByHand(way, Trips.answering(false, gamma));

        assertTrue(train.goingForward() != forward, "a train sent by hand to the end of a line marked may, kept, was not"
            + " turned: it stands facing the end of the line while its next journey is routed back (RSA50-A1)");
    }

    /**
     * A timetable entry recorded with "keep" plays back turned where the railway turns every train: the end of
     * a line marked "may" or a station marked "must" after the recording.  The compulsory
     * turn is asked before the recorded answer.
     *
     * MUTATION: answer the recorded "keep" before the compulsory turn, and this fails.
     */
    @Test
    public void testAKeepRecordedWhereTheRailwayTurnsEveryTrainPlaysBackTurned() throws Exception
    {
        aLine(true, false);

        Edge way = into("Gamma", true, "Beta");

        theTimetableIs(way).setTurnAtTheEnd(false);

        way.getStart().setLocomotive(train);

        boolean forward = train.goingForward();

        onAThreadOfItsOwn(rail::executeTimetable);

        anEntryRuns(way.getEnd(), "entry");

        assertTrue(train.goingForward() != forward, "a timetable entry recorded with keep was played back keeping the"
            + " train facing the end of a line - a turn every train must make (RSA50-A2)");
    }

    /**
     * A train turned by hand at a may-turn station's plain copy is stood at once on the copy that faces the way it came
     * in - the copy the window's idle drain would stand it on - so with another train out the next hand send does not
     * set the route ahead against the decoder.
     *
     * MUTATION: leave a turned train for the idle drain again, or stand it on another copy than the drain's, and this
     * fails.
     */
    @Test
    public void testATrainTurnedAtAPlainCopyIsStoodFacingItsWayAtOnce() throws Exception
    {
        aLine(false, true);

        Edge in = into("Beta", false, "Alpha");
        Point plain = in.getEnd();

        assertTrue(plain.getCopyFacing() != null, "precondition: Beta's copies do not record which way each faces");

        in.getStart().setLocomotive(train);

        Thread journey = setOffByHand(in, Trips.answering(true, plain));

        // ON ITS WAY, the copy it will stand on - which the caption's arrow and the icon read - faces the way it will
        // face once turned
        Point will = rail.standingTrains().copyItWillStandOn(train);

        assertTrue(will != null && in.getEntrySide().equals(will.getCopyFacing()), "on its way to be turned at a plain"
            + " copy, the train is said to be going to stand on " + will + ", facing its old heading - the caption's"
            + " arrow and the icon show the way it will not face (RSA50-A3)");

        arriveAt(journey, plain);

        Point on = standing();

        assertNotNull(on, "precondition: the train stands nowhere after its arrival");

        assertTrue(in.getEntrySide().equals(on.getCopyFacing()), "a train turned at a plain copy still stands on a copy"
            + " facing its old heading (" + on.getName() + ", facing " + on.getCopyFacing() + ") until the railway is"
            + " idle - its next hand send is routed ahead while its decoder drives it back (RSA50-A3)");

        theIdleDrain();

        assertTrue(standing() == on, "the window's idle drain moved the turned train again, onto "
            + standing() + ": the arrival did not stand it where the drain would (RSA50-A3, RSA50-B1)");

        // AND THE DRAIN STILL WRITES THE TURN into the setup, from the record the arrival pointed at the copy
        assertTrue(in.getEntrySide().equals(String.valueOf(line.trains().getFacing(new TileKey("main", 3, 1)))), "the window's"
            + " idle drain wrote no turn into the setup: its record still names the copy the train has left");
    }

    /**
     * A timetable recorded by hand where the operator turned a train at a may-turn station plays back: the turned train
     * is stood on the same copy at the arrival in the recording and in the playback alike, so the next entry can start.
     *
     * MUTATION: in `Journeys.playedBack`, `final boolean turn = recorded && turnsTrains;` to `final boolean turn =
     * false;` (the recorded turn not played back) and this fails: the second entry never starts.  Leaving a turned
     * train for the idle drain again (`else if (restandAfterTheTurn) ...` to `else if (false) ...` in `Layout`) is an
     * equivalent mutant here: the turn is made on the turning copy, which already faces the way the train came in.
     */
    @Test
    public void testATimetableRecordedWithATurnPlaysBack() throws Exception
    {
        aLine(false, true);

        Edge first = into("Beta", true, "Alpha");
        Point start = first.getStart();

        start.setLocomotive(train);

        boolean forward = train.goingForward();

        // RECORDED: turned at Beta, the window's drain between the sends as at any idle moment, and back to Alpha
        rail.setTimetableCapture(true);

        sendByHand(first, Trips.answering(true, first.getEnd()));

        theIdleDrain();

        Edge second = backToAlpha(standing());

        sendByHand(second, ManualReversalPrompt.KEEP_DIRECTION);

        rail.setTimetableCapture(false);

        assertTrue(rail.getTimetable().size() == 2, "precondition: the two sends were not recorded: " + rail.getTimetable());

        // PLAYED BACK from where the recording began, facing as it did
        train.setSpeed(0);

        start.setLocomotive(train);

        if (train.goingForward() != forward) train.switchDirection();

        for (TimetablePath entry : rail.getTimetable())
        {
            entry.setSecondsToNext(0);
            entry.setExecutionTime(0);
        }

        onAThreadOfItsOwn(rail::executeTimetable);

        anEntryRuns(first.getEnd(), "first entry");

        assertTrue(setsOff(), "the second entry, recorded from the copy the turned train was stood on, never started - playback is"
            + " never idle, and the train was still on the copy it turned on (RSA50-B1): " + Layout.getLastError());

        assertTrue(endsAt(second.getEnd()), "the second entry did not arrive");
    }

    /**
     * A train a plan turns - autonomy, Return Home, staging, a timetable recorded from autonomy - stays on the turning
     * copy it arrived on, where the plan's next leg starts (Return Home's planner models the train on the move's end).
     * The re-stand at the arrival is for the turns an operator answered.
     *
     * MUTATION: in `SetupTrains`'s re-stand onto the copy a train faces, take out the return
     * (`if (from != null && facing == owner.stations().facingsFor(tile).get(from.getName()) && from.isDestination()) return;`) and this
     * fails at the idle drain.  Dropping `reversals != ALWAYS_REVERSE` from `restandAfterTheTurn` in `Layout` is an
     * equivalent mutant: a plan turns a train on a turning copy, which `Journeys.copyAfterTheTurn` answers with itself.
     */
    @Test
    public void testATrainAPlanTurnsStaysWhereItsNextLegStarts() throws Exception
    {
        aLine(false, true);

        Edge in = into("Beta", true, "Alpha");
        Point turning = in.getEnd();

        in.getStart().setLocomotive(train);

        // THE PLAN'S LEG, with the policy every plan hands in
        sendByHand(in, Layout.ALWAYS_REVERSE);

        assertTrue(standing() == turning, "a train a plan turned at a may-turn station's turning copy was moved"
            + " onto " + standing() + " - the plan's next leg starts from the turning copy, and is refused (RSA51-B1)");

        // The idle drain leaves it there: moving it onto the other side's plain copy would leave the next entry of
        // a timetable recorded from the turning copy unable to start.
        theIdleDrain();

        assertTrue(standing() == turning, "the window's idle drain moved a train a plan turned off the"
            + " turning copy, which already faces the way it came in, onto " + standing() + " - where the"
            + " plan's next leg, or the timetable's next entry, does not start (RSA52-B1)");

        // AND THAT NEXT LEG STARTS: from the turning copy, back the way it came
        Edge back = backToAlpha(turning);

        sendByHand(back, Layout.ALWAYS_REVERSE);

        assertTrue(standing().isSamePlaceAs(back.getEnd()),
            "the plan's next leg from the turning copy did not take the train back to Alpha");
    }

    /**
     * A turn recorded by hand is not played back where the station no longer lets trains turn (Adam:
     * *"The path should organically fail in the direction no longer allowed."*): the recorded answer is honored only
     * where a turn is still the railway's to make, otherwise the train keeps its direction.
     *
     * MUTATION: play a recorded turn back wherever it was recorded, and this fails.
     */
    @Test
    public void testARecordedTurnIsNotMadeWhereTheStationNoLongerTurnsTrains() throws Exception
    {
        // BETA AN ORDINARY STATION NOW - the recording below was made while it was marked "may"
        aLine(false, false);

        Edge in = into("Beta", false, "Alpha");

        assertFalse(otherCopiesOf(in.getEnd()).stream().anyMatch(copy -> turns(copy)),
            "precondition: Beta still has a copy that turns trains");

        theTimetableIs(in).setTurnAtTheEnd(true);

        in.getStart().setLocomotive(train);

        boolean forward = train.goingForward();

        onAThreadOfItsOwn(rail::executeTimetable);

        anEntryRuns(in.getEnd(), "entry");

        assertTrue(train.goingForward() == forward, "a turn recorded at a station that no longer lets trains turn"
            + " was played back - a turn no door could make now (RSA52-C1)");
    }

    /**
     * A train turned by hand on a may-turn station's turning copy stays on it, so the same turn does not stand the
     * train on two different copies by which door sent it; the drain then moves nothing.
     *
     * MUTATION: re-stand a train turned on a turning copy that already faces its way, and this fails.
     */
    @Test
    public void testATrainTurnedByHandOnATurningCopyStaysOnIt() throws Exception
    {
        aLine(false, true);

        Edge in = into("Beta", true, "Alpha");
        Point turning = in.getEnd();

        assertTrue(in.getEntrySide().equals(turning.getCopyFacing()) && turning.isDestination(), "precondition: Beta's"
            + " turning copy does not face the way a train comes in by, or is not a station");

        assertTrue(otherCopiesOf(turning).stream().anyMatch(p -> p.isDestination() && !turns(p)
            && in.getEntrySide().equals(p.getCopyFacing())),
            "precondition: Beta has no plain copy facing the same way for the train to be moved onto");

        in.getStart().setLocomotive(train);

        Thread journey = setOffByHand(in, Trips.answering(true, turning));

        Point will = rail.standingTrains().copyItWillStandOn(train);

        assertTrue(will == turning, "on its way to be turned on Beta's turning copy, the train is said to be going to"
            + " stand on " + will + " - not the copy it arrives on, which already faces its new way (RSA52-B1)");

        arriveAt(journey, turning);

        assertTrue(standing() == turning, "a train turned by hand on Beta's turning copy, which already faces"
            + " the way it came in, was moved onto " + standing() + " - a plan's turn there leaves the train"
            + " where it is (RSA52-B1)");

        theIdleDrain();

        assertTrue(standing() == turning, "the window's idle drain moved the turned train again, onto " + standing());
    }

    /**
     * A timetable entry that starts on a may-turn station's turning copy runs after TrainControl has been closed and
     * opened again: the setup keeps only square and facing, so the start check must count the plain copy as at its
     * start, and the entry runs from the copy the train stands on.
     *
     * MUTATION: ask the entry's start by copy again, in the window's check or in the entry's own, and this fails.
     */
    @Test
    public void testAnEntryFromATurningCopyRunsAfterTheExitAndTheStart() throws Exception
    {
        aLine(false, true);

        // AT REST ON THE TURNING COPY, as a turn there leaves a train, with an entry recorded from it
        Point turning = into("Beta", true, "Alpha").getEnd();

        turning.setLocomotive(train);

        theTimetableIs(backToAlpha(turning));

        // THE EXIT AND THE NEXT START: the setup captures the railway, and the railway is built again from the setup
        Layout before = rail;

        line.fold().captureFromLayout(rail.toJSON());

        buildTheLine();

        assertTrue(rail != before, "precondition: the railway was not built again");

        rail.setSimulate(false);

        assertTrue(rail.getTimetable().size() == 1, "precondition: the timetable did not come back with the setup: "
            + rail.getTimetable());

        TimetablePath entry = rail.getTimetable().get(0);

        Point on = standing();

        assertTrue(on != null && on != entry.getStart() && on.isSamePlaceAs(entry.getStart()), "precondition: the"
            + " start stood the train on " + on + ", not on another copy of " + entry.getStart() + "'s square - this"
            + " does not pose RSA53-B1");

        assertTrue(rail.timetable().aTrainNotAtItsStart() == null, "Execute Timetable says the train must be moved to "
            + entry.getStart() + " while it stands on that square facing that way, on " + on + " (RSA53-B1)");

        FutureTask<Boolean> run = new FutureTask<>(rail::executeTimetable);

        onAThreadOfItsOwn(run);

        assertTrue(setsOff(), "the entry from Beta's turning copy did not set off after the exit and the start, with the train on "
            + on + " facing its way: " + Layout.getLastError() + " (RSA53-B1)");

        assertTrue(endsAt(entry.getPath().get(entry.getPath().size() - 1).getEnd()), "precondition: the entry did not end");

        assertTrue(run.get(15, TimeUnit.SECONDS), "the timetable did not run whole after the exit and the start: "
            + Layout.getLastError());
    }

    /**
     * A train on the start square of a timetable entry facing the other way is not at its start: only a
     * copy facing the start copy's way leaves to the same Points.  Counted as at its start, the entry would run it off
     * the way its decoder does not drive.
     *
     * MUTATION: count any copy of the start square as the start, and this fails.
     */
    @Test
    public void testATrainFacingTheOtherWayIsNotAtItsEntrysStart() throws Exception
    {
        aLine(false, true);

        Point turning = into("Beta", true, "Alpha").getEnd();
        Edge back = backToAlpha(turning);

        Point other = null;
        Point same = null;

        for (Point p : otherCopiesOf(turning))
        {
            if (turning.getCopyFacing().equals(p.getCopyFacing())) same = p;
            else if (p.getCopyFacing() != null) other = p;
        }

        assertNotNull(other, "precondition: Beta has no copy facing the other way");

        other.setLocomotive(train);

        theTimetableIs(back);

        List<Edge> recorded = Arrays.asList(back);

        assertTrue(rail.journeys().pathFromWhereItStands(recorded, train) == null, "a train on " + other + ", facing "
            + other.getCopyFacing() + ", was counted as at the start " + turning + ", facing "
            + turning.getCopyFacing() + " - the entry would run it off the way its decoder does not drive");

        assertTrue(rail.timetable().aTrainNotAtItsStart() != null, "Execute Timetable does"
            + " not ask for a train facing the other way on its entry's start square to be moved");

        // AND NOT WHERE ANOTHER TRAIN HOLDS THE START COPY: stood there, that train would be swept off it
        assertNotNull(same, "precondition: Beta has no other copy facing the start copy's way");

        Locomotive holding = model.getLocByName(model.getLocList().stream().filter(name -> !name.equals(train.getName()))
            .findFirst().orElseThrow(() -> new AssertionError("precondition: no second train in the database")));

        same.setLocomotive(train);

        turning.setLocomotive(holding);

        assertTrue(rail.journeys().pathFromWhereItStands(recorded, train) == null, "a train on " + same + " was counted as at the"
            + " start " + turning + " while " + holding.getName() + " holds it");
    }

    /**
     * A timetable entry recorded from a may-turn station's turning copy leaves a train that came in from the other side
     * where it stands, with its tail where it lies: a turning copy has rails on one side only, so standing the train on
     * it with its own tail side would leave the railway claiming none of the track the train lay over.
     *
     * MUTATION: stand the train on the entry's start copy again, and this fails.
     */
    @Test
    public void testAnEntryFromATurningCopyLeavesATrainFromTheOtherSideItsTail() throws Exception
    {
        aLine(false, true);

        // MEASURED TRACK, so a standing train's tail claims what it lies over: the walk stops at track of no length
        for (Edge edge : rail.getEdges()) edge.setLength(3);

        train.setTrainLength(2);

        // FROM THE FAR SIDE: Gamma onto Beta's plain copy, which faces the way the turning copy of Alpha's arrival does
        Edge fromGamma = into("Beta", false, "Gamma");
        Point plain = fromGamma.getEnd();
        Point turning = into("Beta", true, "Alpha").getEnd();
        Edge back = backToAlpha(turning);

        assertTrue(plain.getCopyFacing() != null && plain.getCopyFacing().equals(turning.getCopyFacing()),
            "precondition: " + plain + " does not face the way " + turning + " does");

        fromGamma.getStart().setLocomotive(train);

        Thread journey = TrackRun.start(rail, Arrays.asList(fromGamma), train, "from-the-far-side");

        assertTrue(setsOff(), "precondition: the train did not set off from Gamma: " + Layout.getLastError());

        arriveAt(journey, plain);

        assertTrue(standing() == plain, "precondition: the train from Gamma stands on " + standing() + ", not on " + plain);

        assertTrue(claimsItsTrack(), "precondition: the train claims none of the track it stands over before any entry");

        theTimetableIs(back);

        // THE ENTRY'S WAY NOT CLEAR, so it is refused, and retried until the run gives up
        model.setFeedbackState(back.getEnd().getS88(), true);

        Layout.TIMETABLE_STUCK_MS = 4000;

        Thread runner = onAThreadOfItsOwn(rail::executeTimetable);

        Thread.sleep(1500);

        assertTrue(claimsItsTrack(), "while the entry from " + turning
            + " waited for its way, the train from the far side - now on " + standing() + " - claimed"
            + " none of the track it lies over, and a second train could be routed onto it (RSA54-A1)");

        runner.join(20000);

        assertFalse(runner.isAlive(), "precondition: the run did not give up");

        assertTrue(standing() == plain && claimsItsTrack(), "after the run gave up the train stands on " + standing()
            + " and claims " + (claimsItsTrack() ? "its track" : "none of its track")
            + " - not where it came in, with its tail behind it (RSA54-A1)");
    }

    private boolean claimsItsTrack()
    {
        return rail.edgesCoveredByStandingTrains().containsValue(train);
    }
}
